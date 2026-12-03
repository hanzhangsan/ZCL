#!/usr/bin/env bash
# Remote Ubuntu build for OpenJDK 25 Android/JRE (G0 self-build).
# Intended for a small 2-core/2GB VM: downloads, configures, builds -j1.
set -euo pipefail

ROOT="${ROOT:-$HOME/zcl-openjdk}"
SRC="$ROOT/openjdk-mobile"
JDK="$ROOT/jdk-25"
NDK="$ROOT/android-ndk-r29"
OUT="$ROOT/out"
mkdir -p "$ROOT" "$OUT"

if [[ ! -x "$JDK/bin/javac" ]]; then
  echo "[jdk] downloading Microsoft OpenJDK 25"
  curl -L --retry 3 -o "$ROOT/jdk25.tar.gz" https://aka.ms/download-jdk/microsoft-jdk-25-linux-x64.tar.gz
  mkdir -p "$ROOT/jdk-extract"
  tar -xzf "$ROOT/jdk25.tar.gz" -C "$ROOT/jdk-extract" --strip-components=1
  mv "$ROOT/jdk-extract" "$JDK"
fi

if [[ ! -x "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ]]; then
  echo "[ndk] downloading NDK r29"
  curl -L --retry 3 -o "$ROOT/ndk.zip" https://dl.google.com/android/repository/android-ndk-r29-linux.zip
  unzip -q "$ROOT/ndk.zip" -d "$ROOT"
fi

# Pin to the last openjdk/mobile commit that carries JDK 25 sources. The
# branch head has moved on to JDK 26/27/28, which cannot be built with a
# JDK 25 boot JDK and would not match the Minecraft 26.3 runtime target.
MOBILE_COMMIT="${MOBILE_COMMIT:-26bfb5d5a4e8c0c8579a59f64579b32ad89aac57}"

if [[ ! -f "$SRC/configure" ]]; then
  echo "[src] cloning openjdk/mobile"
  git clone --depth 1 https://github.com/openjdk/mobile.git "$SRC"
fi

if ! git -C "$SRC" cat-file -e "$MOBILE_COMMIT^{commit}" 2>/dev/null; then
  echo "[src] fetching pinned commit $MOBILE_COMMIT"
  git -C "$SRC" fetch --depth 1 origin "$MOBILE_COMMIT"
fi
git -C "$SRC" checkout -q "$MOBILE_COMMIT"
echo "[src] openjdk/mobile at $MOBILE_COMMIT"

TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
export ANDROID_NDK_HOME="$NDK"
export OPENJDK_BOOT_JDK="$JDK"
export OPENJDK_SRC="$SRC"
export OUT="$OUT"

cd "$SRC"
if [[ ! -f build/linux-aarch64-server-release/spec.gmk ]]; then
  bash configure \
    --openjdk-target=aarch64-linux-android \
    --with-toolchain-type=clang \
    --with-toolchain-path="$TOOLCHAIN/bin" \
    --with-sysroot="$TOOLCHAIN/sysroot" \
    --with-boot-jdk="$JDK" \
    --with-jvm-variants=server \
    --enable-headless-only \
    --with-native-debug-symbols=none \
    --enable-compatible-cds-alignment \
    --disable-warnings-as-errors \
    --disable-precompiled-headers \
    --with-extra-cflags="-DANDROID -D__ANDROID__=1 -DLE_STANDALONE" \
    --with-extra-cxxflags="-DANDROID -D__ANDROID__=1 -DLE_STANDALONE"
fi

make -j1 static-libs-image

BUILD_DIR="$(find build -maxdepth 1 -type d -name '*android*' | head -n 1)"
if [[ -z "$BUILD_DIR" ]]; then
  echo "no build dir" >&2
  exit 3
fi
JVM_SO="$(find "$BUILD_DIR" -path '*/lib/server/libjvm.so' | head -n 1)"
MODULES="$(find "$BUILD_DIR" -path '*/lib/modules' | head -n 1)"
if [[ -z "$JVM_SO" || -z "$MODULES" ]]; then
  echo "missing libjvm.so or modules under $BUILD_DIR" >&2
  exit 4
fi

rm -rf "$OUT/jre25"
mkdir -p "$OUT/jre25/lib/server"
cp "$JVM_SO" "$OUT/jre25/lib/server/libjvm.so"
cp "$MODULES" "$OUT/jre25/lib/modules"
find "$BUILD_DIR" -path '*/lib/*.so' -maxdepth 7 -exec cp {} "$OUT/jre25/lib/" \;
find "$BUILD_DIR" -path '*/lib/tzdb.dat' -exec cp {} "$OUT/jre25/lib/" \;
if [[ -d "$BUILD_DIR/images/jre/conf" ]]; then
  cp -R "$BUILD_DIR/images/jre/conf" "$OUT/jre25/conf"
fi
if [[ -f "$BUILD_DIR/images/jre/release" ]]; then
  cp "$BUILD_DIR/images/jre/release" "$OUT/jre25/release"
fi

tar -C "$OUT" -czf "$OUT/jre25-aarch64-android.tar.gz" jre25
du -sh "$OUT/jre25" "$OUT/jre25-aarch64-android.tar.gz"
echo "DONE $OUT/jre25-aarch64-android.tar.gz"
