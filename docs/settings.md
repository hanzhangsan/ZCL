# Launcher settings

The **设置** page is the last of six primary tabs (首页/实例/模组/下载/账户/设置).
It contains resolution presets, game options, writable graphics options, Java
runtime repair, download limits and manifest URL, the experimental core
placement switch, Logs/About secondary routes, and the SoC compatibility report.
Downloads and Logs are no longer settings sub-tabs.

## Memory

The launcher stores `xmx_mb` in `zcl.settings` (default `3072`). On every launch
the launcher writes the clamped value to:

```
<instance>/zcl-xmx
```

For `legacy-26.3` the instance directory is the existing `filesDir/mc26.3`; new
instances use `filesDir/instances/<id>/`.

`gamehost.c` reads that file while building the JVM options and emits:

```
-Xmx<N>m
```

Values are clamped to 1024..8192 MB. The UI offers 2G/3G/4G/6G/8G; 8G is only
sensible on high-memory devices. The value applies on the next launch.

Writing the file from the launcher process is deliberate: the `:game` process
can keep a stale SharedPreferences instance across activity restarts.

## Render distance / simulation distance / FPS

These are written directly to the active instance's `options.txt`:

| UI | options.txt key | values |
|---|---|---|
| 渲染距离 | `renderDistance` | 4/6/8/10/12/16 |
| 模拟距离 | `simulationDistance` | 4/6/8/10/12 |
| 最大 FPS | `maxFps` | 30/60/90/120/144/240/260（不限） |

`writeOptions()` merges the key into the existing file, so other video options
are preserved. Minecraft reads `options.txt` at startup, therefore these three
values apply after restarting the game. Do not change them while the game is
running; the game may overwrite the file when it exits.

The 720p/900p/1080p presets only change `render_height`, `graphicsPreset`,
`inactivityFpsLimit` and `guiScale`; they no longer overwrite the user's
distance or FPS choices.

## Experimental core placement

The switch under 设置 → 性能预设 defaults off. The selected policy is passed to
the game process on the next launch. The experiment checks the device model and
SoC, detects CPU groups and intersects them with each thread's allowed mask. The groups are based on
kernel-reported capacity or maximum frequency. Exiting workers release their
bindings. A failed thread binding can retry while other threads keep their
current placements.
The Minecraft render thread is verified on the Minecraft executor. The input and game-state workers use the efficiency group. During downloads, SHA-1 work
uses the same group while the experiment is enabled. System scheduling takes
over if thread identification fails, the topology or requested CPUs are
unavailable, or Android reports severe thermal status. **设置 → 日志** shows the
active policy and bound threads.

## Graphics

The 图形 card writes `guiScale`, `enableVsync` and `graphicsPreset` into the
active instance's `options.txt`. The backend remains Vulkan; presets are
`fast` / `fancy` / `fabulous`.

## Download and manifest

The download setting controls the HTTP connection ceiling for a game version or
mod import. The two operations run one at a time. Fabric component installation
is sequential. **下载** shows measured transfer speed. The server manifest URL
is stored in `zcl.settings` as `manifest_url` and can be changed on the settings
page; the default is `http://134.175.186.87/zcl/mods.json`. Temporary `.part`
files can be removed from the same card.

## Java repair

**Java 运行时 → 校验并修复 JRE** deletes the extracted `filesDir/jre25` and
re-extracts the bundled `jre25.zip`. The game process must be closed first.

## SoC compatibility report

**设置 → SoC 兼容性诊断** checks arm64 ABI, CPU clusters and max frequencies,
the system Vulkan feature, JRE modules, page size (16 KB detection), memory,
thermal status and the big.LITTLE device gate. It is a compatibility report,
not a benchmark; failures are listed with suggestions.

## Touch controls editor

**设置 → 触控键位** opens a full-screen HUD editor. It requests landscape while
open and restores the launcher's normal orientation on exit. Interaction follows
the Bedrock-style model:

- tap a control to select it; the canvas draws a dashed ring and a corner handle;
- drag the control to move it, with centre guides and viewport clamping;
- drag the bottom-right handle or use the size slider to resize;
- the bottom bar exposes binding, icon, per-control reset and delete;
- **完成** saves and exits, **重置** restores the built-in layout, and leaving
  with unsaved changes asks to save, discard or continue editing;
- **全局** edits `filesDir`; **实例** edits the active instance override.

## Secondary routes

Logs and About open from **设置 → 更多**. Both have a back row and the system
back button returns to the settings root.

## SurfaceView composition experiment

The SurfaceView switch is under Settings → Experimental Features. It defaults
to off and takes effect on the next game launch. SDL waits up to three seconds
in the foreground for a valid landscape holder at the selected render size
before using TextureView for that launch. If a SurfaceView JVM run exits before
the first valid game window snapshot, the next launch uses TextureView. Turn
the switch off and on to retry. The ZCLPerformance log records the active
surface, its buffer and view sizes, the resolved input mode, and fallback.
See [the game performance procedure](research/game-frame-pacing.md).
