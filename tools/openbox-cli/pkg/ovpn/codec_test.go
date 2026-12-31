package ovpn

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"encoding/pem"
	"math/big"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func generateTestCertAndKey(t *testing.T, cn string) (certPEM string, keyPEM string) {
	t.Helper()
	priv, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatalf("generate key: %v", err)
	}
	tpl := x509.Certificate{
		SerialNumber: big.NewInt(1),
		Subject:      pkix.Name{CommonName: cn},
		NotBefore:    time.Now().Add(-time.Hour),
		NotAfter:     time.Now().Add(24 * time.Hour),
		KeyUsage:     x509.KeyUsageDigitalSignature | x509.KeyUsageCertSign,
		IsCA:         true,
	}
	der, err := x509.CreateCertificate(rand.Reader, &tpl, &tpl, &priv.PublicKey, priv)
	if err != nil {
		t.Fatalf("create cert: %v", err)
	}
	keyDER, err := x509.MarshalPKCS8PrivateKey(priv)
	if err != nil {
		t.Fatalf("marshal key: %v", err)
	}
	certPEM = strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der})))
	keyPEM = strings.TrimSpace(string(pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: keyDER})))
	return certPEM, keyPEM
}

func makeStaticKeyV1(seed byte) string {
	buf := make([]byte, 256)
	for i := range buf {
		buf[i] = byte((int(seed) + i*7) & 0xff)
	}
	h := hex.EncodeToString(buf)
	var b strings.Builder
	b.WriteString("-----BEGIN OpenVPN Static key V1-----\n")
	for i := 0; i < len(h); i += 32 {
		b.WriteString(h[i : i+32])
		b.WriteByte('\n')
	}
	b.WriteString("-----END OpenVPN Static key V1-----")
	return b.String()
}

func TestRoundTripEncodeDecode(t *testing.T) {
	caPEM, _ := generateTestCertAndKey(t, "OpenBox Test CA")
	certPEM, keyPEM := generateTestCertAndKey(t, "OpenBox Test Client")
	tlsCrypt := makeStaticKeyV1(0x42)

	sample := strings.Join([]string{
		"client",
		"dev tun",
		"proto udp",
		"remote vpn.example.com 1194",
		"remote backup.example.com 443 tcp",
		"resolv-retry infinite",
		"nobind",
		"persist-key",
		"persist-tun",
		"remote-cert-tls server",
		"data-ciphers CHACHA20-POLY1305:AES-256-GCM",
		"auth SHA256",
		"auth-user-pass",
		"mssfix 1400",
		"tls-version-min 1.2",
		"<ca>",
		caPEM,
		"</ca>",
		"<cert>",
		certPEM,
		"</cert>",
		"<key>",
		keyPEM,
		"</key>",
		"<tls-crypt>",
		tlsCrypt,
		"</tls-crypt>",
	}, "\n")

	cfg, err := Parse(sample)
	if err != nil {
		t.Fatalf("Parse failed: %v", err)
	}
	cfg.Name = "آلمان 01"
	cfg.Group = "Europe"
	cfg.Username = "alice"
	cfg.Password = "s3cr3t!"

	uri, err := EncodeURI(cfg)
	if err != nil {
		t.Fatalf("EncodeURI failed: %v", err)
	}
	if !strings.HasPrefix(uri, "ovpn://v1/") {
		t.Fatalf("unexpected URI prefix: %s", uri)
	}
	if len(uri) >= len(sample) {
		t.Fatalf("expected compact URI shorter than raw sample: uri=%d raw=%d", len(uri), len(sample))
	}

	decoded, err := DecodeURI(uri)
	if err != nil {
		t.Fatalf("DecodeURI failed: %v", err)
	}
	if decoded.Name != "آلمان 01" {
		t.Errorf("Name mismatch: got %q", decoded.Name)
	}
	if decoded.Group != "Europe" {
		t.Errorf("Group mismatch: got %q", decoded.Group)
	}
	if decoded.Username != "alice" || decoded.Password != "s3cr3t!" {
		t.Errorf("credentials mismatch: %q / %q", decoded.Username, decoded.Password)
	}
	if decoded.CA != caPEM {
		t.Errorf("CA mismatch")
	}
	if decoded.Cert != certPEM {
		t.Errorf("Cert mismatch")
	}
	if decoded.Key != keyPEM {
		t.Errorf("Key mismatch")
	}
	if decoded.TLSCrypt != tlsCrypt {
		t.Errorf("TLSCrypt mismatch")
	}
	if len(decoded.Remotes) != 2 || decoded.Remotes[1].Proto != "tcp" || decoded.Remotes[1].Port != 443 {
		t.Errorf("Remotes mismatch: %+v", decoded.Remotes)
	}
	if decoded.MSSFix != 1400 || decoded.Auth != "SHA256" || len(decoded.DataCiphers) != 2 {
		t.Errorf("parsed directives mismatch: %+v", decoded)
	}

	rendered := Render(decoded)
	reparsed, err := Parse(rendered)
	if err != nil {
		t.Fatalf("re-parse rendered .ovpn failed: %v", err)
	}
	if reparsed.CA != caPEM || reparsed.TLSCrypt != tlsCrypt {
		t.Errorf("rendered round-trip lost inline blocks")
	}
}

