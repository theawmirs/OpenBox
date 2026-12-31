# OpenBox

Open-source, lightweight OpenVPN client for **Android** and **Desktop** inspired by v2rayNG's workflow — single-link config import (`ovpn://v1/...`), subscriptions, per-app split tunneling, GeoIP/GeoSite (domain) routing, and Split DNS — powered by **sing-box 1.14.12** native `openvpn-client` support.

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
│   ├── build-libbox.sh             # Local Linux/macOS libbox.aar build script
│   └── run-desktop.ps1             # Launch OpenBox Desktop (packaged exe or Gradle)
├── .github/workflows/
│   └── build-libbox.yml            # CI workflow to compile libbox.aar (with_openvpn, with_gvisor)
├── desktop/                        # Kotlin + Compose for Desktop client (reuses Android core & .srs rules)
│   ├── bin/                        # Place sing-box.exe (Windows) / sing-box (Linux/macOS) here (gitignored)
│   └── src/main/kotlin/io/openbox/desktop/
└── android/                        # Kotlin + Jetpack Compose + Material 3 Android app
    ├── keystore.properties.example # Template for release signing (never commit real keystores)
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

### 2. Building `libbox.aar` (Required for Real Android VPN Tunnel)

The Android app automatically switches from the compile-safe `stub` engine to the real `libbox` engine as soon as `android/app/libs/libbox.aar` is present.

- **Recommended (easiest on Windows):** Push this repo to GitHub and run the **Build libbox.aar** workflow (`.github/workflows/build-libbox.yml`), then download the artifact into `android/app/libs/libbox.aar`.
- **Local build:** Install 64-bit Go (`windows/amd64` on Windows, or Linux/macOS) and run `./scripts/build-libbox.sh` or `./scripts/build-libbox.ps1`.

### 3. Android App (`android/`) — `v0.3.3`

Open `android/` in Android Studio or build via Gradle:

```bash
cd android
gradle testDebugUnitTest assembleDebug
```

#### Signed Release Build

1. Generate a release keystore (PKCS12/JKS) outside Git and keep a secure backup.
2. Copy `android/keystore.properties.example` to `android/keystore.properties` (gitignored) and fill in your credentials — or pass `OPENBOX_KEYSTORE_PATH`, `OPENBOX_STORE_PASS`, `OPENBOX_KEY_ALIAS`, `OPENBOX_KEY_PASS` environment variables.
3. Run:
   ```bash
   gradle assembleRelease
   ```
   Release builds enable R8 shrinking, resource shrinking, and compressed native libraries (`useLegacyPackaging = true`):
   - `app-arm64-v8a-release.apk`: ~`28.19 MB`
   - `app-armeabi-v7a-release.apk`: ~`28.09 MB`
   - `app-x86_64-release.apk`: ~`30.02 MB`
   - `app-universal-release.apk`: ~`112.31 MB`

Features included:
- **Calm minimalist dark UI:** Midnight Obsidian theme, live connection timer, colored ping pills (green/yellow/red), protocol badges (`TCP`/`UDP`) displayed beneath each profile config, live speeds + `Exit IP` / `Endpoint` card, and speed-only foreground notification (`↑ <speed>  •  ↓ <speed>`).
- **VPN & Proxy-only modes:** run a full Android VPN tunnel (`VPN`), or expose a local **SOCKS5 / HTTP** proxy (`Proxy`) without creating a TUN interface (customizable port, default `10808`, optional **Allow LAN connections** toggle for Wi-Fi/hotspot sharing, and tap-to-copy endpoint on the home card).
- **Import & sharing:** clipboard (`ovpn://v1/...` or raw `.ovpn`), `.ovpn` file picker, `ovpn://v1/...` deep links, `https://...` subscriptions (JSON / plaintext / base64), QR code sharing, and generated `sing-box` 1.14 JSON viewer.
- **Security:** profile payloads and credentials encrypted at rest using **Android Keystore AES-256-GCM**.
- **Routing & Split Tunneling:** `Global`, `Bypass LAN`, `Bypass LAN & Iran`, `Custom` modes, offline-bundled `.srs` rule sets (`geosite-private`, `geosite-ir`, `geoip-ir`, `geosite-category-ads-all`), Split DNS, Adblock, and per-app split tunneling.

### 4. Desktop App (`desktop/`) — `v0.3.4`

Compose for Desktop client mirroring the Android OpenBox UI and sharing the exact pure-Kotlin core (`ovpn://v1` codec, `.ovpn` parser, `sing-box` config builder) and offline `.srs` rule sets.

1. Download official `sing-box v1.14.12` (must include `with_openvpn`, `with_gvisor`, `with_clash_api`) and place `sing-box.exe` (Windows) or `sing-box` (Linux/macOS) in `desktop/bin/` (or `~/.openbox/`).
2. Run or package:
   ```bash
   cd desktop
   gradle run                  # Run in dev
   gradle createDistributable  # Portable app under build/compose/binaries/main/app/OpenBox/
   ```
   On Windows, copy `desktop/bin/sing-box.exe` into `build/compose/binaries/main/app/OpenBox/bin/` (or use `scripts/run-desktop.ps1`).
3. Supported networking modes:
   - **TUN Full VPN (Admin — default):** dedicated Windows **Wintun** adapter named `OpenBox` routing all desktop TCP/UDP traffic (no Windows proxy registry edits).
   - **System Proxy (optional):** local mixed SOCKS5/HTTP proxy (customizable port, default `10808`, optional **Allow LAN connections** toggle + click-to-copy endpoint) with automatic WinINet snapshot/restore and stale-proxy cleanup.
   - Live speed/data usage tracking via loopback Clash API (`127.0.0.1:19090`) and `Exit IP` probing.

## Compatibility Notes

- Uses `sing-box` **`v1.14.12`** native `openvpn-client` endpoint (`with_openvpn`, `with_gvisor`).
- Supports standard `.ovpn` profiles (TLS mode, static key, UDP/TCP, `username`/`password`, `data-ciphers`, `tls-auth`, `tls-crypt`, `tls-crypt-v2`, `mssfix`, `fragment`, `verify-x509-name`, `remote-cert-tls`). Non-standard patched servers (such as custom OpenVPN XOR patches) are outside upstream `sing-openvpn`.
- On **Windows**, install 64-bit Go (`windows/amd64`) before building `libbox.aar` locally; 32-bit Go (`windows/386`) works for `tools/openbox-cli` only.
