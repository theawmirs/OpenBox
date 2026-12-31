# OpenBox

Open-source, lightweight Android OpenVPN client inspired by v2rayNG's workflow — single-link config import (`ovpn://v1/...`), subscriptions, per-app split tunneling, GeoIP/GeoSite (domain) routing, and Split DNS — powered by **sing-box 1.14+ (`libbox`)** with native `openvpn-client` support.

> لایسنس پروژه: **GNU General Public License v3.0 (GPLv3)** (هم‌خوان با `sing-box`).

## Structure

```text
OpenVPN-Client/
├── spec/
│   └── ovpn-uri.md                 # Shared ovpn://v1 URI & subscription spec
├── tools/
│   └── openbox-cli/                # Go CLI: encode, decode, sub, serve, to-singbox
├── scripts/
│   ├── build-libbox.ps1            # Local Windows libbox.aar build script
│   └── build-libbox.sh             # Local Linux/macOS libbox.aar build script
├── .github/workflows/
│   └── build-libbox.yml            # CI workflow to compile libbox.aar (with_openvpn, with_gvisor)
└── android/                        # Kotlin + Jetpack Compose + Material 3 Android app
    └── app/src/
        ├── main/                   # Shared UI, DB, Keystore crypto, parser, URI codec, config builder
        ├── libbox/                 # Real io.nekohasekai.libbox engine (active when libs/libbox.aar exists)
        └── stub/                   # Compile-safe preview engine when libs/libbox.aar is absent
```

## Quick Start

### 1. Go CLI (`tools/openbox-cli`)

```bash
cd tools/openbox-cli
go test ./...
go build -o openbox-cli ./cmd/openbox-cli

# Encode .ovpn to a compact ovpn://v1/... link
./openbox-cli encode -in client.ovpn -name "Germany 01" -group "EU"

# Decode back to .ovpn (or -json for structured inspection)
./openbox-cli decode -uri "ovpn://v1/..." -out restored.ovpn

# Generate a sing-box 1.14 JSON config for inspection/testing
./openbox-cli to-singbox -in client.ovpn -mode bypass-iran -block-ads

# Build a subscription file (json | text | base64) from a folder of .ovpn files
./openbox-cli sub -dir ./configs -name "OpenBox Pool" -format json -out sub.json

# Serve subscriptions over HTTP with optional token auth
./openbox-cli serve -dir ./configs -addr :8080 -token "change-me"
```

### 2. Building `libbox.aar` (Required for Real VPN Tunnel)

The Android app automatically switches from the compile-safe `stub` engine to the real `libbox` engine as soon as `android/app/libs/libbox.aar` is present.

- **Recommended (easiest on Windows):** Push this repo to GitHub and run the **Build libbox.aar** workflow (`.github/workflows/build-libbox.yml`), then download the artifact into `android/app/libs/libbox.aar`.
- **Local build:** Install 64-bit Go (`windows/amd64` on Windows, or Linux/macOS) and run `./scripts/build-libbox.sh` or `./scripts/build-libbox.ps1`.

### 3. Android App (`android/`)

Open `android/` in Android Studio (or run `./gradlew assembleDebug` / `./gradlew testDebugUnitTest`).

Features included:
- **v2rayNG-style single-screen ergonomics:** compact profile cards, group filter chips, connect status bar, round Connect FAB, Quick Settings Tile, and separate `:vpn` process.
- **Import sources:** clipboard (`ovpn://v1/...` or raw `.ovpn`), `.ovpn` file picker, `ovpn://v1/...` deep links (e.g., tapping links in Telegram), and `https://...` subscriptions (JSON / plaintext / base64).
- **Compact sharing:** copy `ovpn://v1/...` URI, copy raw `.ovpn`, display scannable QR code (via ZXing), and inspect generated `sing-box` 1.14 JSON.
- **Security:** profile payloads and credentials encrypted at rest using **Android Keystore AES-256-GCM**.
- **Routing & Split Tunneling:**
  - Modes: `Global`, `Bypass LAN`, `Bypass LAN & Iran`, `Custom`
  - **Domain routing (`geosite`)** via `.srs` binary rule sets + user custom exact/suffix/keyword domains
  - **IP routing (`geoip`)** via `.srs` binary rule sets + user custom CIDRs
  - Optional **Block Ads** (`geosite-category-ads-all` with `reject` action) & **Split DNS**
  - **Per-App Split Tunneling** (`Off`, `Only selected apps`, `Bypass selected apps`) with searchable app list and icons.

## Compatibility Notes

- Uses `sing-box` **`v1.14.12`** native `openvpn-client` endpoint (`with_openvpn`, `with_gvisor`).
- Supports standard `.ovpn` profiles (TLS mode, static key, UDP/TCP, `username`/`password`, `data-ciphers`, `tls-auth`, `tls-crypt`, `tls-crypt-v2`, `mssfix`, `fragment`, `verify-x509-name`, `remote-cert-tls`). Non-standard patched servers (such as custom OpenVPN XOR patches) are outside upstream `sing-openvpn`.
- On **Windows**, install 64-bit Go (`windows/amd64`) before building `libbox.aar` locally; 32-bit Go (`windows/386`) works for `tools/openbox-cli` only.
