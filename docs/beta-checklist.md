# Beta acceptance checklist (T1–T16)

Target devices are REDMI K80, Lenovo TB321FU and the available Dimensity
devices. The current baseline is signed Beta `0.3.0-beta` (version code 35).
Earlier passes in the table apply to the builds named in their evidence.

## Current build gates

Run `pwsh -File scripts/verify-engineering.ps1 -Offline` on a provisioned
Windows workstation or CI runner. Use the repository toolchain and provision
`keystore.properties` and the keystore outside source control. Drop
`-Offline` for the first dependency resolution if the caches are not
populated. The script runs host regressions, compiles the device test APK,
runs release lint, and builds Debug and signed Beta. It verifies signatures,
16 KB zip/native alignment and byte-for-byte packaging of the newly generated
bridge, agent and hooks.

| Current scope | Acceptance |
|---|---|
| Host regression and packaging | Verified by the script exit status and per-check output. |
| Fresh install and signed upgrade | Device validation pending on this build. Verify legacy instance, saves, custom touch layout, accounts and pending downloads. |
| Original and Fabric + Sodium | Device validation pending for startup, tabs, both surface paths, rotation, background return, menu drag, hotbar, attack/place, and Chinese IME. |
| Forge and NeoForge | Client processor installation and product validation are implemented. Each still needs a clean 26.3 title-screen run and a minimal mod check on the current build. |
| Microsoft account | AES-GCM migration and failure recovery have host tests. Paid-account sign-in and device keystore recovery remain device checks. |
| Performance | Launcher cold start and download scrolling, plus same-settings game traces and TimeStats comparison, remain device measurements. |

| # | Scenario | Status | Evidence / gap |
|---|---|---|---|
| T1 | Fresh install -> launcher | **PASS** | Wiped app, installed the signed 0.2.1 APK (MIUI USB-install confirmation), launched; the bundled `jre25.zip` was auto-extracted on first run (Settings reported `25.0.5.0.2`) without the smoke test. 0.2.2 repeats this on update. |
| T2 | Microsoft device-code login | **implemented, paused** | Code/URL displayed on device ([omitted]), polling reached live.com; paid-account completion intentionally paused by the owner (offline mode). |
| T3 | Download 26.3 | **PASS** | Release build: 5217/5217 files, 584.9 MB, SHA-1 verified; 10.5 MB of missing natives fetched on first run. |
| T4 | Vanilla launch | **PASS** | Release build reaches the title screen; Vulkan backend 1.3.128 on Adreno 750; world created and entered at 720p. |
| T5 | Fabric | **PASS** | Loader 0.20.1 + API 0.167.0+26.3, resource reload lists all modules. |
| T6 | Sodium | **PASS** | Sodium 0.9.3 active; debug soak without mod conflicts. |
| T7 | 720p/8 chunk/Fast 30 min | **in progress** | Preset writes RD8/Fast/60 FPS and renders through a 1600x720 surface; release entered the world at 59 FPS. 0.2.2 30-minute run in `build/release-720p-soak2.log` (20 s keepalive). |
| T8 | Memory 30 min + background | **partial** | RSS ~1.1–1.3 GB at 720p/8 chunks; background/return test pending. |
| T9 | Rotation/resolution change | **partial** | `MainActivity` is now `fullUser`; portrait shows status/nav bars and top tabs, landscape uses the side rail/immersive bars. `GameActivity` stays `sensorLandscape`. Device walkthrough pending. |
| T10 | Broken driver | not tested | Needs a deliberately missing extension/bad driver build. |
| T11 | Game crash recovery | **partial** | Crash reports are listed and viewable in Logs; launcher process survives `:game` crashes. Root cause of the 2026-11-28 in-world crash identified (`VK_ERROR_SURFACE_LOST_KHR` after ChatScreen/IME); 0.2.2 adds `adjustNothing`, chat regression test pending. |
| T12 | Touch/keyboard/gamepad | **partial** | Touch overlay: joystick, look, jump/sneak, attack/use, inventory/chat; menu taps via JNI (`input mouse tap` -> `nativeTapScreen`). Gamepad not tested. |
| T13 | UI compliance | **partial** | Six primary tabs (首页/实例/模组/下载/账户/设置); Logs/About are settings secondary routes. Original Ore-inspired Compose shell, no Bedrock assets/fonts/code. Code + build verified; device walkthrough pending. |
| T14 | 16 KB pages | **PASS (static)** | `verify-apk.ps1` passes: APK zipalign and every packaged arm64 LOAD segment report 16 KB. The APK supplies a separate 16 KB-aligned Android FreeType build for the game. The bootstrap copy remains in the JRE asset for the JVM. No 16 KB-page hardware available. |
| T15 | Upgrade/rollback | **partial** | vc35 is the UI/instance baseline; earlier versionCode 2 -> 4 upgrades preserved data with the same key. Installing vc35 over vc34 and rollback rehearsal still need a device. |
| T16 | Beta compliance | **partial** | `docs/compliance/README.md` covers licenses, source offers, token storage and beta rules. Release keystore must be backed up by the owner. |

## Known blockers

1. **Self-built JRE**: the public `openjdk/mobile` at the JDK 25 pin has no
   Android HotSpot port; the Termux patch route is the remaining viable path.
   The shipped bootstrap JRE works for G2/G3 but is a G0 caveat.
2. **Paid-account test**: paused by the owner; offline mode is the focus.
3. **16 KB hardware**: not available on the test device.
4. **Vulkan surface loss**: opening ChatScreen/IME or swapping the surface owner
   can crash with `VK_ERROR_SURFACE_LOST_KHR`; 0.2.2 sets `adjustNothing` so the
   IME no longer resizes the Surface, but the chat regression test is pending and
   a swapchain-recreate guard is still future work.
5. **Maven CDN**: the Fabric runtime installer can be very slow from this
   network (observed ~2.6 KB/s); Range resume works.
6. **No ADB device on 2026-11-30**: the six-tab portrait/landscape walkthrough
   and vc35 upgrade test are pending. Static gates pass.
7. **Forge/NeoForge runtime**: confirm a clean instance reaches the title
   screen and loads a minimal client mod on the current build.
