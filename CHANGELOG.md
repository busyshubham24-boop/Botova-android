# Changelog

All notable changes to **Botova Browser for Android** are documented in this file.

## [V2] — 2026-12-12

**Version**: `2.8.0` (`versionCode = 3`) · **Target SDK**: `36` (Android 16) · **Asset**: `Botova V2.apk`

### Added
- **Per-Site Google Auth Isolation (`GoogleSsoIsolationPolicy`)**: Keeps you signed into third-party websites authenticated via Google while automatically clearing `accounts.google.com` and `google.com` session cookies `1500ms` after the OAuth redirect settles on the destination host (configurable via **Keep Google sign-in per site** in Settings).
- **Hold-to-Drag Menu Customization (`BrowserMenuDialog`)**: Long-press (`260ms`) any menu tile or section row to drag and reorder across Quick Actions and sections with haptic feedback, smooth `165ms` animated reflow, automatic slot resolution (`MenuDragLayoutPolicy`), and one-tap Reset.
- **Smart Back Navigation (`BackNavigationPolicy`)**: Debounces accidental rapid taps (`< 200ms`), escalates slow/history-trapping pages (`stop() + goBack()`), and escapes cleanly to Home on repeated stuck presses.
- **Authenticated Downloads & System Notifications (`BrowserDownloadManager`)**: Streams authenticated GeckoView `WebResponse.body` payloads directly into Android `MediaStore.Downloads` with path-traversal filename sanitization (`DownloadFilenameSanitizer`), Android 13+ `POST_NOTIFICATIONS` permission support, live progress/completion notifications, and tap-to-open intents.
- **Strict Network Security Config (`res/xml/network_security_config.xml`)**: Disables cleartext HTTP globally, allowing cleartext strictly for `localhost` and `127.0.0.1`.
- **Unit Tests (`V2ReleasePoliciesTest`)**: Automated JVM coverage for back navigation escalation, post-OAuth Google isolation rules, filename sanitization, and menu drag slot resolution.

### Changed
- **Instant Cold-Start Launch**: Lazy-initialized `DevToolsSheet` and `ControlCenterDialog`, moved preset wallpaper decoding off the main thread (`RGB_565`), removed blocking splash icons and initial fade-in stagger, and deferred GeckoRuntime warmup (`800ms` on Home).
- **Seamless Media Autoplay**: Automatically grants both `PERMISSION_AUTOPLAY_AUDIBLE` and `PERMISSION_AUTOPLAY_INAUDIBLE` without prompting.
- **Android 16 Readiness**: Updated `targetSdk` to `36` and signed release builds with a dedicated release keystore via environment variables.

### Fixed
- Fixed multi-hop Google OAuth flows occasionally stalling by removing premature cookie clearing inside `onLocationChange` and waiting for settled destination loads (`onPageStop(success = true)`).
- Fixed back-button spam loops on slow or history-trapping sites.

---

## [V1] — 2026-12-09

**Version**: `2.6.0` (`Build 1 fix3`)

### Added
- Initial public open-source release powered by **Mozilla GeckoView (`arm64-v8a`)** and Rust JNI core (`libbotova_core.so`).
- Built-in **Ad & Tracker Shield (`botova_shield`)**, custom filter list syncing (`AdBlockSyncManager`), and offline **NSFW Guard (`botova_nsfw_guard`)**.
- **On-Device Mobile DevTools (`DevToolsSheet`)**: JS Console/REPL, Network Inspector, DOM element picker, and Storage/Cookies viewer.
- **Hardware-Backed Local Password Vault (`PasswordManager`)**: Android Keystore `AES-256-GCM` encryption with optional `PBKDF2-HMAC-SHA256` Master Key.
- **Full Settings Customization & Floating Settings (`ControlCenterDialog`)**: Custom Settings window title, tab/section renaming, reordering, visibility toggles, and draggable/resizable floating mode.
- **Freeform Home Screen (`HomeScreenManager`)** with live minute/timezone-aware Clock & Date widget, Privacy Stats, shortcuts, and Android Home Screen search widget.
