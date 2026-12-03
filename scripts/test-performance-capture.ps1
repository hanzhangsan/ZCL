# Host-only fixture. No phone is needed and the shell never invokes the real ADB.
$ErrorActionPreference = 'Stop'
$fakeSession = '16dc6329-38bf-47c2-a6d3-44568deba2dd'

function adb {
    $global:LASTEXITCODE = 0
    if ($args -contains 'pidof' -or $args -contains 'pidof com.zcl.client:game || true') { return '4123' }
    if ($args -contains '--zcl-performance-capture') {
        $global:ZclFixtureReads++
        $revision = if ($global:ZclFixtureMode -eq 'background' -and $global:ZclFixtureReads -ge 3) { 5 } else { 4 }
        return "    ZCL performance capture pid=4123 enabled=$global:ZclFixtureCaptureEnabled",
            "    ZCL capture state id=$fakeSession revision=$revision foreground=true ready=true path=TextureView buffer=1600x720 input=compatibility"
    }
    if ($args -contains '--query') {
        if (!$global:ZclFixtureMode) { throw 'TRACE_PREFLIGHT_REACHED' }
        return 'android.surfaceflinger.frametimeline'
    }
    if ($args -contains '-dump') {
        return 'layerName = com.zcl.client/com.zcl.client.GameActivity#4', 'present2present histogram is as below:', '16ms=99 60ms=1'
    }
    if ($args -contains 'pull') { Set-Content $args[-1] 'fake trace'; return }
    if ($args -contains 'getprop') { return 'Fixture' }
    if ($args -contains 'logcat' -or $args -contains 'dumpsys' -or $args -contains 'rm' -or $args -contains 'perfetto') { return }
    throw "Unexpected ADB call: $args"
}

function Invoke-FixtureTraceProcessor {
    $global:LASTEXITCODE = 0
    if ($args[1] -like '*sched_ms*') {
        $lost = if ($global:ZclFixtureMode -eq 'trace-loss') { 1 } else { 0 }
        return 'sched_ms,wakes,frames,frequencies,data_loss', "1000,500,60,8,$lost"
    }
    return 'accepted,cancelled,rejected,p95_ms', '2,1,1,18'
}

function Test-Report([string]$mode, [bool]$comparable) {
    $global:ZclFixtureMode = $mode
    $global:ZclFixtureReads = 0
    $global:ZclFixtureCaptureEnabled = 'true'
    $root = Split-Path -Parent $PSScriptRoot
    $label = 'fixture-' + [guid]::NewGuid().ToString('N')
    & "$PSScriptRoot/record-game-performance.ps1" -Run $label -Projection off -Seconds 1 -TraceProcessor 'Invoke-FixtureTraceProcessor' | Out-Host
    $dir = Get-ChildItem (Join-Path $root 'build/perfetto') -Directory -Filter "$label-*" | Select-Object -First 1
    $report = Get-Content (Join-Path $dir.FullName 'capture.json') -Raw | ConvertFrom-Json
    if ($report.comparable -ne $comparable -or [int]$report.touchLatency.accepted -ne 2 -or
        !$report.statsLayer -or (Test-Path (Join-Path $dir.FullName 'frame-summary.txt')) -ne $comparable) {
        throw "Unexpected capture report for $mode"
    }
}

function Test-Gate([string]$enabled, [string]$expected) {
    $global:ZclFixtureCaptureEnabled = $enabled
    try {
        & "$PSScriptRoot/record-game-performance.ps1" -Run regression-fixture -Projection off -Seconds 1
        throw 'Capture script was expected to stop before recording'
    } catch {
        if ($_.Exception.Message -notlike "$expected*") { throw }
    }
}
try {
    $global:ZclFixtureReads = 0
    $global:ZclFixtureMode = ''
    Test-Gate 'false' 'Capture requires*'
    Test-Gate 'true' 'TRACE_PREFLIGHT_REACHED'
    Test-Report 'valid' $true
    Test-Report 'background' $false
    Test-Report 'trace-loss' $false
    $temporary = New-TemporaryFile
    try {
        @"
SurfaceFlinger TimeStats:
presentToPresent histogram is as below:
16ms=10000
layerName = launcher
present2present histogram is as below:
16ms=1000
layerName = GameActivity
present2present histogram is as below:
16ms=95 25ms=4 100ms=1
"@ | Set-Content $temporary.FullName
        $result = & python "$PSScriptRoot/summarize-timestats.py" $temporary.FullName --layer 'GameActivity'
        if ($LASTEXITCODE -ne 0 -or $result -notcontains 'Intervals: 100' -or
            $result -notcontains 'Over 50 ms: 1 bucket samples') { throw 'TimeStats exact-layer result is incorrect' }
    } finally {
        Remove-Item -LiteralPath $temporary.FullName
    }
    Write-Host 'Performance capture opt-in and exact-layer histogram regressions passed'
} finally {
    Remove-Variable ZclFixtureCaptureEnabled,ZclFixtureReads,ZclFixtureMode -Scope Global -ErrorAction SilentlyContinue
}

