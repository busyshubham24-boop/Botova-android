<div align="center">

<img src="docs/og-preview.png" alt="Botova Browser for Android: open source Mozilla GeckoView privacy browser with ad blocking, Firefox extensions, semantic dark mode, and mobile DevTools" width="100%" />

# Botova Browser for Android

**Open source, de-Googled Android browser powered by Mozilla GeckoView. Zero telemetry, built-in ad and tracker blocking, per-site Google sign-in isolation, Firefox WebExtensions (uBlock Origin), semantic Force Dark pages, and on-device mobile DevTools.**

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB&label=Release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Android Support](https://img.shields.io/badge/Android-8.0%20to%2016%20(API%2026%20to%2036)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License: MIT](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

[**Download v2.1 APK**](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1) | [**Website**](https://busyshubham24-boop.github.io/Botova-android/) | [**Roadmap (v3.0)**](https://github.com/busyshubham24-boop/Botova-android/issues/31) | [**Changelog**](CHANGELOG.md) | [**Privacy**](PRIVACY.md) | [**Security**](SECURITY.md)

</div>

## Overview

Most Android browsers wrap Chromium or Android System WebView, ship cloud sync or analytics SDKs, and lock mobile users out of real developer tools.

Botova runs directly on **Mozilla GeckoView 162** (`arm64-v8a`) paired with a Kotlin shell and a native **Rust JNI core** (`libbotova_core.so`). It has no Chromium code, no Google Play Services, no telemetry, and no cloud account. Everything from saved passwords to custom blocklists stays on your phone.

## Comparison with Other Android Browsers

| Feature | **Botova 2.1** | Chrome | Brave | Firefox |
| :--- | :---: | :---: | :---: | :---: |
| Non-Chromium engine (Mozilla GeckoView) | **Yes** | No | No | Yes |
| Zero telemetry and zero analytics SDKs | **Yes** | No | Partial | Opt-out |
| Built-in ad & tracker blocker + custom filter lists | **Yes** | No | Yes | Extension only |
| Firefox WebExtensions (uBlock Origin, Dark Reader, etc.) | **Yes** | No | No | Yes |
| Per-site Google OAuth isolation (blocks cross-site SSO) | **Yes** | No | No | No |
| On-device mobile DevTools (Console, Network, DOM Picker) | **Yes** | No | No | No |
| Top or Bottom address bar + draggable menu & floating Settings | **Yes** | No | No | Limited |
| Hardware-backed local password vault (AES-256-GCM) | **Yes** | Cloud | Optional sync | Optional sync |

## Release History: V2.1 and V2

### Botova 2.1 (`v2.1`, `versionCode = 4`)
- **Top or Bottom Toolbar**: Move the address bar between the top and bottom of the screen in one tap from the Browser Menu or **Settings > Design**. Menu anchoring and hidden-bar state adjust automatically.
- **Semantic Force Dark Pages**: Replaced CSS `filter: invert()` with perceptual HSL color remapping and a debounced `MutationObserver`. Photos, videos, canvas, and SVG stay untouched, and toggling dark mode off restores original inline styles cleanly.
- **Rebuilt Menu Drag-to-Reorder**: Long-press any menu item to drag it anywhere in the menu using an unclipped floating ghost, full-slot animated reflow across 2-column Quick Actions and list rows, empty-section drop zones, and edge auto-scrolling.
- **Tab History Isolation**: Returning to the Home screen closes and resets the active tab's `GeckoSession`, preventing closed pages from coming back when pressing Back on a new page.
- **Persistent New Tabs**: Non-private Home tabs now persist across app restarts instead of closing and snapping back to an older tab.
- **Live Home Screen & UI State Sync**: Home shortcuts scroll cleanly when the keyboard opens, dragged widget coordinates stay intact when switching shortcut styles, toolbar Shield/Back states update live, and SafeSearch/NSFW overrides stay off by default (`SafeSearch: Off`).
- **Parser Hardening & Test Suite**: Fixed uppercase scheme/userinfo host normalization, hardened blocklist host parsing with a 12 MB download cap, and expanded automated coverage to **86 passing JVM and local mock-HTTP tests**.

### Botova V2 (`V2`, `versionCode = 3`)
- **Fast Cold Start**: Lazy-mounted `DevToolsSheet` and `ControlCenterDialog`, off-main-thread `RGB_565` wallpaper decoding, no blocking splash delay, and deferred `GeckoRuntime` warmup so Frame 1 renders immediately.
- **Per-Site Google Auth Isolation**: Lets you sign into a third-party site using Google, waits for the OAuth redirect to settle on the destination host, then clears `accounts.google.com` and `google.com` session cookies so you stay signed into that site without cross-site Google SSO.
- **Smart Back Navigation**: Debounces rapid taps (`< 200ms`), stops stalled or history-trapping pages, and escapes cleanly to Home on repeated stuck presses.
- **Authenticated Downloads**: Streams authenticated GeckoView `WebResponse.body` downloads directly into `MediaStore.Downloads` with path-traversal filename sanitization and Android 13+ progress notifications.
- **Network Hardening & Autoplay**: Disables cleartext HTTP globally via `network_security_config.xml` (except `localhost` and `127.0.0.1` for local dev servers) and grants audible/inaudible autoplay without nagging dialogs.

## Core Features

### Privacy & Security
- **Mozilla GeckoView 162 (`arm64-v8a`)**: Total Cookie Protection, Resist Fingerprinting, DNS-over-HTTPS, and HTTPS-Only mode.
- **Ad & Tracker Shield (`botova_shield`)**: Network-level `webRequest` blocking, per-site Shield pause, Google One Tap prompt removal, URL tracking-parameter stripping, and WebRTC IP-leak protection.
- **Curated & Custom Filter Lists**: Sync AdAway, AnudeepND, StevenBlack Unified, or any custom HTTPS hosts/filter list URL.
- **Local Password Vault (`PasswordManager`)**: Hardware-backed Android Keystore `AES-256-GCM` encryption with optional `PBKDF2-HMAC-SHA256` (210,000 iterations) Master Key and CSV import. Nothing leaves your device.
- **Private Browsing Hardening**: `FLAG_SECURE` screenshot blocking, redacted Private tab thumbnails, and `android:allowBackup="false"`.
- **Optional Offline NSFW Guard (`botova_nsfw_guard`)**: Runs 100% locally with no cloud lookups (off by default, toggleable anytime).

### On-Device Mobile DevTools & Firefox Extensions
- **Mobile DevTools Drawer (`DevToolsSheet`)**: JavaScript Console and REPL, Network Inspector, Tap-to-Inspect DOM/Elements, and Storage/Cookies viewer directly on Android. Zero USB debugging required.
- **Zero Idle Overhead**: DevTools stays unmounted until opened; console and network IPC are gated behind `devToolsOpen` and a per-document random nonce.
- **Firefox WebExtensions**: Install **uBlock Origin**, **Dark Reader**, **Privacy Badger**, **SponsorBlock**, **Violentmonkey**, and other Gecko add-ons with explicit permission review.

### Customization & Everyday Browsing
- **Top or Bottom Omnibar**: Switch toolbar placement from the Browser Menu or Settings.
- **Customizable Browser Menu**: Drag items across sections, rename section headers, or reset the layout in one tap.
- **Freeform Home Canvas (`HomeScreenManager`)**: Place, drag, or remove widgets (Live Clock & Date, Privacy Stats, Search Bar, Engine Switcher, Quick Actions, Media Player, Shield Status) and IME-safe scrollable shortcuts.
- **Floating Settings Window (`ControlCenterDialog`)**: Run Settings in standard mode or as a draggable, corner-resizable floating window over live webpages, with customizable tabs and labels.
- **UI Profiles & Android Search Widget**: Switch saved UI profiles, customize wallpapers/accents/app icons, and search from your Android home screen with voice or EXIF-stripped visual search.

## Download and Verify APK

1. Download **`Botova-2.1-arm64.apk`** from [GitHub Releases (`v2.1`)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1) (`arm64-v8a`, Android 8.0 to 16).
2. Verify the SHA-256 checksum against `Botova-2.1-arm64.apk.sha256`:
   ```bash
   sha256sum Botova-2.1-arm64.apk
   # Expected (v2.1): 482f9fd63f8cbedc8bb95c89f946bfe3b8a25fe77fe15ae8be698423a20d7cdf
   ```
3. Install on your Android device. If upgrading over an older build signed with a different key, uninstall the previous build first.

## Building from Source

### Requirements
- **JDK 17**
- **Android SDK** (`compileSdk 37.2`, `buildToolsVersion 37.0.0`, `targetSdk 36`, `minSdk 26`)
- **Gradle Wrapper**: Included (`./gradlew`, pinned to Gradle `9.6.1`, AGP `9.5.3`, Kotlin `2.4.21`)

### Clone, Test, and Build Debug APK
```bash
git clone https://github.com/busyshubham24-boop/Botova-android.git
cd Botova-android
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

### Build a Signed Release APK
Supply signing credentials via environment variables (keystores and passwords are never stored in the repository):
```bash
export BOTOVA_RELEASE_STORE_FILE=/path/to/release.jks
export BOTOVA_RELEASE_STORE_PASSWORD=your-store-password
export BOTOVA_RELEASE_KEY_ALIAS=your-key-alias
export BOTOVA_RELEASE_KEY_PASSWORD=your-key-password
./gradlew assembleRelease
```

## Project Structure

```text
Botova-android/
├── .github/workflows/ci.yml                 # GitHub Actions CI (unit tests + debug APK)
├── docs/                                    # GitHub Pages landing page, JSON-LD, sitemap, llms.txt
├── fastlane/metadata/android/en-US/         # F-Droid / store metadata and changelogs
├── native/botova_core/                      # Rust + C JNI native core (Cargo.toml, src/)
└── app/
    ├── build.gradle.kts                     # Android config (versionName 2.1, targetSdk 36)
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/extensions/
        │   │   ├── botova_shield/           # Ad blocker, semantic Force Dark, DevTools bridge
        │   │   └── botova_nsfw_guard/       # Optional offline NSFW filter WebExtension
        │   ├── java/com/botova/browser/     # Kotlin browser shell, policies, DevTools, vault, UI
        │   └── jniLibs/arm64-v8a/           # libbotova_core.so
        └── test/java/com/botova/browser/    # 86 JUnit 4 unit & local mock-HTTP contract tests
```

## FAQ

**How is Botova different from Chrome, Brave, or Kiwi on Android?**  
Botova uses Mozilla GeckoView instead of Chromium or Android WebView. It includes zero telemetry or cloud accounts, ships built-in on-device DevTools, supports Firefox extensions like uBlock Origin, and isolates Google OAuth sign-ins per site.

**How does per-site Google sign-in isolation work?**  
When you sign into a third-party site with Google, Botova lets the OAuth flow finish on the destination website and then clears `accounts.google.com` and `google.com` session cookies. You stay logged into that site while blocking silent Google sign-in across other websites.

**Can I move the address bar to the top of the screen?**  
Yes. Tap **Toolbar position** in the Browser Menu or switch between **Top** and **Bottom** under **Settings > Design > Toolbar**.

**Does Botova support uBlock Origin and other Firefox extensions on Android?**  
Yes. Botova supports Gecko WebExtensions including uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, and Violentmonkey.

**Does Botova upload passwords or browsing history to any server?**  
No. Browsing data stays strictly on your phone, and saved logins are encrypted locally with Android Keystore `AES-256-GCM` plus an optional `PBKDF2-HMAC-SHA256` Master Key.

## Roadmap, Docs, and License

- [Roadmap (Version 3.0 & Long-Term Goals)](https://github.com/busyshubham24-boop/Botova-android/issues/31)
- [Changelog](CHANGELOG.md)
- [Privacy Policy](PRIVACY.md)
- [Security Policy](SECURITY.md)
- [Contributing Guide](CONTRIBUTING.md)
- [Third-Party Notices](THIRD_PARTY_NOTICES.md)

Licensed under the [MIT License](LICENSE).