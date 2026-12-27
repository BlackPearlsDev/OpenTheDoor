#requires -Version 5.1
[CmdletBinding()]
param([string]$Baseline = 'target/baseline94', [string]$Current = 'out/OpenTheDoor/app',
      [string]$Jdk = $env:JAVA_HOME)

$ErrorActionPreference = 'Stop'
if (!$Jdk) { throw 'Set JAVA_HOME or provide -Jdk pointing to JDK 21.' }
$bin = (Resolve-Path -LiteralPath "$Jdk/bin").Path
$previous = $env:OPENTHEDOOR_HOME
Push-Location -LiteralPath "$PSScriptRoot/../.."
try {
    $old = (Resolve-Path -LiteralPath $Baseline).Path
    $new = (Resolve-Path -LiteralPath $Current).Path
    $root = (New-Item -ItemType Directory -Path "out/corpus94-$([guid]::NewGuid())").FullName
    $env:OPENTHEDOOR_HOME = "$root/profile"
    $before = "$root;$old/OpenTheDoor.jar;$old/lib/*"
    $after = "$root;$new/OpenTheDoor.jar;$new/lib/*"
    & "$bin/javac.exe" --release 21 -encoding UTF-8 -cp $before -d $root scripts/validation/DecoderCorpus.java scripts/validation/IdentityCorpus.java
    if ($LASTEXITCODE) { throw 'Cannot compile the reference harness.' }
    foreach ($run in '--baseline','--verify') {
        $cp = if ($run -eq '--baseline') { $before } else { $after }
        & "$bin/java.exe" -Xmx128m -cp $cp DecoderCorpus $run
        if ($LASTEXITCODE) { throw 'Decoder comparison failed.' }
        & "$bin/java.exe" -Xmx128m -cp $cp openthedoor.discovery.decode.IdentityCorpus $run $root
        if ($LASTEXITCODE) { throw 'Capture comparison failed.' }
        $digest = (Get-FileHash -LiteralPath "$root/generated.pcap").Hash
        if ($run -eq '--baseline') { $expected = $digest }
        elseif ($expected -ne $digest) { throw 'Capture changed.' }
        Write-Output "PCAP SHA-256 $digest"
    }
} finally {
    $env:OPENTHEDOOR_HOME = $previous
    Pop-Location
}
