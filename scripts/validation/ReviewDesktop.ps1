#requires -Version 5.1
[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME,[string]$Build='target/windows-release',
      [int]$Width=1280,[int]$Height=720,[ValidateSet('fr','en')][string]$Language='fr',
      [ValidateSet('light','dark')][string]$Theme='dark',[ValidateSet('1','1.25','1.5')][string]$Scale='1',
      [switch]$Before,[switch]$Demo,[switch]$Expert)
$ErrorActionPreference='Stop'
$prior=$env:OPENTHEDOOR_HOME
Push-Location (Split-Path (Split-Path $PSScriptRoot))
try {
    if($Demo -and ($Before -or $Expert)){throw 'Demo requires a guided build in simple mode.'}
    $bin=(Resolve-Path "$Jdk/bin").Path
    $app=(Resolve-Path "$Build/OpenTheDoor.jar").Path
    $lib=(Resolve-Path "$Build/lib").Path
    $dir=New-Item -ItemType Directory -Path ("out/ux-review-"+[guid]::NewGuid().ToString('N'))
    $env:OPENTHEDOOR_HOME="$dir/audit"
    $cp="$dir;$app;$lib/*"
    $options=@()
    if($Before){$options+='before'}
    if($Expert){$options+='expert'}
    if($Demo){$options+='tour'}
    Write-Host "Evidence $env:OPENTHEDOOR_HOME"
    & "$bin/javac.exe" -encoding UTF-8 -cp $cp -d "$dir" scripts/validation/UxReview.java
    if($LASTEXITCODE){throw 'Compilation failed'}
    & "$bin/java.exe" "-Dglass.win.uiScale=$Scale" -Xmx512m --module-path $lib --add-modules javafx.controls,javafx.swing -cp $cp openthedoor.desktop.UxReview "$dir/audit" $Width $Height $Language $Theme @options |
        Tee-Object -FilePath "$dir/measurements.log"
    if($LASTEXITCODE){throw 'Visual walkthrough failed'}
} finally {
    $env:OPENTHEDOOR_HOME=$prior
    Pop-Location
}
