# Botova Browser - Open Source Android Browser for Privacy

Botova Browser is an open-source, de-Googled Android web browser built on Mozilla GeckoView (arm64-v8a) instead of Chromium or Android System WebView. It is designed for private daily browsing and on-device web inspection, with zero telemetry, built-in ad and tracker blocking, Firefox WebExtensions, semantic Force Dark pages, a hardware-backed local password vault, and mobile DevTools.

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB&label=Release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Android](https://img.shields.io/badge/Android-8.0%20to%2016%20(API%2026--36)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License: MIT](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

[Download v2.1 APK](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk) | [Website](https://busyshubham24-boop.github.io/Botova-android/) | [Roadmap (v3.0)](https://github.com/busyshubham24-boop/Botova-android/issues/31) | [Changelog](CHANGELOG.md) | [Privacy](PRIVACY.md) | [Security](SECURITY.md)

## What Botova Actually Does

Most Android browsers wrap Chromium or Android System WebView and bundle telemetry, cloud accounts, or ad networks. Botova runs directly on Mozilla GeckoView 162 paired with a native Rust and C JNI filtering core (`libbotova_core.so`), keeping browsing, passwords, and network inspection strictly on your device.

- Blocks ads, trackers, and tracking query parameters at the network layer before pages finish loading.
- Lets you sign into third-party sites with Google without staying signed into Google across the rest of the web.
- Runs real Firefox WebExtensions like uBlock Origin and Dark Reader on Android.
- Inspects live pages directly on your phone with a built-in JS console, network log, DOM picker, and storage viewer.
- Stores saved logins locally using Android Keystore AES-256-GCM encryption with no cloud sync.

## Features

### Privacy and Ad Blocking
- **Built-In Ad and Tracker Shield (`botova_shield`)**: Network-level `webRequest` blocking, URL tracking-parameter stripping via native Rust/C JNI (`libbotova_core.so`), WebRTC IP-leak protection, per-site Shield pause, and custom HTTPS filter list sync (AdAway, AnudeepND, StevenBlack Unified).
- **Per-Site Google Auth Isolation**: Complete "Sign in with Google" on a third-party website, and Botova automatically clears `accounts.google.com` and `google.com` session cookies once login settles so Google SSO cannot link your sessions across other sites.
- **Hardened GeckoView Defaults**: Total Cookie Protection, Resist Fingerprinting, DNS-over-HTTPS, HTTPS-Only mode, global cleartext HTTP disabled via `network_security_config.xml` (except `localhost` and `127.0.0.1`), `android:allowBackup="false"`, and `FLAG_SECURE` Private tabs.
- **Zero Telemetry**: No Google Play Services, no Firebase, no analytics SDKs, no crash-upload servers, and no Mozilla telemetry.

### Browsing, Extensions, and Dark Mode
- **Independent Rendering Engine**: Powered by Mozilla GeckoView 162 (`arm64-v8a`) with deferred engine warmup so the Home canvas opens on Frame 1.
- **Firefox WebExtensions**: Install uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, Violentmonkey, and other Gecko add-ons with explicit permission review.
- **Semantic Force Dark Pages**: Perceptual HSL lightness remapping with a debounced `MutationObserver` that darkens light websites while keeping photos, videos, SVGs, and canvas untouched, and cleanly restores original page styles when disabled.
- **Daily Browsing Controls**: Custom search engines, Android home-screen search widget, visual search, authenticated `MediaStore` downloads with progress notifications, tab history isolation when returning Home, persistent Home tabs across restarts, and automatic volatile cache cleanup every 5th launch.

### On-Device Mobile DevTools
- **Built-In Web Inspector**: JavaScript Console and REPL, Network Inspector, Tap-to-Inspect DOM viewer, and Storage/Cookies viewer running directly on Android.
- **Zero Idle Overhead**: Lazy-mounted on demand with no USB debugging or desktop browser required.

### Local Encrypted Password Vault
- **Hardware-Backed Storage**: Encrypts saved credentials locally with Android Keystore `AES-256-GCM`.
- **Optional Master Key and Import**: Supports an optional `PBKDF2-HMAC-SHA256` (210,000 iterations) Master Key and CSV password import. Nothing leaves your device.

### Customizable Interface
- **Top or Bottom Toolbar**: Switch address bar placement from either the Browser Menu or Settings.
- **Editable Browser Menu and Home Canvas**: Long-press to drag and reorder Browser Menu items, arrange freeform IME-safe scrollable Home shortcuts, use an optional floating resizable Settings window, and choose from 8 switchable app icons.

## Tech Stack and Compatibility

- **Engine**: Mozilla GeckoView `162` (`arm64-v8a`)
- **Application**: Kotlin (`2.4.21`) + native Rust and C JNI core (`libbotova_core.so`)
- **Android Support**: Android 8.0 to Android 16 (`minSdk 26`, `targetSdk 36`, `compileSdk 37.2`, Gradle `9.6.1`, AGP `9.5.3`)
- **Package ID**: `com.botova.browser`

## Install and Verify

Download [`Botova-2.1-arm64.apk`](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk) from [Releases (v2.1)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1) and verify the [SHA-256 checksum](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk.sha256):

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

## Links and License

[Changelog](CHANGELOG.md) · [Privacy Policy](PRIVACY.md) · [Security Policy](SECURITY.md) · [Contributing](CONTRIBUTING.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md) · [Roadmap (v3.0)](https://github.com/busyshubham24-boop/Botova-android/issues/31)

Licensed under the [MIT License](LICENSE).
