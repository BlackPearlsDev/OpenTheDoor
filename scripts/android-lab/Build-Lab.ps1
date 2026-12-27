#requires -Version 5.1
[CmdletBinding()]
param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Sdk = "$env:LOCALAPPDATA/Android/Sdk",
    [string]$BuildTools = "36.0.0",
    [string]$Platform = "android-37.0",
    [ValidatePattern('^[a-zA-Z0-9_-]+$')][string]$Name = "nox"
)
$ErrorActionPreference = 'Stop'
$jdkBin = (Resolve-Path -LiteralPath "$Jdk/bin").Path
$tools = (Resolve-Path -LiteralPath "$Sdk/build-tools/$BuildTools").Path
$android = (Resolve-Path -LiteralPath "$Sdk/platforms/$Platform/android.jar").Path
$out = Join-Path (Resolve-Path "$PSScriptRoot/../..").Path "out/android-lab/$Name"
if (Test-Path -LiteralPath $out) { throw 'Choose a new test directory with -Name' }
$work = Join-Path $out 'build'
$store = Join-Path $work 'lab.p12'
$utf8 = [Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Invoke-LabBuild([string]$program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE) { throw "Lab build failed in $program" }
}

[void][IO.Directory]::CreateDirectory("$work/host")
Invoke-LabBuild "$jdkBin/javac.exe" @('--release','21','-d',"$work/host","$PSScriptRoot/LabHost.java","$PSScriptRoot/Exchange.java")
Invoke-LabBuild "$jdkBin/jar.exe" @('--create','--file',"$out/LabHost.jar",'--main-class','org.openthedoor.lab.LabHost','-C',"$work/host",'.')
Invoke-LabBuild "$jdkBin/java.exe" @('-jar',"$out/LabHost.jar",'--self-test')

# One disposable signing identity per pair. No keys are needed for a later lab run.
$previous = $env:OTD_FIXTURE_PASSWORD
try {
    $env:OTD_FIXTURE_PASSWORD = [Guid]::NewGuid().ToString('N')
    Invoke-LabBuild "$jdkBin/keytool.exe" @('-genkeypair','-keystore',$store,'-storetype','PKCS12','-alias','lab',
        '-storepass:env','OTD_FIXTURE_PASSWORD','-keyalg','RSA','-keysize','2048','-validity','365',
        '-dname','CN=OpenTheDoor disposable laboratory fixture')
    foreach ($label in 'Game','Other') {
        $variant = $label.ToLowerInvariant()
        $folder = Join-Path $work $variant
        $apk = Join-Path $out "Lab$label.apk"
        [void][IO.Directory]::CreateDirectory("$folder/dex")
        [void][IO.Directory]::CreateDirectory("$folder/classes")
        $manifest = [IO.File]::ReadAllText("$PSScriptRoot/AndroidManifest.xml").Replace('VARIANT',$variant).Replace('LABEL',$label)
        [IO.File]::WriteAllText("$folder/AndroidManifest.xml",$manifest,$utf8)
        [IO.File]::WriteAllText("$folder/Target.java",@"
package org.openthedoor.lab;
final class Target {
    static final String GATEWAY = "172.16.75.2";
    static final String ENDPOINT = "tcp://" + GATEWAY + ":" + Exchange.PORT;
    static final String MARKER = "LAB_$($label.ToUpperInvariant())";
}
"@,$utf8)
        Invoke-LabBuild "$jdkBin/javac.exe" @('--release','8','-Xlint:-options','-encoding','UTF-8','-classpath',$android,'-d',"$folder/classes",
            "$PSScriptRoot/LabActivity.java","$PSScriptRoot/Exchange.java","$folder/Target.java")
        Invoke-LabBuild "$jdkBin/jar.exe" @('--create','--file',"$folder/classes.jar",'-C',"$folder/classes",'.')
        Invoke-LabBuild "$jdkBin/java.exe" @('-cp',"$tools/lib/d8.jar",'com.android.tools.r8.D8','--min-api','21',
            '--lib',$android,'--output',"$folder/dex","$folder/classes.jar")
        $dex = [Text.Encoding]::ASCII.GetString([IO.File]::ReadAllBytes("$folder/dex/classes.dex"))
        $markers = [regex]::Matches($dex,'LAB_(GAME|OTHER)')
        if ($markers.Count -ne 1 -or $markers[0].Value -cne "LAB_$($label.ToUpperInvariant())" -or
                !$dex.Contains('tcp://172.16.75.2:49392')) { throw 'Unexpected lab test constants' }
        Invoke-LabBuild "$tools/aapt2.exe" @('link','-I',$android,'--manifest',"$folder/AndroidManifest.xml",'-o',"$folder/base.apk")
        $archive = [IO.Compression.ZipFile]::Open("$folder/base.apk",'Update')
        try {
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,"$folder/dex/classes.dex",'classes.dex')
        } finally { $archive.Dispose() }
        Invoke-LabBuild "$tools/zipalign.exe" @('4',"$folder/base.apk","$folder/aligned.apk")
        $signer = "$tools/lib/apksigner.jar"
        Invoke-LabBuild "$jdkBin/java.exe" @('-jar',$signer,'sign','--ks',$store,'--ks-pass','env:OTD_FIXTURE_PASSWORD',
            '--v4-signing-enabled','false','--out',$apk,"$folder/aligned.apk")
        Invoke-LabBuild "$jdkBin/java.exe" @('-jar',$signer,'verify','--verbose',$apk)
        Invoke-LabBuild "$tools/zipalign.exe" @('-c','4',$apk)
        $package = Invoke-LabBuild "$tools/aapt2.exe" @('dump','packagename',$apk)
        if ($package -cne "org.openthedoor.lab.$variant") { throw "Unexpected package $package" }
        Write-Output "$package $apk $((Get-FileHash -LiteralPath $apk).Hash)"
    }
} finally {
    $env:OTD_FIXTURE_PASSWORD = $previous
    if (Test-Path -LiteralPath $store) { Remove-Item -LiteralPath $store }
}
