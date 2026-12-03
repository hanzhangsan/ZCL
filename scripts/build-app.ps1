# Build the Compose app (debug).
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-app.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

Push-Location $env:ZCL_ROOT
try {
    if (!(Test-Path 'app/src/main/jniLibs/arm64-v8a/libfreetype.so')) {
        & (Join-Path $PSScriptRoot 'build-freetype.ps1')
    }
    & gradle :app:assembleDebug --stacktrace
    if ($LASTEXITCODE -ne 0) { throw "gradle assembleDebug failed" }
    $apk = Join-Path $env:ZCL_ROOT 'app\build\outputs\apk\debug\app-debug.apk'
    Get-Item $apk | Select-Object FullName, Length
    Get-FileHash $apk -Algorithm SHA256 | Select-Object Hash
} finally {
    Pop-Location
}
