param([string]$JsonJar = 'build/instance-test-json.jar')

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')
Push-Location $env:ZCL_ROOT
try {
    $json = (Resolve-Path $JsonJar).Path
    $lib = Join-Path $env:GRADLE_HOME 'lib'
    $android = Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
    $java = (Get-Command java -CommandType Application | Select-Object -First 1).Source
    $stdlib = (Get-ChildItem $lib -Filter 'kotlin-stdlib-*.jar' | Select-Object -First 1).FullName
    $coroutines = (Get-ChildItem $lib -Filter 'kotlinx-coroutines-core-jvm-*.jar' | Select-Object -First 1).FullName
    $output = 'build/instance-regression'
    & $java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$stdlib;$coroutines;$json;$android" -d $output app/src/main/java/com/zcl/client/InstanceStore.kt app/src/main/java/com/zcl/client/GameOptions.kt app/src/main/java/com/zcl/client/LauncherOperations.kt shared/instance-tests/InstanceRegression.kt
    if ($LASTEXITCODE -ne 0) { throw 'Instance regression compilation failed' }
    & $java -cp "$output;$stdlib;$coroutines;$json;$android" com.zcl.client.InstanceRegressionKt
    if ($LASTEXITCODE -ne 0) { throw 'Instance regression failed' }
} finally {
    Pop-Location
}
