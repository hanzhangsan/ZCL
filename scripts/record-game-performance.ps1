param(
    [Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9_-]+$')][string]$Run,
    [Parameter(Mandatory)][ValidateSet('off', 'on')][string]$Projection,
    [string]$Serial,
    [ValidateRange(1, 180)][int]$Seconds = 60,
    [string]$TraceProcessor,
    [string]$Layer
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')
$device = @()
if ($Serial) { $device = @('-s', $Serial) }
function Invoke-Adb {
    & adb @device @args
    if ($LASTEXITCODE -ne 0) { throw "adb failed with exit code $LASTEXITCODE" }
}

$gamePid = (Invoke-Adb shell pidof com.zcl.client:game) -join ' '
if ($gamePid -notmatch '^\d+$') { throw 'Start a single ZCL game session before recording.' }

function Read-GameCaptureState {
    $reply = Invoke-Adb shell dumpsys activity com.zcl.client/.GameActivity --zcl-performance-capture
    if (-not ($reply -match "^\s*ZCL performance capture pid=$gamePid enabled=true\s*$")) { return }
    $line = $reply -match '^\s*ZCL capture state '
    if (@($line).Count -ne 1) { return }
    if (([string]@($line)[0]) -match 'id=([a-f0-9-]{36}) revision=(\d+) foreground=(true|false) ready=(true|false) path=(\w+) buffer=(\d+x\d+) input=(\S+)$') {
        [ordered]@{
            session = $Matches[1]; revision = $Matches[2]; foreground = $Matches[3]; ready = $Matches[4]
            path = $Matches[5]; buffer = $Matches[6]; inputMode = $Matches[7]
        }
    }
}

$initial = Read-GameCaptureState
if (!$initial -or $initial.foreground -ne 'true' -or $initial.ready -ne 'true') {
    throw 'Capture requires an opted-in, foreground game session with a ready surface. Enable it in Settings, restart, and enter the game.'
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
$out = Join-Path $env:ZCL_ROOT "build/perfetto/$Run-$stamp"
New-Item -ItemType Directory -Path $out | Out-Null
$traceName = "zcl-perf-$stamp"
$remoteTrace = "/data/misc/perfetto-traces/$traceName.perfetto-trace"
$traceConfig = Join-Path $out 'config.pbtxt'

$sources = (Invoke-Adb shell perfetto --query) -join "`n"
$sources | Set-Content (Join-Path $out 'data-sources.txt')
$optionalSources = foreach ($source in @('gpu.renderstages', 'android.gpu.memory', 'android.gpu.work_period')) {
    if ($sources -match "(?m)^\s*$([regex]::Escape($source))(?:\s|`$)") {
        'data_sources { config { name: "' + $source + '" target_buffer: 1 } }'
    }
}
$duration = $Seconds * 1000
@"
buffers { size_kb: 65536 fill_policy: RING_BUFFER }
buffers { size_kb: 32768 fill_policy: RING_BUFFER }
duration_ms: $duration
write_into_file: true
file_write_period_ms: 2000
flush_period_ms: 2000
max_file_size_bytes: 536870912
data_sources {
    config {
        name: "linux.ftrace"
        ftrace_config {
            compact_sched { enabled: true }
            ftrace_events: "sched/sched_switch"
            ftrace_events: "sched/sched_waking"
            ftrace_events: "sched/sched_wakeup_new"
            ftrace_events: "power/cpu_frequency"
            ftrace_events: "power/cpu_idle"
            atrace_categories: "gfx"
            atrace_apps: "com.zcl.client:game"
        }
    }
}
data_sources {
    config {
        name: "linux.sys_stats"
        target_buffer: 1
        sys_stats_config { cpufreq_period_ms: 200 }
    }
}
data_sources { config { name: "linux.process_stats" target_buffer: 1 process_stats_config { scan_all_processes_on_start: true } } }
data_sources { config { name: "android.surfaceflinger.frametimeline" target_buffer: 1 } }
$($optionalSources -join "`n")
"@ | Set-Content -Encoding ascii $traceConfig

$metadata = Join-Path $out 'session.txt'
@(
    "run=$Run"
    "device=$(Invoke-Adb shell getprop ro.product.model)"
    "android=$(Invoke-Adb shell getprop ro.build.version.release)"
    "game_pid=$gamePid"
    "seconds=$Seconds"
    "projection=$Projection (operator)"
    "host_scrcpy_running=$([bool](Get-Process scrcpy -ErrorAction SilentlyContinue))"
) | Set-Content $metadata
Invoke-Adb shell dumpsys thermalservice | Set-Content (Join-Path $out 'thermal-before.txt')
Invoke-Adb shell dumpsys display | Select-String 'VirtualDisplay|scrcpy|SurfaceControlDisplay' |
    Set-Content (Join-Path $out 'projection-before.txt')

$report = [ordered]@{
    schema = 1; run = $Run; before = $initial; after = $null; startUtc = $null; endUtc = $null
    statsLayer = $null; traceCoverage = $null; touchLatency = $null; comparable = $false; reasons = @()
}
$stats = Join-Path $out 'timestats.txt'
$localTrace = Join-Path $out 'game.perfetto-trace'
try {
    Write-Host "Recording $Seconds seconds into $out"
    $before = Read-GameCaptureState
    if (!$before -or $before.session -ne $initial.session -or $before.revision -ne $initial.revision) {
        throw 'Game state changed before capture'
    }
    Invoke-Adb shell dumpsys SurfaceFlinger --timestats -clear -enable | Out-Null
    $report.startUtc = [DateTimeOffset]::UtcNow.ToString('o')
    Get-Content -Raw $traceConfig | & adb @device shell -T perfetto --txt -c - -o $remoteTrace | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Perfetto failed with exit code $LASTEXITCODE" }
    Invoke-Adb shell dumpsys SurfaceFlinger --timestats -dump | Set-Content $stats
    $report.endUtc = [DateTimeOffset]::UtcNow.ToString('o')
    $report.after = Read-GameCaptureState
    Invoke-Adb pull $remoteTrace $localTrace | Out-Host
} catch {
    $report.reasons += $_.Exception.Message
    if (!(Test-Path $localTrace)) { & adb @device pull $remoteTrace $localTrace 2>$null | Out-Null }
} finally {
    & adb @device shell rm -f $remoteTrace | Out-Null
    $report | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $out 'capture.json')
}

Invoke-Adb shell dumpsys thermalservice | Set-Content (Join-Path $out 'thermal-after.txt')
Invoke-Adb shell dumpsys SurfaceFlinger --list | Set-Content (Join-Path $out 'layers.txt')
Invoke-Adb shell dumpsys display | Select-String 'VirtualDisplay|scrcpy|SurfaceControlDisplay' |
    Set-Content (Join-Path $out 'projection-after.txt')
# Include startup and fallback messages, filtering out unrelated launch arguments.
$sessionLogs = Invoke-Adb logcat -d --pid=$gamePid -s 'ZCLPerformance:I' 'ZCLBridge:I' 'ZCLG2:I' |
    Select-String 'surface=|input=|TextureView fallback|SurfaceView game window|input events (ready|fallback)|texture surface '
$sessionLogs | Add-Content $metadata
if (-not $sessionLogs) {
    Add-Content $metadata 'Actual input mode and render path unavailable in logcat'
}

$endingPid = (& adb @device shell 'pidof com.zcl.client:game || true') -join ' '
if ($endingPid -ne $gamePid -or !$report.after -or $report.after.session -ne $initial.session) {
    $report.reasons += 'Game session exited or restarted during capture'
} elseif ($report.after.revision -ne $initial.revision -or $report.after.foreground -ne 'true') {
    $report.reasons += 'Game foreground, surface, or input mode changed during capture'
}
if ($initial.inputMode -eq 'unknown') { $report.reasons += 'Actual input mode unavailable' }

if (!$TraceProcessor) {
    $localProcessor = Join-Path $env:ZCL_ROOT 'build/perfetto/trace_processor_shell.exe'
    $TraceProcessor = if (Test-Path $localProcessor) { $localProcessor } else {
        (Get-Command trace_processor_shell -ErrorAction SilentlyContinue).Source
    }
}
if ($TraceProcessor -and (Test-Path $localTrace)) {
    $query = "select coalesce((select (max(ts+dur)-min(ts))/1e6 from sched where dur>0),0) as sched_ms, (select count(*) from thread_state where waker_utid is not null) as wakes, (select count(*) from actual_frame_timeline_slice where layer_name glob '*com.zcl.client*GameActivity*') as frames, (select count(*) from cpu_counter_track where name='cpufreq') as frequencies, (select coalesce(sum(value),0) from stats where severity='data_loss') as data_loss"
    $coverage = & $TraceProcessor -Q $query $localTrace | ConvertFrom-Csv
    if ($LASTEXITCODE -eq 0 -and $coverage) {
        $report.traceCoverage = $coverage
        if ([double]$coverage.sched_ms -lt ($Seconds * 900) -or [int]$coverage.wakes -eq 0 -or
            [int]$coverage.frames -eq 0 -or [int]$coverage.frequencies -eq 0 -or [int]$coverage.data_loss -gt 0) {
            $report.reasons += 'Trace has inadequate scheduling coverage, missing key data, or reported loss'
        }
        $touchQuery = @"
WITH marks AS (
  SELECT name, dur FROM slice WHERE name GLOB 'ZCL menu * #*'
), accepted AS (
  SELECT trace.dur FROM marks trace JOIN marks outcome
  ON outcome.name = replace(trace.name, 'ZCL menu input #', 'ZCL menu accepted #')
  WHERE trace.name GLOB 'ZCL menu input #*' AND trace.dur >= 0
), ranked AS (
  SELECT dur, row_number() OVER (ORDER BY dur) AS rank, count(*) OVER () AS samples FROM accepted
)
SELECT (SELECT count(*) FROM accepted) AS accepted,
       (SELECT count(*) FROM marks WHERE name GLOB 'ZCL menu cancelled #*') AS cancelled,
       (SELECT count(*) FROM marks WHERE name GLOB 'ZCL menu rejected #*') AS rejected,
       (SELECT min(dur)/1e6 FROM ranked WHERE rank*100 >= samples*95) AS p95_ms
"@
        $report.touchLatency = & $TraceProcessor -Q $touchQuery $localTrace | ConvertFrom-Csv
        if ($LASTEXITCODE -ne 0 -or !$report.touchLatency -or [int]$report.touchLatency.accepted -eq 0) {
            if (!$report.touchLatency) { $report.touchLatency = [pscustomobject]@{} }
            $report.touchLatency | Add-Member -NotePropertyName status -NotePropertyValue 'unavailable'
        }
    } else {
        $report.reasons += 'Unable to verify trace coverage'
    }
} else {
    $report.reasons += 'Trace file or trace processor unavailable'
}

if (Test-Path $stats) {
    if (!$Layer) {
        $candidates = foreach ($section in ((Get-Content -Raw $stats) -split '(?m)^\s*layerName\s*=\s*' | Select-Object -Skip 1)) {
            $name = ($section -split '\r?\n', 2)[0].Trim()
            if (!$name.Contains('GameActivity') -or $section -notmatch '(?m)^present2present histogram') { continue }
            if ($initial.path -eq 'SurfaceView' -and $name -match '^SurfaceView' -and $name -notmatch 'Background') { $name }
            if ($initial.path -eq 'TextureView' -and $name -match '^(?:TX - )?com\.zcl\.client/') { $name }
        }
        $unique = @($candidates | Sort-Object -Unique)
        if ($unique.Count -eq 1) { $Layer = $unique[0] }
    }
    if ($Layer) {
        $report.statsLayer = $Layer
        $result = & python (Join-Path $PSScriptRoot 'summarize-timestats.py') $stats --layer $Layer
        if ($LASTEXITCODE -eq 0) { $frameSummary = $result }
        else { $report.reasons += 'Comparable game layer has no present2present samples' }
    } else { $report.reasons += 'Game layer is missing or ambiguous. Pass the exact layer with -Layer' }
} else { $report.reasons += 'TimeStats dump unavailable' }

$report.comparable = $report.reasons.Count -eq 0
$report | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $out 'capture.json')
if ($report.comparable) { $frameSummary | Tee-Object -FilePath (Join-Path $out 'frame-summary.txt') }
else { Write-Warning ($report.reasons -join ' | ') }
Write-Host $out
