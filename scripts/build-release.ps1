# Build and verify the signed private-beta APK.
# Requires release.keystore + keystore.properties at the repo root (gitignored).
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$sdk = $env:ANDROID_HOME
$buildTools = Join-Path $sdk 'build-tools\35.0.0'
$apksigner = Join-Path $buildTools 'apksigner.bat'
$zipalign = Join-Path $buildTools 'zipalign.exe'

if (-not (Test-Path (Join-Path $root 'keystore.properties'))) {
    throw 'keystore.properties missing: create release.keystore and keystore.properties first.'
}

Push-Location $root
try {
    if (!(Test-Path 'app/src/main/jniLibs/arm64-v8a/libfreetype.so')) {
        & (Join-Path $PSScriptRoot 'build-freetype.ps1')
    }
    & gradle :app:assembleRelease --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'gradle assembleRelease failed' }

    $apk = Join-Path $root 'app\build\outputs\apk\release\app-release.apk'
    $outDir = Join-Path $root 'build\release'
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
    $dest = Join-Path $outDir 'ZCL-0.2.10-beta.apk'
    Copy-Item $apk $dest -Force

    Write-Host '--- signature ---'
    & $apksigner verify --print-certs $dest
    if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }

    Write-Host '--- 16 KB alignment ---'
    & $zipalign -c -P 16 -v 4 $dest | Select-Object -Last 1
    if ($LASTEXITCODE -ne 0) { throw 'zipalign -P 16 failed' }

    Write-Host '--- artifact ---'
    Get-Item $dest | Select-Object FullName, Length, LastWriteTime
    Get-FileHash $dest -Algorithm SHA256 | Select-Object Hash
} finally {
    Pop-Location
}
