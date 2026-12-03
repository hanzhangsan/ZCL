# Input mapping and event delivery

The overlay, game bridge and desktop JVM tests use the coordinate types under
shared/input. Gradle builds the production game input bridge from bridge/src and shared/input.
The legacy ScreenProbe and its command reader remain in the standalone debug
sources and are excluded from both normal APK variants.

- Android captures pointer ids, coordinates and event times. The input worker
  owns menu gestures and maps them using the displayed TextureView bounds.
  Move samples can be coalesced between press and release boundaries. Android
  keeps View drawing and IME on its UI thread.
- The game bridge reads the current Screen and window dimensions on the
  Minecraft executor. It rejects presses tagged with an obsolete screen
  revision and clears drag state on cancellation. Focus, surface and geometry
  changes cancel gestures and release virtual controls.
- The viewport origin and size are independent of render buffer size. The
  bridge maps normalized points to logical window pixels for MouseHandler and
  to GUI coordinates for Screen events. It tracks framebuffer dimensions for
  change detection. Hotbar hit testing uses the dimensions and anchor of
  Minecraft's HUD.
- Touches, virtual controls and Android-injected taps use the overlay route.
  Hardware keys, mouse and IME use the existing SDL paths. When the bridge
  cannot load or register, the game continues with SDL input and shows an
  on-screen status. Early Fabric and JVM output is available under Logs →
  Startup log.
- Container presses are checked against the panel, widgets and creative tabs.
  The first finger owns the menu gesture. Empty hands can drag scrollbars.
  The bridge suppresses drag-to-distribute while a stack is carried. Gameplay
  uses SDL button 1 for attack and 3 for use.

Run gradle :app:testInput for host regression tests covering offset and edge
coordinates, low-resolution and high-DPI paths, GUI scales, hotbar slots and
ordered click, drag, multitouch and cancellation.

## Event input and cross-device scheduling

Both switches are off by default under 设置 → 实验性功能 and take effect on the next game launch.
The Java 25 agent hooks committed SDL relative mouse mode, GUI Screen, window size, GUI scale,
framebuffer size and Minecraft's existing FPS update. Once the input hooks are ready, the
game bridge stops scheduled snapshots. It publishes changed native snapshots and wakes
the Android input looper through an eventfd. The game executor still checks the actual
Screen, dimensions and gesture generation before input delivery.

An unavailable hook or an invalid snapshot switches the current session to compatibility input.
If startup exits before the agent resolves, that instance uses compatibility input until
the event input switch is turned off and on again. The callback JAR is appended directly
to the bootstrap classpath. See
`input-startup.log` and the game startup log. Use `scripts/test-input-agent.ps1` after building
the Debug APK to exercise the startup agent on the host. When the 26.3 client and SDL jars
are present under `build/mc26.3`, it also checks the actual hook signatures. The CPU grouping
fixture is `shared/input-tests/cpu_groups_test.c`.

CPU placement uses the process's allowed CPU mask and sysfs capacity or maximum frequency
data. Binding verification errors, unsupported topology, unidentified rendering and severe
thermals restore system scheduling for the session. See `affinity.log` for the applied masks
and the fallback reason.

## Device acceptance

| Pass | Device and scenarios | Evidence to capture |
| --- | --- | --- |
| Interaction | REDMI K80, Vanilla then Fabric + Sodium, native/720p/900p/1080p and multiple GUI scales | Title and menus, inventory pick/place and carried cursor, creative tabs and scrollbar, nine hotbar slots, attack and place, Chinese IME, fast ADB taps, focus loss and resume |
| High DPI | Lenovo TB321FU, native and 720p with at least two GUI scales | Stable carried item position at center and corners, drag and release after a surface change |
| Launcher | Compare 8359d15 with the new build on the same device and network | Cold startup, frame time during downloads, fixed-list download duration and error/retry behavior |
| Game A/B | Start on one Snapdragon and one Dimensity device. Use the same world, resolution, FPS cap and starting thermal state for compatibility input + system scheduling, event input + system scheduling, and event input + affinity. Cover Vanilla, Fabric + Sodium, Forge and NeoForge before widening the device matrix | Perfetto P95/P99 frame timing, input delay, CPU placement, 30-minute temperature and memory, and no periodic game-executor snapshots during steady event-mode play |

