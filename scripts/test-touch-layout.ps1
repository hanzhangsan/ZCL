$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')
Push-Location $env:ZCL_ROOT
try {
    $output = New-Item -ItemType Directory -Force 'build/touch-layout-tests'
    $jvm = Join-Path $env:ZCL_JDK25_HOME 'bin'
    $sources = @(
        'shared/input/com/zcl/input/InputCoordinates.java',
        'shared/input/com/zcl/input/TouchLayout.java',
        'shared/input/com/zcl/input/TouchBindings.java',
        'shared/input-tests/com/zcl/input/TouchLayoutRegression.java'
    )
    & (Join-Path $jvm 'javac.exe') --release 17 -d $output.FullName @sources
    if ($LASTEXITCODE -ne 0) { throw 'Touch layout compilation failed' }
    & (Join-Path $jvm 'java.exe') -cp $output.FullName com.zcl.input.TouchLayoutRegression
    if ($LASTEXITCODE -ne 0) { throw 'Touch layout regression failed' }
} finally {
    Pop-Location
}
