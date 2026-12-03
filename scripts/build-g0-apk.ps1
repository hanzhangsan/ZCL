# Build the standalone G0 APK without Gradle (bootstrap path).
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-g0-apk.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$sdk = $env:ANDROID_HOME
$ndk = $env:ANDROID_NDK_HOME
$build = Join-Path $root 'build\g0'
$androidJar = Join-Path $sdk 'platforms\android-35\android.jar'
$buildTools = Join-Path $sdk 'build-tools\35.0.0'
$aapt2 = Join-Path $buildTools 'aapt2.exe'
$d8 = Join-Path $buildTools 'd8.bat'
$zipalign = Join-Path $buildTools 'zipalign.exe'
$apksigner = Join-Path $buildTools 'apksigner.bat'
$javac = Join-Path $env:OPENJDK_BOOT_JDK 'bin\javac.exe'
$jarTool = Join-Path $env:OPENJDK_BOOT_JDK 'bin\jar.exe'
$keytool = Join-Path $env:OPENJDK_BOOT_JDK 'bin\keytool.exe'

foreach ($p in @($androidJar, $aapt2, $d8, $zipalign, $apksigner, $javac, $jarTool, $keytool)) {
    if (-not (Test-Path $p)) { throw "Missing tool: $p" }
}

if (Test-Path $build) { Remove-Item $build -Recurse -Force }
New-Item -ItemType Directory -Force -Path `
    (Join-Path $build 'native'), `
    (Join-Path $build 'classes'), `
    (Join-Path $build 'dex'), `
    (Join-Path $build 'assets'), `
    (Join-Path $build 'lib\arm64-v8a') | Out-Null

Write-Host "[1/6] CMake native library"
$cmake = Join-Path $sdk 'cmake\3.22.1\bin\cmake.exe'
$ninja = Join-Path $sdk 'cmake\3.22.1\bin\ninja.exe'
$toolchain = Join-Path $ndk 'build\cmake\android.toolchain.cmake'
& $cmake -S (Join-Path $root 'g0\jni') -B (Join-Path $build 'native') `
    -G Ninja `
    "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$toolchain" `
    -DANDROID_ABI=arm64-v8a `
    -DANDROID_PLATFORM=32 `
    -DCMAKE_BUILD_TYPE=Release
& $cmake --build (Join-Path $build 'native') --config Release

Write-Host "[2/6] Copying native libraries and assets"
Copy-Item (Join-Path $build 'native\libzclgamehost.so') (Join-Path $build 'lib\arm64-v8a\libzclgamehost.so')
Get-ChildItem (Join-Path $root 'app\src\main\jniLibs\arm64-v8a') -Filter '*.so' | ForEach-Object {
    Copy-Item $_.FullName (Join-Path $build 'lib\arm64-v8a') -Force
}
Copy-Item (Join-Path $root 'app\src\main\assets\jre25.zip') (Join-Path $build 'assets\jre25.zip') -Force
Copy-Item (Join-Path $root 'app\src\main\assets\smoke.jar') (Join-Path $build 'assets\smoke.jar') -Force

Write-Host "[3/6] Compile Java + dex"
$javaSources = Get-ChildItem (Join-Path $root 'g0\src') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
& $javac -source 17 -target 17 -classpath $androidJar -d (Join-Path $build 'classes') $javaSources
if ($LASTEXITCODE -ne 0) { throw "javac failed" }
$classes = Get-ChildItem (Join-Path $build 'classes') -Recurse -Filter '*.class' | ForEach-Object { $_.FullName }
& $d8 --lib $androidJar --min-api 32 --output (Join-Path $build 'dex') $classes
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[4/6] Link manifest/resources"
& $aapt2 link -o (Join-Path $build 'base.apk') -I $androidJar `
    --manifest (Join-Path $root 'g0\AndroidManifest.xml') `
    --min-sdk-version 32 --target-sdk-version 35 `
    --version-code 1 --version-name '0.1.0-g0'
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Copy-Item (Join-Path $build 'base.apk') (Join-Path $build 'unsigned.apk') -Force
& $jarTool uf (Join-Path $build 'unsigned.apk') -C (Join-Path $build 'dex') classes.dex
& $jarTool uf (Join-Path $build 'unsigned.apk') -C $build assets
& $jarTool uf (Join-Path $build 'unsigned.apk') -C $build lib
if ($LASTEXITCODE -ne 0) { throw "jar update failed" }

Write-Host "[5/6] zipalign (16 KB)"
$aligned = Join-Path $build 'aligned.apk'
& $zipalign -P 16 -f 4 (Join-Path $build 'unsigned.apk') $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Sign"
$ks = Join-Path $root 'build\zcl-debug.keystore'
if (-not (Test-Path $ks)) {
    & $keytool -genkeypair -v -keystore $ks -storepass android -keypass android `
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
        -dname 'CN=ZCL Debug,O=ZCL,C=CN'
}
$out = Join-Path $build 'ZCL-G0.apk'
& $apksigner sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $out $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }
& $apksigner verify --verbose --print-certs $out
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }
& $aapt2 dump badging $out | Select-Object -First 12
Get-Item $out | Select-Object FullName,Length
