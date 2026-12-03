# Verify the G0 APK: signature, 16 KB zip alignment, native LOAD alignment.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\verify-apk.ps1 [-Apk path]

param(
    [string]$Apk = ""
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
if (-not $Apk) { $Apk = Join-Path $root 'build\g0\ZCL-G0.apk' }
if (-not (Test-Path $Apk)) { throw "APK not found: $Apk" }
$Apk = (Resolve-Path $Apk).Path

$buildTools = Join-Path $env:ANDROID_HOME 'build-tools\35.0.0'
$zipalign = Join-Path $buildTools 'zipalign.exe'
$apksigner = Join-Path $buildTools 'apksigner.bat'
$readelf = Join-Path $env:ANDROID_NDK_HOME 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
$jarTool = Join-Path $env:OPENJDK_BOOT_JDK 'bin\jar.exe'

Write-Host "APK: $Apk"
Write-Host "SHA256: $((Get-FileHash $Apk -Algorithm SHA256).Hash)"
Get-Item $Apk | Select-Object Length

Write-Host "`n[1] signature"
& $apksigner verify --verbose $Apk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Write-Host "`n[2] 16 KB zip alignment"
& $zipalign -c -P 16 -v 4 $Apk | Select-Object -Last 3
if ($LASTEXITCODE -ne 0) { throw "zipalign check failed" }

Write-Host "`n[3] native LOAD alignment"
$scratch = (New-Item -ItemType Directory -Force (Join-Path $root "build/verify-apk")).FullName
$tmp = (New-Item -ItemType Directory (Join-Path $scratch ([guid]::NewGuid().ToString("N")))).FullName
Push-Location $tmp
try {
    & $jarTool xf $Apk
    if ($LASTEXITCODE -ne 0) { throw "APK extraction failed" }
} finally {
    Pop-Location
}
try {
    $libs = Get-ChildItem (Join-Path $tmp 'lib\arm64-v8a') -Filter '*.so' -ErrorAction SilentlyContinue
    if (-not $libs) { throw "no arm64-v8a libs in APK" }
    $bad = 0
    foreach ($lib in $libs) {
        $load = & $readelf -l $lib.FullName | Select-String -Pattern 'LOAD'
        $aligns = @()
        foreach ($line in $load) {
            if ($line.Line -match '0x([0-9a-fA-F]+)\s*$') { $aligns += [Convert]::ToInt64($matches[1], 16) }
        }
        $min = ($aligns | Measure-Object -Minimum).Minimum
        $minInt = [int64]$min
        $ok = $minInt -ge 0x4000
        $state = if ($ok) { "OK" } else { "BAD" }
        Write-Host ("{0,-28} min LOAD align = 0x{1:X} {2}" -f $lib.Name, $minInt, $state)
        if (-not $ok) { $bad++ }
    }
    if ($bad -gt 0) { throw "$bad libraries are not 16 KB aligned" }
    Write-Host "`nAPK verification passed."
} finally {
    if ((Split-Path -Parent (Resolve-Path -LiteralPath $tmp).Path) -eq $scratch) {
        Remove-Item -LiteralPath $tmp -Recurse -Force
    }
}
