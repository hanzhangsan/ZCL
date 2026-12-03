# Rebuild liblwjgl_vma.so for Android arm64.
# The generated LWJGL VMA wrapper hardcodes VMA_STATIC_VULKAN_FUNCTIONS 0 and
# VMA_DYNAMIC_VULKAN_FUNCTIONS 0; with the Android Vulkan loader this trips
# VMA's vkGetPhysicalDeviceProperties2KHR assertion. Patch it to static dispatch
# and compile with NDEBUG so VMA assertions are compiled out in release.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-lwjgl-vma.ps1
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$ndk = $env:ANDROID_NDK_HOME
$clangxx = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang++.exe'
$lw = Join-Path $env:ZCL_TOOLCHAIN 'lwjgl3-src\modules\lwjgl'
$out = Join-Path $root 'build\lwjgl'
New-Item -ItemType Directory -Force -Path $out | Out-Null

$vmaCpp = Join-Path $lw 'vma\src\generated\c\org_lwjgl_util_vma_Vma.cpp'
if (-not (Test-Path $vmaCpp)) { throw "missing $vmaCpp (fetch lwjgl3 sources first)" }

$text = Get-Content $vmaCpp -Raw
if ($text -match '#define VMA_STATIC_VULKAN_FUNCTIONS 0') {
    $text = $text -replace '#define VMA_STATIC_VULKAN_FUNCTIONS 0', '#define VMA_STATIC_VULKAN_FUNCTIONS 1'
    [IO.File]::WriteAllText($vmaCpp, $text, [Text.Encoding]::UTF8)
    Write-Host '[vma] patched VMA_STATIC_VULKAN_FUNCTIONS -> 1'
}

$so = Join-Path $out 'liblwjgl_vma.so'
& $clangxx --target=aarch64-linux-android32 -shared -fPIC -O2 -DNDEBUG `
    -DLWJGL_LINUX -DLWJGL_arm64 `
    -I"$lw\core\src\main\c" -I"$lw\core\src\main\c\linux" `
    -I"$lw\vma\src\main\c" -I"$lw\vma\src\generated\c" `
    -I"$ndk\toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\include" `
    -o $so `
    (Join-Path $lw 'vma\src\generated\c\org_lwjgl_util_vma_LibVma.cpp') `
    $vmaCpp -lvulkan
if ($LASTEXITCODE -ne 0) { throw 'VMA build failed' }

$jni = Join-Path $root 'app\src\main\jniLibs\arm64-v8a'
New-Item -ItemType Directory -Force -Path $jni | Out-Null
Copy-Item $so (Join-Path $jni 'liblwjgl_vma.so') -Force

$readelf = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
& $readelf -l $so | Select-String -Pattern 'LOAD' | Select-Object -First 2
Get-Item $so | Select-Object FullName, Length