Capture scheduling with Perfetto's sched_switch and sched_wakeup events and
collect frame timing from SurfaceFlinger. The bridge emits ZCL input delivery
slices. Menu-down submissions are marked with ZCL menu input from Android
receipt to completion on the Minecraft executor. Use the Debug APK for
process-level shell sampling. The signed Beta does not opt into shell profiling.
Inspect the trace and the
actual CPU masks in the launcher's Logs tab. Keep the experiment off while
verification is pending and if it introduces a repeatable frame, input or
thermal regression.

## Historical G2 and M6 notes

The notes below describe the previous ScreenProbe and input.cmd workflow.

## Current state (2026-11-28)

| Input | Path | Status |
|---|---|---|
| Touch motion | `SDLSurface.onTouch` -> `onNativeTouch` -> SDL synthetic mouse motion -> MC `MouseHandler.onMove` | works (pointer follows finger) |
| Touch click | `SDLSurface.onTouch` -> `onNativeMouse` -> `Android_OnMouse` -> SDL mouse button | **not delivered to MC** (motion arrives, button does not) |
| Keyboard | `SDLActivity.onKeyDown/Up` -> SDL keyboard -> MC `KeyboardHandler` | works (Escape opens the pause menu) |
| UI tap (menus) | overlay press/drag/release -> `gamehost.c` JNI -> `ScreenProbe.screenDown/Drag/Up` -> `Screen.mouseClicked/mouseDragged/mouseReleased` | works; view pixels are scaled to the render surface first |
| In-game attack/use | overlay button -> JNI -> `MouseHandler.onButton` | works; SDL ids: 1=left, 2=middle, 3=right |

The SDL mouse-button gap is not unique to ZCL: FCL also dual-sends to
`SDLActivity.onNativeMouse` and additionally invokes LWJGL/GLFW callbacks
through a native input bridge (see `docs/research/fcl-reference.md`). Our
decision is to keep the JNI-to-game-JVM path as the reliable input channel and
use SDL only for keyboard and pointer motion.

## JNI tap path

```
Android View (overlay button)
  -> GameActivity.nativeTap(double vx, double vy)          [UI thread]
  -> gamehost.c: AttachCurrentThread(g_vm)
  -> com.zcl.debug.ScreenProbe.tapVirtual(vx, vy)          [game class loader]
  -> Minecraft.execute(Runnable)                           [render thread]
     -> MouseHandler.onMove(handle, vx*scale, vy*scale, 0, 0)
     -> if screen != null: Screen.mouseClicked(MouseButtonEvent(vx,vy,info), false)
        else:             MouseHandler.onButton(handle, info, down/up)
```

Notes:

- Minecraft 26.3's left button index is **1**, not 0. `MouseButtonInfo(0,0)` is
  rejected by `AbstractWidget.isValidClickButton` (`button() == 1`).
- 26.3 uses SDL mouse ids, **not GLFW**: `1=left`, `2=middle`, `3=right`.
  `AbstractContainerScreen.getContainerClickButton` maps 1->0 (left) and 3->1
  (right). The in-game "use" button must send **3**; sending 2 is a middle-click
  and does not place blocks. FCL's `CcConstants.kt` only names GLFW constants,
  which is not the same numbering as 26.3's `MouseButtonInfo`.
- Overlay touches are sent to `ScreenProbe` as **0..1 coordinates**. The probe
  maps them onto the live game `Window`: `getScreenWidth/Height()` (the logical
  1280x800 window on the tablet) for `MouseHandler.onMove` `xpos/ypos`, and
  `getGuiScaledWidth/Height()` for `Screen.mouseClicked/mouseDragged` events.
  `Window.getWidth/Height()` is the **framebuffer** (2560x1600); passing
  framebuffer pixels to `onMove` made the carried item render at twice the
  finger offset and look like it vanished.
- The inventory panel filter covers x 20..80% and y 4..92% of the overlay so
  the creative tab row and the inventory hotbar are tappable; the open-bag
  button is handled before that filter and stays independently tappable.
