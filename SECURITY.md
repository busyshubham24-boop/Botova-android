# Security Policy

## Privacy & Security Architecture

Botova Browser is built with local-first security guarantees:

- **Zero Telemetry**: No analytics, crash-reporting, or advertising SDKs are included.
- **Engine Isolation**: Built on Mozilla GeckoView (`arm64-v8a`) with Total Cookie Protection, Resist Fingerprinting, and HTTPS-Only mode.
- **Local Credential Vault**: Saved passwords are encrypted at rest with **Android Keystore (AES-256-GCM)** and optional **PBKDF2-HMAC-SHA256** Master Key protection.
- **Backup & Private Mode Hardening**: `android:allowBackup="false"` prevents cloud backup leakage, and Private tabs enforce `FLAG_SECURE`.
- **Safe Build Pipeline**: Release signing keys and passwords are never committed to this repository; release builds load signing config strictly from gitignored `keystore.properties` or environment variables.

## Reporting a Vulnerability

If you discover a security or privacy vulnerability in Botova Browser:

1. **Do not** open a public issue with exploit details.
2. Report it privately via GitHub Security Advisories on this repository, or open a minimal issue asking for a private contact channel.
3. Include affected version, Android version/device, reproduction steps, and potential impact.

Confirmed vulnerabilities will be acknowledged and patched as quickly as possible.
