[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME,[Parameter(Mandatory)][string]$Build,
      [Parameter(Mandatory)][string]$Run,[string]$Local='out/dev4-corpus',[string]$Public='out/dev4-public')
$ErrorActionPreference='Stop'
$root="out/$Run"
if(Test-Path -LiteralPath $root){throw "Use a fresh run directory"}
[void][IO.Directory]::CreateDirectory($root)
$cp="$Build/OpenTheDoor.jar;$Build/lib/*;$root"
& "$Jdk/bin/javac.exe" -encoding UTF-8 -cp $cp -d $root scripts/validation/ValidateClients.java scripts/AnalysisNoise.java
if($LASTEXITCODE){throw 'Compilation failed'}
$clients=Get-ChildItem -LiteralPath $Local,$Public -File | Sort-Object Name | ForEach-Object {$_.FullName}
& "$Jdk/bin/java.exe" -Xms64m -Xmx512m -cp $cp ValidateClients "$root/data" @clients 1> "$root/clients.csv" 2> "$root/truth.log"
if($LASTEXITCODE){throw 'Study failed'}
& "$Jdk/bin/java.exe" -Xms64m -Xmx192m -cp $cp AnalysisNoise > "$root/noise.log"
if($LASTEXITCODE){throw 'Noise test failed'}
Get-Content "$root/noise.log"
if(Select-String '^FAIL' "$root/truth.log"){throw 'Check truth.log'}
