package ovpn

import (
	"bytes"
	"compress/zlib"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"net/url"
	"strings"
)

const (
	URIScheme         = "ovpn"
	URIVersionHost    = "v1"
	EnvelopeVersionV1 = 0x01
	MaxInflatedSize   = 1 << 20 // 1 MiB zip-bomb guard

	tagConfig       byte = 0x01
	tagCA           byte = 0x02
	tagCert         byte = 0x03
	tagKey          byte = 0x04
	tagTLSAuth      byte = 0x05
	tagTLSCrypt     byte = 0x06
	tagTLSCryptV2   byte = 0x07
	tagSecret       byte = 0x08
	tagExtraCerts   byte = 0x09
	tagUsername     byte = 0x10
	tagPassword     byte = 0x11
	tagName         byte = 0x12
	tagGroup        byte = 0x13
	tagKeyDirection byte = 0x14

	keySubRawFallback byte = 0x00
	keySubRSAPKCS1    byte = 0x01
	keySubPKCS8       byte = 0x02
	keySubEC          byte = 0x03
	keySubEncrypted   byte = 0x04

	staticKeyFallback byte = 0x00
	staticKeyV1Raw    byte = 0x01

	cryptV2Fallback byte = 0x00
	cryptV2Client   byte = 0x01
	cryptV2Server   byte = 0x02
)

// EncodeURI converts a Config into the compact ovpn://v1/<base64url>[#<name>] URI format.
func EncodeURI(cfg *Config) (string, error) {
	if cfg == nil {
		return "", errors.New("config is nil")
	}
	payload, err := MarshalEnvelope(cfg)
	if err != nil {
		return "", err
	}

	var compressed bytes.Buffer
	zw, err := zlib.NewWriterLevel(&compressed, zlib.BestCompression)
	if err != nil {
		return "", err
	}
	if _, err := zw.Write(payload); err != nil {
		_ = zw.Close()
		return "", err
	}
	if err := zw.Close(); err != nil {
		return "", err
	}

	encoded := base64.RawURLEncoding.EncodeToString(compressed.Bytes())
	uri := URIScheme + "://" + URIVersionHost + "/" + encoded
	if strings.TrimSpace(cfg.Name) != "" {
		uri += "#" + url.PathEscape(strings.TrimSpace(cfg.Name))
	}
	return uri, nil
}

// DecodeURI parses and inflates an ovpn://v1/<base64url>[#<name>] URI into a Config.
func DecodeURI(rawURI string) (*Config, error) {
	rawURI = strings.TrimSpace(rawURI)
	prefix := URIScheme + "://" + URIVersionHost + "/"
	if !strings.HasPrefix(strings.ToLower(rawURI), prefix) {
		return nil, fmt.Errorf("invalid URI: expected prefix %q", prefix)
	}
	rest := rawURI[len(prefix):]

	var encoded string
	var fragName string
	if idx := strings.IndexByte(rest, '#'); idx >= 0 {
		encoded = rest[:idx]
		fragRaw := rest[idx+1:]
		if unescaped, err := url.PathUnescape(fragRaw); err == nil {
			fragName = unescaped
		} else {
			fragName = fragRaw
		}
	} else {
		encoded = rest
	}
	// Tolerate whitespace or accidental padding in pasted links.
	encoded = strings.TrimRight(strings.ReplaceAll(encoded, " ", ""), "=")

	compressed, err := base64.RawURLEncoding.DecodeString(encoded)
	if err != nil {
		return nil, fmt.Errorf("invalid base64url payload: %w", err)
	}

	zr, err := zlib.NewReader(bytes.NewReader(compressed))
	if err != nil {
		return nil, fmt.Errorf("invalid zlib stream: %w", err)
	}
	defer zr.Close()

	limited := io.LimitReader(zr, MaxInflatedSize+1)
	payload, err := io.ReadAll(limited)
	if err != nil {
		return nil, fmt.Errorf("failed decompressing payload: %w", err)
	}
	if len(payload) > MaxInflatedSize {
		return nil, fmt.Errorf("decompressed payload exceeds max allowed size (%d bytes)", MaxInflatedSize)
	}

	cfg, err := UnmarshalEnvelope(payload)
	if err != nil {
		return nil, err
	}
	if cfg.Name == "" && fragName != "" {
		cfg.Name = fragName
	} else if fragName != "" {
		// Fragment is the user-visible label in shared links; prefer it when present.
		cfg.Name = fragName
	}
	if cfg.Name == "" {
		cfg.Name = cfg.PrimaryRemote()
	}
	return cfg, nil
}

