#requires -Version 5.1
[CmdletBinding()]
param([string]$Jdk = $env:JAVA_HOME, [string]$Build = 'target/windows-release', [switch]$TestDesktop)
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
    $bin = (Resolve-Path "$Jdk/bin").Path
    $app = (Resolve-Path "$Build/OpenTheDoor.jar").Path
    $libs = (Resolve-Path "$Build/lib").Path
    $run = New-Item -ItemType Directory -Path "out/capture-$(Get-Date -Format yyyyMMdd-HHmmss)"
    Write-Host "Results in $run"
    Get-FileHash -LiteralPath $app,'scripts/LoadCheck.java','scripts/CaptureBench.java' | Format-List | Out-File "$run/checks.txt"
    & "$bin/java.exe" -Xmx48m -cp $app scripts/LoadCheck.java *> "$run/console.log"
    if ($LASTEXITCODE -or !(Select-String -Quiet -LiteralPath "$run/console.log" -SimpleMatch '100000 submitted, 100000 logged, 0 incomplete,')) {
        throw 'Reference run failed'
    }
    Get-Content "$run/console.log" -Tail 4
    & "$bin/javac.exe" -encoding UTF-8 -cp "$app;$libs/*" -d $run scripts/CaptureBench.java
    if ($LASTEXITCODE) { throw 'Benchmark compilation failed' }
    $cp = "$run;$app;$libs/*"
    & "$bin/java.exe" -Xmx192m -cp $cp CaptureBench $run 1000 10000 100000 1000000 tcp sustained stop fault saturation full *> "$run/bench.log"
    if ($LASTEXITCODE) { throw "Benchmark failed, inspect $run/bench.log" }
    & "$bin/java.exe" -Xmx192m -cp $cp CaptureBench $run restart *> "$run/restart.log"
    if ($LASTEXITCODE) { throw 'Restart verification failed' }
    $results = Get-Content "$run/bench.log" | Where-Object { $_ -match '^RESULT,' }
    if ($results.Count -ne 10) { throw 'Missing results' }
    @('type,scenario,produced,received,recorded,incomplete,rejected,seconds,average,max,peakHeap,storage,peakPending,pendingAtClose,pauses,error,sha256') + $results | Set-Content "$run/results.csv" -Encoding ASCII
    $results
    Get-Content "$run/bench.log" | Where-Object { $_ -match '^PAGES,' }
    Get-Content "$run/restart.log"
    if ($TestDesktop) {
        & "$bin/javac.exe" -encoding UTF-8 -cp "$app;$libs/*" -d $run scripts/WorkspaceReplay.java
        if ($LASTEXITCODE) { throw 'Desktop check compilation failed' }
        & "$bin/java.exe" -Xmx192m --module-path $libs --add-modules javafx.controls,javafx.swing -cp $cp openthedoor.desktop.WorkspaceReplay $run *> "$run/ui.log"
        if ($LASTEXITCODE) { throw 'Desktop replay failed' }
        Get-Content "$run/ui.log"
    }
} finally { Pop-Location }
