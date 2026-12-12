# Botova Browser for Android

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?label=release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Android](https://img.shields.io/badge/android-8.0--16%20(API%2026--36)-3DDC84)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Engine](https://img.shields.io/badge/engine-GeckoView%20162-FF7139)](https://mozilla.github.io/geckoview/)
[![ABI](https://img.shields.io/badge/abi-arm64--v8a-111827)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

**Botova Browser** is an open-source, de-Googled Android web browser powered by **Mozilla GeckoView 162** (`arm64-v8a`), a Kotlin application shell, and a native Rust JNI core (`libbotova_core.so`). Built with zero telemetry, no Chromium code, and no Google Play Services, it combines network-level ad and tracker blocking, Firefox WebExtensions support, per-site Google OAuth isolation, semantic Force Dark mode, a hardware-backed local password vault, and on-device mobile DevTools.

[Download v2.1 APK](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk) · [SHA-256 Checksum](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk.sha256) · [Releases](https://github.com/busyshubham24-boop/Botova-android/releases) · [Website](https://busyshubham24-boop.github.io/Botova-android/) · [Roadmap (v3.0)](https://github.com/busyshubham24-boop/Botova-android/issues/31) · [Issues](https://github.com/busyshubham24-boop/Botova-android/issues)

## Technical Overview

| Property | Value |
| :--- | :--- |
| Current Version | `2.1` (`versionCode = 4`, tag [`v2.1`](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)) |
| Rendering Engine | Mozilla GeckoView `162.0.20261204170453` (`arm64-v8a`) |
| Android Support | Android 8.0 to 16 (`minSdk 26`, `targetSdk 36`, `compileSdk 37.2`) |
| Core Stack | Kotlin (`2.4.21`), Android Gradle Plugin (`9.5.3`), Rust + C JNI (`libbotova_core.so`) |
| Telemetry & Cloud | None (zero analytics SDKs, zero cloud sync, `android:allowBackup="false"`) |
| License | [MIT](LICENSE) |

## Core Capabilities

| Area | Summary |
| :--- | :--- |
| **Ad & Tracker Shield** | Built-in `botova_shield` WebExtension with network-level `webRequest` blocking, per-site pause, URL tracking-parameter stripping, WebRTC IP-leak protection, and custom HTTPS filter list sync (AdAway, AnudeepND, StevenBlack Unified). |
| **Firefox WebExtensions** | Supports Gecko add-ons including uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, and Violentmonkey with explicit permission review. |
| **Per-Site Google Auth Isolation** | Allows Google OAuth sign-in on third-party sites, then clears `accounts.google.com` and `google.com` session cookies after redirect settlement to prevent cross-site Google SSO tracking. |
| **On-Device Mobile DevTools** | Lazy-mounted `DevToolsSheet` with JavaScript Console/REPL, Network Inspector, Tap-to-Inspect DOM viewer, and Storage/Cookies viewer without USB debugging. |
| **Semantic Force Dark** | Perceptual HSL lightness remapping with a debounced `MutationObserver` that preserves photos, video, SVG, and canvas while cleanly restoring original styles when toggled off. |
| **Local Password Vault** | On-device `PasswordManager` encrypted via Android Keystore `AES-256-GCM` with optional `PBKDF2-HMAC-SHA256` (210,000 iterations) Master Key and CSV import. |
| **Toolbar & Workspace UI** | Top or bottom address bar placement, drag-to-reorder browser menu, freeform IME-safe home canvas, optional floating Settings window, and hardened Private tabs (`FLAG_SECURE`). |

## Documentation

| Document | Purpose |
| :--- | :--- |
| [CHANGELOG.md](CHANGELOG.md) | Full release notes for `v2.1`, `V2`, and `V1` |
| [PRIVACY.md](PRIVACY.md) | Data handling, local storage, permissions, and zero-telemetry guarantees |
| [SECURITY.md](SECURITY.md) | Security architecture, network hardening, and vulnerability reporting |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Development workflow, coding guidelines, and pull request checklist |
| [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) | Third-party dependencies and license attributions |
| [Roadmap (Issue #31)](https://github.com/busyshubham24-boop/Botova-android/issues/31) | Planned `v3.0` milestones and long-term goals |
| [Project Website](https://busyshubham24-boop.github.io/Botova-android/) | Public documentation site (`docs/`) |

## Install & Verify APK

1. Download [`Botova-2.1-arm64.apk`](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk) from the [`v2.1` release](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1).
2. Verify the SHA-256 digest against [`Botova-2.1-arm64.apk.sha256`](https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.1/Botova-2.1-arm64.apk.sha256):

```bash
sha256sum Botova-2.1-arm64.apk
# Expected (v2.1): 482f9fd63f8cbedc8bb95c89f946bfe3b8a25fe77fe15ae8be698423a20d7cdf
```

3. Install on an `arm64-v8a` Android 8.0+ device. If upgrading from a build signed with a different key, uninstall the previous build first.

## Build from Source

### Prerequisites

| Tool | Requirement |
| :--- | :--- |
| JDK | Java 17 |
| Android SDK | `compileSdk 37.2`, `buildToolsVersion 37.0.0`, `targetSdk 36`, `minSdk 26` |
| Gradle | Included wrapper (`./gradlew`, Gradle `9.6.1`) |

### Test and Debug Build

```bash
git clone https://github.com/busyshubham24-boop/Botova-android.git
cd Botova-android
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

### Signed Release Build

Signing credentials are supplied via environment variables and never stored in source:

```bash
export BOTOVA_RELEASE_STORE_FILE=/path/to/release.jks
export BOTOVA_RELEASE_STORE_PASSWORD=your-store-password
export BOTOVA_RELEASE_KEY_ALIAS=your-key-alias
export BOTOVA_RELEASE_KEY_PASSWORD=your-key-password
./gradlew assembleRelease
```

## Repository Structure

```text
Botova-android/
├── .github/workflows/ci.yml              # GitHub Actions CI (unit tests + debug APK)
├── app/
│   ├── build.gradle.kts                  # Android build configuration (version 2.1)
│   └── src/
│       ├── main/assets/extensions/       # botova_shield & optional botova_nsfw_guard
│       ├── main/java/com/botova/browser/ # Kotlin browser shell, policies, DevTools, vault, UI
│       ├── main/jniLibs/arm64-v8a/       # libbotova_core.so
│       └── test/java/com/botova/browser/ # 86 JUnit 4 unit & mock-HTTP contract tests
├── native/botova_core/                   # Rust + C JNI native core
├── docs/                                 # GitHub Pages site, sitemap, robots.txt, llms.txt
└── fastlane/metadata/android/en-US/      # F-Droid / store metadata and changelogs
```

## License

Released under the [MIT License](LICENSE).