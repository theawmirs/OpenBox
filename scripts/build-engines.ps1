# Builds Google-based (Skirk, GooseRelayVPN, FlowDriver) and DNS-based (MasterDNS, CottonDNS, Soar, NoizDNS/DNSTT, VayDNS)
# sidecar binaries for Windows Desktop & Android ABIs.
param(
  [switch]$WindowsOnly,
  [switch]$AndroidOnly
)

$ErrorActionPreference = "Stop"
$RootDir = (Resolve-Path "$PSScriptRoot\..").Path
$EngDir = Join-Path $RootDir ".build-tmp\engines"
$WinOut = Join-Path $RootDir "desktop\bin"
New-Item -ItemType Directory -Force -Path $EngDir, $WinOut | Out-Null

$Repos = @(
  @{ name = "Skirk"; url = "https://github.com/ShahabSL/Skirk.git"; pkg = "./cmd/skirk"; bin = "skirk" },
  @{ name = "GooseRelayVPN"; url = "https://github.com/kianmhz/GooseRelayVPN.git"; pkg = "./cmd/client"; bin = "gooserelay" },
  @{ name = "FlowDriver"; url = "https://github.com/NullLatency/FlowDriver.git"; pkg = "./cmd/client"; bin = "flowdriver" },
  @{ name = "MasterDnsVPN"; url = "https://github.com/masterking32/MasterDnsVPN.git"; pkg = "./cmd/client"; bin = "masterdns" },
  @{ name = "CottenDns"; url = "https://github.com/WhiteDNS/CottenDns.git"; pkg = "./cmd/client"; bin = "cottendns" },
  @{ name = "soar"; url = "https://github.com/getlantern/soar.git"; pkg = "./cmd/soar-socks5"; bin = "soar" },
  @{ name = "noizdns"; url = "https://github.com/anonvector/noizdns.git"; pkg = "./cmd/noizdns-client"; bin = "noizdns" },
  @{ name = "vaydns"; url = "https://github.com/anonvector/vaydns.git"; pkg = "./vaydns-client"; bin = "vaydns" }
)

foreach ($r in $Repos) {
  $dest = Join-Path $EngDir $r.name
  if (-not (Test-Path (Join-Path $dest ".git"))) {
    git clone --depth 1 $r.url $dest
  }
}

if (-not $AndroidOnly) {
  $env:GOOS = "windows"; $env:GOARCH = "amd64"; $env:CGO_ENABLED = "0"
  foreach ($r in $Repos) {
    Push-Location (Join-Path $EngDir $r.name)
    go build -trimpath -ldflags "-s -w" -o (Join-Path $WinOut "$($r.bin).exe") $r.pkg
    Pop-Location
  }
}

if (-not $WindowsOnly) {
  if (-not $env:ANDROID_HOME) { throw "ANDROID_HOME is not set." }
  $NdkBin = Join-Path $env:ANDROID_HOME "ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin"
  $Targets = @(
    @{ abi = "arm64-v8a"; goarch = "arm64"; cc = "$NdkBin\aarch64-linux-android26-clang.cmd"; goarm = "" },
    @{ abi = "armeabi-v7a"; goarch = "arm"; cc = "$NdkBin\armv7a-linux-androideabi26-clang.cmd"; goarm = "7" },
    @{ abi = "x86_64"; goarch = "amd64"; cc = "$NdkBin\x86_64-linux-android26-clang.cmd"; goarm = "" }
  )
  foreach ($t in $Targets) {
    $outDir = Join-Path $RootDir "android\app\src\main\jniLibs\$($t.abi)"
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
    $env:GOOS = "android"; $env:GOARCH = $t.goarch; $env:CGO_ENABLED = "1"; $env:CC = $t.cc
    if ($t.goarm) { $env:GOARM = $t.goarm } else { Remove-Item Env:GOARM -ErrorAction SilentlyContinue }
    foreach ($r in $Repos) {
      Push-Location (Join-Path $EngDir $r.name)
      go build -trimpath -ldflags "-s -w" -o (Join-Path $outDir "lib$($r.bin).so") $r.pkg
      Pop-Location
    }
  }
}
Write-Host "Done building all Go sidecar engines."
