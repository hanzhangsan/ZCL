# Load ZCL toolchain into the current PowerShell session.
# Usage: . .\scripts\env.ps1

$script:ZclRoot = Split-Path -Parent $PSScriptRoot
$script:ZclToolchain = Join-Path $script:ZclRoot '.toolchain'

$env:ZCL_ROOT = $script:ZclRoot
$env:ZCL_TOOLCHAIN = $script:ZclToolchain

$jdk25 = Join-Path $script:ZclToolchain 'jdk-25'
if (Test-Path $jdk25) {
    $env:ZCL_JDK25_HOME = $jdk25
    $env:OPENJDK_BOOT_JDK = $jdk25
}

$sdk = Join-Path $script:ZclToolchain 'android-sdk'
if (Test-Path $sdk) {
    $env:ANDROID_HOME = $sdk
    $env:ANDROID_SDK_ROOT = $sdk
    $env:ANDROID_PLATFORM_TOOLS = Join-Path $sdk 'platform-tools'
    $env:ANDROID_CMDLINE_TOOLS = Join-Path $sdk 'cmdline-tools\latest\bin'
    $env:PATH = "$sdk\platform-tools;$sdk\cmdline-tools\latest\bin;$sdk\cmake\3.22.1\bin;$env:PATH"
}

$ndk = Join-Path $script:ZclToolchain 'android-ndk-r29'
if (Test-Path $ndk) {
    $env:ANDROID_NDK_HOME = $ndk
    $env:ANDROID_NDK_ROOT = $ndk
    $env:PATH = "$ndk;$env:PATH"
}

$gradle = Join-Path $script:ZclToolchain 'gradle-8.14.3'
if (Test-Path $gradle) {
    $env:GRADLE_HOME = $gradle
    $env:PATH = "$gradle\bin;$env:PATH"
}

# JDK 25 is intentionally not prepended to PATH: Gradle/AGP keep using the
# system JDK 17, while OpenJDK cross-builds use $env:OPENJDK_BOOT_JDK.
Write-Host "ZCL_ROOT          = $env:ZCL_ROOT"
Write-Host "OPENJDK_BOOT_JDK  = $env:OPENJDK_BOOT_JDK"
Write-Host "ANDROID_HOME      = $env:ANDROID_HOME"
Write-Host "ANDROID_NDK_HOME  = $env:ANDROID_NDK_HOME"
Write-Host "GRADLE_HOME       = $env:GRADLE_HOME"
