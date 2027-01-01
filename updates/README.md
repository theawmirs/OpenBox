# OpenBox Self-Hosted Auto-Update

Default manifest URL:

```text
http://31.57.63.145/openbox-updates/latest.json
```

(Editable anytime inside **Settings → Updates** on both Android and Desktop.)

## Publishing a new update

1. Upload your new APK(s) and/or Windows zip/exe/msi to `/var/www/html/openbox-updates/`.
2. Update `/var/www/html/openbox-updates/latest.json` with the new `version`, `version_code` (Android), `notes`, download URL(s), and optional `sha256` checksums.
3. Clients with **Auto update check** enabled will automatically see an **Update available** dialog on launch, and download + verify inside the app without opening a browser.
