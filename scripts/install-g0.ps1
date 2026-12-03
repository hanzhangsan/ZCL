# Install and launch the G0 APK on a connected device.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\install-g0.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$apk = Join-Path $env:ZCL_ROOT 'build\g0\ZCL-G0.apk'
if (-not (Test-Path $apk)) { throw "APK not found: $apk" }

$devices = & $adb devices
Write-Host $devices
if ($devices -notmatch '\bdevice\b') {
    Write-Host "No authorized device. Connect USB debugging and accept the RSA prompt." -ForegroundColor Yellow
    exit 2
}

& $adb install -r $apk
if ($LASTEXITCODE -ne 0) { throw "adb install failed" }

& $adb logcat -c
& $adb shell am start -n com.zcl.g0/.MainActivity
Write-Host "Launched. Streaming ZCLGameHost logs (Ctrl+C to stop)..."
& $adb logcat -s ZCLGameHost:V AndroidRuntime:E
