package ovpn

import (
	"fmt"
	"net"
	"strconv"
	"strings"
)

// NormalizeNewlines converts CRLF and CR line endings to LF.
func NormalizeNewlines(s string) string {
	s = strings.ReplaceAll(s, "\r\n", "\n")
	s = strings.ReplaceAll(s, "\r", "\n")
	return s
}

// Parse parses an .ovpn file text into a structured Config.
func Parse(raw string) (*Config, error) {
	cfg := &Config{}
	lines := strings.Split(NormalizeNewlines(raw), "\n")
	var directiveLines []string

	var activeTag string
	var blockBuf []string

	flushBlock := func(tag string, body string) {
		trimmed := strings.TrimSpace(body)
		if trimmed == "" {
			return
		}
		switch tag {
		case "ca":
			cfg.CA = trimmed
		case "cert":
			cfg.Cert = trimmed
		case "key":
			cfg.Key = trimmed
		case "extra-certs":
			cfg.ExtraCerts = trimmed
		case "tls-auth":
			cfg.TLSAuth = trimmed
		case "tls-crypt":
			cfg.TLSCrypt = trimmed
		case "tls-crypt-v2":
			cfg.TLSCryptV2 = trimmed
		case "secret":
			cfg.Secret = trimmed
		default:
			// Preserve unknown inline blocks inside directives so nothing is silently lost.
			directiveLines = append(directiveLines, "<"+tag+">")
			directiveLines = append(directiveLines, trimmed)
			directiveLines = append(directiveLines, "</"+tag+">")
		}
	}

	for i, line := range lines {
		trimmed := strings.TrimSpace(line)
		if activeTag != "" {
			if strings.EqualFold(trimmed, "</"+activeTag+">") {
				flushBlock(activeTag, strings.Join(blockBuf, "\n"))
				activeTag = ""
				blockBuf = nil
				continue
			}
			blockBuf = append(blockBuf, trimmed)
			continue
		}

		// Skip blank lines and full-line comments
		if trimmed == "" || strings.HasPrefix(trimmed, "#") || strings.HasPrefix(trimmed, ";") {
			continue
		}

		// Opening inline XML-like block tag
		if strings.HasPrefix(trimmed, "<") && strings.HasSuffix(trimmed, ">") && !strings.HasPrefix(trimmed, "</") {
			tag := strings.ToLower(strings.TrimSpace(trimmed[1 : len(trimmed)-1]))
			if tag != "" {
				activeTag = tag
				blockBuf = nil
				continue
			}
		}

		// Handle special auth-user-pass / key-direction lines while keeping normalized directives
		fields := tokenizeDirective(trimmed)
		if len(fields) == 0 {
			continue
		}
		cmd := strings.ToLower(fields[0])
		switch cmd {
		case "key-direction":
			if len(fields) >= 2 {
				cfg.KeyDirection = fields[1]
				continue
			}
		case "tls-auth":
			// Strip trailing direction arg if inline key is used, store direction in KeyDirection
			if len(fields) >= 3 && (fields[1] == "[inline]" || fields[1] == "inline") {
				cfg.KeyDirection = fields[2]
				continue
			}
		}

		directiveLines = append(directiveLines, trimmed)
		parseDirective(cfg, cmd, fields[1:])
		_ = i
	}

	if activeTag != "" {
		return nil, fmt.Errorf("unclosed inline block <%s>", activeTag)
	}

	// Default remote port/proto inheritance
	for i := range cfg.Remotes {
		if cfg.Remotes[i].Port == 0 {
			cfg.Remotes[i].Port = 1194
		}
		if cfg.Remotes[i].Proto == "" {
			if cfg.Proto != "" {
				cfg.Remotes[i].Proto = normalizeProto(cfg.Proto)
			} else {
				cfg.Remotes[i].Proto = "udp"
			}
		}
	}
	if cfg.Proto == "" && len(cfg.Remotes) > 0 {
		cfg.Proto = cfg.Remotes[0].Proto
	}
	cfg.Proto = normalizeProto(cfg.Proto)
	cfg.Directives = strings.Join(directiveLines, "\n")
	return cfg, nil
}

