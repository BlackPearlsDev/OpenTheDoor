#requires -Version 5.1
<#
  Run after Maven verify with a JDK 21 on PATH and an interactive Windows session.
  The only transfers are JavaFX events, generated files and owned loopback TCP.
#>
[CmdletBinding()]
param([string]$BuildDirectory = 'target', [switch]$SmallWindow)

$ErrorActionPreference = 'Stop'
$previous = $env:OPENTHEDOOR_HOME
Push-Location (Split-Path (Split-Path $PSScriptRoot))
try {
    $build = (Resolve-Path -LiteralPath $BuildDirectory).Path
    $lib = Join-Path $build 'lib'
    $run = New-Item -ItemType Directory -Path ("out/qa91/" + [Guid]::NewGuid().ToString('N'))
    $classes = Join-Path $run.FullName 'classes'
    $env:OPENTHEDOOR_HOME = Join-Path $run.FullName 'evidence'
    $opts = @(
        '--module-path', $lib, '--add-modules', 'javafx.controls,javafx.swing',
        '--add-exports', 'javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED',
        '--add-exports', 'javafx.graphics/com.sun.javafx.scene.input=ALL-UNNAMED',
        '-cp', "$classes;$build/classes;$lib/*"
    )
    Write-Host "Evidence $env:OPENTHEDOOR_HOME"
    & javac -encoding UTF-8 @opts -d $classes scripts/validation/JourneyInputs.java scripts/validation/GuidedJourneys.java
    if ($LASTEXITCODE) { throw 'JavaFX journey compilation failed.' }
    & java -Xmx384m "-Dotd.journeys.small=$SmallWindow" @opts openthedoor.desktop.GuidedJourneys --synthetic-loopback |
        Tee-Object -FilePath (Join-Path $run.FullName 'journeys.log')
    if ($LASTEXITCODE) { throw 'JavaFX journey validation failed.' }
    & java -Xmx384m "-Dotd.journeys.small=$SmallWindow" @opts openthedoor.desktop.GuidedJourneys --reopen-fixture |
        Tee-Object -FilePath (Join-Path $run.FullName 'restart.log')
    if ($LASTEXITCODE) { throw 'Cross-process resume failed.' }
} finally {
    $env:OPENTHEDOOR_HOME = $previous
    Pop-Location
}
