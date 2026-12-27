#requires -Version 5.1
# Measures a project generated here from the built-in synthetic example, never an imported program.
[CmdletBinding()]
param([string]$Jdk = $env:JAVA_HOME, [string]$Build = 'target/windows-release')
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path (Split-Path $PSScriptRoot))
$oldHome = $env:JAVA_HOME
$oldPath = $env:PATH
$oldProfile = $env:OPENTHEDOOR_HOME
try {
    $env:JAVA_HOME = (Resolve-Path $Jdk).Path
    $env:PATH = "$env:JAVA_HOME/bin;$oldPath"
    $folder = New-Item -ItemType Directory -Path "out/server-export-$([guid]::NewGuid())"
    $env:OPENTHEDOOR_HOME = "$folder/profile"
    $cli = (Resolve-Path 'out/OpenTheDoor/OpenTheDoor-cli.exe').Path
    $cp = "$Build/OpenTheDoor.jar;$Build/lib/*;$folder"
    $workspace = "$folder/test-workspace"
    $project = "$folder/Orbite lab"
    $archive = "$folder/Orbite.zip"
    Write-Output "Export $archive"
    & "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -cp $cp -d "$folder" scripts/validation/ServerExportCheck.java
    if ($LASTEXITCODE) { throw 'Test helper compilation failed' }
    $line = & "$env:JAVA_HOME/bin/java.exe" -cp $cp ServerExportCheck create $workspace
    if ($LASTEXITCODE -or $line -notmatch '^[a-f0-9-]{36} [a-f0-9-]{36}$') { throw 'Synthetic project failed' }
    $ids = $line.Split(' ')
    $timer = [Diagnostics.Stopwatch]::StartNew()
    & $cli --inspect $workspace $ids[0] server-export $ids[1] 1 JAVA $archive --private
    if ($LASTEXITCODE) { throw 'Package export failed' }
    $timer.Stop()
    Write-Output "export_ms=$($timer.ElapsedMilliseconds) bytes=$((Get-Item -LiteralPath $archive).Length)"
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::ExtractToDirectory($archive,$project)
    if (Get-ChildItem -LiteralPath $project -Recurse -File | Where-Object {
        $_.Name -match '(?i)^javafx-.*\.jar$|^config\.properties$|\.(exe|p12|pfx|jks|pem|apk|pcap|sqlite|log)$'
    }) { throw 'Unexpected contents in independent project' }
    Push-Location $project
    try {
        & .\build.cmd
        if ($LASTEXITCODE) { throw 'Offline build or fixture check failed' }
        & .\mvnw.cmd -o -B -ntp clean package
        if ($LASTEXITCODE) { throw 'Maven build failed' }
        & "$env:JAVA_HOME/bin/java.exe" -cp "target/classes;lib/*" ServerTest
        if ($LASTEXITCODE) { throw 'Suite failed after Maven build' }
    } finally { Pop-Location }
    & "$env:JAVA_HOME/bin/java.exe" -cp $cp ServerExportCheck test $project
    if ($LASTEXITCODE) { throw 'Independent client check failed' }
    Write-Output "PASS SHA256 $((Get-FileHash -LiteralPath $archive).Hash)"
} finally {
    $env:JAVA_HOME = $oldHome
    $env:PATH = $oldPath
    $env:OPENTHEDOOR_HOME = $oldProfile
    Pop-Location
}
