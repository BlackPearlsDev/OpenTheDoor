#requires -Version 5.1
# Online build-time review. Only public Maven coordinates and versions are sent.
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
    & .\mvnw.cmd -B -ntp dependency:tree '-DoutputType=json' '-DoutputFile=target/dependency-tree.json'
    if ($LASTEXITCODE) { throw 'Cannot prepare dependency inventory.' }
    $components = @{}
    function Add-PublicComponent([string]$group, [string]$artifact, [string]$version) {
        if ($group -notmatch '^(net\.java\.dev\.jna|org\.xerial|com\.google\.(code\.gson|errorprone|re2j)|io\.netty|org\.openjfx|org\.junit\.(platform|jupiter)|org\.apiguardian|org\.opentest4j|org\.jspecify|org\.apache\.maven(\.wrapper|\.plugins)?)$') {
            throw "Review the new component group locally before updating the allowlist: $group"
        }
        $coordinate = $group + ':' + $artifact
        $components["$coordinate@$version"] = @{package=@{name=$coordinate;ecosystem='Maven'};version=$version}
    }
    function Add-TreeComponents($node) {
        foreach ($dep in $node.children) {
            Add-PublicComponent $dep.groupId $dep.artifactId $dep.version
            Add-TreeComponents $dep
        }
    }
    Add-TreeComponents (Get-Content -Raw 'target/dependency-tree.json' | ConvertFrom-Json)
    [xml]$pom = Get-Content -Raw pom.xml
    foreach ($plugin in $pom.project.build.plugins.plugin) {
        Add-PublicComponent $plugin.groupId $plugin.artifactId $plugin.version
    }
    $wrapper = Get-Content -Raw .mvn/wrapper/maven-wrapper.properties
    if ($wrapper -notmatch '/apache-maven-([\d.]+)-bin\.zip') { throw 'Maven version missing.' }
    Add-PublicComponent 'org.apache.maven' 'apache-maven' $Matches[1]
    if ($wrapper -notmatch 'wrapperVersion=([\d.]+)') { throw 'Wrapper version missing.' }
    Add-PublicComponent 'org.apache.maven.wrapper' 'maven-wrapper' $Matches[1]
    $keys = @($components.Keys | Sort-Object)
    $queries = @($keys | ForEach-Object { $components[$_] })
    $body = ConvertTo-Json -Depth 6 -InputObject @{queries=$queries}
    $response = Invoke-RestMethod -Uri 'https://api.osv.dev/v1/querybatch' -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 30
    if ($response.results.Count -ne $keys.Count) { throw 'Incomplete OSV result.' }
    $report = for ($i = 0; $i -lt $keys.Count; $i++) {
        $item = $response.results[$i]
        [pscustomobject]@{component=$keys[$i]; advisories=($item.vulns.id -join ','); more=[bool]$item.next_page_token}
    }
    $csvOptions = @{}
    if ($PSVersionTable.PSVersion.Major -lt 6) { $csvOptions.NoTypeInformation = $true }
    $report | Export-Csv @csvOptions -Encoding UTF8 -Path 'target/osv-review.csv'
    $report | Format-Table -AutoSize
    if ($report | Where-Object { $_.advisories -or $_.more }) { throw 'Review matching advisories or pagination.' }
    Write-Host "PASS | No OSV records returned for $($keys.Count) Maven coordinates"
} finally {
    Pop-Location
}
