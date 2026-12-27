#requires -Version 5.1
[CmdletBinding()]
param([string]$Jdk = $env:JAVA_HOME, [switch]$TestDesktop)

$ErrorActionPreference = 'Stop'
$previousJdk = $env:JAVA_HOME
$previousPath = $env:PATH
if (-not $Jdk) { $Jdk = Split-Path (Split-Path (Get-Command jpackage.exe).Source) }
$Jdk = (Resolve-Path -LiteralPath $Jdk).Path
$release = Get-Content -LiteralPath (Join-Path $Jdk 'release')
if (-not ($release -match '^JAVA_VERSION="21[."]') -or -not ($release -match '^OS_ARCH="(x86_64|amd64)"')) {
    throw 'Select a Windows x64 JDK 21 with -Jdk.'
}

# Store the existing logo as a 256 px PNG-compressed Windows icon.
function Write-LauncherIcon([string]$png, [string]$ico) {
    Add-Type -AssemblyName System.Drawing
    $image = [System.Drawing.Image]::FromFile($png)
    $bitmap = [System.Drawing.Bitmap]::new($image, 256, 256)
    $stream = [System.IO.MemoryStream]::new()
    $writer = [System.IO.BinaryWriter]::new([System.IO.File]::Create($ico))
    try {
        $bitmap.Save($stream, [System.Drawing.Imaging.ImageFormat]::Png)
        $writer.Write([byte[]](0,0,1,0,1,0, 0,0,0,0,1,0,32,0))
        $writer.Write([int]$stream.Length)
        $writer.Write([int]22)
        $writer.Write($stream.ToArray())
    } finally {
        $writer.Dispose()
        $stream.Dispose()
        $bitmap.Dispose()
        $image.Dispose()
    }
}

