# Build the G2 bootstrap libjemalloc ABI shim for arm64 Android.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-jemalloc-shim.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$ndk = $env:ANDROID_NDK_HOME
$clang = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
$src = Join-Path $root 'native\jemalloc-shim\jemalloc_shim.c'
$out = Join-Path $root 'build\jemalloc'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$so = Join-Path $out 'libjemalloc.so'

& $clang --target=aarch64-linux-android32 -shared -fPIC -O2 -o $so $src -llog
if ($LASTEXITCODE -ne 0) { throw "jemalloc shim build failed" }

$jni = Join-Path $root 'app\src\main\jniLibs\arm64-v8a'
New-Item -ItemType Directory -Force -Path $jni | Out-Null
Copy-Item $so (Join-Path $jni 'libjemalloc.so') -Force

$readelf = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
& $readelf --dyn-syms $so | Select-String -Pattern 'je_malloc$|je_free$|je_mallctl' | Select-Object -First 10
Get-Item $so | Select-Object Length