// MarshalEnvelope packs a Config into the uncompressed v1 binary TLV envelope.
func MarshalEnvelope(cfg *Config) ([]byte, error) {
	var buf bytes.Buffer
	buf.WriteByte(EnvelopeVersionV1)

	writeTLV := func(tag byte, val []byte) {
		if len(val) == 0 {
			return
		}
		buf.WriteByte(tag)
		var lenBuf [4]byte
		binary.BigEndian.PutUint32(lenBuf[:], uint32(len(val)))
		buf.Write(lenBuf[:])
		buf.Write(val)
	}

	if d := strings.TrimSpace(NormalizeNewlines(cfg.Directives)); d != "" {
		writeTLV(tagConfig, []byte(d))
	}
	for _, entry := range packCertBlocks(cfg.CA) {
		writeTLV(tagCA, entry)
	}
	for _, entry := range packCertBlocks(cfg.Cert) {
		writeTLV(tagCert, entry)
	}
	for _, entry := range packCertBlocks(cfg.ExtraCerts) {
		writeTLV(tagExtraCerts, entry)
	}
	if k := strings.TrimSpace(cfg.Key); k != "" {
		writeTLV(tagKey, packKeyBlock(k))
	}
	if s := strings.TrimSpace(cfg.TLSAuth); s != "" {
		writeTLV(tagTLSAuth, packStaticKeyV1(s))
	}
	if s := strings.TrimSpace(cfg.TLSCrypt); s != "" {
		writeTLV(tagTLSCrypt, packStaticKeyV1(s))
	}
	if s := strings.TrimSpace(cfg.TLSCryptV2); s != "" {
		writeTLV(tagTLSCryptV2, packCryptV2(s))
	}
	if s := strings.TrimSpace(cfg.Secret); s != "" {
		writeTLV(tagSecret, packStaticKeyV1(s))
	}
	writeTLV(tagUsername, []byte(cfg.Username))
	writeTLV(tagPassword, []byte(cfg.Password))
	writeTLV(tagName, []byte(strings.TrimSpace(cfg.Name)))
	writeTLV(tagGroup, []byte(strings.TrimSpace(cfg.Group)))
	writeTLV(tagKeyDirection, []byte(strings.TrimSpace(cfg.KeyDirection)))

	return buf.Bytes(), nil
}

