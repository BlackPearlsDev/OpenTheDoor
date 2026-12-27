#requires -Version 5.1
[CmdletBinding()]
param(
    [ValidateSet('simulation','english','refusal','device','nox')]
    [string]$Mode = 'simulation',
    [string]$Jdk = $env:JAVA_HOME,
    [ValidateRange(1280,3840)][int]$Width,
    [ValidateRange(720,2160)][int]$Height
)

$ErrorActionPreference = 'Stop'
if (!$Jdk) { throw 'Set JAVA_HOME or provide -Jdk pointing to JDK 21.' }
$bin = (Resolve-Path -LiteralPath "$Jdk/bin").Path
$previous = $env:OPENTHEDOOR_HOME
Push-Location -LiteralPath "$PSScriptRoot/../.."
try {
    $lib = (Resolve-Path -LiteralPath 'out/OpenTheDoor/app/lib').Path
    $jar = (Resolve-Path -LiteralPath 'out/OpenTheDoor/app/OpenTheDoor.jar').Path
    $modeName = $Mode.ToLowerInvariant()
    $sources = @("$PSScriptRoot/AndroidJourney.java", "$PSScriptRoot/LabProvider.java")
    $entry = 'openthedoor.desktop.AndroidJourney'
    if ($modeName -eq 'nox') {
        $modeName = 'nox-lab'
        $sources = @("$PSScriptRoot/NoxLoopback.java")
        $entry = 'openthedoor.android.NoxLoopback'
    } elseif (!(Test-Path -LiteralPath 'out/android-lab/nox/LabGame.apk' -PathType Leaf)) {
        throw 'Build the lab first with scripts/android-lab/Build-Lab.ps1.'
    }
    $dir = (New-Item -ItemType Directory -Path "out/android-$modeName-$([Guid]::NewGuid().ToString('N'))").FullName
    Write-Output "Evidence $dir"
    $env:OPENTHEDOOR_HOME = "$dir/profile"
    $cp = "$dir;$jar;$lib/*"
    & "$bin/javac.exe" --release 21 -encoding UTF-8 -cp $cp -d $dir @sources
    if ($LASTEXITCODE) { throw 'Could not compile the validation harness.' }
    $options = @()
    if ($Width) { $options += "-Dlab.width=$Width" }
    if ($Height) { $options += "-Dlab.height=$Height" }
    & "$bin/java.exe" @options --module-path $lib --add-modules javafx.controls,javafx.swing -cp $cp $entry "--$modeName" "$dir/test" |
        Tee-Object -FilePath "$dir/journey.log"
    if ($LASTEXITCODE) { throw "Android check failed. See $dir" }
} finally {
    $env:OPENTHEDOOR_HOME = $previous
    Pop-Location
}