// ParseDirectivesInto reparses normalized directive lines to populate typed fields
// after decoding a compact ovpn://v1 URI.
func ParseDirectivesInto(cfg *Config) {
	cfg.Remotes = nil
	cfg.Proto = ""
	cfg.Cipher = ""
	cfg.DataCiphers = nil
	cfg.DataCiphersFallback = ""
	cfg.Auth = ""
	cfg.TLSVersionMin = ""
	cfg.TLSVersionMax = ""
	cfg.RemoteCertTLS = ""
	cfg.VerifyX509Name = ""
	cfg.VerifyX509Type = ""
	cfg.MSSFix = 0
	cfg.MSSFixDisabled = false
	cfg.Fragment = 0
	cfg.CompLZO = ""
	cfg.Compress = ""
	cfg.AllowCompression = ""
	cfg.AuthUserPass = false
	cfg.RemoteRandom = false

	for _, line := range strings.Split(NormalizeNewlines(cfg.Directives), "\n") {
		trimmed := strings.TrimSpace(line)
		if trimmed == "" || strings.HasPrefix(trimmed, "#") || strings.HasPrefix(trimmed, ";") {
			continue
		}
		fields := tokenizeDirective(trimmed)
		if len(fields) == 0 {
			continue
		}
		parseDirective(cfg, strings.ToLower(fields[0]), fields[1:])
	}

	for i := range cfg.Remotes {
		if cfg.Remotes[i].Port == 0 {
			cfg.Remotes[i].Port = 1194
		}
		if cfg.Remotes[i].Proto == "" {
			if cfg.Proto != "" {
				cfg.Remotes[i].Proto = normalizeProto(cfg.Proto)
			} else {
				cfg.Remotes[i].Proto = "udp"
			}
		}
	}
	if cfg.Proto == "" && len(cfg.Remotes) > 0 {
		cfg.Proto = cfg.Remotes[0].Proto
	}
	cfg.Proto = normalizeProto(cfg.Proto)
}

func parseDirective(cfg *Config, cmd string, args []string) {
	switch cmd {
	case "remote":
		if len(args) >= 1 {
			ep := RemoteEndpoint{Host: args[0], Port: 1194}
			if len(args) >= 2 {
				if p, err := strconv.Atoi(args[1]); err == nil && p > 0 && p <= 65535 {
					ep.Port = p
				} else {
					ep.Proto = normalizeProto(args[1])
				}
			}
			if len(args) >= 3 {
				ep.Proto = normalizeProto(args[2])
			}
			cfg.Remotes = append(cfg.Remotes, ep)
		}
	case "proto":
		if len(args) >= 1 {
			cfg.Proto = normalizeProto(args[0])
		}
	case "remote-random":
		cfg.RemoteRandom = true
	case "cipher":
		if len(args) >= 1 {
			cfg.Cipher = args[0]
		}
	case "data-ciphers", "ncp-ciphers":
		if len(args) >= 1 {
			parts := strings.Split(args[0], ":")
			cfg.DataCiphers = nil
			for _, p := range parts {
				p = strings.TrimSpace(p)
				if p != "" {
					cfg.DataCiphers = append(cfg.DataCiphers, p)
				}
			}
		}
	case "data-ciphers-fallback":
		if len(args) >= 1 {
			cfg.DataCiphersFallback = args[0]
		}
	case "auth":
		if len(args) >= 1 {
			cfg.Auth = args[0]
		}
	case "auth-user-pass":
		cfg.AuthUserPass = true
	case "key-direction":
		if len(args) >= 1 {
			cfg.KeyDirection = args[0]
		}
	case "tls-version-min":
		if len(args) >= 1 {
			cfg.TLSVersionMin = args[0]
		}
	case "tls-version-max":
		if len(args) >= 1 {
			cfg.TLSVersionMax = args[0]
		}
	case "remote-cert-tls":
		if len(args) >= 1 {
			cfg.RemoteCertTLS = strings.ToLower(args[0])
		}
	case "verify-x509-name":
		if len(args) >= 1 {
			cfg.VerifyX509Name = args[0]
		}
		if len(args) >= 2 {
			cfg.VerifyX509Type = strings.ToLower(args[1])
		}
	case "mssfix":
		if len(args) >= 1 {
			if args[0] == "0" {
				cfg.MSSFixDisabled = true
			} else if n, err := strconv.Atoi(args[0]); err == nil && n > 0 {
				cfg.MSSFix = n
			}
		}
	case "fragment":
		if len(args) >= 1 {
			if n, err := strconv.Atoi(args[0]); err == nil && n > 0 {
				cfg.Fragment = n
			}
		}
	case "comp-lzo":
		if len(args) >= 1 {
			cfg.CompLZO = strings.ToLower(args[0])
		} else {
			cfg.CompLZO = "adaptive"
		}
	case "compress":
		if len(args) >= 1 {
			cfg.Compress = strings.ToLower(args[0])
		} else {
			cfg.Compress = "stub-v2"
		}
	case "allow-compression":
		if len(args) >= 1 {
			cfg.AllowCompression = strings.ToLower(args[0])
		}
	}
}

