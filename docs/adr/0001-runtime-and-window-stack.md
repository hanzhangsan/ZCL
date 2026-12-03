# ADR 0001 — Runtime and window stack

- Status: accepted
- Date: 2026-11-28
- Supersedes: earlier GLFW-shim plan

## Context

Minecraft Java 26.3 requires Java 25. Its official version manifest
(`piston-meta .../26.3.json`) lists `org.lwjgl:lwjgl-sdl:3.4.3` and does **not**
list `lwjgl-glfw`. The official 26.3 notes say window/input moved to SDL3.
`lwjgl-sdl` is a pure Java binding: its natives jar contains only
`libSDL3.so`, and `SDL.getLibrary()` dlopens it. SDL3's Android backend is a
JNI shim around `org.libsdl.app.SDLActivity`, which owns the SurfaceView and
lifecycle. Stock SDL3 has no `SDL_CreateWindowFrom` on Android and cannot
inject an external `ANativeWindow`.

The device target is Snapdragon 8 Gen 3 / Adreno 750 / Android 15. Public
capability data shows Vulkan 1.3.128 with dynamic rendering, synchronization2,
timeline semaphores and push descriptors.

## Decision

1. Build OpenJDK 25 for `aarch64-linux-android` from `openjdk/mobile` with JIT,
   API 32+, 16 KB alignment, and a minimal JRE bundled in the APK.
2. Use **stock SDL3** built for Android, not a GLFW shim.
3. Put the JVM and SDLActivity in the same `:game` process, hosted by a
   `GameActivity`; the launcher is a separate process.
4. Pass `-Xrs` to HotSpot so ART keeps its signal handlers. This does not
   eliminate ART/HotSpot coexistence; it must be validated by a 30-minute soak.
5. Do pre-rotation ourselves for raw Vulkan: `preTransform =
   currentTransform`, natural-orientation extent, rotate the MVP.
6. If stock SDL3 cannot host our overlay/lifecycle, patch SDL3's Zlib-licensed
   Android glue or add an external-window path; a full `libSDL3.so` shim is a
   last resort.

## Consequences

- No GLFW compatibility layer is needed for 26.3.
- `lwjgl-sdl` needs no Android JNI build; `libSDL3.so` is the critical native.
- The overlay must be inserted into SDLActivity's view hierarchy or drawn in a
  separate window.
- The JVM cannot run in a pure Service without Activity; the Service/AIDL
  Surface path is fallback-only.
- 26.2 and earlier used GLFW; they are out of scope.

## Evidence

- `piston-meta` 26.3 manifest: `lwjgl-sdl:3.4.3`, no `lwjgl-glfw`.
- LWJGL `SDL.java`: `Library.loadNative(..., "SDL3", true)`.
- Maven `lwjgl-sdl-3.4.3-natives-linux.jar`: only `libSDL3.so`.
- SDL `src/video/android/SDL_androidvideo.c`: no `CreateWindowFrom`.
- Public 26.3 Android logs: `Created window using SDL video driver: android`.
