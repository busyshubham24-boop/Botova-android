# Botova Build Report — UI Packs, Compact Menu/Settings, Terminal, Animations

**Date:** 2026-12-19
**Branch:** `freebuff/e9984d3a5d307c2b4eba1c07`
**Base commit:** `11d53da` (Merge pull request #34)
**App version:** `2.1` (`versionCode = 4`), `applicationId = com.botova.browser`

## 1. What changed

- **Runtime UI Packs (`UiThemeSpec.kt`, `UiKit.kt`, `PrefsManager.kt`)**: Data-only JSON packs set colors, corner radius, density, text scale, toolbar position, menu style, settings style, description visibility and DevTools pin. Built-in modes: **Classic**, **Developer**, **Minimal**. Custom JSON is loaded with `org.json` only (no code execution).
- **Compact 4-button Settings (`ControlCenterDialog.kt`)**: 4 category cards (Privacy, Design, Library, More) open option panels with a back row. Classic 6-tab Settings stays available when `compactSettings` is off.
- **Compact 4-button Menu (`BrowserMenuDialog.kt`)**: 4 buttons (Navigate, Privacy, Library, Tools) pop out option panels. Full menu stays available when `compactMenu` is off.
- **DevTools Terminal (`DevToolsSheet.kt`)**: New Terminal tab runs JS through `ShieldBridge.evalJs`. Local commands: `help`, `clear`/`cls`, `about`, `history`.
- **Animations (`AnimKit.kt` + all click sites)**: New `animatePanelPop`, `animateSelectionPop`, `animateTerminalLine`, `animateChipEnter`. All AnimKit entry points honour reduced motion. Press feedback added to every `setOnClickListener` site (102 of 102).
- **Docs and tools**: `tools/ui_audit.py`, `docs/ui-audit-report.md`, `CHANGELOG.md` Unreleased entries, `UiThemeSpecTest.kt`, and a fix in `AuditFixesRegressionTest.kt`.

## 2. Build environment

- JDK: Eclipse Temurin `17.0.21.1+2`
- Android SDK: `platforms;android-37.2`, `build-tools;37.0.0`, `platform-tools` 37.0.3
- Gradle: `9.6.1` (wrapper)
- compileSdk `37.2`, minSdk `26`, targetSdk `36`
- GeckoView: `org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261204170453`
- ABI filter: `arm64-v8a` only

## 3. Commands run

```bash
JAVA_HOME=/tmp/botova-tools/jdk ANDROID_HOME=/tmp/botova-tools/sdk \
GRADLE_USER_HOME=/tmp/gradle-home ./gradlew --no-daemon \
  -Dorg.gradle.jvmargs="-Xmx1800m -Dfile.encoding=UTF-8" \
  testDebugUnitTest assembleDebug

python3 tools/ui_audit.py
```

## 4. Build result

- **Result:** `BUILD SUCCESSFUL` in 4m 7s (43 tasks)
- **Unit tests:** **100 tests, 0 failures, 0 errors, 0 skipped** (`testDebugUnitTest`)
- **Warnings (not new):** two Kotlin deprecation warnings in `MainActivity.kt` (`SHOW_IMPLICIT`, `onBackPressed`). Native symbol strip skipped for GeckoView `.so` files; they are packaged as they are.
- **APK:** `app/build/outputs/apk/debug/app-debug.apk`
  - Size: 108,624,936 bytes (about 104 MiB)
  - SHA-256: `772e185f7707db0e345b6371943608a2e50693fcab1630d5a977b3935aafc20c`
  - ABIs inside APK: `lib/arm64-v8a`
  - Signed with the debug keystore

## 5. Static audit result (`tools/ui_audit.py`)

- Kotlin files scanned: 39
- `setOnClickListener` sites: 102, with animation nearby: 102 (100%), raw: 0
- AnimKit call sites: 185, without reduced-motion guard: 0
- Bracket-balance errors: 0
- TODO/FIXME markers: 0
- Hard-coded `Color.parseColor` calls that bypass UI pack colors: 47 (still to replace)

## 6. Device/emulator test result (earlier run)

The real arm64 debug APK does not install on the x86_64 test emulator
(`INSTALL_FAILED_NO_MATCHING_ABIS`). Tests ran on an Android 11 (API 30) x86_64
emulator in software mode with a temporary x86_64 build of the same code.
No real arm64 device was tested.

**Works**
- Classic, Developer and Minimal modes set the right tokens and layouts.
  Classic: radius 1.00x, density 1.00x, text 1.00x, classic menu/settings.
  Developer: radius 0.35x, density 0.88x, text 0.94x, DevTools pinned, compact layouts.
  Minimal: radius 1.35x, density 0.94x, text 0.95x, DevTools not pinned.
- UI pack card shows "Active: <mode>" and updates after reopening.
- Compact Menu: 4 buttons and all 4 panels open. Shield row toggles `ad_block` and closes the menu.
- Compact Settings: home cards, More panel and Profiles panel open.
- Terminal (with a temporary DevTools layout patch): Clear, Help, input and Run work. `help`, `clear` and `about` work. `document.title` echoed, but no page result on the home tab (no page session).
- Press animation: New tab "+" icon shrinks from 20x20 px to 18x18 px on tap, then returns (slow-motion frame check).

**Findings recorded before the follow-up fixes**
1. **DevTools open crash:** `ClassCastException` in `DevToolsSheet.applyHeight` (`DevToolsSheet.kt:243`). The code sets `LinearLayout.LayoutParams` on a view whose parent is a `FrameLayout`. This blocks opening DevTools and the Terminal tab.
2. **DevTools size button crash:** `IllegalArgumentException` at `DevToolsSheet.kt:242`. The maximum height is less than the minimum height when the parent is small.
3. **Terminal input row clipped:** with the keyboard closed, the input row is cut off at the bottom of the sheet. It is fully visible with the keyboard open.
4. **Compact Settings back row:** the back row in a category panel (for example Profiles) returns to the 4-card home, not to the previous panel (for example More). This fix was requested but not done.
5. **First-run Classic layout:** a fresh install has `ui_theme_spec_id=classic` but compact menu/settings on. Tapping Classic then switches to the classic layouts.

## 7. Limits

- No arm64 device or emulator test. Runtime checks used a temporary x86_64 build and one temporary DevTools patch; both were reverted before this build.
- The emulator ran without KVM, so timing was slow. UI Automator bounds were not reliable for some toolbar and terminal views.
- JS result inside a real loaded page was not verified.

## 8. Follow-up patch

The branch `fix/devtools-and-ui-regressions` contains follow-up fixes for the source findings above:

- DevTools sizing now preserves the host-created `ViewGroup.LayoutParams` subtype instead of assigning `LinearLayout.LayoutParams` to a child hosted by a `FrameLayout`.
- Height selection uses a bounded policy that cannot call `coerceIn` with an inverted range on short displays.
- The Terminal log area receives the remaining vertical space while its input row has an explicit wrap-content layout and minimum touch height.
- Compact Settings now remembers whether a category was opened from More, so Back returns to More before Home.
- Fresh installs now default to the Classic menu and Settings layout; resetting a UI pack reapplies the Classic layout.
- UI-pack semantic tokens replace fixed view colors in the affected screens; only the explicit AccentOption swatches remain fixed.

Unit tests have been added for height bounds, Settings navigation history, and expanded palette token serialization. CI and real-device verification are still required before treating these changes as validated.
