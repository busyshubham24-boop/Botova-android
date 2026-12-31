# Security Policy

## Supported Version

| Version | Status |
| :--- | :--- |
| **v3.1** | Supported (current release) |
| **v3.0** | Superseded — upgrade to **v3.1** |
| **V2 / V2.1** | Superseded — upgrade to **v3.1** |
| **V1** | Superseded — upgrade to **v3.1** |

## Privacy & Security Architecture (v3.1)

Botova Browser **v3.1** is built with local-first security guarantees:

- **Zero Telemetry**: No analytics, crash-reporting, or advertising SDKs are included.
- **Engine Isolation**: Built on Mozilla GeckoView 162 (`arm64-v8a`) with Total Cookie Protection, HTTPS-Only mode, and **Fingerprint protection** (GeckoView Fingerprinting Protection, on by default for normal and Private tabs).
- **Strict Transport Policy**: `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally, allowing cleartext HTTP strictly for `localhost` and `127.0.0.1` local development.
- **Per-Site Google Auth Isolation**: Clears `accounts.google.com` and `google.com` session cookies after a third-party OAuth sign-in settles, keeping you signed into the destination site without enabling silent cross-site Google SSO.
- **Hardened Downloads**: Streams authenticated `WebResponse` downloads directly into `MediaStore.Downloads` with path-traversal and control-character filename sanitization (`DownloadFilenameSanitizer`).
- **Local Credential Vault**: Saved passwords are encrypted at rest with **Android Keystore (AES-256-GCM)** and optional **PBKDF2-HMAC-SHA256** Master Key protection.
- **Backup & Private Mode Hardening**: `android:allowBackup="false"` prevents cloud backup leakage, and Private tabs enforce `FLAG_SECURE`.
- **Safe Build Pipeline & Signing Disclosure**: Release signing keys and passwords are never committed to this repository; release builds load signing config strictly from gitignored `keystore.properties` or environment variables. Note that the current `v3.1` public APK (`V3.1.apk`) is debug-signed (APK Signature Scheme v2 + v3 verified); users upgrading from an older `v3.0` install signed with a different key must uninstall `v3.0` before installing `V3.1.apk`.

## Fingerprint Protection Scope

Botova enables GeckoView Fingerprinting Protection by default, with a hardened target set (`+AllTargets` plus Android exceptions in `FingerprintProtectionPolicy`). It randomizes canvas reads, limits font visibility, collapses touch points and hardware concurrency, rounds screen values, and uses hardened math for timing checks. Botova also pins one standard Firefox 162 user agent for both HTTP and JavaScript, and keeps the page locale equal to the browser locale (`Accept-Language` and `navigator.languages`).

Known limits in GeckoView 162 release:
- WebGL vendor and renderer strings are not hidden (the sanitizing targets are Nightly-only in Firefox).
- Audio signals are not hidden (AudioContext, sample rate, audio devices).
- Speech synthesis voices are not hidden.
- The time zone stays the real device time zone (forced `UTC` spoofing is off so clocks and dates stay correct).
- Desktop mode sends a desktop user agent and layout, but the phone is still detectable (touch points, screen, and other signals).
- Fingerprint protection does not make one session identical to another. A site can still link visits by IP address and by values outside FPP.

## Reporting a Vulnerability

If you discover a security or privacy vulnerability in Botova Browser:

1. **Do not** open a public issue with exploit details.
2. Report it privately via GitHub Security Advisories on this repository, or open a minimal issue asking for a private contact channel.
3. Include affected version, Android version/device, reproduction steps, and potential impact.

Confirmed vulnerabilities will be acknowledged and patched as quickly as possible.
