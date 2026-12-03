# Build the tiny Java class used by the G0 JNI smoke test.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-smoke-jar.ps1

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$classes = Join-Path $root 'build\smoke-classes'
$jar = Join-Path $root 'app\src\main\assets\smoke.jar'
New-Item -ItemType Directory -Force -Path $classes | Out-Null

$javac = Join-Path $env:OPENJDK_BOOT_JDK 'bin\javac.exe'
$jarTool = Join-Path $env:OPENJDK_BOOT_JDK 'bin\jar.exe'
$source = Join-Path $root 'smoke\src\com\zcl\smoke\HelloZcl.java'
$source2 = Join-Path $root 'smoke\src\com\zcl\smoke\LwjglSmoke.java'
$lwjgl = Join-Path $root 'app\src\main\assets\lwjgl.jar'

& $javac --release 17 -cp $lwjgl -d $classes $source $source2
& $jarTool --create --file $jar -C $classes .
Write-Host "Built $jar"
