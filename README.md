# Botova Browser for Android

**A fast, privacy-first, developer-friendly Android web browser powered by Mozilla GeckoView — built with zero telemetry, built-in ad & tracker blocking, on-device DevTools, and a completely customizable interface.**

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB)](https://github.com/busyshubham24-boop/Botova-android/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/latest)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/latest)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

---

## Why Botova?

Most mobile browsers force a trade-off between **privacy**, **customization**, and **developer tooling**. **Botova Browser** combines the independent **Mozilla GeckoView** rendering engine (zero Google WebView or Chromium dependencies, zero Mozilla telemetry) with a native Rust/Kotlin core, hardware-backed local password storage, and full UI/Settings customization tailored to power users and developers on Android.

**[Download the latest Botova Android APK →](https://github.com/busyshubham24-boop/Botova-android/releases/latest)**

---

## Key Features

### Privacy & Content Protection
- **Mozilla GeckoView Engine (`arm64-v8a`)**: Independent rendering engine with **Total Cookie Protection**, **Resist Fingerprinting**, **DNS-over-HTTPS**, and zero telemetry.
- **Built-in Ad & Tracker Shield (`botova_shield`)**: Bundled WebExtension (`webRequest`) for network-level ad/tracker blocking, optional Google sign-in prompt blocking, tracking-parameter URL stripping, **HTTPS-Only** mode, and WebRTC IP-leak hardening.
- **Custom & Curated Blocklists**: Syncs with AdAway, AnudeepND, StevenBlack Unified, or any custom HTTPS hosts/filter list URL (`AdBlockSyncManager`).
- **Offline NSFW Guard (`botova_nsfw_guard`)**: Built-in local adult-content blocker synced with SafeSearch enforcement — works offline with zero third-party cloud lookups.
- **Hardware-Backed Local Password Vault (`PasswordManager`)**: Encrypts saved credentials locally using **Android Keystore (AES-256-GCM)** with optional Master Key lock (**PBKDF2-HMAC-SHA256**, 210,000 iterations, minimum 8 characters), CSV import, and zero cloud sync.
- **Per-Site Permissions & Extension Consent**: Explicit permission prompts for site capabilities (`SitePermissionStore`) with reversible Allow/Deny and Shield quick-menu reset, plus explicit permission review before installing WebExtensions.
- **Strict Isolation**: `android:allowBackup="false"`, `FLAG_SECURE` on Private tabs, redacted Private tab thumbnails, and zero analytics SDKs.

### On-Device Mobile DevTools
- **Interactive DevTools Drawer (`DevToolsSheet`)**: Built-in **JavaScript Console & REPL**, **Network Inspector**, **Tap-to-Inspect DOM/Elements**, and **Storage/Cookies Viewer** right on your phone.
- **Zero Overhead When Closed**: Console and network header IPC are gated behind `devToolsOpen` and a per-document random nonce to keep everyday browsing fast and isolated.
- **Firefox / Gecko Extension Support**: Install popular WebExtensions (uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, Violentmonkey).

### Complete UI, Home Screen & Settings Customization
- **Freeform Brand-Free Home Canvas (`HomeScreenManager`)**: Drag, position, add, or remove widgets (Live Clock & Date with automatic minute/timezone updates, Privacy Stats, Search Bar, Engine Switcher, Quick Actions, Media Player, Shield Status) and shortcuts with a collapsible right-side editing sidebar.
- **Fully Customizable Settings (`ControlCenterDialog`)**: Rename the **Settings window title**, rename, reorder, and show/hide **top-level tabs**, rename and show/hide **individual sub-section headers**, or declutter individual settings into a restorable **Removed** tab — plus **Floating, draggable, corner-resizable Settings** with live browser interaction behind it.
- **UI Profiles & Themes**: Instant switching between saved UI Profiles, smart **Dark Mode** (respects already-dark sites), Light/Dark/System themes, custom wallpapers, accent colors, icon themes, launcher icon switching, and optional GPU motion blur (`AnimKit`) respecting Android reduced-motion settings.
- **Android Home Screen Search Widget (`BotovaSearchWidgetProvider`)**: Privacy-first native search widget with voice search and visual search (`VisualSearchDialog`).

---

## Project Architecture

```text
Botova-android/
├── .github/workflows/ci.yml             # GitHub Actions CI (unit tests + debug APK)
├── gradlew / gradle/wrapper/            # Pinned Gradle 9.6.1 wrapper (SHA-256 verified)
├── app/
│   ├── build.gradle.kts                 # Android Gradle config (env-var release signing)
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/
│       │   │   ├── adblock_fallback.txt
│       │   │   └── extensions/
│       │   │       ├── botova_shield/       # Ad/tracker blocker, URL cleaner, DevTools bridge
│       │   │       └── botova_nsfw_guard/   # Offline adult-content & SafeSearch WebExtension
│       │   ├── java/com/botova/browser/
│       │   │   ├── MainActivity.kt          # Browser shell, GeckoView lifecycle, omnibar
│       │   │   ├── HomeScreenManager.kt     # Freeform Home canvas, live Clock & widgets
│       │   │   ├── ControlCenterDialog.kt   # Floating/Standard Settings & full Settings customizer
│       │   │   ├── DevToolsSheet.kt         # Console REPL, Network, DOM Inspector, Storage
│       │   │   ├── PasswordManager.kt       # Android Keystore AES-256-GCM local vault
│       │   │   ├── SitePermissionStore.kt   # Per-origin Allow/Deny permission store
│       │   │   ├── PrefsManager.kt          # Profiles, widgets, settings customization state
│       │   │   ├── ShieldBridge.kt          # Native <-> WebExtension privacy bridge
│       │   │   ├── NsfwGuardBridge.kt       # Native <-> Offline NSFW Guard bridge
│       │   │   ├── AdBlockSyncManager.kt    # Filter list sync & caching
│       │   │   ├── TabManager.kt            # Tabs, hibernation, RAM snapshots & thumbnails
│       │   │   └── ...                      # UiKit, AnimKit, SlideNotice, VisualSearch, Widgets
│       │   ├── jniLibs/arm64-v8a/           # Prebuilt libbotova_core.so (Rust JNI core)
│       │   └── res/                         # Wallpapers, icons, widgets, typography
│       └── test/java/com/botova/browser/    # JVM unit tests (JUnit 4)
└── native/
    └── botova_core/                         # Rust + C JNI native core (Cargo.toml, src/)
```

---

## Building from Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`compileSdk 37.2`, `buildToolsVersion 37.0.0`, `targetSdk 35`, `minSdk 26`)
- **Gradle Wrapper**: Included (`./gradlew`, pinned to **Gradle `9.6.1`** with AGP `9.5.3` and Kotlin `2.4.21`)

### 1. Clone the repository
```bash
git clone https://github.com/busyshubham24-boop/Botova-android.git
cd Botova-android
```

### 2. Run unit tests & build a debug APK
```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

### 3. Build a signed release APK (optional)
Never commit keystores or passwords. Supply release signing credentials via environment variables (see `app/build.gradle.kts`):

```bash
export BOTOVA_RELEASE_STORE_FILE=/path/to/your-release.jks
export BOTOVA_RELEASE_STORE_PASSWORD=your-store-password
export BOTOVA_RELEASE_KEY_ALIAS=your-key-alias
export BOTOVA_RELEASE_KEY_PASSWORD=your-key-password
./gradlew assembleRelease
```

The compiled APK will be generated at `app/build/outputs/apk/release/`.

---

## Security, Privacy & Notices

Botova is designed so your browsing data stays on your device:
- Zero Google Analytics, Firebase, Crashlytics, or third-party tracking SDKs.
- No hardcoded signing keys, API tokens, or credentials in source control.
- Read [PRIVACY.md](PRIVACY.md) for data storage and network boundary details.
- Read [SECURITY.md](SECURITY.md) for security architecture details and vulnerability reporting.
- Read [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for Mozilla GeckoView (MPL-2.0) and open-source attributions.

## Contributing

Contributions, bug reports, and feature ideas are welcome! See [CONTRIBUTING.md](CONTRIBUTING.md) to get started.

## License

Released under the [MIT License](LICENSE).