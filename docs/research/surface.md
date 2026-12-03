# SDL3 / Android surface / Vulkan

Status: reported (W0-C + follow-ups), 2026-11-28

## Conclusion

- Stock SDL3 Android video is a JNI shim around `org.libsdl.app.SDLActivity`.
  The Java side owns the SurfaceView, SDL thread and lifecycle.
- `SDL_Init(VIDEO)` may succeed in a Service, but the display is 0×0 and the
  first `SDL_CreateWindow` fails because `mActivityClass` is null.
- `SDL_CreateWindowFrom` is not implemented on Android; there is no
  `SDL_PROP_WINDOW_CREATE_ANDROID_*`. `SDL_PROP_WINDOW_ANDROID_WINDOW_POINTER`
  is a read-only output.
- Therefore the JVM must run in the same process as SDLActivity for stock SDL3.
- Raw Vulkan: `SDL_Vulkan_CreateSurface` uses the SDL-owned ANativeWindow and
  calls `vkCreateAndroidSurfaceKHR`; extension list is
  `VK_KHR_surface` + `VK_KHR_android_surface`.
- Pre-rotation: use `preTransform = capabilities.currentTransform`, natural
  orientation extent, rotate MVP. Handle OUT_OF_DATE/SUBOPTIMAL/SURFACE_LOST.
- Public 26.3 Android logs show `Created window using SDL video driver: android`,
  so the stock path has been observed working in other launchers.

## Evidence

- `src/video/android/SDL_androidvideo.c` — no CreateWindowFrom
- `src/core/android/SDL_android.c` — `mActivityClass`, `getNativeSurface`
- `src/video/android/SDL_androidvulkan.c` — surface creation
- https://developer.android.com/games/optimize/vulkan-prerotation

## Gaps

- No vanilla 26.3 decompile confirming the exact SDL call list.
- Overlay-in-SDLActivity layout still needs a spike.
