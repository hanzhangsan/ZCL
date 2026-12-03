# Fetch the Android arm64 GLSL/SPIR-V shader toolchain that Minecraft 26.3
# loads at startup (shaderc, glslang, spirv-cross) from Termux packages.
# Termux binaries are bionic/arm64 and carry a RUNPATH under /data/data/com.termux;
# that path is zeroed in place so the Android linker does not fail on it.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\fetch-graphics-deps.ps1
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$downloads = Join-Path $env:ZCL_TOOLCHAIN 'downloads'
$tmp = Join-Path $env:ZCL_TOOLCHAIN 'tmp\graphics-deps'
$jni = Join-Path $root 'app\src\main\jniLibs\arm64-v8a'
New-Item -ItemType Directory -Force -Path $downloads, $tmp, $jni | Out-Null

$packages = @(
    @{ Name = 'glslang'; Url = 'https://packages.termux.dev/apt/termux-main/pool/main/g/glslang/glslang_16.6.0_aarch64.deb' },
    @{ Name = 'shaderc'; Url = 'https://packages.termux.dev/apt/termux-main/pool/main/s/shaderc/shaderc_2026.4-1_aarch64.deb' },
    @{ Name = 'spirv-cross'; Url = 'https://packages.termux.dev/apt/termux-main/pool/main/s/spirv-cross/spirv-cross_1.4.363.0_aarch64.deb' },
    @{ Name = 'libcxx'; Url = 'https://packages.termux.dev/apt/termux-main/pool/main/libc/libc%2B%2B/libc%2B%2B_30_aarch64.deb' }
)

foreach ($p in $packages) {
    $deb = Join-Path $downloads "$($p.Name).deb"
    if (-not (Test-Path $deb)) {
        Write-Host "[deps] downloading $($p.Name)"
        curl.exe -L --retry 3 -s -o $deb $p.Url
        if ($LASTEXITCODE -ne 0) { throw "download failed: $($p.Url)" }
    }
    $dir = Join-Path $tmp $p.Name
    if (-not (Test-Path (Join-Path $dir 'data.tar.xz'))) {
        New-Item -ItemType Directory -Force -Path $dir | Out-Null
        tar.exe -xf $deb -C $dir
        tar.exe -xf (Join-Path $dir 'data.tar.xz') -C $dir
    }
}

$libRoot = Join-Path $tmp 'glslang\data\data\com.termux\files\usr\lib'
$out = @(
    @{ Src = Join-Path $libRoot 'libglslang.so'; Dst = 'libglslang.so' },
    @{ Src = Join-Path $libRoot 'libSPIRV.so'; Dst = 'libSPIRV.so' },
    @{ Src = Join-Path $libRoot 'libglslang-default-resource-limits.so'; Dst = 'libglslang-default-resource-limits.so' },
    @{ Src = (Join-Path $tmp 'shaderc\data\data\com.termux\files\usr\lib\libshaderc_shared.so'); Dst = 'libshaderc.so' },
    @{ Src = (Join-Path $tmp 'spirv-cross\data\data\com.termux\files\usr\lib\libspirv-cross-c-shared.so'); Dst = 'libspirv-cross.so' },
    @{ Src = (Join-Path $tmp 'libcxx\data\data\com.termux\files\usr\lib\libc++_shared.so'); Dst = 'libc++_shared.so' }
)

$termuxRunpath = [Text.Encoding]::ASCII.GetBytes('/data/data/com.termux/files/usr/lib')

function Remove-Runpath([string]$path) {
    $bytes = [IO.File]::ReadAllBytes($path)
    $needle = $termuxRunpath
    for ($i = 0; $i -le $bytes.Length - $needle.Length; $i++) {
        $match = $true
        for ($j = 0; $j -lt $needle.Length; $j++) {
            if ($bytes[$i + $j] -ne $needle[$j]) { $match = $false; break }
        }
        if ($match) {
            for ($j = 0; $j -lt $needle.Length; $j++) { $bytes[$i + $j] = 0 }
            [IO.File]::WriteAllBytes($path, $bytes)
            Write-Host "[deps] cleared Termux RUNPATH in $(Split-Path -Leaf $path)"
            return
        }
    }
}

foreach ($entry in $out) {
    if (-not (Test-Path $entry.Src)) { throw "missing $($entry.Src)" }
    $dst = Join-Path $jni $entry.Dst
    Copy-Item $entry.Src $dst -Force
    Remove-Runpath $dst
}

$readelf = Join-Path $env:ANDROID_NDK_HOME 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'
foreach ($entry in $out) {
    $dst = Join-Path $jni $entry.Dst
    $loads = & $readelf -l $dst | Select-String -Pattern '^\s+LOAD'
    Write-Host "== $($entry.Dst)"
    $loads | ForEach-Object { Write-Host "   $_" }
}
Get-ChildItem $jni -Filter 'lib*.so' | Where-Object { $_.Name -match 'glslang|shaderc|spirv|SPIRV|c\+\+' } |
    Select-Object Name, Length
