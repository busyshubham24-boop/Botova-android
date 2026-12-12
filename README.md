<div align="center">

# Botova Browser for Android

**Open-source, de-Googled Android browser powered by Mozilla GeckoView. Built for fast, private browsing with zero telemetry, built-in ad and tracker blocking, Firefox WebExtensions, semantic Force Dark, and on-device mobile DevTools.**

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB&label=Release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Android](https://img.shields.io/badge/Android-8.0%20to%2016%20(API%2026--36)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License: MIT](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

[**Download v2.1 APK**](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk) | [**Website**](https://busyshubham24-boop.github.io/Botova-android/) | [**Roadmap (v3.0)**](https://github.com/busyshubham24-boop/Botova-android/issues/31) | [**Changelog**](CHANGELOG.md) | [**Privacy**](PRIVACY.md) | [**Security**](SECURITY.md)

</div>

## Peak Features

- **Built-In Ad & Tracker Shield (`botova_shield`)**: Network-level `webRequest` blocking, URL tracking-parameter stripping, WebRTC IP-leak protection, per-site Shield pause, and custom HTTPS filter lists (AdAway, AnudeepND, StevenBlack Unified).
- **Firefox WebExtensions**: Install uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, Violentmonkey, and other Gecko add-ons with explicit permission review.
- **Per-Site Google Auth Isolation**: Sign into third-party websites with Google while automatically clearing `accounts.google.com` and `google.com` session cookies afterward so Google SSO cannot track you across sites.
- **On-Device Mobile DevTools**: Lazy-mounted JavaScript Console/REPL, Network Inspector, Tap-to-Inspect DOM viewer, and Storage/Cookies viewer directly on Android—zero USB debugging and zero idle overhead.
- **Semantic Force Dark**: Perceptual HSL lightness remapping with a debounced `MutationObserver` that keeps photos, videos, SVGs, and canvas intact and restores original styles cleanly when disabled.
- **Hardware-Backed Local Password Vault**: On-device Android Keystore `AES-256-GCM` encryption with optional `PBKDF2-HMAC-SHA256` (210,000 iterations) Master Key and CSV import. Nothing leaves your phone.
- **Customizable UI & Hardened Private Tabs**: Top or bottom address bar, drag-to-reorder browser menu, freeform IME-safe home canvas, optional floating Settings window, and `FLAG_SECURE` Private tabs.

## What It Uses

- **Engine**: Mozilla GeckoView `162` (`arm64-v8a`) — no Chromium, no Android System WebView.
- **Core**: Kotlin (`2.4.21`) browser shell + native Rust & C JNI core (`libbotova_core.so`).
- **Platform**: Android 8.0 to 16 (`minSdk 26`, `targetSdk 36`, `compileSdk 37.2`, Gradle `9.6.1`, AGP `9.5.3`).
- **Privacy Baseline**: Zero telemetry, zero analytics SDKs, zero Google Play Services, zero cloud accounts, `android:allowBackup="false"`, and cleartext HTTP blocked globally (except `localhost` / `127.0.0.1`).

## Install & Verify

Download [`Botova-2.1-arm64.apk`](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk) from [Releases (`v2.1`)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1) and verify the [SHA-256 checksum](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk.sha256):

```bash
sha256sum Botova-2.1-arm64.apk
# 482f9fd63f8cbedc8bb95c89f946bfe3b8a25fe77fe15ae8be698423a20d7cdf
```

## Build from Source

Requires **JDK 17** and Android SDK (`compileSdk 37.2`, `buildToolsVersion 37.0.0`).

```bash
git clone https://github.com/busyshubham24-boop/Botova-android.git
cd Botova-android
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

## Documentation & License

[Changelog](CHANGELOG.md) · [Privacy Policy](PRIVACY.md) · [Security Policy](SECURITY.md) · [Contributing](CONTRIBUTING.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md) · [Roadmap (v3.0)](https://github.com/busyshubham24-boop/Botova-android/issues/31)

Licensed under the [MIT License](LICENSE).
