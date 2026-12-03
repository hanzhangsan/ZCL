param(
    [int]$Minutes = 30,
    [string]$Log = (Join-Path $PSScriptRoot "..\build\release-720p-soak2.log")
)
$ErrorActionPreference = 'Continue'
$root = (Split-Path -Parent $PSScriptRoot)
$adb = Join-Path $root '.toolchain\android-sdk\platform-tools\adb.exe'
$shots = Join-Path $root 'build\soak-shots2'
New-Item -ItemType Directory -Force -Path $shots | Out-Null
& $adb shell svc power stayon true 2>$null | Out-Null
"soak start $(Get-Date -Format o) minutes=$Minutes interval=20s" | Out-File -FilePath $Log -Encoding utf8
$ticks = [int]($Minutes * 3)
for ($i = 1; $i -le $ticks; $i++) {
    Start-Sleep -Seconds 20
    # Keepalive every 20 s: SPACE (jump) is an input but opens no GUI screen.
    & $adb shell input keyevent 62 2>$null | Out-Null
    if ($i % 3 -ne 0) { continue }
    $ts = Get-Date -Format 'HH:mm:ss'
    $ps = & $adb shell ps -A 2>$null | Select-String -Pattern 'com.zcl.client:game'
    if (-not $ps) {
        "t=$ts iter=$i GAME_PROCESS_GONE" | Out-File -FilePath $Log -Append -Encoding utf8
        break
    }
    $gpid = ($ps -split '\s+')[1]
    $rss = & $adb shell cat /proc/$gpid/status 2>$null | Select-String -Pattern 'VmRSS'
    $focus = (& $adb shell dumpsys window 2>$null | Select-String -Pattern 'mCurrentFocus' | Select-Object -First 1)
    "$ts iter=$i rss=$($rss -replace '\s+',' ') focus=$($focus -replace '\s+',' ')" |
        Out-File -FilePath $Log -Append -Encoding utf8
    if ($i % 15 -eq 0) {
        & $adb shell screencap -p /sdcard/zcl-soak.png 2>$null | Out-Null
        & $adb pull /sdcard/zcl-soak.png (Join-Path $shots ("soak-{0:d2}.png" -f $i)) 2>$null | Out-Null
    }
}
$mem = & $adb shell dumpsys meminfo com.zcl.client 2>$null | Select-String -Pattern 'TOTAL PSS|TOTAL RSS' | Select-Object -First 3
"final meminfo: $($mem -join ' / ')" | Out-File -FilePath $Log -Append -Encoding utf8
"soak end $(Get-Date -Format o)" | Out-File -FilePath $Log -Append -Encoding utf8
