#!/usr/bin/env bash
# Build a minimal OpenJDK 25 JRE for aarch64-linux-android.
# Run on Linux (Ubuntu 22.04/24.04) or in GitHub Actions.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="${OPENJDK_SRC:-$ROOT/.toolchain/openjdk-mobile}"
NDK="${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to NDK r29}"
BOOT_JDK="${OPENJDK_BOOT_JDK:?set OPENJDK_BOOT_JDK to JDK 25}"
API="${ANDROID_API:-32}"
OUT="${OUT:-$ROOT/runtime/out}"

HOST_TAG="linux-x86_64"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG"
SYSROOT="$TOOLCHAIN/sysroot"

if [[ ! -d "$SRC" ]]; then
  echo "missing OpenJDK source: $SRC" >&2
  exit 2
fi
if [[ ! -x "$TOOLCHAIN/bin/clang" ]]; then
  echo "missing NDK clang: $TOOLCHAIN/bin/clang" >&2
  exit 2
fi
if [[ ! -x "$BOOT_JDK/bin/javac" ]]; then
  echo "missing boot JDK: $BOOT_JDK" >&2
  exit 2
fi

cd "$SRC"

# The mobile port maps aarch64-linux-android to the bionic target. API 32+ is
# required for thr_current; lower API levels need additional patches.
bash configure \
  --openjdk-target=aarch64-linux-android \
  --with-toolchain-type=clang \
  --with-toolchain-path="$TOOLCHAIN/bin" \
  --with-sysroot="$SYSROOT" \
  --with-boot-jdk="$BOOT_JDK" \
  --with-jvm-variants=server \
  --enable-headless-only \
  --enable-compatible-cds-alignment \
  --disable-warnings-as-errors \
  --disable-precompiled-headers \
  --with-extra-cflags="-DANDROID -D__ANDROID__=1 -DLE_STANDALONE -DANDROID_API=$API" \
  --with-extra-cxxflags="-DANDROID -D__ANDROID__=1 -DLE_STANDALONE -DANDROID_API=$API"

# JIT server VM + modules. static-libs-image is the mobile-port target; if the
# source tree exposes jre-image instead, use that and keep the packaging step.
make static-libs-image

BUILD_DIR="$(find build -maxdepth 1 -type d -name '*android*' | head -n 1)"
if [[ -z "$BUILD_DIR" ]]; then
  echo "could not locate build directory" >&2
  exit 3
fi

JVM_SO="$(find "$BUILD_DIR" -path '*/lib/server/libjvm.so' | head -n 1)"
MODULES="$(find "$BUILD_DIR" -path '*/lib/modules' | head -n 1)"
if [[ -z "$JVM_SO" || -z "$MODULES" ]]; then
  echo "build finished but libjvm.so/modules not found under $BUILD_DIR" >&2
  exit 4
fi

rm -rf "$OUT/jre25"
mkdir -p "$OUT/jre25/lib/server"
cp "$JVM_SO" "$OUT/jre25/lib/server/libjvm.so"
cp "$MODULES" "$OUT/jre25/lib/modules"
find "$BUILD_DIR" -path '*/lib/*.so' -maxdepth 6 -exec cp {} "$OUT/jre25/lib/" \;
find "$BUILD_DIR" -path '*/lib/tzdb.dat' -exec cp {} "$OUT/jre25/lib/" \;
if [[ -d "$BUILD_DIR/images/jre/conf" ]]; then
  cp -R "$BUILD_DIR/images/jre/conf" "$OUT/jre25/conf"
fi
if [[ -f "$BUILD_DIR/images/jre/release" ]]; then
  cp "$BUILD_DIR/images/jre/release" "$OUT/jre25/release"
fi

echo "JRE written to $OUT/jre25"
du -sh "$OUT/jre25"
