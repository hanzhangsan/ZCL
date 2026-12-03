# LWJGL 3.4.3 / lwjgl-sdl on Android

Status: reported + locally verified manifest (W0-B), 2026-11-28

## Conclusion

- LWJGL 3.4.x has no official Android platform. The old `android` branch is
  from 2017 (3.1 era) and is not usable.
- 26.3 uses `lwjgl-sdl:3.4.3`, not GLFW. Manifest verified via piston-meta:
  modules include `lwjgl`, `sdl`, `openal`, `opengl`, `stb`, `vulkan`, `vma`,
  `shaderc`, `spvc`, `freetype`, `jemalloc`.
- `lwjgl-vulkan` has no native .so; it is Java bindings over system
  `libvulkan.so`.
- `lwjgl-sdl` is pure Java function-pointer bindings. Its natives jar contains
  only `libSDL3.so`; there is no `liblwjgl_sdl.so`.
- Need Android builds of `liblwjgl.so`, `libSDL3.so`, `liblwjgl_vma.so`,
  `libshaderc.so`, `libspirv-cross.so`, `libfreetype.so`, `libopenal.so`,
  `liblwjgl_stb.so`; jemalloc may be skippable if unused.
- NDK r28+, CMake, 16 KB alignment. `liblwjgl.so` may need libffi/liblog.

## Evidence

- https://github.com/LWJGL/lwjgl3
- `https://piston-meta.mojang.com/v1/packages/daeed026145a189ff7234dcd8ed5b916dc18fa9b/26.3.json`
- Maven `lwjgl-sdl-3.4.3-natives-linux.jar`: only `libSDL3.so`
- LWJGL `SDL.java`: `Library.loadNative(..., "SDL3", true)`

## Gaps

- No official Android build support; we must add our own platform config.
- `liblwjgl.so` dependency set under NDK clang still needs verification.
