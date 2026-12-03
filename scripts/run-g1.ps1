# Launch the G1 SDL3/Vulkan demo directly on a connected device.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\run-g1.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$apk = Join-Path $env:ZCL_ROOT 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path $apk)) { throw "Build the app first: $apk" }

$devices = & $adb devices
Write-Host $devices
if ($devices -notmatch '\bdevice\b') {
    Write-Host "No authorized device." -ForegroundColor Yellow
    exit 2
}

& $adb install -r $apk
if ($LASTEXITCODE -ne 0) { throw "adb install failed" }
& $adb logcat -c
& $adb shell am start -n com.zcl.client/.GameActivity
Write-Host "Streaming ZCLG1/SDL logs (Ctrl+C to stop)..."
& $adb logcat -s ZCLG1:V SDL:V AndroidRuntime:E
