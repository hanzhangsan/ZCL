# Build the dev-only ScreenProbe jar (G2 harness helper).
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\build-debug-probe.ps1
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$root = $env:ZCL_ROOT
$javac = Join-Path $env:ZCL_JDK25_HOME 'bin\javac.exe'
$jar = Join-Path $env:ZCL_JDK25_HOME 'bin\jar.exe'
$src = Join-Path $root 'debug\src'
$shared = Join-Path $root 'shared\input'
$out = Join-Path $root 'build\debug-probe'
$classes = Join-Path $out 'classes'
$jarPath = Join-Path $out 'debug-probe.jar'

New-Item -ItemType Directory -Force -Path $classes | Out-Null
Get-ChildItem $classes -Recurse -File -ErrorAction SilentlyContinue | Remove-Item -Force

& $javac --release 17 -d $classes (Get-ChildItem $src, $shared -Recurse -Filter '*.java' | ForEach-Object FullName)
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

& $jar --create --file $jarPath -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }

Get-Item $jarPath | Select-Object FullName, Length