func TestSingBoxGeneration(t *testing.T) {
	caPEM, _ := generateTestCertAndKey(t, "CA")
	cfg, err := Parse("client\ndev tun\nproto udp\nremote example.org 1194\ndata-ciphers AES-256-GCM\nauth SHA256\n<ca>\n" + caPEM + "\n</ca>\n")
	if err != nil {
		t.Fatal(err)
	}
	cfg.Username = "u"
	cfg.Password = "p"
	cfg.TLSCrypt = makeStaticKeyV1(7)

	out, err := BuildSingBoxConfig(cfg, SingBoxOptions{
		Mode:          "bypass-iran",
		BlockAds:      true,
		SplitDNS:      true,
		DirectDomains: []string{"mybank.ir"},
		ProxyDomains:  []string{"example.net"},
	})
	if err != nil {
		t.Fatalf("BuildSingBoxConfig failed: %v", err)
	}

	var doc map[string]any
	if err := json.Unmarshal(out, &doc); err != nil {
		t.Fatalf("invalid JSON: %v", err)
	}
	endpoints := doc["endpoints"].([]any)
	ep := endpoints[0].(map[string]any)
	if ep["type"] != "openvpn-client" || ep["tag"] != "ovpn-out" {
		t.Fatalf("unexpected endpoint: %+v", ep)
	}
	dns := doc["dns"].(map[string]any)
	servers := dns["servers"].([]any)
	if servers[0].(map[string]any)["type"] != "udp" {
		t.Fatalf("expected typed DNS server, got %+v", servers[0])
	}
}

func TestSubscriptionFormatsAndInvalidURIs(t *testing.T) {
	dir := t.TempDir()
	caPEM, _ := generateTestCertAndKey(t, "CA")
	ovpnText := "client\ndev tun\nproto udp\nremote de1.example.com 1194\n<ca>\n" + caPEM + "\n</ca>\n"
	if err := os.WriteFile(filepath.Join(dir, "Germany-01.ovpn"), []byte(ovpnText), 0600); err != nil {
		t.Fatal(err)
	}
	sub, err := BuildSubscriptionFromDir(dir, "Pool", "EU", 6)
	if err != nil {
		t.Fatal(err)
	}
	if len(sub.Profiles) != 1 || sub.Profiles[0].Name != "Germany-01" {
		t.Fatalf("unexpected sub profiles: %+v", sub.Profiles)
	}

	b64, _, err := FormatSubscription(sub, "base64")
	if err != nil {
		t.Fatal(err)
	}
	plain, err := base64.StdEncoding.DecodeString(string(b64))
	if err != nil || !strings.HasPrefix(string(plain), "ovpn://v1/") {
		t.Fatalf("unexpected base64 subscription content: %q (err=%v)", string(plain), err)
	}

	if _, err := DecodeURI("vless://abc"); err == nil {
		t.Errorf("expected error for non-ovpn URI")
	}
	if _, err := DecodeURI("ovpn://v1/!!!invalid!!!"); err == nil {
		t.Errorf("expected error for malformed base64url")
	}
}
