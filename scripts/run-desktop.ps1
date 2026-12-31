# Launch OpenBox Desktop (Windows).
# If a packaged distributable exists, runs OpenBox.exe directly; otherwise uses Gradle.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$desktop = Join-Path $root "desktop"
$exe = Join-Path $desktop "build\compose\binaries\main\app\OpenBox\OpenBox.exe"

if (Test-Path $exe) {
    Start-Process -FilePath $exe -WorkingDirectory (Split-Path -Parent $exe)
    exit 0
}

Write-Host "Packaged OpenBox.exe not found yet. Building with Gradle..." -ForegroundColor Cyan
if (Get-Command gradle -ErrorAction SilentlyContinue) {
    Push-Location $desktop
    gradle run
    Pop-Location
} else {
    Write-Error "Install Gradle 8.11+ (or JDK 17 + gradle wrapper) and run 'gradle createDistributable' in desktop/."
}
