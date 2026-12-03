# Build FreeType for Minecraft's LWJGL bindings using the Android arm64 NDK.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$version = '2.15.0'
$sha256 = '93CD47EB719C325107F2D3CF087D06299E944C3B48A40B55537302304DEA1DD5'
$downloads = Join-Path $env:ZCL_TOOLCHAIN 'downloads'
$archive = Join-Path $downloads "freetype-$version.tar.xz"
New-Item -ItemType Directory -Force -Path $downloads | Out-Null
if (!(Test-Path -LiteralPath $archive)) {
    $partial = "$archive.part"
    & curl.exe -fsSL --retry 2 "https://download.savannah.gnu.org/releases/freetype/freetype-$version.tar.xz" -o $partial
    if ($LASTEXITCODE -ne 0 -or (Get-FileHash -Algorithm SHA256 -LiteralPath $partial).Hash -ne $sha256) {
        throw 'FreeType source download failed verification'
    }
    Move-Item -LiteralPath $partial -Destination $archive -Force
}
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $archive).Hash -ne $sha256) {
    throw "FreeType source archive has the wrong SHA-256: $archive"
}

$source = Join-Path $env:ZCL_TOOLCHAIN "freetype-$version"
if (!(Test-Path -LiteralPath (Join-Path $source 'CMakeLists.txt'))) {
    & tar.exe -xf $archive -C $env:ZCL_TOOLCHAIN
    if ($LASTEXITCODE -ne 0) { throw 'Could not extract FreeType' }
}
$cmakeDir = Join-Path $env:ANDROID_HOME 'cmake/3.22.1/bin'
$cmake = Join-Path $cmakeDir 'cmake.exe'
$ninja = Join-Path $cmakeDir 'ninja.exe'
$toolchain = Join-Path $env:ANDROID_NDK_HOME 'build/cmake/android.toolchain.cmake'
$build = Join-Path $env:ZCL_ROOT 'build/freetype-android'
& $cmake -S $source -B $build -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" "-DCMAKE_TOOLCHAIN_FILE=$toolchain" '-DANDROID_ABI=arm64-v8a' '-DANDROID_PLATFORM=android-32' '-DCMAKE_BUILD_TYPE=Release' '-DBUILD_SHARED_LIBS=ON' '-DFT_DISABLE_BZIP2=ON' '-DFT_DISABLE_PNG=ON' '-DFT_DISABLE_HARFBUZZ=ON' '-DFT_DISABLE_BROTLI=ON' '-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384'
if ($LASTEXITCODE -ne 0) { throw 'FreeType CMake configure failed' }
& $cmake --build $build --parallel
if ($LASTEXITCODE -ne 0) { throw 'FreeType build failed' }
$jni = Join-Path $env:ZCL_ROOT 'app/src/main/jniLibs/arm64-v8a'
New-Item -ItemType Directory -Force -Path $jni | Out-Null
Copy-Item -LiteralPath (Join-Path $build 'libfreetype.so') -Destination (Join-Path $jni 'libfreetype.so') -Force
