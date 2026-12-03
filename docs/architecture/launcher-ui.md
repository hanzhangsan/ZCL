# Launcher UI and instances (0.3.0)

Status: implemented in code, device walkthrough pending (no ADB device attached
on 2026-11-30). Build gates: `assembleRelease`, `testInput` and `lintRelease`
pass; `verify-apk` reports every packaged arm64 LOAD segment at 16 KB.

## Primary destinations (6)

| Tab | Contents |
|---|---|
| 首页 | Last-launched instance, runtime card, performance summary |
| 实例 | All instances, create/select/launch/detail/delete, default isolation |
| 模组 | Per-instance mod list, enable/disable/delete, server manifest import |
| 下载 | 26.3+ game install, Fabric, Modrinth search, server manifest, loader spike |
| 账户 | Offline accounts, Microsoft device-code login, switch/remove |
| 设置 | Presets, game/graphics/Java/download settings, SoC diagnostics, Logs/About |

Logs and About are no longer primary tabs. They are secondary routes inside
**设置** and have a back row plus system back handling.

## Responsive shell

```kotlin
val wide = maxWidth >= 700.dp && maxWidth > maxHeight
```

- Portrait / narrow: a top `LazyRow` tab strip, horizontally scrollable, and the
  selected tab is scrolled into view.
- Landscape / wide: the existing 210 dp `SideNav`.
- The root consumes `WindowInsets.safeDrawing`. `MainActivity` uses
  `screenOrientation="fullUser"`; system bars are hidden only in landscape.
  `GameActivity` remains `sensorLandscape`.
- Content is capped at 1000 dp on wide screens. Scroll position is kept per
  route (page, instance detail, settings secondary route).

## Navigation state

`LauncherState` owns all route state:

```text
page: Page
instanceDetailId: String?
settingsRoute: SettingsRoute?   // Logs | About
```

`navigate(page)` clears both secondary fields before setting the page, so tapping
any primary tab always returns to that tab's root. `BackHandler` closes the
secondary route first. This fixes the old bug where `instanceDetail` lived in a
`rememberSaveable` inside the composable and could not be cleared by the
navigation entry point.

## Instances and isolation

- `filesDir/instances.json` stores schema 1 with `activeInstanceId` and an array
  of instances.
- The existing `filesDir/mc26.3` directory is registered in place as
  `legacy-26.3`; saves, mods and options are not moved.
- New instances use `filesDir/instances/<id>/`.
- `mods/config/saves/logs/options.txt` are per instance. New instances share
  `filesDir/shared/{libraries,assets,versions/<versionId>/client.jar}` and the
  global `filesDir/jre25`.
- `GameActivity` receives `instanceDir`, `runtimeDir`, `librariesDir`,
  `assetsDir`, `clientJar`, `versionId` and `loaderKind` instead of using a
  hard-coded `mc26.3` path.

## Accounts

- `AccountStore` keeps a list of offline and online accounts plus `activeId`.
- Offline UUIDs use `UUID.nameUUIDFromBytes("OfflinePlayer:<name>")`, formatted
  without hyphens.
- The legacy single Microsoft profile is migrated into the list on first load.
- Online tokens are refreshed before launch when they expire within five
  minutes; a failed refresh blocks the launch with an explicit message.
- The encrypted payload uses the existing AndroidKeyStore AES-256-GCM key.

## Downloads

- The download page can create an isolated instance for any entered 26.3+
  release and install game files/Fabric into it.
- Fabric uses the version and loader version stored on the instance. Pinned
  API/Sodium builds are only installed for 26.3; newer versions get the loader
  profile and user-selected Modrinth mods.
- Modrinth search filters by the instance's game version and loader; required
  dependencies are followed recursively.
- The server manifest import targets the active instance and uses the URL saved
  in settings (default `http://134.175.186.87/zcl/mods.json`).
- Forge and NeoForge are explicitly disabled in the create row. A read-only
  spike checks the official metadata and reports why the installer/JVM-arg path
  is not implemented yet.

## Settings

- Graphics: GUI scale, VSync, fast/fancy/fabulous preset.
- Java: JRE path/version plus a repair button that re-extracts `jre25.zip`.
- Download: parallel ceiling, manifest URL, temporary-file cleanup.
- SoC diagnostics: ABI, CPU clusters, Vulkan feature, JRE, page size, memory,
  thermal status and the big.LITTLE gate. It reports warnings instead of
  inventing a pass and never runs a benchmark.