- Menu presses go through `MouseHandler.onButton(1)` and releases through
  `onButton(0)`. After the press, `ScreenProbe` clears
  `MouseHandler.activeButton` so the game's automatic `mouseDragged` does not
  start quick-crafting while the finger moves; the carried stack follows the
  cursor and release places it at the final slot instead of scattering it.
  Taps and drags are held for at least 120 ms from the press so the integrated
  server has processed the final move before the release arrives. A long drag
  releases immediately once the hold has elapsed.
- With an **empty hand** `ScreenProbe` still forwards each drag to
  `Screen.mouseDragged`, so creative-inventory scrollbars, option-list
  scrollbars and other drag widgets work. With a carried stack the drag is
  suppressed (pick-up + tap-to-place instead of quick-craft scatter).
- `ScreenProbe` is loaded by the system class loader, while Minecraft is loaded
  by Knot in Fabric mode. `tapVirtual` locates Knot's loader through thread
  context class loaders and resolves `Minecraft`, `MouseButtonInfo` and
  `MouseButtonEvent` from it; mixing loaders yields `NoSuchMethodException`.
- `nativeTap` is called from the Android UI thread, which is not attached to
  the game JVM; the JNI function attaches it, invokes the static method and
  detaches.
- A down event is no longer rejected just because the polled screen revision
  changed between the Android touch and the game-thread callback. The current
  screen/window and normalized point are authoritative; the revision race used
  to drop the first tap after a screen transition.
- The bridge recognises the launch thread by the `Render thread` name, by the
  Minecraft frames in its stack, and after a 15 s grace period by trying
  discovery anyway. This prevents a launcher that starts the JVM on a bootstrap
  thread from leaving touch input permanently dead.
- `Screen.mouseClicked` is used for menus because `MouseHandler.onButton`
  currently fails to dispatch there on this build. The in-game branch uses
  `MouseHandler.onButton` (no screen).

## M6 overlay (first pass, 2026-11-28)

`GameControlsView` is a classic Android `View` added above SDL's SurfaceView
(`GameActivity.onCreate`). SDLActivity is not a Compose lifecycle owner, so the
overlay is hand-drawn rather than Compose.

- Movement D-pad (bottom-left): forward / backward / left / right buttons use
  the `btn_forward/backward/left/right` pixel art and send W/A/S/D through
  `SDLActivity.onNativeKeyDown/Up`. Multi-touch diagonals work by pressing two
  directions at once; the old analog joystick was removed in 0.2.6.
- Look area (right side): relative mouse motion through
  `SDLActivity.onNativeMouse(0, ACTION_MOVE, dx, dy, true)`.
- Jump/sneak: Space / Shift keys.
- Attack/use: `nativeMouseButton(1/3, down)` -> `MouseHandler.onButton`; a
  120 ms minimum hold ensures the game tick samples the pressed state.
- Inventory/chat: E / T keys.
- Menus: when `ScreenProbe.isScreenOpen()` is true (polled every 250 ms through
  `nativeScreenOpen`), controls hide and touches are forwarded as
  `screenDown/screenDrag/screenUp`. View pixels are scaled to the injected
  buffer (`GameActivity.gameSurfaceWidth/Height`) before dividing by GUI scale,
  so taps work at 720p as well as native resolution.
- Inventory: while `InventoryScreen` is open the overlay keeps only the bag
  button visible, drawn with the open-bag pressed art. Tapping it sends E again
  to close. Other touches go to the container screen as press/drag/release, so
  slots can be clicked and item stacks dragged.

## UI assets (0.2.4)

`app/src/main/assets/gamepad/` contains the 8x_hd 176x176 translucent_80 set:
jump, sneak, left/right click, chat, bag close/open and travelers backpack, each
with a `_pressed` variant. `GameControlsView` loads them once and falls back to
the old hand-drawn circles if a bitmap is missing. The bag button shows the
closed-bag art in world and switches to the open-bag pressed art while the
player inventory is open.

