package ovpn

import (
	"encoding/json"
	"fmt"
	"strings"
)

// SingBoxOptions mirrors the routing/split-tunnel settings exposed in the Android app.
type SingBoxOptions struct {
	Mode              string   // "global" | "bypass-lan" | "bypass-iran" | "custom"
	BlockAds          bool
	SplitDNS          bool
	DirectDomains     []string
	ProxyDomains      []string
	DirectCIDRs       []string
	ProxyCIDRs        []string
	IncludePackages   []string
	ExcludePackages   []string
	RemoteDNS         string
	DirectDNS         string
	GeoSiteIRURL      string
	GeoIPIRURL        string
	GeoSiteAdsURL     string
	GeoSitePrivateURL string
}

const (
	DefaultGeoSiteIRURL      = "https://raw.githubusercontent.com/Chocolate4U/Iran-sing-box-rules/rule-set/geosite-ir.srs"
	DefaultGeoIPIRURL        = "https://raw.githubusercontent.com/Chocolate4U/Iran-sing-box-rules/rule-set/geoip-ir.srs"
	DefaultGeoSiteAdsURL     = "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-category-ads-all.srs"
	DefaultGeoSitePrivateURL = "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-private.srs"
)

// BuildSingBoxConfig produces a valid sing-box 1.14+ JSON configuration containing
// a native openvpn-client endpoint, TUN inbound, typed DNS, and routing rules.
func BuildSingBoxConfig(cfg *Config, opts SingBoxOptions) ([]byte, error) {
	if cfg == nil {
		return nil, fmt.Errorf("config is nil")
	}
	if len(cfg.Remotes) == 0 {
		return nil, fmt.Errorf("config has no remote endpoint")
	}
	if opts.Mode == "" {
		opts.Mode = "bypass-iran"
	}
	if opts.RemoteDNS == "" {
		opts.RemoteDNS = "1.1.1.1"
	}
	if opts.DirectDNS == "" {
		opts.DirectDNS = "8.8.8.8"
	}
	if opts.GeoSiteIRURL == "" {
		opts.GeoSiteIRURL = DefaultGeoSiteIRURL
	}
	if opts.GeoIPIRURL == "" {
		opts.GeoIPIRURL = DefaultGeoIPIRURL
	}
	if opts.GeoSiteAdsURL == "" {
		opts.GeoSiteAdsURL = DefaultGeoSiteAdsURL
	}
	if opts.GeoSitePrivateURL == "" {
		opts.GeoSitePrivateURL = DefaultGeoSitePrivateURL
	}

	endpoint := buildOpenVPNEndpoint(cfg)
	tunInbound := map[string]any{
		"type":         "tun",
		"tag":          "tun-in",
		"address":      []string{"172.18.0.1/30", "fdfe:dcba:9876::1/126"},
		"auto_route":   true,
		"strict_route": true,
		"stack":        "gvisor",
	}
	if len(opts.IncludePackages) > 0 {
		tunInbound["include_package"] = opts.IncludePackages
	} else if len(opts.ExcludePackages) > 0 {
		tunInbound["exclude_package"] = opts.ExcludePackages
	}

	ruleSets := []map[string]any{}
	routeRules := []map[string]any{
		{"action": "sniff", "sniffer": []string{"http", "tls", "quic", "dns"}},
		{"protocol": "dns", "action": "hijack-dns"},
	}
	dnsRules := []map[string]any{}

	if opts.BlockAds {
		ruleSets = append(ruleSets, remoteSRS("geosite-ads", opts.GeoSiteAdsURL))
		routeRules = append(routeRules, map[string]any{
			"rule_set": []string{"geosite-ads"},
			"action":   "reject",
		})
		dnsRules = append(dnsRules, map[string]any{
			"rule_set": []string{"geosite-ads"},
			"action":   "reject",
		})
	}

	// Custom proxy rules always have priority over bypass rules.
	if len(opts.ProxyDomains) > 0 {
		routeRules = append(routeRules, map[string]any{
			"domain_suffix": opts.ProxyDomains,
			"outbound":      "ovpn-out",
		})
		if opts.SplitDNS {
			dnsRules = append(dnsRules, map[string]any{
				"domain_suffix": opts.ProxyDomains,
				"server":        "dns-remote",
			})
		}
	}
	if len(opts.ProxyCIDRs) > 0 {
		routeRules = append(routeRules, map[string]any{
			"ip_cidr":  opts.ProxyCIDRs,
			"outbound": "ovpn-out",
		})
	}

	if len(opts.DirectDomains) > 0 {
		routeRules = append(routeRules, map[string]any{
			"domain_suffix": opts.DirectDomains,
			"outbound":      "direct",
		})
		if opts.SplitDNS {
			dnsRules = append(dnsRules, map[string]any{
				"domain_suffix": opts.DirectDomains,
				"server":        "dns-direct",
			})
		}
	}
	if len(opts.DirectCIDRs) > 0 {
		routeRules = append(routeRules, map[string]any{
			"ip_cidr":  opts.DirectCIDRs,
			"outbound": "direct",
		})
	}

	if opts.Mode == "bypass-lan" || opts.Mode == "bypass-iran" {
		ruleSets = append(ruleSets, remoteSRS("geosite-private", opts.GeoSitePrivateURL))
		routeRules = append(routeRules, map[string]any{
			"ip_is_private": true,
			"outbound":      "direct",
		})
		routeRules = append(routeRules, map[string]any{
			"rule_set": []string{"geosite-private"},
			"outbound": "direct",
		})
		if opts.SplitDNS {
			dnsRules = append(dnsRules, map[string]any{
				"rule_set": []string{"geosite-private"},
				"server":   "dns-direct",
			})
		}
	}

	if opts.Mode == "bypass-iran" {
		ruleSets = append(ruleSets,
			remoteSRS("geosite-ir", opts.GeoSiteIRURL),
			remoteSRS("geoip-ir", opts.GeoIPIRURL),
		)
		routeRules = append(routeRules, map[string]any{
			"rule_set": []string{"geosite-ir", "geoip-ir"},
			"outbound": "direct",
		})
		if opts.SplitDNS {
			dnsRules = append(dnsRules, map[string]any{
				"rule_set": []string{"geosite-ir"},
				"server":   "dns-direct",
			})
		}
	}

	dnsServers := []map[string]any{
		{
			"type":   "udp",
			"tag":    "dns-remote",
			"server": opts.RemoteDNS,
			"detour": "ovpn-out",
		},
		{
			"type":   "udp",
			"tag":    "dns-direct",
			"server": opts.DirectDNS,
		},
		{
			"type": "local",
			"tag":  "dns-local",
		},
	}

	routeSection := map[string]any{
		"rules":                   routeRules,
		"auto_detect_interface":   true,
		"default_domain_resolver": "dns-local",
		"final":                   "ovpn-out",
	}
	if len(ruleSets) > 0 {
		routeSection["rule_set"] = ruleSets
	}

	root := map[string]any{
		"log": map[string]any{
			"level":     "info",
			"timestamp": true,
		},
		"dns": map[string]any{
			"servers": dnsServers,
			"rules":   dnsRules,
			"final":   "dns-remote",
		},
		"inbounds":  []map[string]any{tunInbound},
		"endpoints": []map[string]any{endpoint},
		"outbounds": []map[string]any{
			{"type": "direct", "tag": "direct"},
		},
		"route": routeSection,
	}

	return json.MarshalIndent(root, "", "  ")
}

