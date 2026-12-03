# M3 offline-first account/download milestone

Status: **implemented; paid-account verification intentionally paused** by the
owner (offline mode is the current focus). Device: REDMI K80 (SM8650, Android
15, 2400x1080 landscape).

## Account

- Device-code flow: `login.live.com/oauth20_connect.srf` (client
  `00000000402b5328`, scope `XboxLive.signin offline_access`) -> token poll at
  `oauth20_token.srf` with the `device_code` parameter (verified:
  `authorization_pending`).
- Chain: Xbox Live user auth -> XSTS (XErr mapping for no-Xbox/region/child) ->
  `api.minecraftservices.com/authentication/login_with_xbox` -> profile.
- Refresh-token support is implemented.
- On-device evidence: Account page displayed the verification URL and code
  [omitted], then polled (`Waiting for authorization…`). The code was not
  completed because paid-account testing is paused.
- Token storage: AES-256-GCM key in AndroidKeyStore, ciphertext+IV only in
  SharedPreferences (`zcl.auth`); sign-out deletes both.
- Launch plumbing: `MainActivity.launchGame` passes accessToken/UUID/name when a
  stored profile exists, and `GameActivity` uses `--userType msa`; with no
  profile it falls back to the dev profile (`legacy`).

## Runtime downloader

- `VersionDownloader` resolves the Mojang manifest for 26.3, downloads the
  client jar, libraries, asset index and objects; SHA-1 verified; `.part` Range
  resume; 8 concurrent workers.
- Device evidence (existing install): **Complete · 5217/5217 files ·
  584.9 MB / 584.9 MB**. The first run also fetched 10.5 MB of missing
  aarch64-native libraries, so the network path is exercised.
- `FabricInstaller` installs Fabric Loader 0.20.1 (meta profile + Maven with
  `.sha1`), intermediary, Fabric API 0.167.0+26.3 and Sodium 0.9.3+mc26.3
  (Modrinth hashes) into `libraries/` and `mods/`.
- Downloads UI exposes both installers and a component status list.
- Device test (loader jar moved aside): the installer read the meta profile,
  reached 6/10 files and created `fabric-loader-0.20.1.jar.part` with HTTP
  Range. The Maven CDN was running at ~2.6 KB/s during the test, so full
  completion was deferred; the jar was restored from the local backup to keep
  the game runnable. Logic and resume path are exercised.

## 720p / 8 chunks / Fast preset

- Settings stores `render_height` (0/native, 720/900/1080) in `zcl.settings` and
  writes `renderDistance:8`, `simulationDistance:8`, `maxFps:60`,
  `graphicsPreset:fast`, `guiScale:0`, `inactivityFpsLimit:"off"` to
  `options.txt`.
- `GameActivity` sizes the injected TextureView/SDL surface from that height:
  on the 20:9 K80, 720p becomes **1600x720**.
- Device evidence: probe reports `window=1600x720 guiScale=3 scaled=534x240`;
  title screen 60 FPS, in-world 52–60 FPS before the inactivity limiter.
- In-game FPS HUD (green text top-left) verified from a screenshot: 530 pixels
  matched the HUD colour at 1600x720.
- 30-minute 720p soak: `build/720p-soak.log` (first run, AFK-limited) and
  `build/720p-soak2.log` (keepalive run). The keepalive run collected 6 samples
  at 28–30 FPS / RSS 1.08 GB before the background shell was terminated at the
  end of the work turn; the final 30-minute acceptance run is repeated on the
  signed release build.

## Signed release clean-install verification

- `0.2.1-beta` (versionCode 3, 83 MB) was installed on a **wiped** app
  (`adb uninstall` -> `pm install`). HyperOS needed the MIUI "USB安装提示"
  confirmation; the install was completed by tapping `继续安装`.
- First launcher run left the game files absent and **auto-extracted the bundled
  JRE from `assets/jre25.zip`**: Settings then reported `25.0.5.0.2`, without
  running the smoke test.
- Tapping `26.3 Download / verify` completed **5217/5217 files · 584.9 MB**
  on the release build. `Play Vanilla` then reached the title screen, the
  accessibility onboarding was dismissed with a JNI mouse tap, and `Create New
  World` produced a Survival world at 720p (`window=1600x720`, 59 FPS HUD).
- `0.2.2-beta` (versionCode 4) added: immersive system bars, `adjustNothing`
  for the IME, `FLAG_KEEP_SCREEN_ON`, auto-hidden startup label,
  `onboardAccessibility=false` / `tutorialStep=none` before launch, separate
  `runtimeReady` vs `fabricReady` gates, async install scan and background
  probe/FPS polling, and a batched probe log writer.
- After the 0.2.2 update the title screen appears **without** the accessibility
  onboarding and without the `G1: starting SDL3/Vulkan...` label.

## Crash found during the release soak

- At 20:20 the in-world soak (0.2.1) ended with `VK_ERROR_SURFACE_LOST_KHR`
  after `ChatScreen` opened and the IME resized the window/Surface. The activity
  teardown then aborted in HWUI (`pthread_mutex_lock` on a destroyed mutex).
  Full sequence: `docs/crash/2026-11-28-vulkan-surface-lost.md`.
- 0.2.2 mitigates the trigger with `windowSoftInputMode="adjustNothing"`; chat
  needs a dedicated regression test. A swapchain-recreate guard remains open.
- A fresh 30-minute run on 0.2.2 is in progress:
  `build/release-720p-soak2.log` (20 s SPACE keepalive, per-minute RSS/focus,
  screenshot every 5 minutes in `build/soak-shots2/`).

## Known issue

- `VK_ERROR_SURFACE_LOST_KHR` is fatal to the 26.3 Vulkan renderer. It was
  reproduced when `ChatScreen` showed the IME and resized the injected
  TextureView Surface (crash report 2026-11-28 20:20, build 0.2.1), and earlier
  when the surface owner was swapped mid-session. 0.2.2 uses
  `adjustNothing` to keep the Surface size stable; fresh launches are stable.
  A swapchain-recreate guard is still future work.

## Remaining for this milestone

- Finish the 0.2.2 30-minute 720p acceptance run and record FPS/RSS/crash
  evidence.
- Open/close chat with 0.2.2 to verify the IME no longer loses the Surface.
- Complete the Microsoft code on a test account (owner decision, paused).
- Move the downloader to WorkManager/foreground dataSync for background
  survival and Wi-Fi metering.
- Ship the final signed APK (0.2.3) with the Home status copy fix and repeat a
  short smoke test.