// Render serializes a Config back into a valid self-contained .ovpn file text.
func Render(cfg *Config) string {
	var b strings.Builder
	dir := strings.TrimSpace(NormalizeNewlines(cfg.Directives))
	if dir != "" {
		b.WriteString(dir)
		b.WriteByte('\n')
	}
	if cfg.KeyDirection != "" && cfg.TLSAuth != "" {
		b.WriteString("key-direction ")
		b.WriteString(cfg.KeyDirection)
		b.WriteByte('\n')
	}
	writeInline := func(tag, value string) {
		v := strings.TrimSpace(value)
		if v == "" {
			return
		}
		b.WriteByte('\n')
		b.WriteString("<")
		b.WriteString(tag)
		b.WriteString(">\n")
		b.WriteString(v)
		b.WriteString("\n</")
		b.WriteString(tag)
		b.WriteString(">\n")
	}
	writeInline("ca", cfg.CA)
	writeInline("cert", cfg.Cert)
	writeInline("key", cfg.Key)
	writeInline("extra-certs", cfg.ExtraCerts)
	writeInline("tls-auth", cfg.TLSAuth)
	writeInline("tls-crypt", cfg.TLSCrypt)
	writeInline("tls-crypt-v2", cfg.TLSCryptV2)
	writeInline("secret", cfg.Secret)
	return b.String()
}

func normalizeProto(p string) string {
	p = strings.ToLower(strings.TrimSpace(p))
	switch {
	case strings.HasPrefix(p, "tcp"):
		return "tcp"
	case strings.HasPrefix(p, "udp"):
		return "udp"
	case p == "":
		return "udp"
	default:
		return p
	}
}

func formatHostPort(host string, port int) string {
	if port <= 0 {
		return host
	}
	return net.JoinHostPort(host, strconv.Itoa(port))
}

// tokenizeDirective splits an OpenVPN directive respecting single/double quotes and backslash escapes.
func tokenizeDirective(line string) []string {
	var tokens []string
	var cur strings.Builder
	var quote rune
	escaped := false
	inToken := false

	for _, r := range line {
		if escaped {
			cur.WriteRune(r)
			escaped = false
			inToken = true
			continue
		}
		if r == '\\' && quote != '\'' {
			escaped = true
			inToken = true
			continue
		}
		if quote != 0 {
			if r == quote {
				quote = 0
			} else {
				cur.WriteRune(r)
			}
			continue
		}
		if r == '"' || r == '\'' {
			quote = r
			inToken = true
			continue
		}
		if r == '#' || r == ';' {
			break
		}
		if r == ' ' || r == '\t' {
			if inToken {
				tokens = append(tokens, cur.String())
				cur.Reset()
				inToken = false
			}
			continue
		}
		cur.WriteRune(r)
		inToken = true
	}
	if inToken {
		tokens = append(tokens, cur.String())
	}
	return tokens
}
