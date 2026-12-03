param(
    [int]$Minutes = 30,
    [string]$Log = (Join-Path $PSScriptRoot "..\build\g2-soak.log")
)
$ErrorActionPreference = 'Continue'
$adb = (Join-Path (Split-Path -Parent $PSScriptRoot) '.toolchain\android-sdk\platform-tools\adb.exe')
& $adb shell svc power stayon true 2>$null | Out-Null
"soak start $(Get-Date -Format o) minutes=$Minutes" | Out-File -FilePath $Log -Encoding utf8
$failures = 0
for ($i = 1; $i -le $Minutes; $i++) {
    Start-Sleep -Seconds 60
    $ts = Get-Date -Format 'HH:mm:ss'
    # Keep Minecraft's inactivity limiter from dropping to 10 FPS.
    & $adb shell input keyevent 51 2>$null | Out-Null
    $ps = & $adb shell ps -A 2>$null | Select-String -Pattern 'com.zcl.client:game'
    if (-not $ps) {
        "t=$ts iter=$i GAME_PROCESS_GONE" | Out-File -FilePath $Log -Append -Encoding utf8
        break
    }
    $line = (& $adb shell run-as com.zcl.client tail -n 80 files/mc26.3/probe.log 2>$null |
        Select-String -Pattern 'ZCLProbe\] screen=' | Select-Object -Last 1)
    $rss = & $adb shell cat /proc/$(($ps -split '\s+')[1])/status 2>$null | Select-String -Pattern 'VmRSS'
    "$ts iter=$i rss=$($rss -replace '\s+',' ')" | Out-File -FilePath $Log -Append -Encoding utf8
    if ($line) { "$ts $line" | Out-File -FilePath $Log -Append -Encoding utf8 }
    $crashes = & $adb shell run-as com.zcl.client ls files/mc26.3/crash-reports 2>$null
    $count = ($crashes | Measure-Object).Count
    "$ts crashReports=$count" | Out-File -FilePath $Log -Append -Encoding utf8
}
"soak end $(Get-Date -Format o)" | Out-File -FilePath $Log -Append -Encoding utf8
