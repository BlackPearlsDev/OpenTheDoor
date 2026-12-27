#requires -Version 5.1
[CmdletBinding()]
param(
    [ValidateSet('windows','english','simulation','device','nox','identity')]
    [string]$Mode = 'windows',
    [string]$BuildDirectory = 'out/OpenTheDoor/app',
    [string]$Jdk = $env:JAVA_HOME,
    [ValidateRange(920,3840)][int]$Width,
    [ValidateRange(640,2160)][int]$Height
)
$ErrorActionPreference = 'Stop'
if (!$Jdk) { throw 'Set JAVA_HOME or provide -Jdk pointing to JDK 21.' }
$bin = (Resolve-Path -LiteralPath "$Jdk/bin").Path
$previous = $env:OPENTHEDOOR_HOME
Push-Location -LiteralPath "$PSScriptRoot/../.."
try {
    $lib = (Resolve-Path -LiteralPath "$BuildDirectory/lib").Path
    $jar = (Resolve-Path -LiteralPath "$BuildDirectory/OpenTheDoor.jar").Path
    $dir = (New-Item -ItemType Directory -Path "out/simple-$Mode-$([Guid]::NewGuid().ToString('N'))").FullName
    Write-Output "Evidence $dir"
    $env:OPENTHEDOOR_HOME = "$dir/profile"
    $options = @('--module-path',$lib,'--add-modules','javafx.controls,javafx.swing',
        '--add-exports','javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED',
        '--add-exports','javafx.graphics/com.sun.javafx.scene.input=ALL-UNNAMED',
        '-cp',"$dir;$jar;$lib/*")
    & "$bin/javac.exe" -encoding UTF-8 @options -d $dir scripts/validation/SimpleJourney.java scripts/validation/JourneyInputs.java scripts/android-lab/NoxLoopback.java scripts/android-lab/NoxSender.java scripts/android-lab/LabProvider.java
    if ($LASTEXITCODE) { throw 'Could not compile the validation harness.' }
    if ($Width) { $options += "-Dlab.width=$Width" }
    if ($Height) { $options += "-Dlab.height=$Height" }
    & "$bin/java.exe" @options openthedoor.desktop.SimpleJourney $Mode.ToLowerInvariant() "$dir/test" |
        Tee-Object -FilePath "$dir/journey.log"
    if ($LASTEXITCODE) { throw "Simple journey failed. See $dir" }
} finally {
    $env:OPENTHEDOOR_HOME = $previous
    Pop-Location
}
