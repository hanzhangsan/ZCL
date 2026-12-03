# OpenJDK 25 on Android/arm64

Status: reported (W0-A), 2026-11-28

## Conclusion

- OpenJDK 25 does **not** officially support `aarch64-linux-android`; the
  supported `linux-aarch64` is glibc. Android is a separate Mobile port.
- The realistic path is `openjdk/mobile`, target `aarch64-linux-android`,
  API 32+, NDK r29, plus ~30+ bionic patches. Termux's `openjdk-25` package has
  the most complete patch set (36 patches).
- `JNI_CreateJavaVM` from an Android app process is feasible, but HotSpot and
  ART both install signal handlers. Use `-Xrs` and isolate the game in a
  separate `:game` process; this reduces but does not eliminate the risk.
- 16 KB: NDK r28+ defaults to 16 KB alignment; CDS needs
  `--enable-compatible-cds-alignment` or `-Xshare:off`.
- A stripped java.base-only JRE is roughly 15–30 MB (estimate; must measure).

## Evidence

- https://openjdk.org/groups/build/doc/building.html
- https://github.com/openjdk/mobile
- https://github.com/termux/termux-packages/tree/master/packages/openjdk-25
- https://bugs.openjdk.org/browse/JDK-8331942
- https://developer.android.com/guide/practices/page-sizes

## Gaps

- No public HotSpot-on-16KB real-device soak report.
- JRE arm64 size is extrapolated from x86_64 jlink data.
