# Capture the device screen without PowerShell UTF-16 redirection corruption.
# Usage: powershell -ExecutionPolicy Bypass -File .\scripts\screenshot.ps1 [-Out build\shot.png]
param(
    [string]$Out = (Join-Path $PSScriptRoot "..\build\screenshot.png")
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
if (![IO.Path]::IsPathRooted($Out)) { $Out = Join-Path (Get-Location).Path $Out }; $full = [IO.Path]::GetFullPath($Out)
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $full) | Out-Null
cmd /c "`"$adb`" exec-out screencap -p > `"$full`""
if ($LASTEXITCODE -ne 0) { throw 'screencap failed' }
Get-Item $full | Select-Object FullName, Length, LastWriteTime
