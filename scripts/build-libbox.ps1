param(
  [string]$SingBoxVersion = "v1.14.12",
  [string]$Tags = "with_gvisor,with_openvpn,with_utls,with_quic,with_wireguard,with_clash_api,with_dhcp"
)

$ErrorActionPreference = "Stop"

$RootDir = (Resolve-Path "$PSScriptRoot\..").Path
$BuildDir = Join-Path $RootDir ".build-tmp\sing-box"
$OutDir = Join-Path $RootDir "android\app\libs"
$OutAar = Join-Path $OutDir "libbox.aar"

Write-Host "=== OpenBox libbox.aar builder (Windows) ==="
Write-Host "sing-box version : $SingBoxVersion"
Write-Host "build tags       : $Tags"

# Check Go architecture (32-bit Go often runs out of memory building gvisor + openvpn)
$GoArch = (go env GOHOSTARCH).Trim()
if ($GoArch -eq "386") {
  Write-Warning "Detected 32-bit Go (windows/386). Compiling libbox.aar requires 64-bit Go (windows/amd64) to avoid OOM errors."
  Write-Warning "Either install 64-bit Go, or run .github/workflows/build-libbox.yml on GitHub Actions."
  exit 1
}

if (-not $env:ANDROID_HOME) {
  throw "ANDROID_HOME is not set."
}

if (-not $env:ANDROID_NDK_HOME) {
  $NdkRoot = Join-Path $env:ANDROID_HOME "ndk"
  if (-not (Test-Path $NdkRoot)) {
    throw "ANDROID_NDK_HOME is not set and $NdkRoot does not exist."
  }
  $Preferred = Join-Path $NdkRoot "28.2.13676358"
  if (Test-Path $Preferred) {
    $env:ANDROID_NDK_HOME = $Preferred
  } else {
    $Latest = Get-ChildItem $NdkRoot -Directory | Sort-Object Name -Descending | Select-Object -First 1
    $env:ANDROID_NDK_HOME = $Latest.FullName
  }
}

Write-Host "ANDROID_HOME     : $env:ANDROID_HOME"
Write-Host "ANDROID_NDK_HOME : $env:ANDROID_NDK_HOME"

New-Item -ItemType Directory -Force -Path (Join-Path $RootDir ".build-tmp"), $OutDir | Out-Null

if (-not (Test-Path (Join-Path $BuildDir ".git"))) {
  git clone --depth 1 --branch $SingBoxVersion https://github.com/SagerNet/sing-box.git $BuildDir
} else {
  git -C $BuildDir fetch --depth 1 origin "refs/tags/${SingBoxVersion}:refs/tags/${SingBoxVersion}"
  git -C $BuildDir checkout $SingBoxVersion
}

Push-Location $BuildDir
try {
  $GoModLine = Select-String -Path "go.mod" -Pattern "github\.com/sagernet/gomobile\s+(\S+)" | Select-Object -First 1
  $GomobileVer = if ($GoModLine) { $GoModLine.Matches[0].Groups[1].Value } else { "latest" }
  Write-Host "Installing github.com/sagernet/gomobile@$GomobileVer & gobind..."
  go install "github.com/sagernet/gomobile/cmd/gomobile@$GomobileVer"
  go install "github.com/sagernet/gomobile/cmd/gobind@$GomobileVer"
  $GoBin = Join-Path (go env GOPATH).Trim() "bin"
  $env:PATH = "$GoBin;$env:PATH"
  gomobile init

  if (Test-Path "cmd\internal\build_libbox\main.go") {
    Write-Host "Building via sing-box cmd/internal/build_libbox..."
    go run ./cmd/internal/build_libbox -target android
    if ($LASTEXITCODE -ne 0) { throw "build_libbox failed with exit code $LASTEXITCODE" }
    $Found = Get-ChildItem -Path $BuildDir -Recurse -Filter "libbox.aar" | Select-Object -First 1
    if ($Found) {
      Copy-Item -Force $Found.FullName $OutAar
    }
  } else {
    Write-Host "cmd/internal/build_libbox not found; falling back to gomobile bind..."
    gomobile bind -v `
      -target="android/arm64,android/arm,android/amd64" `
      -androidapi 24 `
      -tags="$Tags" `
      -o "$OutAar" `
      ./experimental/libbox
    if ($LASTEXITCODE -ne 0) { throw "gomobile bind failed with exit code $LASTEXITCODE" }
  }
} finally {
  Pop-Location
}

if (-not (Test-Path $OutAar)) {
  throw "libbox.aar was not produced at $OutAar"
}

$SizeMB = [math]::Round((Get-Item $OutAar).Length / 1MB, 2)
Write-Host "Done! Produced $OutAar ($SizeMB MB)."
