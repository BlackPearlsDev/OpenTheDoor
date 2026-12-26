#requires -Version 5.1
[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME,[Parameter(Mandatory)][string]$Dev2,
      [Parameter(Mandatory)][string]$Dev3,[int]$Pairs=10)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
    if($Pairs -lt 1 -or $Pairs -gt 50){throw 'Use 1 to 50 pairs'}
    $bin=(Resolve-Path "$Jdk/bin").Path
    $apps=@{dev2=(Resolve-Path $Dev2).Path; dev3=(Resolve-Path $Dev3).Path}
    $run=New-Item -ItemType Directory -Path "out/paired-$(Get-Date -Format yyyyMMdd-HHmmss)"
    Write-Output "Results in $run"
    Get-FileHash -LiteralPath 'scripts/CaptureBench.java',"$Dev2/OpenTheDoor.jar","$Dev3/OpenTheDoor.jar" |
        Format-List | Out-File "$run/checks.txt"
    & "$bin/javac.exe" -encoding UTF-8 -cp "$Dev3/OpenTheDoor.jar;$Dev3/lib/*" -d $run scripts/CaptureBench.java
    if($LASTEXITCODE){throw 'Could not compile CaptureBench'}
    'pair,position,version,seconds,average,peakHeap,storage,recorded,incomplete,rejected,digest' |
        Set-Content "$run/pairs.csv" -Encoding ASCII
    for($i=1;$i -le $Pairs;$i++){
        $sequence=if($i%2 -eq 1){@('dev2','dev3')}else{@('dev3','dev2')}
        $position=0
        foreach($v in $sequence){
            $position++
            $app=$apps[$v]
            $trial="$run/pair-$i-$v"
            $log="$trial.log"
            & "$bin/java.exe" -Xms64m -Xmx192m -cp "$run;$app/OpenTheDoor.jar;$app/lib/*" CaptureBench $trial 10000 100000 *> $log
            if($LASTEXITCODE){throw "Trial failed, see $log"}
            $line=Get-Content $log | Where-Object {$_ -match '^RESULT,100000,'}
            $row=$line -split ','
            if($row.Count -ne 17 -or $row[4] -ne '100000' -or $row[5] -ne '0' -or $row[6] -ne '0' -or
                $row[16] -ne 'af5bc87949a36d3a3277ce36ec46aebda5c40dffb1925e3f64f778920eb71850'){
                throw "Accounting or digest mismatch in $log"
            }
            $result=(@($i,$position,$v)+$row[7,8,10,11,4,5,6,16]) -join ','
            $result | Add-Content "$run/pairs.csv" -Encoding ASCII
            Write-Output $result
        }
    }
} finally { Pop-Location }