// UnmarshalEnvelope unpacks a v1 binary TLV envelope into a Config.
func UnmarshalEnvelope(payload []byte) (*Config, error) {
	if len(payload) < 1 {
		return nil, errors.New("empty envelope")
	}
	if payload[0] != EnvelopeVersionV1 {
		return nil, fmt.Errorf("unsupported envelope version: 0x%02x", payload[0])
	}

	cfg := &Config{}
	var caBlocks, certBlocks, extraCertBlocks []string

	pos := 1
	for pos < len(payload) {
		if pos+5 > len(payload) {
			return nil, errors.New("truncated TLV header")
		}
		tag := payload[pos]
		length := int(binary.BigEndian.Uint32(payload[pos+1 : pos+5]))
		pos += 5
		if length < 0 || pos+length > len(payload) {
			return nil, fmt.Errorf("truncated TLV value for tag 0x%02x", tag)
		}
		val := payload[pos : pos+length]
		pos += length

		switch tag {
		case tagConfig:
			cfg.Directives = string(val)
		case tagCA:
			caBlocks = append(caBlocks, unpackCertBlock(val))
		case tagCert:
			certBlocks = append(certBlocks, unpackCertBlock(val))
		case tagExtraCerts:
			extraCertBlocks = append(extraCertBlocks, unpackCertBlock(val))
		case tagKey:
			s, err := unpackKeyBlock(val)
			if err != nil {
				return nil, err
			}
			cfg.Key = s
		case tagTLSAuth:
			s, err := unpackStaticKeyV1(val)
			if err != nil {
				return nil, err
			}
			cfg.TLSAuth = s
		case tagTLSCrypt:
			s, err := unpackStaticKeyV1(val)
			if err != nil {
				return nil, err
			}
			cfg.TLSCrypt = s
		case tagTLSCryptV2:
			s, err := unpackCryptV2(val)
			if err != nil {
				return nil, err
			}
			cfg.TLSCryptV2 = s
		case tagSecret:
			s, err := unpackStaticKeyV1(val)
			if err != nil {
				return nil, err
			}
			cfg.Secret = s
		case tagUsername:
			cfg.Username = string(val)
		case tagPassword:
			cfg.Password = string(val)
		case tagName:
			cfg.Name = string(val)
		case tagGroup:
			cfg.Group = string(val)
		case tagKeyDirection:
			cfg.KeyDirection = string(val)
		default:
			// Unknown tags are skipped for forward compatibility.
		}
	}

	cfg.CA = strings.Join(caBlocks, "\n")
	cfg.Cert = strings.Join(certBlocks, "\n")
	cfg.ExtraCerts = strings.Join(extraCertBlocks, "\n")
	ParseDirectivesInto(cfg)
	return cfg, nil
}

func packCertBlocks(raw string) [][]byte {
	trimmed := strings.TrimSpace(NormalizeNewlines(raw))
	if trimmed == "" {
		return nil
	}
	var out [][]byte
	rest := []byte(trimmed)
	for {
		block, remaining := pem.Decode(rest)
		if block == nil {
			break
		}
		if block.Type == "CERTIFICATE" && len(block.Headers) == 0 && len(block.Bytes) > 0 && block.Bytes[0] == 0x30 {
			out = append(out, block.Bytes)
		} else {
			// Fallback preserves unusual certs/headers verbatim.
			fb := make([]byte, 0, 1+len(trimmed))
			fb = append(fb, 0x00)
			fb = append(fb, []byte(trimmed)...)
			return [][]byte{fb}
		}
		rest = remaining
	}
	if len(out) == 0 {
		fb := make([]byte, 0, 1+len(trimmed))
		fb = append(fb, 0x00)
		fb = append(fb, []byte(trimmed)...)
		return [][]byte{fb}
	}
	return out
}

func unpackCertBlock(val []byte) string {
	if len(val) == 0 {
		return ""
	}
	if val[0] == 0x00 {
		return string(val[1:])
	}
	return strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{
		Type:  "CERTIFICATE",
		Bytes: val,
	})))
}

func packKeyBlock(raw string) []byte {
	trimmed := strings.TrimSpace(NormalizeNewlines(raw))
	block, rest := pem.Decode([]byte(trimmed))
	if block != nil && len(bytes.TrimSpace(rest)) == 0 && len(block.Headers) == 0 {
		var sub byte
		switch block.Type {
		case "RSA PRIVATE KEY":
			sub = keySubRSAPKCS1
		case "PRIVATE KEY":
			sub = keySubPKCS8
		case "EC PRIVATE KEY":
			sub = keySubEC
		case "ENCRYPTED PRIVATE KEY":
			sub = keySubEncrypted
		}
		if sub != 0 {
			out := make([]byte, 1+len(block.Bytes))
			out[0] = sub
			copy(out[1:], block.Bytes)
			return out
		}
	}
	out := make([]byte, 1+len(trimmed))
	out[0] = keySubRawFallback
	copy(out[1:], trimmed)
	return out
}

func unpackKeyBlock(val []byte) (string, error) {
	if len(val) < 1 {
		return "", errors.New("empty key TLV")
	}
	sub := val[0]
	body := val[1:]
	switch sub {
	case keySubRawFallback:
		return string(body), nil
	case keySubRSAPKCS1:
		return strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{Type: "RSA PRIVATE KEY", Bytes: body}))), nil
	case keySubPKCS8:
		return strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: body}))), nil
	case keySubEC:
		return strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{Type: "EC PRIVATE KEY", Bytes: body}))), nil
	case keySubEncrypted:
		return strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{Type: "ENCRYPTED PRIVATE KEY", Bytes: body}))), nil
	default:
		return "", fmt.Errorf("unknown key subtype: 0x%02x", sub)
	}
}

