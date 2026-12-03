param(
    [switch]$Offline,
    [string]$JsonJar = 'build/instance-test-json.jar'
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')
Push-Location $env:ZCL_ROOT
try {
    if (!(Test-Path 'keystore.properties')) { throw 'Provision the Beta signing keystore and keystore.properties.' }
    $options = @('--console=plain')
    if ($Offline) { $options += '--offline' }
    if (!(Test-Path $JsonJar)) {
        & gradle :app:stageHostRegressionJson @options
        if ($LASTEXITCODE -ne 0) { throw 'Unable to resolve the pinned JSON library for host regressions' }
        $JsonJar = 'app/build/host-regression/json-20240303.jar'
    }
    & gradle :app:testInput :app:lintRelease :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease @options
    if ($LASTEXITCODE -ne 0) { throw 'Application build or Gradle checks failed' }

    & "$PSScriptRoot/test-touch-layout.ps1"
    & "$PSScriptRoot/test-input-agent.ps1"
    & "$PSScriptRoot/test-instances.ps1" -JsonJar $JsonJar
    & "$PSScriptRoot/test-accounts.ps1" -JsonJar $JsonJar
    & "$PSScriptRoot/test-download.ps1"
    & "$PSScriptRoot/test-performance-capture.ps1"

    $output = New-Item -Force -ItemType Directory 'build/release'
    foreach ($variant in @('debug', 'release')) {
        $apk = "app/build/outputs/apk/$variant/app-$variant.apk"
        & "$PSScriptRoot/verify-apk.ps1" -Apk $apk
        $assets = Resolve-Path "app/build/generated/assets/generate${variant}GameBridgeAssets"
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $archive = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $apk).Path)
        try {
            foreach ($asset in @('game-bridge.jar', 'zcl-input-agent.jar', 'zcl-input-hooks.jar')) {
                $entry = $archive.GetEntry("assets/$asset")
                if (!$entry) { throw "$apk is missing $asset" }
                $stream = $entry.Open()
                try {
                    $actual = (Get-FileHash -InputStream $stream).Hash
                    $expected = (Get-FileHash (Join-Path $assets.Path $asset)).Hash
                    if ($actual -ne $expected) { throw "$apk contains a stale $asset" }
                } finally { $stream.Dispose() }
            }
        } finally { $archive.Dispose() }
        $name = if ($variant -eq 'debug') { 'ZCL-debug-engineering.apk' } else { 'ZCL-0.3.0-beta-engineering.apk' }
        Copy-Item $apk (Join-Path $output.FullName $name)
    }
    Write-Host "Engineering verification passed. APKs in $($output.FullName)"
} finally {
    Pop-Location
}
