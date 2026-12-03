# Download Minecraft Java 26.3 client, libraries and asset index for G2.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\fetch-mc26.3.ps1

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$metaUrl = 'https://piston-meta.mojang.com/v1/packages/daeed026145a189ff7234dcd8ed5b916dc18fa9b/26.3.json'
$out = Join-Path $root 'build\mc26.3'
$libs = Join-Path $out 'libraries'
New-Item -ItemType Directory -Force -Path $libs | Out-Null

$versionJson = Join-Path $out '26.3.json'
if (-not (Test-Path $versionJson)) {
    curl.exe -L --retry 3 -o $versionJson $metaUrl
}
$v = Get-Content $versionJson -Raw | ConvertFrom-Json

function Get-Remote([string]$url, [string]$dst) {
    if (Test-Path $dst) { return }
    $parent = Split-Path $dst -Parent
    New-Item -ItemType Directory -Force -Path $parent | Out-Null
    Write-Host "[get] $url"
    curl.exe -L --retry 3 --retry-delay 1 -o $dst $url
    if ($LASTEXITCODE -ne 0) { throw "download failed: $url" }
}

Get-Remote $v.downloads.client.url (Join-Path $out 'client.jar')

$count = 0
foreach ($lib in $v.libraries) {
    if (-not $lib.downloads -or -not $lib.downloads.artifact) { continue }
    if ($lib.name -match ':natives-') { continue }
    $a = $lib.downloads.artifact
    Get-Remote $a.url (Join-Path $libs $a.path)
    $count++
}
Write-Host "Libraries: $count"

Get-Remote $v.assetIndex.url (Join-Path $out 'assets-index.json')
$index = Get-Content (Join-Path $out 'assets-index.json') -Raw | ConvertFrom-Json
Write-Host "Asset objects: $($index.objects.PSObject.Properties.Count), totalSize: $($index.totalSize)"

# Optional: download assets with a curl config file (parallel).
$assetRoot = Join-Path $out 'assets'
$cfg = Join-Path $out 'assets.curl'
if (-not (Test-Path $cfg)) {
    $lines = New-Object System.Collections.Generic.List[string]
    foreach ($p in $index.objects.PSObject.Properties) {
        $o = $p.Value
        $dst = Join-Path $assetRoot ("objects/{0}/{1}" -f $o.hash.Substring(0,2), $o.hash)
        $lines.Add("url = `"https://resources.download.minecraft.net/$($o.hash.Substring(0,2))/$($o.hash)`"")
        $lines.Add("output = `"$dst`"")
        $lines.Add('create-dirs')
    }
    Set-Content -Path $cfg -Value $lines -Encoding UTF8
}
Write-Host "Asset curl config: $cfg"
Write-Host "Run: curl.exe --parallel --parallel-max 8 -K `"$cfg`""
