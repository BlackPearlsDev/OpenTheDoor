[CmdletBinding()]
param([string]$Jdk=$env:JAVA_HOME,[string]$Dev5='target/baseline6',[string]$Dev6='target/baseline7',[int]$Pairs=3)
$ErrorActionPreference='Stop'
if($Pairs -lt 2 -or $Pairs -gt 6){throw 'Use 2 to 6 pairs'}
$run=(New-Item -ItemType Directory -Path ('out/listener7-'+(Get-Date -Format yyyyMMdd-HHmmss))).FullName
Write-Output "Results in $run"
$apps=@{dev5=(Resolve-Path $Dev5).Path;dev6=(Resolve-Path $Dev6).Path}
Get-FileHash -LiteralPath 'scripts/CaptureBench.java',"$Dev5/OpenTheDoor.jar","$Dev6/OpenTheDoor.jar" | Format-List | Out-File "$run/checks.txt"
& "$Jdk/bin/javac.exe" -encoding UTF-8 -cp "$Dev6/OpenTheDoor.jar;$Dev6/lib/*" -d $run scripts/CaptureBench.java
if($LASTEXITCODE){throw 'Could not compile CaptureBench'}
$diskName=(Get-Item $run).PSDrive.Name+':'
function Get-ListenerBenchDisk {Get-CimInstance Win32_PerfRawData_PerfDisk_LogicalDisk -Filter "Name='$diskName'"}
'pair,position,version,seconds,average,peakHeap,storage,recorded,incomplete,rejected,digest,volume_write_seconds,volume_write_bytes,wall_seconds' | Set-Content "$run/pairs.csv" -Encoding ASCII
for($i=1;$i -le $Pairs;$i++){
    $sequence=if($i%2 -eq 1){@('dev5','dev6')}else{@('dev6','dev5')}
    $position=0
    foreach($v in $sequence){
        $position++
        $app=$apps[$v]
        $trial="$run/pair-$i-$v"
        $log="$trial.log"
        $before=Get-ListenerBenchDisk
        $watch=[Diagnostics.Stopwatch]::StartNew()
        & "$Jdk/bin/java.exe" -Xms64m -Xmx192m -cp "$run;$app/OpenTheDoor.jar;$app/lib/*" CaptureBench $trial 10000 1000000 *> $log
        if($LASTEXITCODE){throw "Trial failed, see $log"}
        $watch.Stop()
        $after=Get-ListenerBenchDisk
        $line=Get-Content $log | Where-Object { $_ -match '^RESULT,1000000,' }
        $r=$line -split ','
        if($r.Count -ne 17 -or $r[4] -ne '1000000' -or $r[5] -ne '0' -or $r[6] -ne '0' -or
                $r[16] -ne '89a73969f1f2a52a2c00b55b3c3700ec5e99a5d718bc9509a7d028a9781d48c9'){throw "Mismatch $log"}
        $seconds=($after.PercentDiskWriteTime-$before.PercentDiskWriteTime)/1e7
        $bytes=$after.DiskWriteBytesPersec-$before.DiskWriteBytesPersec
        $result=(@($i,$position,$v)+$r[7,8,10,11,4,5,6,16]+@($seconds.ToString([Globalization.CultureInfo]::InvariantCulture),$bytes,$watch.Elapsed.TotalSeconds.ToString([Globalization.CultureInfo]::InvariantCulture))) -join ','
        $result | Add-Content "$run/pairs.csv" -Encoding ASCII
        Write-Output $result
    }
}
