# Extract the portable toolchain and install Android SDK packages.
# Requires the four zips under .toolchain/downloads (see README).
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\setup-toolchain.ps1

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Tc = Join-Path $Root '.toolchain'
$Dl = Join-Path $Tc 'downloads'
$Tmp = Join-Path $Tc 'tmp'
New-Item -ItemType Directory -Force -Path $Dl, $Tmp | Out-Null

function Extract-Top {
    param([string]$Zip, [string]$Dest)
    if (Test-Path $Dest) {
        Write-Host "[skip] $Dest already exists"
        return
    }
    if (-not (Test-Path $Zip)) {
        throw "Missing download: $Zip"
    }
    if ((Get-Item -LiteralPath $Zip).Length -eq 0) {
        Write-Warning "Skipping empty download: $Zip"
        return
    }
    $work = Join-Path $Tmp ([IO.Path]::GetFileNameWithoutExtension($Zip))
    if (Test-Path $work) { Remove-Item $work -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $work | Out-Null
    Write-Host "[extract] $Zip"
    tar.exe -xf $Zip -C $work
    $top = Get-ChildItem -LiteralPath $work | Select-Object -First 1
    if (-not $top) { throw "Empty archive: $Zip" }
    Move-Item -LiteralPath $top.FullName -Destination $Dest
    Remove-Item -LiteralPath $work -Recurse -Force
    Write-Host "[ok] $Dest"
}

Extract-Top (Join-Path $Dl 'microsoft-jdk-25-windows-x64.zip') (Join-Path $Tc 'jdk-25')
Extract-Top (Join-Path $Dl 'android-ndk-r29-windows.zip') (Join-Path $Tc 'android-ndk-r29')
Extract-Top (Join-Path $Dl 'gradle-8.14.3-bin.zip') (Join-Path $Tc 'gradle-8.14.3')

$sdk = Join-Path $Tc 'android-sdk'
$cmdline = Join-Path $sdk 'cmdline-tools\latest'
if (-not (Test-Path $cmdline)) {
    $work = Join-Path $Tmp 'cmdline-tools'
    if (Test-Path $work) { Remove-Item $work -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $work | Out-Null
    Write-Host "[extract] command line tools"
    tar.exe -xf (Join-Path $Dl 'commandlinetools-win-13114758_latest.zip') -C $work
    $top = Get-ChildItem -LiteralPath $work | Select-Object -First 1
    New-Item -ItemType Directory -Force -Path (Split-Path $cmdline -Parent) | Out-Null
    Move-Item -LiteralPath $top.FullName -Destination $cmdline
    Remove-Item -LiteralPath $work -Recurse -Force
}

# sdkmanager is happiest on the system JDK 17; OpenJDK builds use JDK 25 separately.
$sdkmanager = Join-Path $cmdline 'bin\sdkmanager.bat'
if (-not (Test-Path $sdkmanager)) { throw "sdkmanager not found: $sdkmanager" }

Write-Host "[sdk] accepting licenses"
$yes = (1..30 | ForEach-Object { 'y' }) -join "`n"
$yes | & $sdkmanager --sdk_root=$sdk --licenses | Out-Host

Write-Host "[sdk] installing platform-tools / platform 35 / build-tools / cmake"
& $sdkmanager --sdk_root=$sdk "platform-tools" "platforms;android-35" "build-tools;35.0.0" "cmake;3.22.1"

Write-Host ""
Write-Host "Toolchain ready. Load it with:  . .\scripts\env.ps1"
& (Join-Path $Tc 'jdk-25\bin\java.exe') -version
& (Join-Path $sdk 'platform-tools\adb.exe') version
