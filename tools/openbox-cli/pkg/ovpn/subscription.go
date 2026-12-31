package ovpn

import (
	"encoding/base64"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
)

// SubscriptionProfile is a single item inside an OpenBox v1 subscription JSON.
type SubscriptionProfile struct {
	Name  string `json:"name"`
	Group string `json:"group,omitempty"`
	URI   string `json:"uri"`
}

// Subscription represents an OpenBox JSON v1 subscription document.
type Subscription struct {
	Version             int                   `json:"version"`
	Name                string                `json:"name"`
	UpdateIntervalHours int                   `json:"update_interval_hours,omitempty"`
	Profiles            []SubscriptionProfile `json:"profiles"`
}

// BuildSubscriptionFromDir scans a directory for *.ovpn files and builds a Subscription.
func BuildSubscriptionFromDir(dir, name, group string, intervalHours int) (*Subscription, error) {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return nil, err
	}
	sort.Slice(entries, func(i, j int) bool { return entries[i].Name() < entries[j].Name() })

	sub := &Subscription{
		Version:             1,
		Name:                name,
		UpdateIntervalHours: intervalHours,
		Profiles:            make([]SubscriptionProfile, 0),
	}

	for _, e := range entries {
		if e.IsDir() || !strings.EqualFold(filepath.Ext(e.Name()), ".ovpn") {
			continue
		}
		fullPath := filepath.Join(dir, e.Name())
		data, err := os.ReadFile(fullPath)
		if err != nil {
			return nil, fmt.Errorf("read %s: %w", e.Name(), err)
		}
		cfg, err := Parse(string(data))
		if err != nil {
			return nil, fmt.Errorf("parse %s: %w", e.Name(), err)
		}
		profileName := strings.TrimSuffix(e.Name(), filepath.Ext(e.Name()))
		cfg.Name = profileName
		if group != "" {
			cfg.Group = group
		}
		uri, err := EncodeURI(cfg)
		if err != nil {
			return nil, fmt.Errorf("encode %s: %w", e.Name(), err)
		}
		sub.Profiles = append(sub.Profiles, SubscriptionProfile{
			Name:  profileName,
			Group: group,
			URI:   uri,
		})
	}
	return sub, nil
}

// FormatSubscription serializes a Subscription as "json", "text", or "base64".
func FormatSubscription(sub *Subscription, format string) ([]byte, string, error) {
	switch strings.ToLower(strings.TrimSpace(format)) {
	case "", "json":
		data, err := json.MarshalIndent(sub, "", "  ")
		return data, "application/json; charset=utf-8", err
	case "text", "plain":
		var b strings.Builder
		for _, p := range sub.Profiles {
			b.WriteString(p.URI)
			b.WriteByte('\n')
		}
		return []byte(b.String()), "text/plain; charset=utf-8", nil
	case "base64", "b64":
		var b strings.Builder
		for _, p := range sub.Profiles {
			b.WriteString(p.URI)
			b.WriteByte('\n')
		}
		encoded := base64.StdEncoding.EncodeToString([]byte(b.String()))
		return []byte(encoded), "text/plain; charset=utf-8", nil
	default:
		return nil, "", fmt.Errorf("unknown format %q (expected json, text, or base64)", format)
	}
}
