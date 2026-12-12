<div align="center">

<img src="docs/og-preview.png" alt="Botova Browser V2.1 for Android — Fast, privacy-first Mozilla GeckoView browser with ad blocking, per-site Google Auth isolation, semantic Force Dark, and on-device DevTools" width="100%" />

# Botova Browser for Android — V2.1

**A fast, de-Googled, privacy-first Android browser powered by Mozilla GeckoView — built with instant cold-start launch, zero telemetry, built-in ad & tracker blocking, per-site Google Auth isolation, semantic Force Dark Pages, Firefox extensions (uBlock Origin), on-device mobile DevTools, and a fully customizable Top/Bottom UI.**

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=2563EB&label=Release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Platform](https://img.shields.io/badge/Android-8.0%20%E2%80%93%2016%20(API%2026%E2%80%9336)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-111827?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

[**Download Botova V2.1 (`Botova-2.1-arm64.apk`)**](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1) · [**Official Website**](https://busyshubham24-boop.github.io/Botova-android/) · [**Changelog**](CHANGELOG.md) · [**Security**](SECURITY.md) · [**Privacy**](PRIVACY.md)

</div>

---

## Why Botova?

Most Android browsers are Chromium wrappers packed with telemetry, cloud accounts, or locked-down mobile interfaces — and almost none give developers real **on-device mobile DevTools** or control over **Google cross-site SSO**.

**Botova Browser** runs on the independent **Mozilla GeckoView 162** rendering engine (zero Chromium, zero Android WebView, zero Mozilla or Google telemetry) with a native Kotlin + Rust JNI core (`libbotova_core.so`), hardware-backed local password storage, and instant Frame-1 launch performance.

### How Botova Compares

| Capability | **Botova V2.1** | Chrome (Android) | Brave (Android) | Firefox (Android) |
| :--- | :---: | :---: | :---: | :---: |
| Independent non-Chromium engine (`GeckoView`) | **Yes** | No | No | Yes |
| Zero telemetry / zero analytics SDKs | **Yes** | No | Partial | Opt-out |
| Built-in ad & tracker blocking + custom filter lists | **Yes** | No | Yes | Extension only |
| Firefox WebExtensions (`uBlock Origin`, `Dark Reader`, etc.) | **Yes** | No | No | Yes |
| **Per-site Google Auth isolation** (blocks cross-site SSO) | **Yes** | No | No | No |
| **On-device mobile DevTools** (Console, Network, DOM Picker) | **Yes** | No (PC USB only) | No (PC USB only) | No (PC USB only) |
| Top/Bottom toolbar, freeform drag menu & floating Settings | **Yes** | No | No | Limited |
| Local-only `AES-256-GCM` Keystore password vault | **Yes** | Cloud-tied | Optional sync | Optional sync |

---

## Release Highlights: V2.1 & V2

### What's New in V2.1 (`v2.1` · `versionCode = 4`)
V2.1 is a stability, UX, and polish release built directly on top of the V2 architecture:
- **Top / Bottom Toolbar Switching**: Move the address bar to the top or bottom in one tap from the Browser Menu (**Toolbar position**) or **Settings → Design** (**Top | Bottom**), with live layout reflow, automatic compressed-bar recovery, and smart menu anchoring.
- **Perceptual Semantic Force Dark Pages**: Replaced naive CSS `filter: invert()` with a dynamic HSL lightness-remapping dark mode + debounced `MutationObserver` that preserves images, videos, canvas, and SVG naturally and restores inline styles cleanly when toggled off.
- **Rebuilt Menu Drag-to-Reorder**: Unclipped floating drag ghost, full-slot animated reflow across both 2-column Quick Actions and list sections, empty-section and section-end drop zones, and smooth edge auto-scrolling.
- **Tab History Isolation & New Tab Persistence**: Returning Home now cleanly closes and resets the active tab's `GeckoSession` so closed pages never resurface on Back; newly opened non-private Home tabs now persist and stay active across cold restarts.
- **Live Home Screen & UI State Sync**: Wrapped Home shortcuts in an IME-safe scrollable canvas so they stay accessible when the keyboard opens, preserved dragged widget coordinates when switching shortcut styles, synced toolbar Shield/back states and Control Center controls live, and disabled SafeSearch/NSFW overrides by default (`SafeSearch: Off`).
- **Hardened Parsers & 86 Automated Tests**: Fixed uppercase scheme/userinfo host normalization in `CookieStorageHelper`, hardened `AdBlockSyncManager` host parsing with a 12 MB download cap, and expanded the suite to **86 JVM unit & local mock-HTTP contract tests**.

### What V2 Introduced (`V2` · `versionCode = 3`)
V2 established Botova's modern Android 16 architecture and core privacy/power-user foundation:
- **Instant Cold-Start Architecture**: Lazy-mounted `DevToolsSheet` and `ControlCenterDialog`, off-main-thread `RGB_565` wallpaper decoding, zero blocking splash delays, and deferred `GeckoRuntime` warmup for immediate Frame-1 rendering.
- **Per-Site Google Auth Isolation (`GoogleSsoIsolationPolicy`)**: Lets you sign into third-party sites with Google, then clears `accounts.google.com` and `google.com` session cookies after the OAuth redirect settles so you stay signed into that site while blocking cross-site Google SSO.
- **Smart Back Navigation (`BackNavigationPolicy`)**: Debounces rapid accidental taps (`< 200ms`), escalates stuck/history-trapping pages (`stop() + goBack()`), and escapes cleanly to Home.
- **Authenticated Downloads & System Notifications (`BrowserDownloadManager`)**: Streams authenticated `WebResponse.body` payloads directly into `MediaStore.Downloads` with path-traversal filename sanitization and Android 13+ progress/completion notifications.
- **Strict Transport & Autoplay Polish**: Global `cleartextTrafficPermitted="false"` (`localhost`/`127.0.0.1` allowed for local development) and seamless audible/inaudible media autoplay.

---

## Key Features

### Privacy, De-Googled Isolation & Security
- **Mozilla GeckoView 162 (`arm64-v8a`)**: Independent rendering engine with **Total Cookie Protection**, **Resist Fingerprinting**, **DNS-over-HTTPS**, and zero telemetry.
- **Per-Site Google Auth Isolation (`GoogleSsoIsolationPolicy`)**: Keeps you signed into third-party sites authenticated via Google without leaving a persistent cross-site Google session behind.
- **Built-in Ad & Tracker Shield (`botova_shield`)**: Bundled `webRequest` WebExtension for network-level ad/tracker blocking, Google One Tap prompt hiding, URL tracking-parameter stripping, **HTTPS-Only** mode, per-site Shield pause, and WebRTC IP-leak hardening.
- **Custom & Curated Blocklists (`AdBlockSyncManager`)**: One-tap sync with AdAway, AnudeepND, StevenBlack Unified, or any custom HTTPS hosts/filter list URL (with strict parser sanitization and a 12 MB safety cap).
- **Optional Offline NSFW Guard (`botova_nsfw_guard`)**: Local adult-content filter that runs 100% offline with zero cloud lookups (off by default, toggleable anytime).
- **Hardware-Backed Local Password Vault (`PasswordManager`)**: Encrypts saved credentials strictly on-device using **Android Keystore (`AES-256-GCM`)** with optional Master Key protection (**PBKDF2-HMAC-SHA256**, 210,000 iterations), CSV import, and zero cloud sync.
- **Sandbox Hardening**: `android:allowBackup="false"`, `FLAG_SECURE` on Private tabs, and redacted Private tab thumbnails.

### On-Device Mobile DevTools & Extensions
- **Interactive Mobile DevTools Drawer (`DevToolsSheet`)**: Full **JavaScript Console & REPL**, **Network Inspector**, **Tap-to-Inspect DOM/Elements**, and **Storage/Cookies Viewer** right on your phone — no desktop USB debugging required.
- **Zero Overhead When Closed**: Lazy-mounted on first open; console and network header IPC are gated behind `devToolsOpen` and a per-document random nonce.
- **Firefox / Gecko WebExtensions**: Install popular extensions including **uBlock Origin**, **Dark Reader**, **Privacy Badger**, **SponsorBlock**, and **Violentmonkey** with explicit permission review.

### Complete UI, Menu, Home Screen & Settings Customization
- **Top or Bottom Address Bar**: Switch toolbar placement in one tap from the Browser Menu or Settings → Design.
- **Unclipped Drag-to-Reorder Menu (`BrowserMenuDialog`)**: Hold and drag any button across Quick Actions, Library, Toggles, and Tools (including empty sections) with full-slot reflow, edge auto-scrolling, section renaming, and one-tap Reset.
- **Freeform Brand-Free Home Canvas (`HomeScreenManager`)**: Drag, position, add, or remove widgets (Live Clock & Date, Privacy Stats, Search Bar, Engine Switcher, Quick Actions, Media Player, Shield Status) and IME-safe scrollable shortcuts.
- **Fully Customizable & Floating Settings (`ControlCenterDialog`)**: Rename the Settings window title, customize tabs and sections, or run Settings in a **floating, draggable, corner-resizable window** over live web pages.
- **UI Profiles & Native Search Widget**: Switch saved UI Profiles instantly, customize wallpapers/accents/launcher icons, and use the native Android Home Screen search widget (`BotovaSearchWidgetProvider`) with voice and EXIF-stripped visual search.

---

## Download & Verify Integrity

1. Download **`Botova-2.1-arm64.apk`** from [**GitHub Releases (`v2.1`)**](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v2.1) (`arm64-v8a`, Android 8.0–16).
2. *(Optional)* Verify the APK SHA-256 checksum against `Botova-2.1-arm64.apk.sha256`:
   ```bash
   sha256sum Botova-2.1-arm64.apk
   # Expected (v2.1): 482f9fd63f8cbedc8bb95c89f946bfe3b8a25fe77fe15ae8be698423a20d7cdf
   ```
3. Install on your Android device (if upgrading from a build signed with a different key, uninstall the previous build first).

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
│   ├── build.gradle.kts                 # Android Gradle config (versionName 2.1, targetSdk 36, env-var signing)
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/
│       │   │   ├── adblock_fallback.txt
│       │   │   └── extensions/
│       │   │       ├── botova_shield/       # Ad/tracker blocker, semantic Force Dark, URL cleaner, DevTools bridge
│       │   │       └── botova_nsfw_guard/   # Optional offline adult-content WebExtension
│       │   ├── java/com/botova/browser/
│       │   │   ├── MainActivity.kt          # Browser shell, Top/Bottom omnibar, OAuth isolation, tab lifecycle
│       │   │   ├── BackNavigationPolicy.kt  # Smart back debouncing & stuck-page escape state machine
│       │   │   ├── BrowserDownloadManager.kt# Authenticated WebResponse streaming & notifications
│       │   │   ├── BrowserMenuDialog.kt     # Floating-ghost drag-to-reorder menu with edge auto-scroll
│       │   │   ├── HomeScreenManager.kt     # Freeform Home canvas, IME-safe scrollable shortcuts, live Clock
│       │   │   ├── ControlCenterDialog.kt   # Floating/Standard Settings & full Settings customizer
│       │   │   ├── DevToolsSheet.kt         # Lazy Console REPL, Network, DOM Inspector, Storage
│       │   │   ├── PasswordManager.kt       # Android Keystore AES-256-GCM local vault
│       │   │   ├── SessionRestorePolicy.kt  # Tab & Home-tab persistence policy
│       │   │   ├── SitePermissionStore.kt   # Per-origin Allow/Deny permission store
│       │   │   ├── PrefsManager.kt          # Profiles, SSO isolation, menu drag policy, widgets
│       │   │   ├── ShieldBridge.kt          # Native <-> WebExtension privacy bridge
│       │   │   ├── NsfwGuardBridge.kt       # Native <-> Offline NSFW Guard bridge
│       │   │   ├── AdBlockSyncManager.kt    # Filter list sync, host parser & 12 MB download cap
│       │   │   ├── TabManager.kt            # Tabs, cold-start warmup policy, hibernation & snapshots
│       │   │   └── ...                      # UiKit, AnimKit, SlideNotice, VisualSearch, Widgets
│       │   ├── jniLibs/arm64-v8a/           # libbotova_core.so (Rust JNI core)
│       │   └── res/
│       │       ├── xml/network_security_config.xml  # Cleartext disabled globally (localhost only)
│       │       └── ...                      # Wallpapers, icons, widgets, typography
│       └── test/java/com/botova/browser/    # 86 JVM unit & local mock-HTTP contract tests (JUnit 4)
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

- **How is Botova different from Chrome or Brave on Android?**  
  Botova runs on Mozilla GeckoView (zero Chromium or Android WebView), ships zero telemetry or cloud accounts, includes built-in on-device mobile DevTools, supports Firefox extensions like uBlock Origin, and isolates Google OAuth sign-ins per website.
- **How does per-site Google Auth isolation work?**  
  When you sign into a third-party website with Google, Botova lets the OAuth redirect complete and settle on that site, then automatically clears `accounts.google.com` and `google.com` cookies so you stay signed into that website without allowing silent cross-site Google SSO.
- **Can I move the address bar to the top of the screen?**  
  Yes — tap **Toolbar position** in the Browser Menu or switch between **Top** and **Bottom** under **Settings → Design → Toolbar**.
- **Does Botova support Android 16 and Firefox extensions?**  
  Yes — Botova V2.1 targets Android 16 (`targetSdk 36`, supports Android 8.0+ on `arm64-v8a`) and supports Gecko/Firefox WebExtensions including uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, and Violentmonkey.
- **Are saved passwords or history ever uploaded to the cloud?**  
  Never. Everything stays strictly on your device, with saved passwords encrypted via Android Keystore `AES-256-GCM` and optional `PBKDF2-HMAC-SHA256` Master Key protection.

---

## Documentation, Security & Contributing

- [**Changelog (CHANGELOG.md)**](CHANGELOG.md) — full V2.1, V2, and V1 release history
- [**Privacy Policy (PRIVACY.md)**](PRIVACY.md) — local storage and network boundary details
- [**Security Policy (SECURITY.md)**](SECURITY.md) — security architecture and vulnerability reporting
- [**Contributing Guide (CONTRIBUTING.md)**](CONTRIBUTING.md) — setup, test commands, and PR guidelines
- [**Third-Party Notices (THIRD_PARTY_NOTICES.md)**](THIRD_PARTY_NOTICES.md) — Mozilla GeckoView (MPL-2.0) and open-source attributions

## License

Released under the [MIT License](LICENSE).