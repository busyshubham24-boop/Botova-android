<div align="center">

<img src="docs/og-preview.png" alt="Botova Browser V2 for Android — Fast, privacy-first Mozilla GeckoView browser with ad blocking, per-site Google Auth isolation, and on-device DevTools" width="100%" />

# Botova Browser for Android — V2

**A fast, de-Googled, privacy-first Android browser powered by Mozilla GeckoView — built with instant cold-start launch, zero telemetry, built-in ad & tracker blocking, per-site Google Auth isolation, Firefox extensions (uBlock Origin), on-device mobile DevTools, and a fully customizable UI.**

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB&label=Release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/V2)
[![Platform](https://img.shields.io/badge/Android-8.0%20%E2%80%93%2016%20(API%2026%E2%80%9336)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/V2)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/V2)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

[**Download Botova V2 (`Botova V2.apk`)**](https://github.com/busyshubham24-boop/Botova-android/releases/tag/V2) · [**Official Website**](https://busyshubham24-boop.github.io/Botova-android/) · [**Changelog**](CHANGELOG.md) · [**Security**](SECURITY.md) · [**Privacy**](PRIVACY.md)

</div>

---

## Why Botova V2?

Most Android browsers are Chromium wrappers packed with telemetry, cloud accounts, or locked-down mobile interfaces — and almost none give developers real **on-device mobile DevTools** or control over **Google cross-site SSO**.

**Botova Browser V2** is built on the independent **Mozilla GeckoView 162** rendering engine (zero Chromium, zero Android WebView, zero Mozilla or Google telemetry) with a native Kotlin + Rust JNI core (`libbotova_core.so`), hardware-backed local password storage, and instant Frame-1 launch performance.

### How Botova V2 Compares

| Capability | **Botova V2** | Chrome (Android) | Brave (Android) | Firefox (Android) |
| :--- | :---: | :---: | :---: | :---: |
| Independent non-Chromium engine (`GeckoView`) | **Yes** | No | No | Yes |
| Zero telemetry / zero analytics SDKs | **Yes** | No | Partial | Opt-out |
| Built-in ad & tracker blocking + custom filter lists | **Yes** | No | Yes | Extension only |
| Firefox WebExtensions (`uBlock Origin`, `Dark Reader`, etc.) | **Yes** | No | No | Yes |
| **Per-site Google Auth isolation** (blocks cross-site SSO) | **Yes** | No | No | No |
| **On-device mobile DevTools** (Console, Network, DOM Picker) | **Yes** | No (PC USB only) | No (PC USB only) | No (PC USB only) |
| Hold-to-drag menu, freeform Home & floating Settings | **Yes** | No | No | Limited |
| Local-only `AES-256-GCM` Keystore password vault | **Yes** | Cloud-tied | Optional sync | Optional sync |

---

## Key Features

### Speed, Navigation & Everyday Polish
- **Instant Cold-Start Architecture**: Lazy-initializes `DevToolsSheet` and `ControlCenterDialog`, decodes preset wallpapers asynchronously off the main thread (`RGB_565`), removes blocking splash icons and initial fade-in delays, and defers GeckoRuntime warmup (`800ms` on Home) so the UI renders immediately on Frame 1.
- **Smart Back Navigation (`BackNavigationPolicy`)**: Debounces accidental rapid taps (`< 200ms`), escalates slow or history-trapping pages (`stop() + goBack()`), and escapes cleanly to Home on repeated stuck presses.
- **Authenticated Downloads & System Notifications (`BrowserDownloadManager`)**: Streams authenticated `WebResponse.body` downloads directly into Android `MediaStore.Downloads` with path-traversal filename sanitization, Android 13+ `POST_NOTIFICATIONS` support, live progress/completion notifications, and tap-to-open intents.
- **Seamless Media Autoplay**: Automatically grants audible and inaudible autoplay permissions without intrusive per-site dialogs.

### Privacy, De-Googled Isolation & Security
- **Mozilla GeckoView 162 (`arm64-v8a`)**: Independent rendering engine with **Total Cookie Protection**, **Resist Fingerprinting**, **DNS-over-HTTPS**, and zero telemetry.
- **Per-Site Google Auth Isolation (`GoogleSsoIsolationPolicy`)**: Sign into a third-party website using "Continue with Google" without leaving an active Google session behind. Once the OAuth redirect settles on the destination host, Botova automatically clears `accounts.google.com` and `google.com` session cookies — keeping you logged into that site while preventing silent cross-site Google SSO.
- **Built-in Ad & Tracker Shield (`botova_shield`)**: Bundled `webRequest` WebExtension for network-level ad/tracker blocking, Google One Tap prompt hiding, URL tracking-parameter stripping, **HTTPS-Only** mode, and WebRTC IP-leak hardening.
- **Custom & Curated Blocklists (`AdBlockSyncManager`)**: One-tap sync with AdAway, AnudeepND, StevenBlack Unified, or any custom HTTPS hosts/filter list URL.
- **Offline NSFW Guard (`botova_nsfw_guard`)**: Local adult-content blocker synced with SafeSearch enforcement — works 100% offline with zero third-party cloud lookups.
- **Hardware-Backed Local Password Vault (`PasswordManager`)**: Encrypts saved credentials strictly on-device using **Android Keystore (`AES-256-GCM`)** with optional Master Key protection (**PBKDF2-HMAC-SHA256**, 210,000 iterations), CSV import, and zero cloud sync.
- **Strict Transport & Sandbox Hardening**: `network_security_config.xml` enforces `cleartextTrafficPermitted="false"` globally (localhost / `127.0.0.1` permitted for local dev servers), `android:allowBackup="false"`, `FLAG_SECURE` on Private tabs, and redacted Private tab thumbnails.

### On-Device Mobile DevTools & Extensions
- **Interactive Mobile DevTools Drawer (`DevToolsSheet`)**: Full **JavaScript Console & REPL**, **Network Inspector**, **Tap-to-Inspect DOM/Elements**, and **Storage/Cookies Viewer** right on your phone — no desktop USB debugging required.
- **Zero Overhead When Closed**: Lazy-mounted on first open; console and network header IPC are gated behind `devToolsOpen` and a per-document random nonce.
- **Firefox / Gecko WebExtensions**: Install popular extensions including **uBlock Origin**, **Dark Reader**, **Privacy Badger**, **SponsorBlock**, and **Violentmonkey** with explicit permission review.

### Complete UI, Menu, Home Screen & Settings Customization
- **Hold-to-Drag Menu Customization (`BrowserMenuDialog`)**: Long-press (`260ms`) any menu tile or section row with haptic feedback to drag and reorder across Quick Actions and sections with smooth `165ms` animated reflow and one-tap Reset.
- **Freeform Brand-Free Home Canvas (`HomeScreenManager`)**: Drag, position, add, or remove widgets (Live Clock & Date with automatic minute/timezone updates, Privacy Stats, Search Bar, Engine Switcher, Quick Actions, Media Player, Shield Status) and shortcuts.
- **Fully Customizable & Floating Settings (`ControlCenterDialog`)**: Rename the Settings window title, rename/reorder/show/hide tabs and sub-section headers, or run Settings in a **floating, draggable, corner-resizable window** over live web pages.
- **UI Profiles, Smart Dark Mode & Native Search Widget**: Switch saved UI Profiles instantly, apply smart Dark Mode (respects already-dark sites), customize wallpapers/accents/launcher icons, and use the native Android Home Screen search widget (`BotovaSearchWidgetProvider`) with voice and EXIF-stripped visual search.

---

## Download & Verify Integrity

1. Download **`Botova V2.apk`** from [**GitHub Releases (V2)**](https://github.com/busyshubham24-boop/Botova-android/releases/tag/V2) (`arm64-v8a`, Android 8.0–16).
2. *(Optional)* Verify the APK SHA-256 checksum against `Botova V2.apk.sha256`:
   ```bash
   sha256sum Botova.V2.apk
   # Expected (V2): 99bcdc473af371bf04e1ddab483a8ae7b4669704fd0b6c35190a3be3d6022a59
   ```
3. Install on your Android device (if upgrading from a previous debug build, uninstall the debug build first since V2 is signed with a dedicated release key).

---

## Project Architecture

```text
Botova-android/
├── .github/
│   ├── ISSUE_TEMPLATE/                  # Bug report & feature request templates
│   ├── PULL_REQUEST_TEMPLATE.md         # PR checklist (tests, privacy, secrets)
│   └── workflows/ci.yml                 # GitHub Actions CI (unit tests + debug APK)
├── docs/                                # GitHub Pages site (index.html, JSON-LD, sitemap, llms.txt)
├── fastlane/metadata/android/en-US/     # F-Droid / store metadata & changelogs
├── gradlew / gradle/wrapper/            # Pinned Gradle 9.6.1 wrapper (SHA-256 verified)
├── app/
│   ├── build.gradle.kts                 # Android Gradle config (targetSdk 36, env-var release signing)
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
│       │   │   ├── MainActivity.kt          # Browser shell, lazy lifecycle, OAuth isolation, omnibar
│       │   │   ├── BackNavigationPolicy.kt  # Smart back debouncing & stuck-page escape state machine
│       │   │   ├── BrowserDownloadManager.kt# Authenticated WebResponse streaming & notifications
│       │   │   ├── BrowserMenuDialog.kt     # Hold-to-drag customizable menu with animated reflow
│       │   │   ├── HomeScreenManager.kt     # Freeform Home canvas, async wallpaper, live Clock
│       │   │   ├── ControlCenterDialog.kt   # Floating/Standard Settings & full Settings customizer
│       │   │   ├── DevToolsSheet.kt         # Lazy Console REPL, Network, DOM Inspector, Storage
│       │   │   ├── PasswordManager.kt       # Android Keystore AES-256-GCM local vault
│       │   │   ├── SitePermissionStore.kt   # Per-origin Allow/Deny permission store
│       │   │   ├── PrefsManager.kt          # Profiles, SSO isolation, menu drag policy, widgets
│       │   │   ├── ShieldBridge.kt          # Native <-> WebExtension privacy bridge
│       │   │   ├── NsfwGuardBridge.kt       # Native <-> Offline NSFW Guard bridge
│       │   │   ├── AdBlockSyncManager.kt    # Filter list sync & caching
│       │   │   ├── TabManager.kt            # Tabs, cold-start warmup policy, hibernation & snapshots
│       │   │   └── ...                      # UiKit, AnimKit, SlideNotice, VisualSearch, Widgets
│       │   ├── jniLibs/arm64-v8a/           # Prebuilt libbotova_core.so (Rust JNI core)
│       │   └── res/
│       │       ├── xml/network_security_config.xml  # Cleartext disabled globally (localhost only)
│       │       └── ...                      # Wallpapers, icons, widgets, typography
│       └── test/java/com/botova/browser/    # JVM unit tests (JUnit 4)
└── native/
    └── botova_core/                         # Rust + C JNI native core (Cargo.toml, src/)
```

---

## Building from Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`compileSdk 37.2`, `buildToolsVersion 37.0.0`, `targetSdk 36`, `minSdk 26`)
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

### 3. Build a signed release APK
Never commit keystores or passwords. Supply release signing credentials via environment variables (see `app/build.gradle.kts`):

```bash
export BOTOVA_RELEASE_STORE_FILE=/path/to/your-release.jks
export BOTOVA_RELEASE_STORE_PASSWORD=your-store-password
export BOTOVA_RELEASE_KEY_ALIAS=your-key-alias
export BOTOVA_RELEASE_KEY_PASSWORD=your-key-password
./gradlew assembleRelease
```

---

## Frequently Asked Questions

- **How is Botova V2 different from Chrome or Brave on Android?**  
  Botova V2 runs on Mozilla GeckoView (zero Chromium or Android WebView), ships zero telemetry or cloud accounts, includes built-in on-device mobile DevTools, supports Firefox extensions like uBlock Origin, and isolates Google OAuth sign-ins per website.
- **How does per-site Google Auth isolation work?**  
  When you sign into a third-party website with Google, Botova V2 lets the OAuth redirect complete and settle on that site, then automatically clears `accounts.google.com` and `google.com` cookies so you stay signed into that website without allowing silent cross-site Google SSO.
- **Does Botova V2 support Android 16 and Firefox extensions?**  
  Yes — Botova V2 targets Android 16 (`targetSdk 36`, supports Android 8.0+ on `arm64-v8a`) and supports Gecko/Firefox WebExtensions including uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, and Violentmonkey.
- **Are saved passwords or history ever uploaded to the cloud?**  
  Never. Everything stays strictly on your device, with saved passwords encrypted via Android Keystore `AES-256-GCM` and optional `PBKDF2-HMAC-SHA256` Master Key protection.

---

## Documentation, Security & Contributing

- [**Changelog (CHANGELOG.md)**](CHANGELOG.md) — full V2 and V1 release history
- [**Privacy Policy (PRIVACY.md)**](PRIVACY.md) — local storage and network boundary details
- [**Security Policy (SECURITY.md)**](SECURITY.md) — security architecture and vulnerability reporting
- [**Contributing Guide (CONTRIBUTING.md)**](CONTRIBUTING.md) — setup, test commands, and PR guidelines
- [**Third-Party Notices (THIRD_PARTY_NOTICES.md)**](THIRD_PARTY_NOTICES.md) — Mozilla GeckoView (MPL-2.0) and open-source attributions

## License

Released under the [MIT License](LICENSE).