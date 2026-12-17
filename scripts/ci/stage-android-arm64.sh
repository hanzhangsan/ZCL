#!/usr/bin/env bash
# Run from the repository root on the GitHub Linux runner.
set -euo pipefail

# Cross-build FreeType and SDL3 for Android ARM64
work="$RUNNER_TEMP/zcl-deps"
jni="$GITHUB_WORKSPACE/app/src/main/jniLibs/arm64-v8a"
cmake="$ANDROID_HOME/cmake/3.22.1/bin/cmake"
ninja="$ANDROID_HOME/cmake/3.22.1/bin/ninja"
ndk="$ANDROID_HOME/ndk/29.0.14206865"
mkdir -p "$work" "$jni"
(
cd "$work"
ft_verified=false
for url in \
  https://download.savannah.gnu.org/releases/freetype/freetype-2.15.0.tar.xz \
  https://download-mirror.savannah.gnu.org/releases/freetype/freetype-2.15.0.tar.xz \
  https://downloads.sourceforge.net/project/freetype/freetype2/2.15.0/freetype-2.15.0.tar.xz \
  https://distfiles.macports.org/freetype/freetype-2.15.0.tar.xz; do
  if curl --proto '=https' --proto-redir '=https' --connect-timeout 12 --max-time 90 -fSL -o freetype.tar.xz "$url" &&
     echo '93cd47eb719c325107f2d3cf087d06299e944c3b48a40b55537302304dea1dd5  freetype.tar.xz' | sha256sum -c -; then
    ft_verified=true
    break
  fi
done
if [[ "$ft_verified" != true ]]; then
  echo 'No mirror returned the pinned FreeType archive' >&2
  exit 1
fi
mkdir freetype
tar -xf freetype.tar.xz --strip-components=1 -C freetype
git clone --filter=blob:none --depth 1 --branch release-3.4.20 https://github.com/libsdl-org/SDL.git sdl
test "$(git -C sdl rev-parse HEAD)" = f00dc919ca35b9756316e86c4777392de442f9b2
args=(-G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=32 -DCMAKE_BUILD_TYPE=Release -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384)
"$cmake" -S freetype -B ft-build "${args[@]}" -DBUILD_SHARED_LIBS=ON -DFT_DISABLE_BZIP2=ON -DFT_DISABLE_PNG=ON -DFT_DISABLE_HARFBUZZ=ON -DFT_DISABLE_BROTLI=ON -DFT_DISABLE_ZLIB=ON
"$cmake" --build ft-build --parallel 4
install -m 0644 ft-build/libfreetype.so "$jni/libfreetype.so"
"$cmake" -S sdl -B sdl-build "${args[@]}" -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TESTS=OFF -DSDL_TEST_LIBRARY=OFF -DSDL_EXAMPLES=OFF
"$cmake" --build sdl-build --target SDL3-shared --parallel 4
install -m 0644 sdl-build/libSDL3.so "$jni/libSDL3.so"

)

# Run source checks before fetching binary runtime archives. Packaging below still
# requires every pinned dependency and the independent APK verifier.
if [[ "${GITHUB_EVENT_NAME:-}" == push ]]; then
  gradle --no-daemon --continue --stacktrace "-Porg.gradle.java.installations.paths=$JAVA_HOME,$ZCL_CI_JDK25" :app:testInput :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin
fi

