# Stage the bootstrap JRE into the Android app.
# - .so files go to jniLibs/arm64-v8a (W^X: nativeLibraryDir, not app data).
# - modules/conf/release go into assets/jre25.zip (extracted on first run).
# This script is a G0 bootstrap; the final runtime is built from openjdk/mobile.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\stage-jre.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$jre = Join-Path $env:ZCL_TOOLCHAIN 'jre25'
if (-not (Test-Path (Join-Path $jre 'lib\server\libjvm.so'))) {
    throw "Missing extracted JRE at $jre"
}

$jni = Join-Path $root 'app\src\main\jniLibs\arm64-v8a'
if (Test-Path $jni) { Remove-Item $jni -Recurse -Force }
New-Item -ItemType Directory -Force -Path $jni | Out-Null

# G0 bootstrap trim: only java.base-related natives. The bootstrap JRE's
# libfreetype.so is 4 KB-aligned, so it is excluded until the self-built JRE
# (which must be 16 KB) replaces this artifact.
$keep = @(
    'libjava.so', 'libnet.so', 'libnio.so', 'libzip.so', 'libjimage.so',
    'libverify.so', 'libjsig.so', 'libjli.so', 'libsyslookup.so',
    'libtinyiconv.so', 'libextnet.so', 'librmi.so', 'libmanagement.so',
    'libmanagement_ext.so', 'libmanagement_agent.so', 'libinstrument.so',
    'libjdwp.so', 'libdt_socket.so', 'libj2gss.so', 'libjaas.so',
    'libj2pkcs11.so', 'libsctp.so', 'libprefs.so'
)
Get-ChildItem -Path (Join-Path $jre 'lib') -Filter '*.so' -File | Where-Object {
    $keep -contains $_.Name
} | ForEach-Object {
    Copy-Item $_.FullName (Join-Path $jni $_.Name) -Force
}
Copy-Item (Join-Path $jre 'lib\server\libjvm.so') (Join-Path $jni 'libjvm.so') -Force
Copy-Item (Join-Path $jre 'lib\server\libjsig.so') (Join-Path $jni 'libjsig.so') -Force

# Keep the independently built SDL3 if it is already staged.
$sdlPrebuilt = Join-Path $root 'sdl-backend\prebuilt\arm64-v8a\libSDL3.so'
if (Test-Path $sdlPrebuilt) {
    Copy-Item $sdlPrebuilt (Join-Path $jni 'libSDL3.so') -Force
}

# Build the runtime asset archive (no .so files; those are jniLibs).
$stage = Join-Path $root 'build\jre-asset'
if (Test-Path $stage) { Remove-Item $stage -Recurse -Force }
New-Item -ItemType Directory -Force -Path (Join-Path $stage 'lib') | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $stage 'lib\server') | Out-Null
Copy-Item (Join-Path $jre 'lib\modules') (Join-Path $stage 'lib\modules') -Force
Copy-Item (Join-Path $jre 'lib\tzdb.dat') (Join-Path $stage 'lib\tzdb.dat') -Force
Copy-Item (Join-Path $jre 'lib\jvm.cfg') (Join-Path $stage 'lib\jvm.cfg') -Force
Copy-Item (Join-Path $jre 'lib\classlist') (Join-Path $stage 'lib\classlist') -Force
Copy-Item (Join-Path $jre 'lib\server\libjvm.so') (Join-Path $stage 'lib\server\libjvm.so') -Force
Copy-Item (Join-Path $jre 'lib\server\libjsig.so') (Join-Path $stage 'lib\server\libjsig.so') -Force
# HotSpot loads libjimage.so (and friends) from $java.home/lib by absolute path.
Get-ChildItem (Join-Path $jre 'lib') -Filter '*.so' -File | ForEach-Object {
    Copy-Item $_.FullName (Join-Path $stage 'lib') -Force
}
Copy-Item (Join-Path $jre 'conf') (Join-Path $stage 'conf') -Recurse -Force
Copy-Item (Join-Path $jre 'release') (Join-Path $stage 'release') -Force
if (Test-Path (Join-Path $jre 'legal')) {
    Copy-Item (Join-Path $jre 'legal') (Join-Path $stage 'legal') -Recurse -Force
}
# The bootstrap JRE has no trust store; HTTPS (authlib/Realms) needs it.
$cacerts = Join-Path $jre 'lib\security\cacerts'
if (Test-Path $cacerts) {
    New-Item -ItemType Directory -Force -Path (Join-Path $stage 'lib\security') | Out-Null
    Copy-Item $cacerts (Join-Path $stage 'lib\security\cacerts') -Force
} else {
    Write-Warning 'No lib\security\cacerts in the JRE; TLS trust will be empty.'
}

$assetDir = Join-Path $root 'app\src\main\assets'
New-Item -ItemType Directory -Force -Path $assetDir | Out-Null
$zip = Join-Path $assetDir 'jre25.zip'
if (Test-Path $zip) { Remove-Item $zip -Force }
Compress-Archive -Path (Join-Path $stage '*') -DestinationPath $zip -CompressionLevel Optimal
Write-Host "Staged JRE:"
Write-Host "  jniLibs: $jni"
Write-Host "  assets : $zip ($([math]::Round((Get-Item $zip).Length / 1MB, 1)) MB)"
