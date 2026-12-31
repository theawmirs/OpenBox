# OpenBox `ovpn://v1` URI & Subscription Specification

This specification is shared between `tools/openbox-cli` (Go) and `android/` (Kotlin).
Both implementations must produce and accept byte-compatible payloads.

## 1. URI Format

```text
ovpn://v1/<base64url-payload>[#<url-encoded-name>]
```

- Scheme: `ovpn`
- Authority / Version host: `v1`
- Path: single leading `/` followed by **unpadded Base64url** (RFC 4648 §5, no `=`, no newlines) of the zlib-compressed binary envelope.
- Fragment (optional): UTF-8 profile display name, URL-encoded (percent-encoding, spaces as `%20`). If omitted, decoders use TLV tag `0x12` (`name`), or fall back to `<server>:<port>`.

## 2. Compression

- Algorithm: **RFC 1950 zlib stream** (Go `compress/zlib`, Android `java.util.zip.Deflater` / `Inflater`, default/best compression level).
- Safety limit: decoders MUST enforce a maximum inflated size of **1 MiB** (`1048576` bytes) to prevent zip-bomb attacks.

## 3. Binary Envelope (Uncompressed Payload)

- Byte `0`: Format version byte = `0x01`.
- Remaining bytes: sequence of TLV records until EOF:

```text
[tag: uint8] [length: uint32 big-endian] [value: length bytes]
```

### Defined Tags

| Tag | Name | Encoding | Repeatable |
|---|---|---|---|
| `0x01` | `config` | UTF-8 normalized OpenVPN directives (inline `<ca>`, `<cert>`, `<key>`, `<tls-auth>`, `<tls-crypt>`, `<tls-crypt-v2>`, `<secret>`, `<extra-certs>` blocks stripped; comments/blank lines removed) | No |
| `0x02` | `ca` | Raw X.509 DER bytes (fallback: `0x00` + UTF-8 PEM if not a clean single cert? Note: raw DER always starts with `0x30`, never `0x00`!) | Yes |
| `0x03` | `cert` | Raw X.509 DER bytes (fallback: `0x00` + UTF-8 text) | Yes |
| `0x04` | `key` | 1-byte subtype prefix + payload: `0x01`=`RSA PRIVATE KEY` DER, `0x02`=`PRIVATE KEY` (PKCS#8) DER, `0x03`=`EC PRIVATE KEY` DER, `0x04`=`ENCRYPTED PRIVATE KEY` DER, `0x00`=raw UTF-8 PEM fallback | No |
| `0x05` | `tls-auth` | 1-byte subtype prefix + payload: `0x01`=256-byte decoded OpenVPN Static key V1, `0x00`=raw UTF-8 text fallback | No |
| `0x06` | `tls-crypt` | Same encoding as `0x05` | No |
| `0x07` | `tls-crypt-v2` | 1-byte subtype prefix + payload: `0x01`=decoded base64 body of `OpenVPN tls-crypt-v2 client key` (or `server key` as `0x02`), `0x00`=raw UTF-8 text fallback | No |
| `0x08` | `secret` | Same encoding as `0x05` | No |
| `0x09` | `extra-certs` | Raw X.509 DER bytes (fallback: `0x00` + UTF-8 text) | Yes |
| `0x10` | `username` | UTF-8 string | No |
| `0x11` | `password` | UTF-8 string | No |
| `0x12` | `name` | UTF-8 display name | No |
| `0x13` | `group` | UTF-8 group/category name | No |
| `0x14` | `key-direction` | UTF-8 string (`0` or `1`) | No |

Unknown tags MUST be skipped gracefully by decoders for forward compatibility.

### Why Binary TLV + DER/Hex Stripping?

Standard `.ovpn` files embed PEM Base64 certificates and hex-encoded 256-byte static keys.
Stripping PEM wrappers → raw DER and hex → raw 256 bytes before zlib compression cuts URI length significantly (~30–50% smaller than naive `zlib(base64(.ovpn))`), making links easier to share in chat apps and QR codes.

## 4. Subscription Formats (`https://...`)

Clients accept three response formats (auto-detected):

1. **JSON (`OpenBoxSubscription` v1)** — recommended:
   ```json
   {
     "version": 1,
     "name": "OpenBox Pool",
     "update_interval_hours": 12,
     "profiles": [
       {
         "name": "Germany 01",
         "group": "EU",
         "uri": "ovpn://v1/..."
       }
     ]
   }
   ```
   A profile entry MAY include `"ovpn"` (raw `.ovpn` text) instead of `"uri"` if preferred, though `"uri"` is recommended.

2. **Plaintext URI list**: one `ovpn://v1/...` URI per line (blank lines and `#` comment lines ignored).

3. **Base64-encoded URI list**: standard or URL-safe Base64 decoding to format (2), matching v2rayNG subscription conventions.
