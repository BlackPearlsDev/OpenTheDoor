#requires -Version 5.1
[CmdletBinding()]
param(
    [string]$Jdk = $env:JAVA_HOME,
    [ValidateSet('SelfTest','Game','Other','Both')][string]$Target = 'SelfTest',
    [switch]$AuthorizedNoxLab
)
$ErrorActionPreference = 'Stop'
if ($Target -ne 'SelfTest' -and !$AuthorizedNoxLab) {
    throw 'NOT TESTED. Lire REAL95.md et autoriser explicitement le laboratoire Nox.'
}
if (!$Jdk) { throw 'Indiquer le JDK 21 avec -Jdk.' }
$jdkRoot = (Resolve-Path -LiteralPath $Jdk).Path
$javac = Join-Path $jdkRoot 'bin/javac.exe'
$java = Join-Path $jdkRoot 'bin/java.exe'
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).Path
$token = [guid]::NewGuid().ToString('N')
$oldTemp = $env:TEMP
$oldTmp = $env:TMP
$oldHome = $env:OPENTHEDOOR_HOME
Push-Location -LiteralPath $repo
try {
    $paths = @('out','out/OpenTheDoor','out/OpenTheDoor/app','out/OpenTheDoor/app/lib','out/OpenTheDoor/app/OpenTheDoor.jar')
    if ($Target -ne 'SelfTest') {
        $paths += @('out/android-lab','out/android-lab/nox','out/android-lab/nox/LabGame.apk','out/android-lab/nox/LabOther.apk')
    }
    foreach ($path in $paths) {
        if ((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'Dossiers et fichiers locaux sans redirection requis.'
        }
    }
    if ((& $javac -version 2>&1) -notmatch '^javac 21(\.|$)') { throw 'JDK 21 requis.' }
    $dir = (New-Item -ItemType Directory -Path "out/real95-$token").FullName
    $env:OPENTHEDOOR_HOME = (New-Item -ItemType Directory -Path (Join-Path $dir 'profile')).FullName
    $env:TEMP = (New-Item -ItemType Directory -Path (Join-Path $dir 'temp')).FullName
    $env:TMP = $env:TEMP
    $classpath = 'out/OpenTheDoor/app/OpenTheDoor.jar;out/OpenTheDoor/app/lib/*'
    $source = Join-Path $PSScriptRoot 'RealProvider95.java'
    & $javac --release 21 -encoding UTF-8 -proc:none -cp $classpath -d $dir $source
    if ($LASTEXITCODE -ne 0) { throw 'Compilation du controle impossible.' }
    $mode = '--self-test'
    if ($Target -ne 'SelfTest') {
        $mode = '--authorized-' + $Target.ToLowerInvariant()
        Write-Host "Nox 127.0.0.1:62001, cible $Target. PCAPdroid, VPN et octets conserves par session (300 s, 2 Mio)."
        Write-Host "Preuves locales privees dans out/real95-$token/proof."
        $keys = @('HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\Nox',
                  'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\Nox')
        $versions = @(foreach ($key in $keys) {
            Get-ItemPropertyValue -LiteralPath $key -Name DisplayVersion -ErrorAction SilentlyContinue
        })
        if ($versions.Count -eq 0) {
            Write-Host 'NOT TESTED version Nox dans le registre. Le proprietaire confirme 7.0.6.2 avec -AuthorizedNoxLab.'
        } elseif (@($versions | Where-Object { $_ -ne '7.0.6.2' }).Count -gt 0) {
            throw 'NOT TESTED. Version Nox differente de celle du laboratoire.'
        } else {
            Write-Host 'PASS version Nox declaree dans le registre 7.0.6.2.'
        }
    }
    & $java -Xmx192m -cp "$dir;$classpath" openthedoor.android.RealProvider95 $mode $token
    if ($LASTEXITCODE -ne 0) { throw 'Controle incomplet. Voir les indications ci-dessus.' }
} finally {
    $env:OPENTHEDOOR_HOME = $oldHome
    $env:TEMP = $oldTemp
    $env:TMP = $oldTmp
    Pop-Location
}
