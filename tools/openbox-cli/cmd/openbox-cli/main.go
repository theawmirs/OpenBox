package main

import (
	"crypto/subtle"
	"encoding/json"
	"flag"
	"fmt"
	"net/http"
	"os"
	"strings"
	"time"

	"github.com/openbox-vpn/openbox/tools/openbox-cli/pkg/ovpn"
)

func main() {
	if len(os.Args) < 2 {
		usage()
		os.Exit(2)
	}

	var err error
	switch os.Args[1] {
	case "encode":
		err = cmdEncode(os.Args[2:])
	case "decode":
		err = cmdDecode(os.Args[2:])
	case "to-singbox":
		err = cmdToSingBox(os.Args[2:])
	case "sub":
		err = cmdSub(os.Args[2:])
	case "serve":
		err = cmdServe(os.Args[2:])
	case "help", "-h", "--help":
		usage()
		return
	default:
		fmt.Fprintf(os.Stderr, "unknown command: %s\n\n", os.Args[1])
		usage()
		os.Exit(2)
	}

	if err != nil {
		fmt.Fprintf(os.Stderr, "error: %v\n", err)
		os.Exit(1)
	}
}

func usage() {
	fmt.Print(`openbox-cli — OpenBox ovpn://v1 link, subscription, and sing-box converter

Usage:
  openbox-cli encode     -in client.ovpn [-name "DE 01"] [-group EU] [-user u] [-pass p] [-out uri.txt]
  openbox-cli decode     -uri "ovpn://v1/..." [-out restored.ovpn] [-json]
  openbox-cli to-singbox -in client.ovpn [-mode bypass-iran|bypass-lan|global] [-block-ads] [-no-split-dns] [-out config.json]
  openbox-cli sub        -dir ./configs [-name "OpenBox Pool"] [-group Default] [-format json|text|base64] [-interval 12] [-out sub.json]
  openbox-cli serve      -dir ./configs [-addr :8080] [-name "OpenBox Pool"] [-token SECRET]
`)
}

func cmdEncode(args []string) error {
	fs := flag.NewFlagSet("encode", flag.ExitOnError)
	in := fs.String("in", "", "input .ovpn file path (required)")
	name := fs.String("name", "", "profile display name")
	group := fs.String("group", "", "profile group name")
	user := fs.String("user", "", "optional username")
	pass := fs.String("pass", "", "optional password")
	out := fs.String("out", "", "optional output file path")
	stats := fs.Bool("stats", false, "print size stats to stderr")
	_ = fs.Parse(args)

	if *in == "" {
		return fmt.Errorf("-in is required")
	}
	raw, err := os.ReadFile(*in)
	if err != nil {
		return err
	}
	cfg, err := ovpn.Parse(string(raw))
	if err != nil {
		return err
	}
	if *name != "" {
		cfg.Name = *name
	}
	if *group != "" {
		cfg.Group = *group
	}
	if *user != "" {
		cfg.Username = *user
	}
	if *pass != "" {
		cfg.Password = *pass
	}

	uri, err := ovpn.EncodeURI(cfg)
	if err != nil {
		return err
	}
	if *stats {
		fmt.Fprintf(os.Stderr, "raw=%d bytes, uri=%d chars (%.1f%% of raw)\n",
			len(raw), len(uri), float64(len(uri))*100.0/float64(len(raw)))
	}
	if *out != "" {
		return os.WriteFile(*out, []byte(uri+"\n"), 0600)
	}
	fmt.Println(uri)
	return nil
}

func cmdDecode(args []string) error {
	fs := flag.NewFlagSet("decode", flag.ExitOnError)
	uri := fs.String("uri", "", "ovpn://v1/... URI (required)")
	out := fs.String("out", "", "optional output path")
	asJSON := fs.Bool("json", false, "emit structured JSON instead of .ovpn")
	_ = fs.Parse(args)

	if *uri == "" {
		return fmt.Errorf("-uri is required")
	}
	cfg, err := ovpn.DecodeURI(*uri)
	if err != nil {
		return err
	}

	var result string
	if *asJSON {
		b, err := json.MarshalIndent(cfg, "", "  ")
		if err != nil {
			return err
		}
		result = string(b) + "\n"
	} else {
		result = ovpn.Render(cfg)
	}

	if *out != "" {
		return os.WriteFile(*out, []byte(result), 0600)
	}
	fmt.Print(result)
	return nil
}

