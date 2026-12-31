# Changelog

All notable changes to **Botova Browser for Android** are documented in this file.

## [4.0] - 2026-12-31

### Added
- **Runtime UI Packs (`UiThemeSpec`)**: Load the whole UI look and layout at runtime from data-only JSON packs. Customize every palette color (dark and light), corner radius scale, spacing density, text size scale, toolbar position, menu style, settings style, description visibility and DevTools pin. Built-in UI modes: **Classic** (full 6-tab Settings and full menu), **Developer** (DevTools pinned, dense, sharp corners, descriptions off) and **Minimal** (rounded, soft palette, descriptions off). Open **Settings → Design → UI Packs & Modes** to switch modes, edit the JSON, copy/export the pack, or reset.
- **DevTools Terminal**: New **Terminal** tab in the developer kit. Runs JavaScript in the current page with a shell-style prompt. Built-in commands: `help`, `clear`, `about`, `history`. Output lines animate in.
- **More Animations and Reduced-Motion Guards**: New `AnimKit.animatePanelPop`, `animateSelectionPop`, `animateTerminalLine` and `animateChipEnter`. Every AnimKit entry point now honours the system reduced-motion setting, with safe end states for exits and tabs.
- **Press Animation on Every Click Target**: All 102 `setOnClickListener` sites now have press feedback (`AnimKit.animateTap` or `animateSelectionPop`). Static audit: 100% coverage, 0 raw listeners.
- **Compact 4-button Settings and Menu**: Settings opens with 4 category buttons (Privacy, Design, Library, More). Tap one and its options pop out, with a back row to return. The Browser Menu opens with 4 buttons (Navigate, Privacy, Library, Tools). Tap one and its option panel pops out. Classic 6-tab Settings and the full menu stay available.

### Fixed
- **DevTools sizing crash**: preserve the host-created layout-parameter subtype and clamp sheet height safely on small windows.
- **Fingerprint protection and identity consistency**: GeckoView Fingerprinting Protection is now on by default for normal and Private tabs with a hardened target set (Privacy → Fingerprint protection). User agent is pinned to the engine version, the page locale matches `Accept-Language`, and desktop mode is renamed to "Desktop user agent" with a warning that the phone is still detectable. Known limits: WebGL, audio, and voices are not hidden.
- **DevTools Terminal layout**: reserve a visible input row with an explicit minimum height while the output scroll view takes remaining space.
- **Compact Settings navigation**: Back returns from More categories to the More panel before returning to the category launcher.
- **Classic first-run layout**: new installs and UI-pack resets now use the full Classic menu and Settings layout.
- **Runtime UI pack colors**: replace fixed screen colors with editable semantic palette tokens across DevTools, menus, Settings, wallpaper overlays, tab badges, and selection states.

### Significant changes since 3.1
- **Firefox WebExtensions manager:** added dedicated extension discovery/search, management UI, permission-aware install flows, and keyboard-safe search/settings layouts.
- **Visual search input:** paste images directly into the omnibar, combine image search with a typed query, and use Botova-styled image context actions.
- **Tab and navigation upgrades:** added tab page-state previews, improved session restoration, a search overlay, pull-to-refresh, and an extension sidebar.
- **Developer tools:** expanded the on-device inspector with a shell-style JavaScript terminal and improved console/network/DOM/storage workflows.
- **Fingerprint and network privacy:** added a real GeckoView fingerprint-protection policy, consistent browser identity/locale handling, and network privacy controls.
- **Native and UI improvements:** expanded the Rust/C native filtering core, introduced a runtime JSON UI-pack system and Layout Studio, improved motion/press feedback, and respected reduced-motion settings.
- **Release/update security:** added persistent local-midnight checks, APK digest/package/version/signer validation, fail-closed approval and revocation policy, staged rollout, cached-candidate revalidation, GeckoView candidate quarantine with human approval, and explicit rollback handling.
- **Regression coverage:** added focused JVM tests for layout schemas, fingerprint policy, network/extensions, tab-page records, update safety, and user-agent consistency.

