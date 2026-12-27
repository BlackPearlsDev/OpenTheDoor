#requires -Version 5.1
# Run after package-windows.ps1 on an interactive Windows test desktop.
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
[xml]$pom = Get-Content -LiteralPath "$root/pom.xml" -Raw
$version = $pom.project.version
$zip = "$root/out/OpenTheDoor-$version-windows-x64.zip"
$hash = (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash
if ($hash -ne ((Get-Content -LiteralPath "$zip.sha256" -Raw) -split ' ')[0]) { throw 'Checksum mismatch.' }
$test = New-Item -ItemType Directory -Path "$root/target/Portable test $([guid]::NewGuid())"
[System.IO.Compression.ZipFile]::ExtractToDirectory($zip, $test.FullName)
$app = Join-Path $test 'OpenTheDoor'
$previousHome = $env:JAVA_HOME
$previousProfile = $env:OPENTHEDOOR_HOME
$profileDir = New-Item -ItemType Directory -Path "$test/synthetic profile"
$prefs = Join-Path $profileDir 'desktop.properties'
Set-Content -LiteralPath $prefs -Encoding Ascii -Value @('theme=light','language=fr','legacy=retained')
$previousPath = $env:PATH
Push-Location $app
try {
    $unsafe = Get-ChildItem -File -Recurse | Where-Object {
        $_.Name -match '^(config\.properties|.*\.(apk|xapk|apkm|apks|obb|pcap|pcapng|dex|log|sqlite|sqlite-wal|sqlite-shm|binlog)|netty-all.*\.jar)$'
    }
    if ($unsafe -or (Test-Path 'reports') -or (Test-Path 'logs')) { throw 'Unexpected runtime or user files.' }
    $env:JAVA_HOME = $null
    $env:OPENTHEDOOR_HOME = $profileDir.FullName
    $env:PATH = "$env:SystemRoot\System32;$env:SystemRoot"
    $cli = Join-Path $app 'OpenTheDoor-cli.exe'
    if ((& $cli --version) -ne "OpenTheDoor $version" -or $LASTEXITCODE) { throw 'Version failed.' }
    Write-Host "PASS | ZIP and CLI version $version"
    $savedProject = $null
    foreach ($run in 'first','classic','upgrade') {
        $classic = $run -eq 'classic'
        $directory = $app
        if ($run -eq 'upgrade') {
            $fresh = New-Item -ItemType Directory -Path "$test/Fresh image"
            [System.IO.Compression.ZipFile]::ExtractToDirectory($zip, $fresh.FullName)
            $directory = Join-Path $fresh 'OpenTheDoor'
        }
        $stamp = (Get-Item -LiteralPath $prefs).LastWriteTimeUtc
        $exe = (Resolve-Path -LiteralPath "$directory/OpenTheDoor.exe").Path
        $params = @{FilePath=$exe; WorkingDirectory=$directory; WindowStyle='Hidden'; PassThru=$true}
        if ($classic) { $params.ArgumentList = '--ui' }
        $launcher = Start-Process @params
        $process = $launcher
        try {
            for ($i=0; $i -lt 100; $i++) {
                Start-Sleep -Milliseconds 150
                # jpackage may start the JVM in a second process under the native launcher.
                if ($process.Id -eq $launcher.Id -and $i % 3 -eq 0) {
                    $child = Get-CimInstance Win32_Process -Filter "ParentProcessId=$($launcher.Id)" |
                        Where-Object ExecutablePath -EQ $exe | Select-Object -First 1
                    if ($child) { $process = Get-Process -Id $child.ProcessId }
                }
                $process.Refresh()
                if ($process.HasExited) { throw "Early exit: $($process.ExitCode)" }
                if ($process.MainWindowTitle.StartsWith('OpenTheDoor')) { break }
            }
            $title = $process.MainWindowTitle
            if ($classic -and $title -ne 'OpenTheDoor') { throw "Unexpected classic title: $title" }
            if (!$classic -and $title -ne "OpenTheDoor  /  $version") { throw "Unexpected desktop title: $title" }
            if (!$classic) {
                for ($i=0; $i -lt 100; $i++) {
                    if ((Get-Item -LiteralPath $prefs).LastWriteTimeUtc -gt $stamp) { break }
                    Start-Sleep -Milliseconds 150
                }
                $profileText = Get-Content -LiteralPath $prefs -Raw
                $databases = @(Get-ChildItem -LiteralPath "$profileDir/workspace/projects" -Recurse -Filter project.sqlite)
                if ($i -eq 100 -or $databases.Count -ne 1 -or $databases[0].Length -lt 4096 -or
                        !$profileText.Contains($databases[0].Directory.Name) -or !$profileText.Contains('language=fr') -or
                        !$profileText.Contains('theme=light') -or !$profileText.Contains('legacy=retained')) {
                    throw 'The packaged app failed to persist the project or preserve preferences.'
                }
                if ($savedProject -and $savedProject -ne $databases[0].FullName) { throw 'Unexpected new project' }
                $savedProject = $databases[0].FullName
                Write-Host "PASS | $run | SQLite project and legacy preferences"
            }
            if (!$process.Responding) { throw "Window not responding: $title" }
            $sockets = Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue | Where-Object OwningProcess -EQ $process.Id
            if ($sockets) { throw 'Unexpected listener at startup.' }
            if (!$process.CloseMainWindow() -or !$process.WaitForExit(15000) -or !$launcher.WaitForExit(15000) -or $launcher.ExitCode -ne 0) {
                throw "Shutdown failed: $title"
            }
            Write-Host "PASS | Launch and clean shutdown: $title"
        } finally {
            if (!$process.HasExited) { $process.Kill(); $process.WaitForExit() }
            if (!$launcher.HasExited) { $launcher.Kill(); $launcher.WaitForExit() }
        }
    }
    if (Test-Path 'config.properties') { throw 'Configuration written at startup.' }
    $fixtures = New-Item -ItemType Directory -Path "$test/synthetic"
    Set-Content -LiteralPath "$fixtures/client.txt" -Encoding Ascii -Value 'wss://sample.example.net/path?token=PRIVATE isolated.example.org'
    [System.IO.Compression.ZipFile]::CreateFromDirectory($fixtures.FullName,"$app/sample.apk")
    Set-Content -LiteralPath 'scan.properties' -Encoding Ascii -Value @('mode=apk-scan','apkPath=sample.apk','scanOutput=summary.md')
    $output = & $cli --cli scan.properties
    if ($LASTEXITCODE -ne 0) { throw 'Scan exited with an error.' }
    $report = Get-Content -LiteralPath 'summary.md' -Raw
    if (!$report.Contains('wss://sample.example.net/path') -or !$report.Contains('isolated.example.org') -or $report.Contains('PRIVATE')) {
        throw 'Unexpected report.'
    }
    Write-Host 'PASS | Bundled archive scan and Markdown export'
    # Private checks use the project created by this extraction, without a network adapter.
    $workspace = Join-Path $profileDir 'workspace'
    $projectId = (Get-Item -LiteralPath $savedProject).Directory.Name
    $lab = & $cli --inspect $workspace $projectId lab-demo --private
    if ($LASTEXITCODE -or $lab -notmatch '^[a-f0-9-]{36}$') { throw 'Protocol demo failed.' }
    $trial = & $cli --inspect $workspace $projectId lab-test $lab 2 1 --private
    if ($LASTEXITCODE) { throw 'Protocol trial failed.' }
    $trial = $trial | ConvertFrom-Json
    if ($trial.decision -ne 'VALIDATED_ON_CORPUS' -or $trial.outcomes.Count -ne 9 -or
        $trial.outcomes[0].detail -notmatch 'Nova' -or $trial.outcomes[5].status -ne 'INCOMPLETE' -or
        $trial.outcomes[6].status -ne 'INVALID' -or $trial.other -ne 1) { throw 'Unexpected protocol trial.' }
    & $cli --inspect $workspace $projectId lab-export $lab 2 "$test/orbite.json" --private
    if ($LASTEXITCODE) { throw 'Profile export failed.' }
    $copy = & $cli --inspect $workspace $projectId lab-import "$test/orbite.json" --private
    if ($LASTEXITCODE -or $copy -eq $lab -or $copy -notmatch '^[a-f0-9-]{36}$') { throw 'Profile copy failed.' }
    $server = & $cli --inspect $workspace $projectId server-demo --private
    if ($LASTEXITCODE -or $server -notmatch '^[a-f0-9-]{36}$') { throw 'Server demo failed.' }
    $suite = & $cli --inspect $workspace $projectId server-test $server 1 --private
    if ($LASTEXITCODE) { throw 'Suite failed.' }
    $suite = $suite | ConvertFrom-Json
    if ($suite.status -ne 'PASS' -or $suite.results.Count -ne 9) { throw 'Scenario outcome mismatch.' }
    & $cli --inspect $workspace $projectId server-export $server 1 ZIP "$test/server.zip" --private
    if ($LASTEXITCODE) { throw 'Scenario archive failed.' }
    $again = & $cli --inspect $workspace $projectId server-import "$test/server.zip" --private
    if ($LASTEXITCODE -or $again -eq $server -or $again -notmatch '^[a-f0-9-]{36}$') { throw 'Scenario import failed.' }
    Write-Host 'PASS | Server demo, nine offline cases, archive and separate import'
    & $cli --inspect $workspace $projectId codex "$test/redacted.zip"
    if ($LASTEXITCODE) { throw 'Codex export failed.' }
    $study = [IO.Compression.ZipFile]::OpenRead("$test/redacted.zip")
    try {
        if ($study.Entries.Count -ne 75) { throw 'Incomplete Codex V8.' }
        $scenario = [IO.StreamReader]::new($study.GetEntry('SCENARIO_TEST_RESULTS.json').Open())
        try { $report = $scenario.ReadToEnd() } finally { $scenario.Dispose() }
        if ($report.Contains('Orbite') -or $report.Contains($server) -or $report.Contains('000181') -or !$report.Contains('PASS')) {
            throw 'Unexpected scenario report.'
        }
        $reader = [IO.StreamReader]::new($study.GetEntry('PROTOCOL_TEST_RESULTS.json').Open())
        try { $text = $reader.ReadToEnd() } finally { $reader.Dispose() }
        if ($text.Contains('Nova') -or $text.Contains($lab) -or !$text.Contains('other_version')) {
            throw 'Unexpected sharing content.'
        }
    } finally { $study.Dispose() }
    Write-Host 'PASS | Offline Protocol Lab, 9 vectors, revision comparison, JSON copy, 75-entry Codex V8'
    Set-Content -LiteralPath 'bad.properties' -Encoding Ascii -Value 'port=70000'
    $result = & $cli --cli bad.properties 2>&1
    if ($LASTEXITCODE -eq 0) { throw 'Invalid config accepted.' }
    Write-Host 'PASS | Invalid configuration rejected'
    # The intentionally invalid command above must not become the status of the whole test script.
    exit 0
} finally {
    $env:OPENTHEDOOR_HOME = $previousProfile
    $env:JAVA_HOME = $previousHome
    $env:PATH = $previousPath
    Pop-Location
}
