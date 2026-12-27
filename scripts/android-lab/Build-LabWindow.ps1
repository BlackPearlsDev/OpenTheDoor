#requires -Version 5.1
param([string]$Jdk = $env:JAVA_HOME,[ValidatePattern('^[a-zA-Z0-9_-]+$')][string]$Name = 'nox')
$ErrorActionPreference = 'Stop'
$bin=(Resolve-Path "$Jdk/bin").Path
$out=(Resolve-Path "$PSScriptRoot/../../out/android-lab/$Name").Path
$work=New-Item -ItemType Directory -Path "$out/build/window"
$inputDir=New-Item -ItemType Directory -Path "$work/input"
& "$bin/javac.exe" --release 21 -encoding UTF-8 -d "$work/classes" "$PSScriptRoot/LabHost.java" "$PSScriptRoot/LabWindow.java" "$PSScriptRoot/Exchange.java"
if ($LASTEXITCODE) {throw 'Compilation failed'}
& "$bin/jar.exe" --create --file "$inputDir/lab.jar" --main-class org.openthedoor.lab.LabWindow -C "$work/classes" .
if ($LASTEXITCODE) {throw 'Archive failed'}
& "$bin/java.exe" -cp "$inputDir/lab.jar" org.openthedoor.lab.LabHost --self-test
if ($LASTEXITCODE) {throw 'Lab test failed'}
& "$bin/jpackage.exe" --type app-image --name LaboratoireNox --input $inputDir.FullName --dest $out --main-jar lab.jar --add-modules java.desktop
if ($LASTEXITCODE) {throw 'Packaging failed'}
Write-Output "$out/LaboratoireNox/LaboratoireNox.exe"