### Release compatibility
- `v4.0` (`Botova browser v4`) is `versionCode = 7`, `arm64-v8a`, `minSdk = 26`, `targetSdk = 36`, asset `v4.apk` (92.0 MB).
- **SHA-256 (`v4.apk`)**: `75ae7cdfa103c6ded28f99f475a9e86f509139f7f9a35d01ba161f091667ba45`
- **Release Signer Certificate SHA-256**: `1ffc11bf95bcc1a28c55a26b134ea464b4b57e4a29d8e791db1b61dfb9055dad`
- `v4.0` retains the GeckoView 162.0 engine dependency currently embedded in the reviewed source. GeckoView candidate promotion remains separately gated; this release does not silently install an unreviewed engine update.

### Upgrade warning
**Botova 3.1 cannot be updated in place to 4.0.** The 3.1 APK was signed using a GitHub Actions debug keystore, not the long-lived release key used for 4.0. Android will reject an update signed by a different certificate. Back up anything important, uninstall 3.1, then install 4.0. Uninstalling may remove local app data. **Can't update with 3.1.**

## [3.1] - 2026-12-20

**Release**: `v3.1` · **Version**: `3.1` (`versionCode = 6`) · **Target SDK**: `36` (Android 16) · **Asset**: `V3.1.apk` (91.8 MB)

**Full Changelog**: https://github.com/busyshubham24-boop/Botova-android/compare/v3.0...v3.1

### Added
- **Clean New Tab Page & Chrome-Style Settings**: Replaced the multi-widget drag Home screen with a calm New Tab Page (Library pill, centered clock, 4-column shortcut grid + inline `+`), rebuilt Settings into a 12-row drill-down list, and added a top-level **History & clear data** shortcut in the menu.
- **Smart Focus Pinning & Notice Placement**: Tab count (and `+ New tab`) now stay visible while typing in the address bar; `SlideNotice` sits cleanly below the top toolbar.
- **Predictive Back & TTFB Progress**: Added Android 13–16+ predictive back (`OnBackInvokedDispatcher`) and smooth TTFB progress bar feedback in `MainActivity`.

### Changed
- **Faster Page Loads**: Narrowed `botova_shield` `onBeforeRequest` filters (skipping CSS, fonts, media, WebSockets, and `main_frame` when Clean Links is off) and made `botova_shield/content.js` page-hook injection lazy (injected only when DevTools, Forced Dark, or Google SSO blocking is enabled).

### Fixed
- **Popup, Redirect & OAuth Crash Fixes**: Eliminated `GeckoSession` attach-race crashes on `target="_blank"` / popup / Cloudflare redirect flows, fixed Android 11+ external app auth handoff, and removed `LAYER_TYPE_HARDWARE` / `RenderEffect` on `GeckoView`.
- **Google Search Click Reliability**: Fixed unresponsive clicks on Google Search results by preserving in-page `javascript:` links and excluding Google `/url?` and `/aclk?` redirect endpoints from tracking-param stripping.
- **Downloads & History Cleanup**: Removed broken leftover sub-tab pills in Downloads/History and resolved all Android Lint errors (`0 errors`, `115/115` unit tests passing).

### Signing Note
- `V3.1.apk` is signed with the debug keystore (APK Signature Scheme v2 + v3 verified) because GitHub Actions (`ci.yml`) currently runs debug builds only and has no stored release keystore. Users upgrading from an older `v3.0` install signed with a different private release key must uninstall `v3.0` first before installing `V3.1.apk`.
- **SHA-256 (`V3.1.apk`)**: `602fb3c952c129bad68b34803648e559d7eaf7f72d11509d0f8a655bea7627a6`

---

## [V2.1] - 2026-12-12

**Release**: `v2.1` · **Version**: `2.1` (`versionCode = 4`) · **Target SDK**: `36` (Android 16) · **Asset**: `Botova-2.1-arm64.apk`

### Added
- **Top / Bottom Toolbar Position Switching**: Added one-tap **Toolbar position** (`Top` / `Bottom`) toggle in the Browser Menu (`tog_toolbar_pos`) and an explicit **Top | Bottom** pill selector in **Settings → Design**, with automatic compressed-bar recovery and top-anchored menu margins.
- **Perceptual Semantic Force Dark Pages**: Replaced naive CSS `filter: invert()` with an HSL lightness-remapping dark theme engine + debounced `MutationObserver` in `botova_shield/content.js`, preserving images, video, SVG, and canvas naturally and cleanly restoring original inline styles when disabled.
- **Regression & Mock-HTTP Test Suites**: Added `UiStateSyncAuditTest`, `HttpAndParserErrorContractTest`, and `HostileEdgeCaseErrorTest` - expanding automated coverage to **86 passing JVM tests**.

