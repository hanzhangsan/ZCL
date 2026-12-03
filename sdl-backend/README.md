# SDL3 Android backend

Minecraft 26.3 uses `lwjgl-sdl` (SDL3) for window, input and Vulkan surface.
`lwjgl-sdl` is pure Java; the only native it needs is `libSDL3.so`.

## Build

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\build-sdl3.ps1
```

The script clones nothing; set `ZCL_SDL_SRC` or use the default
`.toolchain/SDL` (release-3.4.20). It builds `libSDL3.so` for `arm64-v8a`,
API 32, and copies it to `app/src/main/jniLibs/arm64-v8a/`.

## G1 integration

1. Build SDL3 and verify 16 KB `LOAD` alignment.
2. Vendor the Zlib-licensed Java glue from SDL's `android-project`
   (`org.libsdl.app.SDLActivity`, `SDLSurface`, input/audio classes).
3. Create `GameActivity extends SDLActivity` in the `:game` process.
4. Add a `FrameLayout` overlay for Compose touch controls.
5. Create the Vulkan surface with `SDL_Vulkan_CreateSurface`; set
   `preTransform = currentTransform`.

## Why not GLFW

26.3's manifest has `lwjgl-sdl:3.4.3` and no `lwjgl-glfw`. The official 26.3
notes say window/input moved to SDL3. A GLFW shim would be dead code.