func cmdToSingBox(args []string) error {
	fs := flag.NewFlagSet("to-singbox", flag.ExitOnError)
	in := fs.String("in", "", "input .ovpn file or ovpn://v1/... URI (required)")
	mode := fs.String("mode", "bypass-iran", "routing mode: global | bypass-lan | bypass-iran | custom")
	blockAds := fs.Bool("block-ads", false, "block ads via geosite-category-ads-all")
	noSplitDNS := fs.Bool("no-split-dns", false, "disable split DNS")
	directDomains := fs.String("direct-domains", "", "comma-separated direct domain suffixes")
	proxyDomains := fs.String("proxy-domains", "", "comma-separated proxy domain suffixes")
	user := fs.String("user", "", "optional username override")
	pass := fs.String("pass", "", "optional password override")
	out := fs.String("out", "", "optional output JSON file path")
	_ = fs.Parse(args)

	if *in == "" {
		return fmt.Errorf("-in is required")
	}

	var cfg *ovpn.Config
	var err error
	if strings.HasPrefix(strings.ToLower(*in), "ovpn://") {
		cfg, err = ovpn.DecodeURI(*in)
	} else {
		raw, rErr := os.ReadFile(*in)
		if rErr != nil {
			return rErr
		}
		cfg, err = ovpn.Parse(string(raw))
	}
	if err != nil {
		return err
	}
	if *user != "" {
		cfg.Username = *user
	}
	if *pass != "" {
		cfg.Password = *pass
	}

	data, err := ovpn.BuildSingBoxConfig(cfg, ovpn.SingBoxOptions{
		Mode:          *mode,
		BlockAds:      *blockAds,
		SplitDNS:      !*noSplitDNS,
		DirectDomains: splitCSV(*directDomains),
		ProxyDomains:  splitCSV(*proxyDomains),
	})
	if err != nil {
		return err
	}
	if *out != "" {
		return os.WriteFile(*out, append(data, '\n'), 0600)
	}
	fmt.Println(string(data))
	return nil
}

func cmdSub(args []string) error {
	fs := flag.NewFlagSet("sub", flag.ExitOnError)
	dir := fs.String("dir", "", "directory containing .ovpn files (required)")
	name := fs.String("name", "OpenBox Pool", "subscription name")
	group := fs.String("group", "", "group label for profiles")
	format := fs.String("format", "json", "output format: json | text | base64")
	interval := fs.Int("interval", 12, "suggested update interval in hours")
	out := fs.String("out", "", "optional output file path")
	_ = fs.Parse(args)

	if *dir == "" {
		return fmt.Errorf("-dir is required")
	}
	sub, err := ovpn.BuildSubscriptionFromDir(*dir, *name, *group, *interval)
	if err != nil {
		return err
	}
	body, _, err := ovpn.FormatSubscription(sub, *format)
	if err != nil {
		return err
	}
	if *out != "" {
		return os.WriteFile(*out, append(body, '\n'), 0600)
	}
	fmt.Println(string(body))
	return nil
}

func cmdServe(args []string) error {
	fs := flag.NewFlagSet("serve", flag.ExitOnError)
	dir := fs.String("dir", "", "directory containing .ovpn files (required)")
	addr := fs.String("addr", ":8080", "listen address")
	name := fs.String("name", "OpenBox Pool", "subscription name")
	group := fs.String("group", "", "group label")
	token := fs.String("token", "", "optional bearer or ?token= secret")
	interval := fs.Int("interval", 12, "update interval hint (hours)")
	_ = fs.Parse(args)

	if *dir == "" {
		return fmt.Errorf("-dir is required")
	}

	mux := http.NewServeMux()
	mux.HandleFunc("/healthz", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("ok\n"))
	})
	mux.HandleFunc("/sub", func(w http.ResponseWriter, r *http.Request) {
		if *token != "" {
			got := r.URL.Query().Get("token")
			if auth := r.Header.Get("Authorization"); strings.HasPrefix(auth, "Bearer ") {
				got = strings.TrimPrefix(auth, "Bearer ")
			}
			if subtle.ConstantTimeCompare([]byte(got), []byte(*token)) != 1 {
				http.Error(w, "unauthorized", http.StatusUnauthorized)
				return
			}
		}

		sub, err := ovpn.BuildSubscriptionFromDir(*dir, *name, *group, *interval)
		if err != nil {
			http.Error(w, err.Error(), http.StatusInternalServerError)
			return
		}
		format := r.URL.Query().Get("format")
		if format == "" {
			format = "json"
		}
		body, contentType, err := ovpn.FormatSubscription(sub, format)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		w.Header().Set("Content-Type", contentType)
		w.Header().Set("Cache-Control", "no-store")
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write(body)
	})

	srv := &http.Server{
		Addr:              *addr,
		Handler:           mux,
		ReadHeaderTimeout: 5 * time.Second,
	}
	fmt.Printf("OpenBox subscription server listening on %s (endpoint: /sub?format=json|text|base64)\n", *addr)
	return srv.ListenAndServe()
}

func splitCSV(s string) []string {
	if strings.TrimSpace(s) == "" {
		return nil
	}
	parts := strings.Split(s, ",")
	out := make([]string, 0, len(parts))
	for _, p := range parts {
		p = strings.TrimSpace(p)
		if p != "" {
			out = append(out, p)
		}
	}
	return out
}