Push-Location (Split-Path $PSScriptRoot)
try {
    $root = (Get-Location).Path
    $env:JAVA_HOME = $Jdk
    $env:PATH = "$Jdk\bin;$previousPath"
    [xml]$pom = Get-Content -LiteralPath 'pom.xml' -Raw
    $version = $pom.project.version
    $netty = $pom.project.properties.'netty.version'
    $javafx = $pom.project.properties.'javafx.version'
    $archive = "OpenTheDoor-$version-windows-x64.zip"

    # Do not clean the development launcher or its locked libraries while it is running.
    $build = 'target/windows-release'
    if ($TestDesktop) { & .\build.bat "-Dotd.buildDirectory=$build" '-Dotd.ui=true' }
    else { & .\build.bat "-Dotd.buildDirectory=$build" }
    if ($LASTEXITCODE -ne 0) { throw 'Build or tests failed.' }

    # Keep local settings, mocks, sessions and arbitrary files out of the image.
    $stage = New-Item -ItemType Directory -Path "$build/windows"
    $inputDir = New-Item -ItemType Directory -Path "$stage/input"
    Copy-Item -LiteralPath "$build/OpenTheDoor.jar" -Destination $inputDir
    New-Item -ItemType Directory -Path "$inputDir/lib" | Out-Null
    Copy-Item -Path "$build/lib/*.jar" -Destination "$inputDir/lib"
    Write-LauncherIcon "$root/resources/openthedoor/ui/app-icon.png" "$stage/OpenTheDoor.ico"
    Set-Content -LiteralPath "$stage/cli.properties" -Value 'win-console=true' -Encoding Ascii

    # jpackage calls jlink. JavaFX stays on the module path with its native libraries.
    $modules = 'java.desktop,java.logging,java.management,java.naming,java.net.http,java.prefs,java.sql,java.sql.rowset,java.xml,jdk.crypto.ec,jdk.localedata,jdk.unsupported,jdk.unsupported.desktop,jdk.zipfs'
    $options = @(
        '--type', 'app-image', '--name', 'OpenTheDoor', '--vendor', 'Black Pearl',
        '--app-version', ($version -split '-')[0], '--description', "OpenTheDoor $version",
        '--icon', "$stage/OpenTheDoor.ico", '--input', $inputDir.FullName, '--dest', $stage.FullName,
        '--main-jar', 'OpenTheDoor.jar', '--main-class', 'openthedoor.Main',
        '--add-launcher', "OpenTheDoor-cli=$stage/cli.properties", '--add-modules', $modules,
        '--java-options', '--module-path=$APPDIR/lib', '--java-options', '--add-modules=javafx.controls,javafx.swing'
    )
    & "$Jdk/bin/jpackage.exe" @options
    if ($LASTEXITCODE -ne 0) { throw 'jpackage failed.' }

    $image = Join-Path $stage 'OpenTheDoor'
    # jpackage marks Windows launchers read-only, which breaks the next Maven clean.
    foreach ($launcher in 'OpenTheDoor.exe','OpenTheDoor-cli.exe') {
        (Get-Item -LiteralPath "$image/$launcher").IsReadOnly = $false
    }
    foreach ($directory in 'docs','mocks','licenses') {
        New-Item -ItemType Directory -Path "$image/$directory" | Out-Null
    }
    Copy-Item -LiteralPath 'LICENSE','config.example.properties' -Destination $image
    Copy-Item -LiteralPath 'mocks/default.json' -Destination "$image/mocks"
    [void][IO.Directory]::CreateDirectory((Join-Path $image 'docs/examples'))
    Copy-Item -LiteralPath 'docs/examples/discovery-client.json','docs/examples/orbite-server.json','docs/examples/scenario.schema.json' -Destination "$image/docs/examples"
    Copy-Item -LiteralPath 'docs/PROTOCOL_ENGINE.md','docs/STREAM_INTEGRITY.md','docs/PACKET_INSPECTOR.md','docs/DECODER_CAPABILITIES.md' -Destination "$image/docs"
    Copy-Item -LiteralPath 'docs/APPLICATION_IDENTITY.md','docs/ANDROID_CAPTURE_VALIDATION.md','docs/REAL_WORLD_CAPTURE_INVESTIGATION.md','docs/PCAPDROID_METADATA.md','docs/WINDOWS_ATTRIBUTION.md' -Destination "$image/docs"
    Copy-Item -LiteralPath 'docs/SIMPLE_WORKSPACE.md','docs/AUTOMATIC_PACKET_ANALYSIS.md','docs/ANDROID_LIVE_CAPTURE.md','docs/EMULATOR_COMPATIBILITY.md' -Destination "$image/docs"
    Copy-Item -LiteralPath 'docs/QUICK_START_FR.md','docs/QUICK_START_EN.md','docs/USER_JOURNEY.md','docs/INVESTIGATION_PLANNER.md','docs/GUIDED_INVESTIGATION.md','docs/SUPPORTED_FORMATS.md','docs/TLS_CONFIGURATION.md','docs/CAPTURE_PRIVACY.md' -Destination "$image/docs"
    Copy-Item -LiteralPath 'docs/USER_GUIDE_EN.md','docs/USER_GUIDE_FR.md','docs/PACKET_INSPECTOR_USER_GUIDE.md','docs/PROTOCOL_LAB_USER_GUIDE_FR.md','docs/PROTOCOL_DEFINITION_FORMAT.md','docs/PROTOCOL_LAB.md','docs/PROTOCOL_DESIGNER.md','docs/SUPPORTED_DECODERS.md','docs/FRAMING_ENGINE.md','docs/DECODER_ENGINE.md','docs/ENCODER_ENGINE.md','docs/PROTOCOL_VALIDATION.md','docs/CODEX_V7.md','docs/CLI_REFERENCE.md','docs/LAB_MIGRATION.md' -Destination "$image/docs"
    Copy-Item -LiteralPath 'docs/SERVER_BUILDER_USER_GUIDE_FR.md','docs/VISUAL_SERVER_BUILDER.md','docs/SCENARIO_ENGINE.md','docs/SCENARIO_DEFINITION_FORMAT.md','docs/SCENARIO_NODE_REFERENCE.md','docs/STATE_MACHINE_ENGINE.md','docs/SESSION_CONTEXT.md','docs/SCENARIO_TESTING.md','docs/SCENARIO_TRANSPORTS.md','docs/SERVER_EXPORTER.md','docs/SERVER_MIGRATION.md','docs/CODEX_V8.md','docs/SERVER_BENCHMARKS.md' -Destination "$image/docs"
    Copy-Item -LiteralPath "distribution/licenses/netty-$netty.txt","distribution/licenses/openjfx-$javafx.txt","distribution/licenses/storage.txt","distribution/licenses/re2j-1.9.txt","distribution/licenses/jna-5.17.0.txt" -Destination "$image/licenses"
    Copy-Item -LiteralPath "$Jdk/release" -Destination "$image/licenses/jdk-release.txt"

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = Join-Path $stage $archive
    [System.IO.Compression.ZipFile]::CreateFromDirectory($image, $zip, [System.IO.Compression.CompressionLevel]::Optimal, $true)
    $check = Join-Path $stage 'Smoke test'
    [System.IO.Compression.ZipFile]::ExtractToDirectory($zip, $check)
    $env:JAVA_HOME = $null
    $env:PATH = "$env:SystemRoot\System32;$env:SystemRoot"
    $actual = & "$check/OpenTheDoor/OpenTheDoor-cli.exe" --version
    if ($LASTEXITCODE -ne 0 -or $actual -ne "OpenTheDoor $version") {
        throw "The extracted CLI did not report the expected version. Received '$actual'."
    }
    Write-Host "PASS | $actual | Extracted CLI with bundled Java"

    # Preserve the previous portable installation and any data added to it.
    $out = New-Item -ItemType Directory -Force -Path "$root/out"
    if ($out.Attributes -band [System.IO.FileAttributes]::ReparsePoint) { throw 'out must be a regular directory.' }
    $installed = Join-Path $out 'OpenTheDoor'
    if (Test-Path -LiteralPath $installed) {
        $item = Get-Item -LiteralPath $installed
        if (-not $item.PSIsContainer -or ($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -or
                -not (Test-Path -LiteralPath "$installed/OpenTheDoor.exe" -PathType Leaf)) {
            throw 'The output location already contains unrelated files.'
        }
        $backup = "OpenTheDoor-previous-$(Get-Date -Format yyyyMMdd-HHmmss)"
        Rename-Item -LiteralPath $installed -NewName $backup
        Write-Host "Previous image preserved in $out/$backup"
    }
    Copy-Item -LiteralPath $image -Destination $out -Recurse
    Copy-Item -LiteralPath $zip -Destination $out -Force
    $hash = (Get-FileHash -LiteralPath "$out/$archive" -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-Content -LiteralPath "$out/$archive.sha256" -Encoding Ascii -Value "$hash  $archive"
    Write-Host "$installed/OpenTheDoor.exe"
    Write-Host "$out/$archive"
    Write-Host "SHA-256 $hash"
} finally {
    $env:JAVA_HOME = $previousJdk
    $env:PATH = $previousPath
    Pop-Location
}
