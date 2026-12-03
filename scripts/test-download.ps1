$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

Push-Location $env:ZCL_ROOT
try {
    $lib = Join-Path $env:GRADLE_HOME 'lib'
    $android = Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
    $java = (Get-Command java -CommandType Application | Select-Object -First 1).Source
    $stdlib = (Get-ChildItem $lib -Filter 'kotlin-stdlib-*.jar' | Select-Object -First 1).FullName
    $coroutines = (Get-ChildItem $lib -Filter 'kotlinx-coroutines-core-jvm-*.jar' | Select-Object -First 1).FullName
    $runtime = "$stdlib;$coroutines"
    $download = 'app/src/main/java/com/zcl/client/download'
    $sources = @('ParallelDownloader.kt', 'VersionDownloader.kt', 'DownloadConnections.kt',
        'DownloadSupport.kt', 'DownloadMirrors.kt') | ForEach-Object { Join-Path $download $_ }
    $output = 'build/download-regression'
    & $java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 `
        -classpath "$runtime;$android" -d $output @sources `
        app/src/main/java/com/zcl/client/NativeBridge.kt shared/download-tests/DownloadRegression.kt
    if ($LASTEXITCODE -ne 0) { throw 'Download regression compilation failed' }
    & $java -cp "$output;$runtime" com.zcl.client.download.DownloadRegressionKt
    if ($LASTEXITCODE -ne 0) { throw 'Download regression failed' }
} finally {
    Pop-Location
}
