# Android 15 platform constraints

Status: reported (W0-E), 2026-11-28

## Conclusion

- 16 KB page support: NDK r28+/AGP 8.5.1+ produce aligned libraries; verify
  with `adb shell getconf PAGE_SIZE`, `llvm-objdump -p` (LOAD align ≥ 2**14),
  and `zipalign -c -P 16 -v 4 app.apk`.
- W^X: do not `execve` files in app home; do not map writable fd as PROT_EXEC.
  Put `libjvm.so` and all `.so` in `jniLibs`/`nativeLibraryDir`, not `/data/data`.
  JIT uses anonymous `execmem`, which appdomain is allowed to use.
- No game foreground-service type. A game running in a foreground Activity does
  not need FGS. Downloads should use `dataSync` (target 35: 6h/24h, `onTimeout`
  must `stopSelf`); `POST_NOTIFICATIONS` is required.
- `Surface` is Parcelable and can cross Binder, but the receiving process needs
  a JNIEnv to call `ANativeWindow_fromSurface`; lifecycle must stop rendering
  on `surfaceDestroyed`.
- Scoped storage is mandatory for target 30+; use app-specific dirs,
  MediaStore.Downloads or SAF. Do not request MANAGE_EXTERNAL_STORAGE.
- target 35 enforces edge-to-edge; handle insets for the SurfaceView/overlay.

## Evidence

- https://developer.android.com/guide/practices/page-sizes
- https://developer.android.com/about/versions/10/behavior-changes-10
- https://developer.android.com/develop/background-work/services/fgs/declare
- https://developer.android.com/reference/android/view/Surface

## Gaps

- No official JIT-code-cache guidance for 16 KB; verify on device.
- Play's 16 KB deadline page has had inconsistent dates; confirm in Play Console.