The Traveler's Backpack icon (`btn_travelers_backpack`) is wired to a B-key
button when `mods/travelersbackpack*.jar` is present. The Fabric 26.3 mod uses
the default **B** key to open the backpack screen. `btn_keyboard` (from the
user's translucent_80 set) is the soft-keyboard button.

## Bedrock-style HUD layout (0.2.8)

Positions are fractions of the overlay width/height; sizes are fractions of
height. This follows FCL's default controller and the Bedrock touch HUD:
movement D-pad center (0.17W, 0.76H), keys 0.14H; jump (0.93W, 0.80H), 0.12H;
sneak (0.855W, 0.80H), 0.10H; attack/use (0.86W, 0.52H)/(0.93W, 0.58H), 0.10H;
bag (0.78W, 0.93H), 0.10H; keyboard/backpack/chat top-right at 0.82/0.89/0.96W,
0.07H, 0.10H.

- Tapping the Java hotbar strip selects the slot by sending number keys 1-9.
  The strip is computed from the real HUD hotbar (182x22 GUI px) and the
  `guiScale` reported by the probe.
- Opening `InventoryScreen` parks the cursor in the top-left corner (2%, 2%) so
  no slot is left highlighted. The park is skipped if a menu press is already
  active or the user has started touching the panel, so it cannot yank a freshly
  picked item. The park is a hover-only event: the bridge calls
  `MouseHandler.onMove` and `Screen.mouseMoved` without pressing a button.
  Every press/drag updates both before the screen handler. Menu drags follow
  `MenuGesture`'s own pointer index. A second finger inside the inventory panel
  takes over: the old press is cancelled before the new down, so a resting thumb
  cannot pin the cursor. Touches that start outside the panel are ignored.
- The keyboard button (`btn_keyboard`, the user-supplied button art) is always
  present in every state and only toggles the IME via
  `SDLActivity.showTextInput` / `sendMessage(3,0)`. It is not bound to chat;
  chat/sign screens still hide the other controls. CJK text reaches the game
  through `SDLInputConnection` while SDL text input is active.

## Touch HUD editor (0.3)

`设置 → 触控键位` opens a full-screen landscape editor. It is a direct-manipulation
canvas, not a form: tap selects (dashed ring), drag moves, and the bottom-right
handle or bottom size slider resizes. The editor draws a faux hotbar and grid,
snaps to the centre guides, clamps controls to the viewport, and keeps a fixed
bottom bar so the canvas does not jump when selection changes. `完成` saves,
`重置` restores defaults, and unsaved changes prompt on exit or scope switch.
`全局` edits `filesDir`, while `实例` edits the active instance's override.

Verified on the REDMI K80 (2400x1080 landscape):

- touch-only: launcher -> Play Fabric -> title -> Singleplayer -> world ->
  Play -> in-game;
- inventory button opens `InventoryScreen`;
- movement D-pad buttons send W/A/S/D (new in 0.2.6; device re-test pending);
- look drag rotates the camera (large frame diff);
- jump button reaches the game (input events logged).

Attack/use are wired but still need an in-world block break/place check.

## Next (M6)

- Verify attack/use in-world; tune look sensitivity and button hit areas.
- Layout editor (position/size/opacity JSON), controller presets.
- Performance HUD and pause/resume integration.

## Inventory touch extensions

The JEI switch is a single square thumb on a short horizontal rail. Track, glyphs
and labels are drawn separately. A tap animates the thumb for 160 ms; a thumb
drag follows the pointer and settles at the nearest detent. The selected mode
travels with each touch DOWN so the visual selection and ingredient query cannot
diverge after a screen revision. Hardware keys and mouse are not remapped.

The game bridge owns JEI ingredient and split-gesture classification. It allows
identified JEI controls outside the vanilla container without allowing a held
stack to be dropped into unchecked overlay space. The exact JEI package tested
for API shape is 31.14.0.72 on Minecraft 26.3 Fabric. The optional adapter probes
once per game class loader and does not make JEI a dependency. When the screen
changes, pending ingredient taps, split previews and old drag state are cleared;
the replacement screen receives only new touches.

Long press is restricted to ordinary player-storage slots, with an empty cursor.
After 500 ms the preview is quantised in distinct 1/16 steps, 120 ms per step.
Release uses standard Minecraft container PICKUP interactions; the slot and
cursor are rechecked before each follow-up. This is not a server-side atomic
transaction. A resync or menu switch stops the outstanding actions rather than
replaying them. Touch preview metadata is separately keyed by input revision so
a count change does not invalidate or cancel the active gesture.
