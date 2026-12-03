$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

Push-Location $env:ZCL_ROOT
try {
    $jvm = Join-Path $env:OPENJDK_BOOT_JDK 'bin'
    $assets = Get-Item 'app/build/generated/assets/generateDebugGameBridgeAssets/zcl-input-agent.jar' -ErrorAction SilentlyContinue
    if (!$assets) { throw 'Build :app:generateDebugGameBridgeAssets first' }
    $work = New-Item -Force -ItemType Directory build/input-agent-regression
    $fixture = Join-Path $work.FullName 'fixture'
    $checks = Join-Path $work.FullName 'checks'
    $sources = Get-ChildItem bridge/input-agent-tests/fixtures -Recurse -Filter *.java | ForEach-Object FullName
    & (Join-Path $jvm 'javac.exe') -d $fixture @sources
    if ($LASTEXITCODE -ne 0) { throw 'Fixture compilation failed' }
    $agent = $assets.FullName
    $hooks = Join-Path $assets.Directory.FullName 'zcl-input-hooks.jar'
    $classpath = "$checks;$agent;$hooks"
    & (Join-Path $jvm 'javac.exe') -cp "$agent;$hooks" -d $checks bridge/input-agent-tests/AgentRegression.java
    if ($LASTEXITCODE -ne 0) { throw 'Regression compilation failed' }
    $inputs = @($fixture)
    $client = 'build/mc26.3/client.jar'
    $lwjgl = 'build/mc26.3/libraries/org/lwjgl/lwjgl-sdl/3.4.3/lwjgl-sdl-3.4.3.jar'
    if ((Test-Path $client) -and (Test-Path $lwjgl)) {
        $inputs += @($client, $lwjgl)
        $patches = @(
            'build/forge-processor-check/libraries/net/minecraftforge/forge/26.3-66.1.9/forge-26.3-66.1.9-client.jar',
            'build/neoforge-processor-check/libraries/net/neoforged/minecraft-client-patched/26.3.0.118/minecraft-client-patched-26.3.0.118.jar'
        )
        $inputs += @($patches | Where-Object { Test-Path $_ })
    }
    $instrument = Join-Path $jvm 'instrument.dll'
    & (Join-Path $jvm 'java.exe') "-Xbootclasspath/a:$hooks" "-agentpath:$instrument=$agent" -cp $classpath AgentRegression @inputs
    if ($LASTEXITCODE -ne 0) { throw 'Agent regression failed' }
} finally {
    Pop-Location
}