func packStaticKeyV1(raw string) []byte {
	trimmed := strings.TrimSpace(NormalizeNewlines(raw))
	lines := strings.Split(trimmed, "\n")
	inBody := false
	hasBegin := false
	hasEnd := false
	var hexBuf strings.Builder

	for _, line := range lines {
		l := strings.TrimSpace(line)
		if l == "" || strings.HasPrefix(l, "#") {
			continue
		}
		lower := strings.ToLower(l)
		if lower == "-----begin openvpn static key v1-----" {
			inBody = true
			hasBegin = true
			continue
		}
		if lower == "-----end openvpn static key v1-----" {
			inBody = false
			hasEnd = true
			continue
		}
		if inBody {
			hexBuf.WriteString(l)
		}
	}

	if hasBegin && hasEnd && hexBuf.Len() == 512 {
		if decoded, err := hex.DecodeString(hexBuf.String()); err == nil && len(decoded) == 256 {
			out := make([]byte, 1+256)
			out[0] = staticKeyV1Raw
			copy(out[1:], decoded)
			return out
		}
	}

	out := make([]byte, 1+len(trimmed))
	out[0] = staticKeyFallback
	copy(out[1:], trimmed)
	return out
}

func unpackStaticKeyV1(val []byte) (string, error) {
	if len(val) < 1 {
		return "", errors.New("empty static key TLV")
	}
	switch val[0] {
	case staticKeyFallback:
		return string(val[1:]), nil
	case staticKeyV1Raw:
		if len(val[1:]) != 256 {
			return "", fmt.Errorf("invalid static key length: got %d, want 256", len(val[1:]))
		}
		hexStr := hex.EncodeToString(val[1:])
		var b strings.Builder
		b.WriteString("-----BEGIN OpenVPN Static key V1-----\n")
		for i := 0; i < len(hexStr); i += 32 {
			b.WriteString(hexStr[i : i+32])
			b.WriteByte('\n')
		}
		b.WriteString("-----END OpenVPN Static key V1-----")
		return b.String(), nil
	default:
		return "", fmt.Errorf("unknown static key subtype: 0x%02x", val[0])
	}
}

func packCryptV2(raw string) []byte {
	trimmed := strings.TrimSpace(NormalizeNewlines(raw))
	block, rest := pem.Decode([]byte(trimmed))
	if block != nil && len(bytes.TrimSpace(rest)) == 0 && len(block.Headers) == 0 {
		switch strings.ToLower(block.Type) {
		case "openvpn tls-crypt-v2 client key":
			out := make([]byte, 1+len(block.Bytes))
			out[0] = cryptV2Client
			copy(out[1:], block.Bytes)
			return out
		case "openvpn tls-crypt-v2 server key":
			out := make([]byte, 1+len(block.Bytes))
			out[0] = cryptV2Server
			copy(out[1:], block.Bytes)
			return out
		}
	}
	out := make([]byte, 1+len(trimmed))
	out[0] = cryptV2Fallback
	copy(out[1:], trimmed)
	return out
}

func unpackCryptV2(val []byte) (string, error) {
	if len(val) < 1 {
		return "", errors.New("empty tls-crypt-v2 TLV")
	}
	switch val[0] {
	case cryptV2Fallback:
		return string(val[1:]), nil
	case cryptV2Client:
		return strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{
			Type:  "OpenVPN tls-crypt-v2 client key",
			Bytes: val[1:],
		}))), nil
	case cryptV2Server:
		return strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{
			Type:  "OpenVPN tls-crypt-v2 server key",
			Bytes: val[1:],
		}))), nil
	default:
		return "", fmt.Errorf("unknown tls-crypt-v2 subtype: 0x%02x", val[0])
	}
}