# Stage checksum-pinned ARM64 runtime candidates
work="$RUNNER_TEMP/zcl-runtime"
jni="$GITHUB_WORKSPACE/app/src/main/jniLibs/arm64-v8a"
assets="$GITHUB_WORKSPACE/app/src/main/assets"
mkdir -p "$work/jre" "$jni" "$assets/licenses/cloud-debug"
(
cd "$work"
# Pin the ZCL distribution built from the verified JRE 25 fc3a96bb... and
# r5 12e39c61... archives. Both upstream release URLs are mutable or unavailable.
# Extract only the original runtime allowlist; rebuild all app and bridge code.
curl -fSL --retry 3 -o runtime-source.apk https://github.com/hanzhangsan/ZCL/releases/download/v0.3.0-debug-ci.47051733834/ZCL-v0.3.0-debug-arm64-v8a.apk
echo '5cf64964be1a083c587c5335f08afd7443bfb0adf6f77c366d6a48ee4963f8bc  runtime-source.apk' | sha256sum -c -
unzip -p runtime-source.apk assets/jre25.zip > "$assets/jre25.zip"
unzip -tq "$assets/jre25.zip"
unzip -p "$assets/jre25.zip" lib/security/cacerts > jre/cacerts
unzip -p "$assets/jre25.zip" lib/modules > jre/modules
test -s jre/cacerts
test -s jre/modules
for name in java net nio zip jimage verify jsig jli syslookup tinyiconv extnet rmi management management_ext management_agent instrument jdwp dt_socket j2gss jaas j2pkcs11 sctp prefs jvm lwjgl lwjgl_opengl lwjgl_stb shaderc spirv-cross openal jemalloc; do
  unzip -p runtime-source.apk "lib/arm64-v8a/lib$name.so" > "$jni/lib$name.so"
  test -s "$jni/lib$name.so"
done
unzip -j -o runtime-source.apk 'assets/licenses/cloud-debug/*.txt' -d "$assets/licenses/cloud-debug"
cat > "$assets/licenses/cloud-debug/runtime-sources.txt" <<'SOURCES'
Android OpenJDK 25 (GPLv2 with Classpath Exception), bootstrap distribution:
https://github.com/openjdk/jdk25u/tree/1775ea114f649f0314e4e43eb6c802ff16dfab7c
https://github.com/MojoLauncher/android-openjdk-build-17-25/tree/1e90171cce3eca93c14c6ec59811bd88a9792f34
Pinned ZCL redistribution of native dependencies (upstream r5); license notices included:
https://github.com/hanzhangsan/ZCL/releases/tag/v0.3.0-debug-ci.47051733834
https://github.com/Aotium/BuildNatives4Android/tree/9b2d32ba232f427c659800f7ae6edf2d039712fe
Rebuilt LWJGL VMA (BSD 3-Clause) uses this upstream source and the ZCL workflow patch:
https://github.com/LWJGL/lwjgl3/tree/30fac9b95f99cda97312232be25ba55297bf9951
SDL3 3.4.20 (zlib): https://github.com/libsdl-org/SDL/tree/f00dc919ca35b9756316e86c4777392de442f9b2
FreeType 2.15.0: https://download.savannah.gnu.org/releases/freetype/
SOURCES

)

# Rebuild LWJGL VMA with ZCL's Android Vulkan dispatch
dir="$RUNNER_TEMP/zcl-lwjgl3"
ndk="$ANDROID_HOME/ndk/29.0.14206865"
llvm="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
git clone --filter=blob:none --depth 1 --branch 3.4.3 https://github.com/LWJGL/lwjgl3.git "$dir"
test "$(git -C "$dir" rev-parse HEAD)" = 30fac9b95f99cda97312232be25ba55297bf9951
lw="$dir/modules/lwjgl"
vma="$lw/vma/src/generated/c/org_lwjgl_util_vma_Vma.cpp"
grep -qx '#define VMA_STATIC_VULKAN_FUNCTIONS 0' "$vma"
sed -i 's/^#define VMA_STATIC_VULKAN_FUNCTIONS 0$/#define VMA_STATIC_VULKAN_FUNCTIONS 1/' "$vma"
"$llvm/clang++" --target=aarch64-linux-android32 -std=c++17 -shared -fPIC -O2 -DNDEBUG \
  -DLWJGL_LINUX -DLWJGL_arm64 -Wl,-z,max-page-size=16384 -Wl,-soname,liblwjgl_vma.so \
  -I"$lw/core/src/main/c" -I"$lw/core/src/main/c/linux" \
  -I"$lw/vma/src/main/c" -I"$lw/vma/src/generated/c" \
  -o app/src/main/jniLibs/arm64-v8a/liblwjgl_vma.so \
  "$lw/vma/src/generated/c/org_lwjgl_util_vma_LibVma.cpp" "$vma" -lvulkan
"$llvm/llvm-readelf" -d app/src/main/jniLibs/arm64-v8a/liblwjgl_vma.so | grep 'libvulkan.so'
