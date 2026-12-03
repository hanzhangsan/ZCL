# Runtime build (G0)

Status: **scaffold, not yet executed.** The Windows host cannot run the
OpenJDK cross-build; this directory is intended for Ubuntu/WSL2 or GitHub
Actions. The current APK uses a bootstrap JRE only to validate the Android/JNI
path.

## Target

- `openjdk/mobile` (JDK 25 source)
- `aarch64-linux-android`
- API 32+, NDK r29
- `--with-jvm-variants=server` (JIT, not Zero)
- headless, 16 KB compatible
- minimal JRE bundled in the APK

## Build

```bash
export ANDROID_NDK_HOME=/path/to/android-ndk-r29
export OPENJDK_BOOT_JDK=/path/to/jdk-25
export OPENJDK_SRC=/path/to/openjdk-mobile
bash runtime/build-openjdk25.sh
```

The script is deliberately conservative: it stops on configure/make failure and
prints the output directory. The first run in CI is the evidence gate.

## Why not on Windows

OpenJDK's build system expects a Unix toolchain (autoconf/make/bash) and
cross-compiles against the NDK sysroot. MSYS2 is possible but unsupported and
fragile; use Ubuntu or the GitHub Actions workflow.

## Outputs

```
runtime/out/jre25/
  lib/server/libjvm.so
  lib/modules
  lib/tzdb.dat
  conf/
  release
```

Copy `lib/*.so` and `lib/server/*.so` to `app/src/main/jniLibs/arm64-v8a/`,
and package `modules/conf/release` as `assets/jre25.zip` (see
`scripts/stage-jre.ps1` for the expected layout).
