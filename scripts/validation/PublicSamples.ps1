# Manually run only for the public validation corpus. Files remain outside Git and are never launched.
[CmdletBinding()]
param([string]$Out='out/dev4-public')
$ErrorActionPreference='Stop'
[void][IO.Directory]::CreateDirectory($Out)
$releases=@(
    @('FossifyOrg/Calculator','1.4.0','calculator-10-foss-release.apk','7c5443c22d6d62c67dfe80df33ea9161ff0fa440f92590bcb45d7008b57613ed'),
    @('SecUSo/privacy-friendly-2048','v1.4.2','pfa-2048-release-v1.4.2.apk','80f07a0073bfd989847dc28b64435511867d66935448f8267fbcf38495cf915a'),
    @('chrisboyle/sgtpuzzles','2025-09-12-1919-23762278','SGTPuzzles-2025-09-12-1919-23762278.apk','f37590d8ef6cc4953ac5133b4649b3fa6a58a82ed0d85ecea888acef0b4b478c')
)
foreach($release in $releases){
    $repo,$tag,$asset,$sha=$release
    $path=Join-Path $Out $asset
    if(-not (Test-Path -LiteralPath $path)){
        $part="$path.$([Guid]::NewGuid()).part"
        try{
            Invoke-WebRequest "https://github.com/$repo/releases/download/$tag/$asset" -OutFile $part -TimeoutSec 120 -UseBasicParsing
            if((Get-FileHash $part -Algorithm SHA256).Hash -ne $sha){throw "Integrity failure $asset"}
            [IO.File]::Move($part,$path)
        } finally {if(Test-Path -LiteralPath $part){Remove-Item -LiteralPath $part}}
    }
    if((Get-FileHash $path -Algorithm SHA256).Hash -ne $sha){throw "Digest mismatch for $asset"}
    "PASS $asset $sha"
}
