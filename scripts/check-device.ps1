# Collect device baseline into docs/device-baseline.md.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\check-device.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
if (-not (Test-Path $adb)) { throw "adb not found: $adb" }

$devices = & $adb devices -l
Write-Host $devices
if ($devices -notmatch '\bdevice\b') {
    Write-Host "No authorized device. Connect the Snapdragon 8 Gen 3 device with USB debugging." -ForegroundColor Yellow
    exit 2
}

function Get-Prop([string]$Name) {
    (& $adb shell getprop $Name 2>$null).Trim()
}

$abi = Get-Prop 'ro.product.cpu.abi'
$sdk = Get-Prop 'ro.build.version.sdk'
$model = Get-Prop 'ro.product.model'
$soc = Get-Prop 'ro.soc.model'
$page = (& $adb shell getconf PAGE_SIZE 2>$null).Trim()
$mem = (& $adb shell cat /proc/meminfo 2>$null | Select-Object -First 3) -join "`n"
$vk = (& $adb shell cmd gpu vkjson 2>$null) -join "`n"

$out = Join-Path $env:ZCL_ROOT 'docs\device-baseline.md'
$body = @"
# Device baseline — $model

Generated: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')

| Item | Value |
|---|---|
| Model | $model |
| SoC | $soc |
| ABI | $abi |
| API level | $sdk |
| Page size | $page |

## meminfo

``````
$mem
``````

## Vulkan (vkjson)

``````json
$vk
``````
"@
Set-Content -LiteralPath $out -Value $body -Encoding UTF8
Write-Host "Wrote $out"
