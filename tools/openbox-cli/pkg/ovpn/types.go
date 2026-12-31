package ovpn

// RemoteEndpoint represents a single OpenVPN remote entry.
type RemoteEndpoint struct {
	Host  string `json:"host"`
	Port  int    `json:"port"`
	Proto string `json:"proto,omitempty"` // "udp" or "tcp"
}

// Config is the structured representation of an OpenVPN profile shared across
// .ovpn parsing, ovpn://v1 URI encoding/decoding, and sing-box JSON generation.
type Config struct {
	Name         string           `json:"name,omitempty"`
	Group        string           `json:"group,omitempty"`
	Directives   string           `json:"directives"` // Normalized directives without inline blocks
	Remotes      []RemoteEndpoint `json:"remotes,omitempty"`
	Proto        string           `json:"proto,omitempty"`
	KeyDirection string           `json:"key_direction,omitempty"`
	Username     string           `json:"username,omitempty"`
	Password     string           `json:"password,omitempty"`

	// Inline cryptographic blocks (normalized PEM / OpenVPN key text)
	CA          string `json:"ca,omitempty"`
	Cert        string `json:"cert,omitempty"`
	Key         string `json:"key,omitempty"`
	ExtraCerts  string `json:"extra_certs,omitempty"`
	TLSAuth     string `json:"tls_auth,omitempty"`
	TLSCrypt    string `json:"tls_crypt,omitempty"`
	TLSCryptV2  string `json:"tls_crypt_v2,omitempty"`
	Secret      string `json:"secret,omitempty"`

	// Common parsed directive attributes used by sing-box config builder
	Cipher              string   `json:"cipher,omitempty"`
	DataCiphers         []string `json:"data_ciphers,omitempty"`
	DataCiphersFallback string   `json:"data_ciphers_fallback,omitempty"`
	Auth                string   `json:"auth,omitempty"`
	TLSVersionMin       string   `json:"tls_version_min,omitempty"`
	TLSVersionMax       string   `json:"tls_version_max,omitempty"`
	RemoteCertTLS       string   `json:"remote_cert_tls,omitempty"`
	VerifyX509Name      string   `json:"verify_x509_name,omitempty"`
	VerifyX509Type      string   `json:"verify_x509_type,omitempty"`
	MSSFix              int      `json:"mss_fix,omitempty"`
	MSSFixDisabled      bool     `json:"mss_fix_disabled,omitempty"`
	Fragment            int      `json:"fragment,omitempty"`
	CompLZO             string   `json:"comp_lzo,omitempty"`
	Compress            string   `json:"compress,omitempty"`
	AllowCompression    string   `json:"allow_compression,omitempty"`
	AuthUserPass        bool     `json:"auth_user_pass,omitempty"`
	RemoteRandom        bool     `json:"remote_random,omitempty"`
}

// PrimaryRemote returns the first remote host:port or an empty string.
func (c *Config) PrimaryRemote() string {
	if len(c.Remotes) == 0 {
		return ""
	}
	r := c.Remotes[0]
	return formatHostPort(r.Host, r.Port)
}
