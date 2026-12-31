# Security Policy

## Supported Version

| Version | Status |
| :--- | :--- |
| **v4.0** | Supported (current release — `v4.apk`) |
| **v3.1** | Superseded — uninstall 3.1 and clean-install **v4.0** (`Can't update with 3.1`) |
| **v3.0** | Superseded — upgrade to **v4.0** |
| **V2 / V2.1** | Superseded — upgrade to **v4.0** |
| **V1** | Superseded — upgrade to **v4.0** |

## Subsystem Security Boundaries

Botova separates **Trusted Core** (GeckoView engine, `libbotova_core.so` filtering, fingerprint protection, and verified updates) from **Isolated Features** (UI packs, Layout Studio, WebExtensions, DevTools, visual search). See [ARCHITECTURE.md](ARCHITECTURE.md) for the full 3-ring boundary model:

- UI packs and Layout Studio cannot hide or disable security indicators, permission prompts, or Safe-Mode recovery.
- DevTools hooks stay detached during normal browsing.
- GeckoView engine updates are quarantined and separately gated from app releases.

## Privacy & Security Architecture (v4.0)

Botova Browser **v4.0** is built with local-first security guarantees:

- **Zero Telemetry**: No analytics, crash-reporting, or advertising SDKs are included.
- **Engine Isolation**: Built on Mozilla GeckoView 162 (`162.0.20261204170453`, `arm64-v8a`) with Total Cookie Protection, HTTPS-Only mode, and **Fingerprint protection** (GeckoView Fingerprinting Protection, on by default for normal and Private tabs).
- **Strict Transport Policy**: `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally, allowing cleartext HTTP strictly for `localhost` and `127.0.0.1` local development.
- **Per-Site Google Auth Isolation**: Clears `accounts.google.com` and `google.com` session cookies after a third-party OAuth sign-in settles, keeping you signed into the destination site without enabling silent cross-site Google SSO.
- **Hardened Downloads**: Streams authenticated `WebResponse` downloads directly into `MediaStore.Downloads` with path-traversal and control-character filename sanitization (`DownloadFilenameSanitizer`).
- **Fail-Closed Verified Updates**: Local-midnight update checks validate APK SHA-256, package identity (`com.botova.browser`), version code, signer certificate, and live revocation/kill-switch policy before installation. Cached candidates are revalidated against current revocation state.
- **Backup & Private Mode Hardening**: `android:allowBackup="false"` prevents cloud backup leakage, and Private tabs enforce `FLAG_SECURE`.
- **Release Signing & Verification**: Release signing keys and passwords are never committed to this repository; GitHub Actions builds sign `v4.apk` using the configured long-lived 4096-bit RSA release key and verify APK Signature Scheme v2 with `apksigner` before publishing.
  - **Release APK (`v4.apk`) SHA-256**: `75ae7cdfa103c6ded28f99f475a9e86f509139f7f9a35d01ba161f091667ba45`
  - **Release Signer Certificate SHA-256**: `1ffc11bf95bcc1a28c55a26b134ea464b4b57e4a29d8e791db1b61dfb9055dad`
  - **Upgrade notice**: `Can't update with 3.1`. Because `v3.1` (`V3.1.apk`) was debug-signed and `v4.0` (`v4.apk`) is signed with the long-lived release key, Android requires uninstalling `3.1` before installing `4.0`.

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
