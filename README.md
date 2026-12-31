# Botova Browser — Open-Source Fast and Private Android Browser

> **A browser suited for every individual.**

**Live Website:** [https://botovabrowser.github.io/](https://botovabrowser.github.io/)

Botova Browser is an open-source, privacy-focused, and customizable Android web browser built directly on **Mozilla GeckoView 162** (`arm64-v8a`) instead of Chromium or Android System WebView. Paired with a native Rust and C JNI filtering core (`libbotova_core.so`), Botova delivers fast page loads, built-in ad and tracker blocking, per-site Google Auth isolation, Firefox WebExtensions, live JSON UI packs, on-device mobile DevTools, and a local hardware-backed password vault—with zero telemetry and zero cloud accounts.

[![Android CI](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml/badge.svg)](https://github.com/busyshubham24-boop/Botova-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/busyshubham24-boop/Botova-android?style=flat-square&color=1D4ED8&label=Release)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v4.0)
[![Android](https://img.shields.io/badge/Android-8.0%20to%2016%20(API%2026--36)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v4.0)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-171717?style=flat-square)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v4.0)
[![Engine](https://img.shields.io/badge/Engine-Mozilla%20GeckoView%20162-FF7139?style=flat-square)](https://mozilla.github.io/geckoview/)
[![License: MIT](https://img.shields.io/badge/License-MIT-0EA5E9?style=flat-square)](LICENSE)

[Download Botova 4.0 APK](https://github.com/busyshubham24-boop/Botova-android/releases/download/v4.0/v4.apk) | [Official Website](https://botovabrowser.github.io/) | [Release Notes](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v4.0) | [Changelog](CHANGELOG.md) | [Privacy Policy](PRIVACY.md) | [Architecture & Boundaries](ARCHITECTURE.md) | [Security](SECURITY.md)

## Overview

Most independent Android browsers are lightweight wrappers around Android System WebView, which restricts them to Chromium's WebView engine and Google's update cycle. Mainstream browsers ship full engines, but often bundle telemetry, cloud sign-in prompts, or rigid interfaces.

Botova takes a different path. It embeds **Mozilla GeckoView 162** directly in a clean Kotlin shell backed by a compiled Rust/C native core and automated JVM regression tests. Every feature—from ad blocking and tracking-parameter stripping to on-device DevTools and credential encryption—runs locally on your phone with zero Google Play Services, zero Firebase, and zero analytics SDKs.

## Product Identity & Subsystem Boundaries

Botova is a **fast, private, customizable GeckoView browser for Android**—not an unbounded all-in-one suite. Every capability sits inside one of three strict architectural rings (see [ARCHITECTURE.md](ARCHITECTURE.md)):

- **Ring 1 — Trusted Core (Always On):** GeckoView 162 navigation/tabs, `libbotova_core.so` Rust/C filtering, fingerprint protection, and fail-closed verified updates. Nothing outside Ring 1 can weaken or hide security controls.
- **Ring 2 — Isolated Features (Opt-In / Lazy):** Layout Studio & runtime JSON UI packs, Firefox WebExtensions manager, on-device DevTools JS terminal, and omnibar visual search. Each stays out of the way until opened and fails closed without breaking browsing.
- **Ring 3 — OS-Delegated Services:** System autofill and external password managers stay behind Android platform boundaries rather than mixing into page DOM, extensions, or themes.

## What's New in Botova 4.0

Compared with 3.1, version 4.0 brings major changes across browser customization, extensions, visual input, tab workflows, privacy, DevTools, and update security:

- **Runtime UI packs and Layout Studio:** edit semantic color tokens, density, spacing, radius, text scale, toolbar placement, menus, and settings layouts from JSON; create and adjust custom layouts.
- **Firefox WebExtensions:** dedicated extension management and search, with keyboard-aware settings and search panels.
- **Image input and contextual search:** paste images into the omnibar, combine visual search with a typed query, and use Botova-styled image context actions.
- **Tab workflow:** page-state previews, improved session restoration, a search overlay, pull-to-refresh, and an extension sidebar.
- **Developer tools:** a shell-style JavaScript terminal alongside improved on-device console, network, DOM, and storage tools.
- **Privacy and native core:** GeckoView fingerprint-protection policy, consistent browser identity and locale, network privacy controls, and Rust/C core hardening.
- **Safer updates:** persistent local-midnight checks, digest/package/version/signer verification, fail-closed approval and revocation, staged rollout, cached-candidate revalidation, and explicit GeckoView rollback.

`v4.0` keeps GeckoView candidate promotion separate from normal app updates; a newly published engine version is not installed merely because it is the latest Maven version.
## Core Features

### Privacy, Ad Blocking, and Google Auth Isolation
Botova ships a built-in ad and tracker shield (`botova_shield`) backed by `libbotova_core.so`, a native Rust and C JNI library that parses host lists and strips tracking query parameters while preserving RFC 3986 SPA hash fragments. It supports per-site Shield pausing, custom HTTPS filter list syncing (AdAway, AnudeepND, StevenBlack Unified), explicit cookie policies, origin-scoped site permissions, WebRTC IP-leak protection, Total Cookie Protection, and HTTPS-Only mode.

When you use "Sign in with Google" on a third-party website, **Per-Site Google Auth Isolation** lets the OAuth redirect complete on that destination site and then automatically clears `accounts.google.com` and `google.com` session cookies. You remain logged into the site you chose without allowing cross-site Google SSO tracking. Global cleartext HTTP is disabled via `network_security_config.xml` (except `localhost` and `127.0.0.1`), `android:allowBackup` is disabled, and Private tabs enforce `FLAG_SECURE`.

### Fingerprint Protection
Botova turns on GeckoView Fingerprinting Protection by default for normal and Private tabs (**Settings → Privacy → Fingerprint protection**) with a hardened target set: canvas noise, font visibility, touch points, hardware concurrency, screen rounding, and hardened math. Botova also pins one standard Firefox 162 user agent, keeps the page locale equal to `Accept-Language`, and keeps the local time zone.

Known limits in GeckoView 162 release: WebGL vendor/renderer strings, audio, and speech voices are not hidden. Desktop mode changes the user agent and layout only; sites can still detect the phone. See [Fingerprint Protection Scope](SECURITY.md#fingerprint-protection-scope).

### Clean Interface and Live JSON UI Packs
Botova opens to a calm New Tab Page with a slide-out **Library Side Tab** (`HomeSideTabController`) for Bookmarks, History, and one-tap Quick Clear, while keeping the tab counter and `+ New tab` pinned while typing in the address bar. Settings use a clean 12-row drill-down structure, and the browser menu supports drag-to-reorder items and instant top or bottom toolbar switching.

For deeper customization, Botova's runtime UI Pack system (`UiThemeSpec`) lets you edit, import, or export JSON theme and layout packs covering dark and light color tokens, corner radii, density, toolbar placement, and glassy Minimal mode—applied live without restarting the browser.

### Firefox WebExtensions and Semantic Force Dark
Powered by Mozilla GeckoView 162, Botova supports installing Firefox WebExtensions such as uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, and Violentmonkey with explicit permission review. For light pages without a native dark theme, **Semantic Force Dark** uses perceptual HSL lightness remapping with a debounced `MutationObserver` to darken backgrounds and text while keeping photos, videos, SVGs, and canvas elements intact.

Botova also includes non-blocking in-tab Offline, DNS Error, and Timeout pages (`BrowserErrorPageBuilder`), custom search engines with OpenSearch suggestions, authenticated `MediaStore` downloads, undo-close tab recovery, and automatic volatile cache cleanup every 5th launch.

### On-Device Mobile DevTools
Botova includes a lazy-mounted web inspector directly on Android—no desktop browser or USB debugging required. Developers get a JavaScript Console and REPL with level filters, a Network Inspector, a tap-to-inspect DOM viewer, and a Storage and Cookies viewer with zero idle overhead when closed.

### Local Encrypted Password Vault
Saved logins never leave your device. Botova encrypts credentials locally using Android Keystore `AES-256-GCM`, with an optional `PBKDF2-HMAC-SHA256` (210,000 iterations) Master Key and local CSV password import.

## Verify Fingerprint Protection

You can check these protections on your phone with public test sites: [EFF Cover Your Tracks](https://coveryourtracks.eff.org/) and [BrowserLeaks](https://browserleaks.com/). Botova sends no test data; the test pages run locally in the browser.

To compare results:

1. Open a test page and write down the values.
2. Open the same page in a Private tab, then restart the browser and open it again.
3. Compare the values with **Settings → Privacy → Fingerprint protection** on and off. Reload the page after you change the switch.

| Signal | Where to check | What Botova enforces |
| :--- | :--- | :--- |
| Canvas | BrowserLeaks Canvas, EFF Cover Your Tracks | Canvas reads get small noise. The value stays the same on one site in one session, and changes on another site or in a new session. |
| Fonts | BrowserLeaks Fonts, EFF Cover Your Tracks | Pages see only standard system fonts and language-pack fonts. |
| Screen, touch, CPU | BrowserLeaks JavaScript, EFF Cover Your Tracks | Screen sizes are rounded, touch points collapse to 5, and CPU core counts are tiered. |
| Math and timers | EFF Cover Your Tracks | Math functions use a fixed library (fdlibm), and timers have coarse resolution. |
| User agent | BrowserLeaks JavaScript | HTTP and JavaScript report the same pinned Firefox 162 user agent. Desktop user agent changes only the user agent and the viewport. |
| Locale | BrowserLeaks JavaScript | `navigator.language`, `navigator.languages`, and `Accept-Language` agree with the device locale, with `en-US` added when no English locale is set. |
| Time zone | BrowserLeaks JavaScript | Reports the real device time zone, so it matches the system clock. |
| WebGL vendor and renderer | BrowserLeaks WebGL | Not hidden. The strings can show the phone GPU. |
| Audio | BrowserLeaks Audio | Not hidden. |
| Speech voices | DevTools console: `speechSynthesis.getVoices()` | Not hidden. |

## Technical Specifications

| Component | Details |
| :--- | :--- |
| **Version** | `4.0` (`versionCode = 7`) |
| **Rendering Engine** | Mozilla GeckoView `162` (`arm64-v8a`) |
| **Application & Native Core** | Kotlin + Rust/C JNI (`libbotova_core.so`) |
| **Android Support** | Android 8.0 to Android 16 (`minSdk 26`, `targetSdk 36`, `compileSdk 37.2`) |
| **Release Hardening** | R8 code/resource shrinking; automated JVM regression tests; signed release APK verification |
| **Package ID** | `com.botova.browser` |

## Install and Verify

Download `v4.apk` from [GitHub Releases (v4.0)](https://github.com/busyshubham24-boop/Botova-android/releases/tag/v4.0) and verify it using the accompanying `.sha256` asset:

```bash
sha256sum -c v4.apk.sha256
# Verified v4.apk SHA-256: 75ae7cdfa103c6ded28f99f475a9e86f509139f7f9a35d01ba161f091667ba45
# Signer Cert SHA-256:    1ffc11bf95bcc1a28c55a26b134ea464b4b57e4a29d8e791db1b61dfb9055dad
```

**Upgrade warning:** Botova 3.1 was signed with the GitHub Actions debug keystore, while 4.0 is signed with the configured long-lived release key. Android therefore will not install 4.0 as an in-place update over 3.1. Back up important data, uninstall 3.1, and then install 4.0. Uninstalling may erase local app data. **Can't update with 3.1.**

## Build from Source

Building Botova requires **JDK 17** and the Android SDK (`compileSdk 37.2`, `buildToolsVersion 37.0.0`). Release signing is supplied via environment variables (`BOTOVA_RELEASE_STORE_FILE`, `BOTOVA_RELEASE_STORE_PASSWORD`, `BOTOVA_RELEASE_KEY_ALIAS`, `BOTOVA_RELEASE_KEY_PASSWORD`) and is never stored in source.

```bash
git clone https://github.com/busyshubham24-boop/Botova-android.git
cd Botova-android
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleDebug
```

## Documentation and License

[Website](https://botovabrowser.github.io/) | [Changelog](CHANGELOG.md) | [Privacy Policy](PRIVACY.md) | [Security Policy](SECURITY.md) | [Contributing](CONTRIBUTING.md) | [Third-Party Notices](THIRD_PARTY_NOTICES.md)

Licensed under the [MIT License](LICENSE).
