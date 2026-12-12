# Third-Party Notices

Botova Browser is released under the [MIT License](LICENSE) and incorporates the following open-source components, fonts, and filter lists.

Because `app/build.gradle.kts` excludes duplicate `META-INF/LICENSE*` and `META-INF/NOTICE*` files during APK packaging, this document serves as the consolidated third-party attribution and license notice for Botova Browser distributions.

---

## Core Runtime & Android Libraries

### Mozilla GeckoView
- **Artifact**: `org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261204170453`
- **License**: Mozilla Public License 2.0 (MPL-2.0) — https://www.mozilla.org/en-US/MPL/2.0/
- **Source Code**: Mozilla Gecko / GeckoView source code is publicly available at https://hg.mozilla.org/mozilla-central/ and https://github.com/mozilla-firefox/firefox.
- **Note**: Botova Browser uses unmodified GeckoView binaries distributed from Mozilla's Maven repository (`https://maven.mozilla.org/maven2/`).

### AndroidX Core KTX
- **Artifact**: `androidx.core:core-ktx:1.15.0` (and transitive AndroidX libraries)
- **License**: Apache License 2.0 — https://www.apache.org/licenses/LICENSE-2.0
- **Copyright**: The Android Open Source Project

### Kotlin Standard Library & Build Plugins
- **Components**: Kotlin Standard Library, Kotlin Android Gradle Plugin (`2.4.21`)
- **License**: Apache License 2.0 — https://www.apache.org/licenses/LICENSE-2.0
- **Copyright**: JetBrains s.r.o. and Kotlin Programming Language contributors

### Android Gradle Plugin
- **Component**: `com.android.application` (`9.5.3`)
- **License**: Apache License 2.0 — https://www.apache.org/licenses/LICENSE-2.0
- **Copyright**: Google LLC / The Android Open Source Project

---

## Fonts & Assets

### DM Sans
- **Asset**: `app/src/main/res/font/dm_sans.ttf`
- **License**: SIL Open Font License 1.1 (OFL-1.1) — https://openfontlicense.org/
- **Copyright**: The DM Sans Project Authors (Colophon Foundry / Google Fonts)

---

## Curated Filter Lists (Optional Remote Sync)

Botova's `AdBlockSyncManager` can optionally synchronize hosts/filter lists from the following community projects:

- **AdAway Default Hosts**: https://github.com/AdAway/adaway.github.io (see upstream repository for license terms)
- **AnudeepND AdServers Blacklist**: https://github.com/anudeepND/blacklist (MIT License)
- **StevenBlack Unified Hosts**: https://github.com/StevenBlack/hosts (MIT License)

---

## Native Core (`native/botova_core`)

- The bundled `libbotova_core.so` (`arm64-v8a`) is built from `native/botova_core` (`Cargo.toml`, `src/lib.rs`, `src/jni_bridge.c`) using only the Rust standard library (`std`) with zero external crate dependencies.

---

## Test-Only Dependencies (Not Shipped in APK)

- **JUnit 4** (`junit:junit:4.13.2`) — Eclipse Public License 1.0 (EPL-1.0)
- **Android JSON (AOSP clean-room)** (`com.vaadin.external.google:android-json:0.0.20131108.vaadin1`) — Apache License 2.0

---

## Trademarks

Firefox, Mozilla, and GeckoView are trademarks of the Mozilla Foundation. Android and Google are trademarks of Google LLC. Botova Browser is an independent open-source project and is not affiliated with or endorsed by Mozilla Foundation or Google LLC.
