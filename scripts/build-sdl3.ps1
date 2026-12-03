# Build SDL3 for Android arm64 (G1 prerequisite).
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-sdl3.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$sdl = if ($env:ZCL_SDL_SRC) { $env:ZCL_SDL_SRC } else { Join-Path $env:ZCL_TOOLCHAIN 'SDL' }
if (-not (Test-Path (Join-Path $sdl 'CMakeLists.txt'))) {
    throw "SDL3 source not found at $sdl (clone release-3.4.20 or set ZCL_SDL_SRC)"
}

$build = Join-Path $root 'build\sdl3'
$cmake = Join-Path $env:ANDROID_HOME 'cmake\3.22.1\bin\cmake.exe'
$ninja = Join-Path $env:ANDROID_HOME 'cmake\3.22.1\bin\ninja.exe'
$toolchain = Join-Path $env:ANDROID_NDK_HOME 'build\cmake\android.toolchain.cmake'

& $cmake -S $sdl -B $build -G Ninja `
    "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$toolchain" `
    -DANDROID_ABI=arm64-v8a `
    -DANDROID_PLATFORM=32 `
    -DCMAKE_BUILD_TYPE=Release `
    -DSDL_SHARED=ON `
    -DSDL_STATIC=OFF `
    -DSDL_TEST=OFF `
    -DSDL_TESTS=OFF `
    -DSDL_EXAMPLES=OFF
if ($LASTEXITCODE -ne 0) { throw "SDL3 configure failed" }

& $cmake --build $build --config Release --target SDL3-shared
if ($LASTEXITCODE -ne 0) { throw "SDL3 build failed" }

$so = Get-ChildItem $build -Recurse -Filter 'libSDL3.so' | Select-Object -First 1
if (-not $so) { throw "libSDL3.so not found under $build" }

$jni = Join-Path $root 'app\src\main\jniLibs\arm64-v8a'
New-Item -ItemType Directory -Force -Path $jni | Out-Null
Copy-Item $so.FullName (Join-Path $jni 'libSDL3.so') -Force

$prebuilt = Join-Path $root 'sdl-backend\prebuilt\arm64-v8a'
New-Item -ItemType Directory -Force -Path $prebuilt | Out-Null
Copy-Item $so.FullName (Join-Path $prebuilt 'libSDL3.so') -Force

$readelf = Join-Path $env:ANDROID_NDK_HOME 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
Write-Host "SDL3: $($so.FullName) ($([math]::Round($so.Length / 1MB, 1)) MB)"
& $readelf -l $so.FullName | Select-String -Pattern 'LOAD'
