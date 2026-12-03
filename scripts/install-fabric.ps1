# Push the downloaded Fabric Loader libraries and mods into the app-private
# game directory (files/mc26.3). Run scripts/fetch-fabric.py first.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\install-fabric.ps1
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$pkg = 'com.zcl.client'
$fabric = Join-Path $root 'build\fabric'
if (-not (Test-Path (Join-Path $fabric 'mods'))) {
    throw "Missing $fabric\mods; run scripts/fetch-fabric.py first"
}

& $adb shell rm -rf /data/local/tmp/zcfabric | Out-Null
& $adb push (Join-Path $fabric 'libraries') /data/local/tmp/zcfabric-libs 2>&1 | Out-Null
& $adb push (Join-Path $fabric 'mods') /data/local/tmp/zcfabric-mods 2>&1 | Out-Null
& $adb shell chmod -R a+rX /data/local/tmp/zcfabric-libs /data/local/tmp/zcfabric-mods

& $adb shell run-as $pkg mkdir -p files/mc26.3/libraries
& $adb shell run-as $pkg mkdir -p files/mc26.3/mods
& $adb shell run-as $pkg cp -r /data/local/tmp/zcfabric-libs/. files/mc26.3/libraries/
& $adb shell run-as $pkg cp -r /data/local/tmp/zcfabric-mods/. files/mc26.3/mods/

Write-Host 'Installed libraries:'
& $adb shell run-as $pkg find files/mc26.3/libraries/net/fabricmc files/mc26.3/libraries/org/ow2/asm -name '*.jar' |
    Select-Object -First 12
Write-Host 'Installed mods:'
& $adb shell run-as $pkg ls -l files/mc26.3/mods
