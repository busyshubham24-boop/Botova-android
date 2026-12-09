# Botova Browser for Android

**A fast, privacy-first, developer-friendly Android web browser powered by Mozilla GeckoView — built with zero telemetry, built-in ad & tracker blocking, on-device DevTools, and a completely customizable interface.**

[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB)](https://github.com/busyshubham24-boop/Botova-android/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/latest)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/latest)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20138-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

---

## Why Botova?

Most mobile browsers force a trade-off between **privacy**, **customization**, and **developer tooling**. **Botova Browser** combines the independent **Mozilla GeckoView** rendering engine (zero Google WebView or Chromium dependencies, zero Mozilla telemetry) with a native Rust/Kotlin core, hardware-backed local password storage, and full UI/Settings customization tailored to power users and developers on Android.

**[Download the latest Botova Android APK (v2.6.0) →](https://github.com/busyshubham24-boop/Botova-android/releases/latest)**

---

## Key Features

### Privacy & Content Protection
- **Mozilla GeckoView Engine (`arm64-v8a`)**: Independent rendering engine with **Total Cookie Protection**, **Resist Fingerprinting**, **DNS-over-HTTPS**, and zero telemetry.
- **Built-in Ad & Tracker Shield (`botova_shield`)**: Bundled WebExtension (`webRequest`) for network-level ad/tracker blocking, Google One Tap & sign-in popup removal, tracking-parameter URL stripping, **HTTPS-Only** mode, and WebRTC IP-leak hardening.
- **Custom & Curated Blocklists**: Syncs with AdAway, AnudeepND, StevenBlack Unified, or any custom hosts/filter list URL (`AdBlockSyncManager`).
- **Offline NSFW Guard (`botova_nsfw_guard`)**: Built-in local adult-content blocker synced with SafeSearch enforcement — works offline with zero third-party cloud lookups.
- **Hardware-Backed Local Password Vault (`PasswordManager`)**: Encrypts saved credentials locally using **Android Keystore (AES-256-GCM)** with optional Master Key lock (**PBKDF2-HMAC-SHA256**), CSV import, and zero cloud sync.
- **Strict Isolation**: `android:allowBackup="false"`, `FLAG_SECURE` on Private tabs, and zero analytics SDKs.

### On-Device Mobile DevTools
- **Interactive DevTools Drawer (`DevToolsSheet`)**: Built-in **JavaScript Console & REPL**, **Network Inspector**, **Tap-to-Inspect DOM/Elements**, and **Storage/Cookies Viewer** right on your phone.
- **Zero Overhead When Closed**: Console and network header IPC are gated behind `devToolsOpen` to keep everyday browsing fast and fluid.
- **Firefox / Gecko Extension Support**: Install popular WebExtensions (uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, Violentmonkey).

### Complete UI, Home Screen & Settings Customization
- **Freeform Brand-Free Home Canvas (`HomeScreenManager`)**: Drag, position, add, or remove widgets (Live Clock & Date with automatic minute/timezone updates, Privacy Stats, Search Bar, Engine Switcher, Quick Actions, Media Player, Shield Status) and shortcuts with a collapsible right-side editing sidebar.
- **Fully Customizable Settings (`ControlCenterDialog`)**: Rename the **Settings window title**, rename, reorder, and show/hide **top-level tabs**, rename and show/hide **individual sub-section headers**, or declutter individual settings into a restorable **Removed** tab — plus **Floating, draggable, corner-resizable Settings** with live browser interaction behind it.
- **UI Profiles & Themes**: Instant switching between saved UI Profiles, smart **Dark Mode** (respects already-dark sites), Light/Dark/System themes, custom wallpapers, accent colors, icon themes, launcher icon switching, and optional GPU motion blur (`AnimKit`).
- **Android Home Screen Search Widget (`BotovaSearchWidgetProvider`)**: Privacy-first native search widget with voice search and visual search (`VisualSearchDialog`).

---

## Project Architecture

```text
Botova-android/
├── app/
│   ├── build.gradle.kts                 # Android Gradle config (env/properties release signing)
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/
│       │   ├── adblock_fallback.txt
│       │   └── extensions/
│       │       ├── botova_shield/       # Ad/tracker blocker, URL cleaner, One Tap removal
│       │       └── botova_nsfw_guard/   # Offline adult-content & SafeSearch WebExtension
│       ├── java/com/botova/browser/
│       │   ├── MainActivity.kt          # Browser shell, GeckoView lifecycle, omnibar
│       │   ├── HomeScreenManager.kt     # Freeform Home canvas, live Clock & widgets
│       │   ├── ControlCenterDialog.kt   # Floating/Standard Settings & full Settings customizer
│       │   ├── DevToolsSheet.kt         # Console REPL, Network, DOM Inspector, Storage
│       │   ├── PasswordManager.kt       # Android Keystore AES-256-GCM local vault
│       │   ├── PrefsManager.kt          # Profiles, widgets, settings customization state
│       │   ├── ShieldBridge.kt          # Native <-> WebExtension privacy bridge
│       │   ├── NsfwGuardBridge.kt       # Native <-> Offline NSFW Guard bridge
│       │   ├── AdBlockSyncManager.kt    # Filter list sync & caching
│       │   ├── TabManager.kt            # Tabs, hibernation, RAM snapshots & thumbnails
│       │   └── ...                      # UiKit, AnimKit, SlideNotice, VisualSearch, Widgets
│       ├── jniLibs/arm64-v8a/           # Prebuilt libbotova_core.so (Rust JNI core)
│       └── res/                         # Wallpapers, icons, widgets, typography
└── native/
    └── botova_core/                     # Rust + C JNI native core (Cargo.toml, src/)
```

---

## Building from Source

### Prerequisites
- **JDK 17**
- **Android SDK** (API 35, Build Tools `35.0.0`)
- **Gradle 8.7+ / 9.x** (Android Gradle Plugin `8.7.3`, Kotlin `2.1.20`)

### 1. Clone the repository
```bash
git clone https://github.com/busyshubham24-boop/Botova-android.git
cd Botova-android
```

### 2. Build a debug APK
```bash
export ANDROID_HOME=/path/to/android-sdk
gradle assembleDebug
```

### 3. Build a signed release APK (optional)
Never commit keystores or passwords. Provide signing credentials via environment variables or a gitignored `keystore.properties` file in the project root:

```properties
# keystore.properties (ignored by .gitignore)
storeFile=path/to/your-release.jks
storePassword=your-store-password
keyAlias=your-key-alias
keyPassword=your-key-password
```

Or via environment variables (`BOTOVA_KEYSTORE_PATH`, `BOTOVA_KEYSTORE_PASSWORD`, `BOTOVA_KEY_ALIAS`, `BOTOVA_KEY_PASSWORD`), then run:

```bash
gradle assembleRelease
```

The compiled APK will be generated at `app/build/outputs/apk/release/`.

---

## Security & Privacy

Botova is designed so your browsing data stays on your device:
- Zero Google Analytics, Firebase, Crashlytics, or third-party tracking SDKs.
- No hardcoded signing keys, API tokens, or credentials in source control.
- Read [SECURITY.md](SECURITY.md) for security architecture details and vulnerability reporting.

## Contributing

Contributions, bug reports, and feature ideas are welcome! See [CONTRIBUTING.md](CONTRIBUTING.md) to get started.

## License

Released under the [MIT License](LICENSE).