func buildOpenVPNEndpoint(cfg *Config) map[string]any {
	mode := "tls"
	if cfg.Secret != "" && cfg.CA == "" && cfg.Cert == "" {
		mode = "static-key"
	}

	ep := map[string]any{
		"type": "openvpn-client",
		"tag":  "ovpn-out",
		"mode": mode,
	}

	if len(cfg.Remotes) == 1 {
		ep["server"] = cfg.Remotes[0].Host
		ep["server_port"] = cfg.Remotes[0].Port
		ep["network"] = cfg.Remotes[0].Proto
	} else {
		servers := make([]map[string]any, 0, len(cfg.Remotes))
		for _, r := range cfg.Remotes {
			servers = append(servers, map[string]any{
				"server":      r.Host,
				"server_port": r.Port,
				"network":     r.Proto,
			})
		}
		ep["servers"] = servers
		if cfg.RemoteRandom {
			ep["remote_random"] = true
		}
	}

	if cfg.Username != "" {
		ep["username"] = cfg.Username
	}
	if cfg.Password != "" {
		ep["password"] = cfg.Password
	}
	if cfg.Cipher != "" {
		ep["cipher"] = cfg.Cipher
	}
	if len(cfg.DataCiphers) > 0 {
		ep["data_ciphers"] = cfg.DataCiphers
	}
	if cfg.DataCiphersFallback != "" {
		ep["data_ciphers_fallback"] = cfg.DataCiphersFallback
	}
	if cfg.Auth != "" {
		ep["auth"] = cfg.Auth
	}
	if cfg.MSSFixDisabled {
		ep["mss_fix_disabled"] = true
	} else if cfg.MSSFix > 0 {
		ep["mss_fix"] = cfg.MSSFix
	}
	if cfg.Fragment > 0 {
		ep["fragment"] = cfg.Fragment
	}
	if cfg.CompLZO != "" {
		ep["compression_lzo"] = cfg.CompLZO
	}
	if cfg.Compress != "" {
		ep["compression"] = cfg.Compress
	}
	if cfg.AllowCompression != "" {
		ep["allow_compression"] = cfg.AllowCompression
	}

	if mode == "static-key" {
		ep["static_key"] = splitLines(cfg.Secret)
		if cfg.KeyDirection != "" {
			ep["key_direction"] = cfg.KeyDirection
		}
		return ep
	}

	tlsCfg := map[string]any{}
	if cfg.CA != "" {
		tlsCfg["certificate"] = splitLines(cfg.CA)
	}
	if cfg.Cert != "" {
		tlsCfg["client_certificate"] = splitLines(cfg.Cert)
	}
	if cfg.Key != "" {
		tlsCfg["client_key"] = splitLines(cfg.Key)
	}
	if cfg.TLSVersionMin != "" {
		tlsCfg["version_min"] = cfg.TLSVersionMin
	}
	if cfg.TLSVersionMax != "" {
		tlsCfg["version_max"] = cfg.TLSVersionMax
	}
	if cfg.RemoteCertTLS != "" {
		tlsCfg["remote_certificate_tls"] = cfg.RemoteCertTLS
	}

	switch {
	case cfg.TLSCryptV2 != "":
		tlsCfg["control_wrap"] = map[string]any{
			"type": "tls-crypt-v2",
			"key":  splitLines(cfg.TLSCryptV2),
		}
	case cfg.TLSCrypt != "":
		tlsCfg["control_wrap"] = map[string]any{
			"type": "tls-crypt",
			"key":  splitLines(cfg.TLSCrypt),
		}
	case cfg.TLSAuth != "":
		cw := map[string]any{
			"type": "tls-auth",
			"key":  splitLines(cfg.TLSAuth),
		}
		if cfg.KeyDirection != "" {
			cw["direction"] = cfg.KeyDirection
		}
		tlsCfg["control_wrap"] = cw
	}

	if len(tlsCfg) > 0 {
		ep["tls"] = tlsCfg
	}
	return ep
}

func remoteSRS(tag, url string) map[string]any {
	return map[string]any{
		"tag":             tag,
		"type":            "remote",
		"format":          "binary",
		"url":             url,
		"download_detour": "direct",
	}
}

func splitLines(s string) []string {
	lines := strings.Split(strings.TrimSpace(NormalizeNewlines(s)), "\n")
	out := make([]string, 0, len(lines))
	for _, l := range lines {
		out = append(out, strings.TrimSpace(l))
	}
	return out
}
