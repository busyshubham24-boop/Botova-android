# Botova Browser - Multipurpose, Customizable Open-Source Android Browser

Botova Browser is an open-source, multipurpose, and deeply customizable Android web browser built on Mozilla GeckoView (arm64-v8a) instead of Chromium or Android System WebView. It adapts to how you browse, from a clean Minimal daily setup with glassy translucent themes and JSON UI packs to a full on-device developer workspace with mobile DevTools, Firefox WebExtensions, built-in ad blocking, and a local encrypted password vault.

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB&label=Release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v3.0)
[![Android](https://img.shields.io/badge/Android-8.0%20to%2016%20(API%2026--36)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v3.0)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v3.0)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License: MIT](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

[Download v3.0 APK](https://github.com/busyshubham24-boop/Botova-android/releases/download/v3.0/Botova-3.0-arm64.apk) | [Website](https://busyshubham24-boop.github.io/Botova-android/) | [Changelog](CHANGELOG.md) | [Privacy](PRIVACY.md) | [Security](SECURITY.md)

## What Botova Actually Does

Most Android browsers wrap Chromium or Android System WebView, lock down the interface, and bundle telemetry or cloud accounts. Botova runs directly on Mozilla GeckoView 162 paired with a native Rust and C JNI filtering core (`libbotova_core.so`), giving you full control over layout, theming, privacy, and web inspection strictly on your device.

- Switch between Minimal, Classic, Developer, or custom JSON UI packs live without restarting.
- Customize top or bottom toolbar placement, compact 4-button or full menus, freeform Home widgets and shortcuts, notification positions, and 8 app icons.
- Block ads, trackers, and tracking query parameters at the network layer before pages finish loading.
- Run real Firefox WebExtensions like uBlock Origin and Dark Reader directly on Android.
- Inspect live pages on your phone with a built-in JS console with level filters, network log, DOM picker, storage viewer, and sandboxed terminal.
- Store saved logins locally using Android Keystore AES-256-GCM encryption with zero cloud sync.

## Features

### Customizable Interface and Runtime UI Packs
- **Minimal Mode by Default**: Opens with a clean compact 4-button menu, glassy translucent gradient surfaces, and zero dead space, automatically anchoring to the bottom or top to match your toolbar position.
- **Live JSON Theme and Layout Packs**: Edit, paste, or export full `schema: 1` JSON UI packs (37 dark and light color tokens, radius/density/text scales, toolbar position, menu style, settings style, and DevTools pinning) and apply them immediately.
- **Freeform Home Screen and Shared Shortcuts**: Arrange widgets and shortcuts freely on an IME-safe scrollable canvas that keeps shortcuts accessible when the keyboard opens, with shortcuts preserved across profile switches.
- **Configurable In-App Notices**: Pick notification corner/edge placement, slide origin, and opacity with live preview in Settings.
- **Top or Bottom Toolbar and Floating Settings**: Switch address bar placement from the Menu or Settings, drag to reorder menu items, and use an optional floating resizable Settings window.

### Privacy and Ad Blocking
- **Built-In Ad and Tracker Shield (`botova_shield`)**: Network-level `webRequest` blocking, URL tracking-parameter stripping via native Rust/C JNI (`libbotova_core.so`), WebRTC IP-leak protection, per-site Shield pause, and custom HTTPS filter list sync (AdAway, AnudeepND, StevenBlack Unified).
- **Per-Site Google Auth Isolation**: Complete "Sign in with Google" on a third-party website, and Botova automatically clears `accounts.google.com` and `google.com` session cookies once login settles so Google SSO cannot link sessions across other sites.
- **Optional Clear Search History on Exit**: Off by default; enable in Privacy settings to automatically wipe browsing and search history whenever you close Botova.
- **Hardened GeckoView Defaults**: Total Cookie Protection, HTTPS-Only mode, standard Firefox Android User-Agent compatibility, global cleartext HTTP disabled via `network_security_config.xml` (except `localhost` and `127.0.0.1`), `android:allowBackup="false"`, and `FLAG_SECURE` Private tabs.
- **Zero Telemetry**: No Google Play Services, no Firebase, no analytics SDKs, no crash-upload servers, and no Mozilla telemetry.

### Browsing, Extensions, and Dark Mode
- **Independent Rendering Engine**: Powered by Mozilla GeckoView 162 (`arm64-v8a`) with deferred engine warmup so the Home canvas opens on Frame 1.
- **Firefox WebExtensions**: Install uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, Violentmonkey, and other Gecko add-ons with explicit permission review.
- **Semantic Force Dark Pages**: Perceptual HSL lightness remapping with a debounced `MutationObserver` that darkens light websites while keeping photos, videos, SVGs, and canvas untouched.
- **Non-Blocking Error Screens**: Clean in-tab Offline, DNS Error, and Unreachable Website pages with instant retry.
- **Daily Browsing Controls**: Custom search engines, Android home-screen search widget, visual search, authenticated `MediaStore` downloads, persistent Home tabs, and automatic volatile cache cleanup every 5th launch.

### On-Device Mobile DevTools
- **Built-In Web Inspector**: JavaScript Console and REPL with level filters, Network Inspector, Tap-to-Inspect DOM viewer, Storage/Cookies viewer, and sandboxed DevTools terminal running directly on Android.
- **Zero Idle Overhead**: Lazy-mounted on demand with no USB debugging or desktop browser required.

### Local Encrypted Password Vault
- **Hardware-Backed Storage**: Encrypts saved credentials locally with Android Keystore `AES-256-GCM`.
- **Optional Master Key and Import**: Supports an optional `PBKDF2-HMAC-SHA256` (210,000 iterations) Master Key and CSV password import. Nothing leaves your device.

## Tech Stack and Compatibility

- **Engine**: Mozilla GeckoView `162` (`arm64-v8a`)
- **Application**: Kotlin (`2.3.21`) + native Rust and C JNI core (`libbotova_core.so`)
- **Android Support**: Android 8.0 to Android 16 (`minSdk 26`, `targetSdk 36`, `compileSdk 37.2`, Gradle `9.6.1`, AGP `9.5.3`, R8 shrinking enabled)
- **Package ID**: `com.botova.browser`

## Install and Verify

Download [`Botova-3.0-arm64.apk`](https://github.com/busyshubham24-boop/Botova-android/releases/download/v3.0/Botova-3.0-arm64.apk) from [Releases (v3.0)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v3.0) and verify the [SHA-256 checksum](https://github.com/busyshubham24-boop/Botova-android/releases/download/v3.0/Botova-3.0-arm64.apk.sha256):

```bash
sha256sum Botova-3.0-arm64.apk
# 13846c8c635f604e045fe6c96ee61a829b1c48c8f740c2a22740e40f7be80288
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

[Changelog](CHANGELOG.md) | [Privacy Policy](PRIVACY.md) | [Security Policy](SECURITY.md) | [Contributing](CONTRIBUTING.md) | [Third-Party Notices](THIRD_PARTY_NOTICES.md)

Licensed under the [MIT License](LICENSE).
