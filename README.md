# ZCL — Minecraft Java 26.3 Android Client

Clean-room Android client for **Minecraft Java Edition 26.3 + Fabric**, targeting
**Snapdragon 8 Gen 3 / Adreno 750 / Android 15**.

- Runtime: ARM64 **OpenJDK 25** (HotSpot/JIT), not ART/emulator. Bootstrap JRE today; the self-built `openjdk/mobile` JRE is tracked as a G0 caveat.
- Renderer: native **Vulkan 1.3** (Adreno 750 stock first, Turnip optional).
- Window/input: **SDL3 / lwjgl-sdl 3.4.3** (26.3 no longer uses GLFW), with a TextureView surface injection for correct phone landscape.
- UI: original **Ore UI-inspired** design system (no Bedrock assets/fonts/code).
- Distribution: small private beta only; the APK does not bundle Minecraft assets.

Goal spec: `docs/goal.md`  
Current gate: **G3 passed** (Fabric + Sodium, 30 min soak)  
Next gate: **G4 — Ore UI polish + overlay + beta packaging**

## Status

| Gate | Scope | Status |
|---|---|---|
| G0 | OpenJDK 25 aarch64 build + `JNI_CreateJavaVM` + 30 min soak | **device PASS** (bootstrap JRE); self-built JRE still open |
| G1 | LWJGL/SDL3 natives + SDLActivity + Vulkan surface | **device PASS** (Vulkan clear); overlay/lifecycle covered by M6 |
| G2 | Minecraft 26.3 vanilla reaches world with Vulkan | **PASS** (Lenovo TB321FU + REDMI K80, 30 min soak) |
| G3 | Fabric + Sodium | **PASS** (loader 0.20.1 / API 0.167.0 / Sodium 0.9.3, 30 min soak) |
| G4 | Ore UI + overlay + beta | **in progress**: 8-page shell, touch controls, landscape fix; signing/compliance/perf acceptance pending |

## Quick start

```powershell
# 1. Extract toolchain (after downloads finish)
powershell -ExecutionPolicy Bypass -File .\scripts\setup-toolchain.ps1

# 2. Load environment into the current shell
. .\scripts\env.ps1

# 3. Check the device and write docs/device-baseline.md
powershell -ExecutionPolicy Bypass -File .\scripts\check-device.ps1

# 4. Build the Compose app (debug)
. .\scripts\env.ps1
gradle :app:assembleDebug
```

The standalone G0 proof APK is built without Gradle:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\build-g0-apk.ps1
```

On a connected device:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\run-g1.ps1
```

## Layout

```
app/            Compose launcher UI
core/           auth, instances, downloads, mods, settings
runtime/        OpenJDK 25 build scripts + JRE packaging
lwjgl/          LWJGL 3.4.3 Android natives
sdl-backend/    SDL3 build, SDLActivity glue, surface/input
gamehost/       JNI JVM loader, GameActivity, Intent bridge
docs/           goal, ADRs, device baseline, research notes
scripts/        toolchain, device checks, acceptance
```

## Clean-room rules

- Do not copy, translate, or modify MojoLauncher/PojavLauncher/Amethyst code.
- Public docs/issues/logs may be used as behavioral references; record them in
  `docs/cleanroom-log.md`.
- Do not bundle Minecraft jars/assets or Bedrock Ore UI assets.
- Upstream dependencies (OpenJDK, LWJGL, SDL3, Mesa, OpenAL) are allowed under
  their licenses; keep notices and source availability.

## Licensing

OpenJDK is GPLv2+CE; LWJGL BSD-3; SDL3 Zlib; OpenAL LGPL; Sodium is PolyForm
Shield 1.0.0 and must be downloaded by the user from the official source, not
preloaded or mirrored. See `docs/goal.md` §13.
