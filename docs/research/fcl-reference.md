# FCL (Fold Craft Launcher) reference notes

Source: `https://github.com/FCL-Team/FoldCraftLauncher` (shallow clone in
`.toolchain/fcl`, GPLv3). **Reference only.** ZCL does not copy FCL code; this
document records implementation approaches that informed our own design. FCL is
not in the clean-room exclusion list (MojoLauncher/PojavLauncher/Amethyst), but
we still avoid code reuse to keep ZCL's licensing options open.

## 1. Input injection (most relevant)

FCL separates UI input from game input and injects through a native bridge:

```
ControlButton/TouchPad (Android View)
  -> FCLInput.sendKeyEvent
  -> FCLBridge.pushEventMouseButton / pushEventKey / pushEventPointer
  -> CallbackBridge.sendMouseKeycode / sendKeycode / sendCursorPos
  -> JNI input_bridge_v3.c
  -> LWJGL GLFW callbacks: GLFW_invoke_MouseButton / Key / CursorPos
```

- The primary path is a **custom JNI bridge that invokes the game's input
  callbacks directly** (GLFW), not Android MotionEvent forwarding.
- For SDL-era Minecraft (26.x) FCL **also** calls
  `SDLActivity.onNativeMouse/onNativeKeyDown/onNativeKeyUp`, i.e. dual-send.
- Mouse buttons are mapped as `MOUSE_MAP` pseudo-keycodes (1000–1004) so they
  bypass keyboard translation; duplicate BACK/HOME mouse events are filtered.
- The game view is a `TextureView`; the control layer is an Android View added
  with `addContentView` in the same process (no `:game` process).

Implication for ZCL: direct invocation of Minecraft input handlers is the
reliable path on Android. We implemented a smaller version of the same idea:
`gamehost.nativeTap` -> `ScreenProbe.tapVirtual` -> `MouseHandler` /
`Screen.mouseClicked` in the game JVM. Menus work; in-game attack/use is the next
step.

## 2. Launch / JVM

- `JVMActivity` runs the JVM in the **main process**; no separate game process.
- `TextureView` -> `new Surface(surfaceTexture)` -> `SDLActivity.externalInitialize`
  (`SdlBridge.kt`), so SDL adopts the activity's surface.
- Native `JLI_Launch` creates the JVM; the main class is `mio.Wrapper` (a binary
  wrapper jar) followed by the real main class.
- SDL/GLFW is chosen at runtime by which binding the game loads; SDL window
  creation is hooked (bytehook) to reuse the single activity window.
- JVM args are capability-driven: LWJGL version detection, `-Dos.name=Linux`,
  `-Dorg.lwjgl.opengl.libname`, JNA path, renderer paths.

ZCL keeps `GameActivity extends SDLActivity` in a `:game` process. That is
simpler for crash isolation and already passes G1–G3; we do not need FCL's
TextureView/window-hook architecture now.

## 3. Auth

- Device-code endpoints: `login.microsoftonline.com/consumers/oauth2/v2.0/devicecode`
  and `.../token`; scope `XboxLive.signin offline_access`.
- Poll rules: `authorization_pending` keeps polling, `slow_down` adds 5 s,
  `expired_token` aborts; timeout min(expires_in, 900).
- Chain: Microsoft -> Xbox user -> XSTS -> `api.minecraftservices.com/authentication/login_with_xbox`
  -> profile/entitlements.
- Refresh with `grant_type=refresh_token`.
- FCL stores tokens in **plaintext JSON** (`accounts.json`). ZCL should do
  better: Android Keystore-encrypted storage.

## 4. Downloads

- Version list -> version JSON -> client jar, libraries, asset index, objects.
- SHA-1 verification for client/asset index/objects; ZIP integrity for
  libraries.
- Cache by `algorithm/hash[0:2]/hash`.
- Ranged/chunked downloader: >=2 MiB chunks, up to 8 connections, 1-byte Range
  probe, per-file retry.
- BMCLAPI mirror (`bmclapi2.bangbang93.com`) with Mojang fallback.
- Instance layout `.minecraft/versions/<id>/{json,jar}`, `libraries/`,
  `assets/{indexes,objects}`, `mods/`; JRE under `files/runtime/java/jre*`,
  selection by `release` `JAVA_VERSION`.

ZCL's planned M3 downloader should adopt the same manifest/SHA-1/layout, with
WorkManager + a foreground `dataSync` worker, `.part` files, and a mirror switch.

## 5. Orientation / surface (phone landscape fix)

FCL's rule is simple and strict:

- **Every activity except the terminal is `sensorLandscape` in the manifest**,
  including the launcher. There is no portrait launcher → landscape game
  transition.
- `JVMActivity` overrides `setRequestedOrientation()` and always forwards
  `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`, swallowing SDL's size-derived/FULL_USER
  request (`JVMActivity.java:541-548`).
- `configChanges` includes `orientation|screenSize|screenLayout|
  smallestScreenSize|uiMode`, so no recreation (the JVM cannot be created
  twice).
- The game surface is a **TextureView**, not SDLActivity's SurfaceView:
  `SurfaceTexture.setDefaultBufferSize(viewWidth, viewHeight)` followed by
  `SDLActivity.externalInitialize(SDLSurface, layout, surface)`
  (`JVMActivity.java:321-325`, `SdlBridge.kt:175-178`). The buffer is explicitly
  landscape-sized; there is no compositor 90° transform and no manual matrix
  rotation.
- `SDLSurface.surfaceChanged` rejects a surface whose orientation does not match
  the requested one (`skip` + `mIsSurfaceReady=false`) until the correct size
  arrives (`SDLSurface.java:157-200`).

ZCL adopted the same strategy:

1. `MainActivity` and `GameActivity` are `sensorLandscape`.
2. `GameActivity.setOrientationBis` forces `SENSOR_LANDSCAPE` (same clamp).
3. `GameActivity` hides SDL's SurfaceView, adds a `TextureView`, and calls
   `SDLSurface.setInjectedSurface(new Surface(surfaceTexture), 2400, 1080)`.
   `SDLSurface.getNativeSurface()` returns the injected Surface, so SDL's
   ANativeWindow is a landscape buffer with `geomBufferTransform=0`.
4. The existing orientation check in `SDLSurface.surfaceChanged` remains.

Evidence after the change on REDMI K80: SDL window 2400x1080, SurfaceFlinger
buffer 2400x1080 (was 1080x2400/transform 7), overlay text bbox 401x39 and title
logo bbox 1002x194 (both horizontal), in-game 56-60 FPS.

## 6. Overlay / controls

- Pure Android Views: `TouchPad` (full-screen look area), `ControlButton`
  (buttons), `ControlDirection` (d-pad/joystick), added above the game view.
- Layouts are JSON per controller; positions in thousandths of the screen
  (0–1000), sizes in percentage or dp, opacity global.
- Immersive sticky full-screen; `translationZ` ordering; unmatched touches fall
  through to `TouchPad`.
- Built-in FPS/memory HUD and `setSustainedPerformanceMode`.

ZCL's M6 overlay can use Compose for the launcher but classic Views for the
in-game layer (SDLActivity is not a ComponentActivity/lifecycle owner). A
custom `View` with drawn controls + JSON layout (thousandths) mirrors FCL's
proven model without copying code.
