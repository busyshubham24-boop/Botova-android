# Botova Browser v4.0 Privacy Policy

*Last updated: 31 December 2026*

Botova Browser **v4.0** is an open-source Android browser designed to keep your browsing data on your device. This document describes what data Botova stores locally, what network connections it makes, and what it does not collect.

---

## 1. Zero Telemetry & Zero Analytics

- Botova Browser does **not** include Google Analytics, Firebase, Crashlytics, advertising SDKs, or any developer-operated telemetry server.
- Mozilla GeckoView telemetry is explicitly disabled (`telemetryEnabled = false`).
- Crash diagnostics (`last_crash.txt`) are written strictly to local app storage on your device and are never uploaded automatically.

---

## 2. Data Stored Locally on Your Device

All user data stays in private app storage on your Android device, and Android cloud/ADB backup is disabled (`android:allowBackup="false"`, `android:fullBackupContent="false"`):

- **Browsing preferences, bookmarks, non-private history, download list, saved non-private tab URLs/titles, and UI/menu customization**: Stored locally in `SharedPreferences`.
- **Site permissions**: Per-origin Allow/Deny decisions (never saved for Private tabs) are stored locally in `SitePermissionStore` and can be reset individually or per site from the Shield menu.
- **Per-site Google Auth isolation**: When enabled (default since V2 and active in **v4.0**), Botova clears `accounts.google.com` and `google.com` session cookies once a Google OAuth redirect settles on a third-party website, keeping that site's own session intact while preventing cross-site Google SSO.
- **Local Password Vault**: Encrypted on-device using Android Keystore (`AES-256-GCM`) with an optional user-defined Master Key (`PBKDF2-HMAC-SHA256`, 210,000 iterations, minimum 8 characters). Credentials are never synced to any cloud service.
- **Layout Studio & UI Packs**: Custom `.botova-ui` / JSON theme packs and layout preferences are stored strictly on-device.
- **Tab Page-State Records & Previews**: Non-private tab previews and restore state are stored locally on your device; Private tabs are never persisted.
- **Cached blocklists & update policy state**: Downloaded ad/tracker host lists and local-midnight update verification state (including revocation checks) are cached locally in app storage.

---

## 3. Private Browsing Mode

When browsing in a **Private tab**:
- Private tabs are never persisted to saved sessions or browsing history.
- Remembered site permissions are not saved for Private tabs.
- `FLAG_SECURE` is applied to prevent screenshots and Android Recents thumbnails of Private tabs, and the in-app Tab Switcher redacts Private tab previews.

Note: Private browsing hides activity from local device history in Botova; it does not hide your IP address or browsing activity from websites you visit, your ISP, or your network administrator.

---

## 4. Network Connections Initiated by Botova

Botova enforces `cleartextTrafficPermitted="false"` globally via `network_security_config.xml` (permitting cleartext only for `localhost` / `127.0.0.1`) and connects to the internet only to perform browser functions you use or enable:

- **Websites you visit**: Direct connections to the domains you load, governed by your chosen privacy preset, HTTPS-Only setting, and GeckoView content-blocking rules.
- **Selected search engine**: Queries typed into the address bar or home search box are sent to your chosen search provider under that provider's own privacy policy.
- **Optional blocklist synchronization**: When you sync ad/tracker blocklists (`AdBlockSyncManager`), Botova fetches plain-text host lists over HTTPS from the configured GitHub raw URLs (AdAway, AnudeepND, StevenBlack) or a custom HTTPS URL you supply.
- **Optional extension installs**: Installing add-ons from the catalog or a custom XPI URL fetches the extension package from the selected source after you review and approve its requested permissions.
- **Visual / Voice search**: Voice search uses Android's system speech recognizer intent. Visual search strips local image EXIF metadata before handing off to your chosen visual search provider.
- **GeckoView built-in protections**: Safe Browsing and DNS-over-HTTPS (when enabled) operate according to Mozilla GeckoView's standard mechanisms.

---

## 5. Honest Security & Privacy Boundaries

- **HTTPS** encrypts traffic in transit between your device and a website; it does not guarantee that a website is trustworthy or free of phishing/malware.
- **Ad & tracker blocking** reduces third-party tracking and unwanted content, but no content blocker can guarantee complete anonymity or 100% tracker elimination.

---

## 6. Contact & Source Verification

Botova Browser **v4.0** is open source under the MIT License. You can audit the full source code or report privacy and security concerns at:
- Repository: https://github.com/busyshubham24-boop/Botova-android
- Security policy: [SECURITY.md](SECURITY.md)