### Changed
- **Browser Menu Drag-to-Reorder**: Rebuilt drag interaction with an unclipped floating drag ghost, exact full-slot reflow across 2-column Quick Actions and list rows, empty-section and section-end drop zones (`MenuSectionDropZone`), and smooth edge auto-scrolling.
- **SafeSearch & NSFW Defaults Off**: Disabled SafeSearch URL overrides (`safeSearchParam = null`) across all built-in search providers, turned off the NSFW filter in the `"family"` preset, and updated search engine/Settings badges to `"SafeSearch: Off"`.
- **IME-Safe Home Canvas**: Wrapped the Home screen canvas inside a `fillViewport` `ScrollView` with stable-height measurement so shortcuts stay accessible when the keyboard opens, and preserved dragged widget positions when switching shortcut styles (`tidyShortcutsOnly()`).

### Fixed
- **Tab History Resurrection (#20)**: `MainActivity.goHome()` now releases, stops, and closes the active `GeckoSession` and resets navigation state/thumbnail/`BackNavigationTracker` instead of loading `about:blank`, preventing closed pages from resurfacing on Back.
- **New Tab Persistence on Restart (#24)**: Added `HOME_TAB_SENTINEL` in `SessionRestorePolicy` and `TabManager.restoreSavedTabs()` so newly opened non-private Home tabs persist and remain active across cold restarts.
- **Whole-App UI State Sync (#22)**: Synced toolbar per-site Shield pause icons and Home `backBtn` disabled state, wired live Home/Control Center refreshes across Shield, HTTPS-only, Library bookmark removal, quick search engine switching, Private Search pill, and 24h clock toggles, resolved the duplicate `"privacy.google_sso"` key, and cleaned Kotlin compiler warnings.
- **Host & Blocklist Parser Edge Cases (#27)**: Fixed `CookieStorageHelper.normalizeHost()` for uppercase schemes and `userinfo@`, extracted `AdBlockHostParser` with inline `#` comment/tab handling, and added a 12 MB download cap in `AdBlockSyncManager`.

---

## [V2] - 2026-12-12

**Release**: `V2` · **Version**: `2.0` (`versionCode = 3`) · **Target SDK**: `36` (Android 16) · **Asset**: `Botova.V2.apk`

### Added
- **Per-Site Google Auth Isolation (`GoogleSsoIsolationPolicy`)**: Keeps you signed into third-party websites authenticated via Google while automatically clearing `accounts.google.com` and `google.com` session cookies `1500ms` after the OAuth redirect settles on the destination host (configurable via **Keep Google sign-in per site** in Settings).
- **Hold-to-Drag Menu Customization (`BrowserMenuDialog`)**: Long-press any menu tile or section row to drag and reorder across Quick Actions and sections with haptic feedback, smooth animated reflow, automatic slot resolution (`MenuDragLayoutPolicy`), and one-tap Reset.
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

## [V1] - 2026-12-09

**Release**: `V1` · **Version**: `1.0` (`versionCode = 1`)

### Added
- Initial public open-source release powered by **Mozilla GeckoView (`arm64-v8a`)** and Rust JNI core (`libbotova_core.so`).
- Built-in **Ad & Tracker Shield (`botova_shield`)**, custom filter list syncing (`AdBlockSyncManager`), and offline **NSFW Guard (`botova_nsfw_guard`)**.
- **On-Device Mobile DevTools (`DevToolsSheet`)**: JS Console/REPL, Network Inspector, DOM element picker, and Storage/Cookies viewer.
- **Hardware-Backed Local Password Vault (`PasswordManager`)**: Android Keystore `AES-256-GCM` encryption with optional `PBKDF2-HMAC-SHA256` Master Key.
- **Full Settings Customization & Floating Settings (`ControlCenterDialog`)**: Custom Settings window title, tab/section renaming, reordering, visibility toggles, and draggable/resizable floating mode.
- **Freeform Home Screen (`HomeScreenManager`)** with live minute/timezone-aware Clock & Date widget, Privacy Stats, shortcuts, and Android Home Screen search widget.
