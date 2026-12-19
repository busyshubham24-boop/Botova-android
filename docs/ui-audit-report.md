# Botova UI & Animation Audit (static)

This report comes from a **Python static scan** of `app/src/main/java/com/botova/browser/*.kt`.
It does **not** run the Android app or click buttons on a device or emulator.

## 1. Animation entry points (AnimKit)

| Function | Calls in app code | Honours reduced motion |
|---|---:|---|
| `animateTap` | 94 | yes |
| `animateShortcutTap` | 2 | yes |
| `animateBadgePulse` | 4 | yes |
| `animateBadgePop` | 2 | yes |
| `animateSheetEntry` | 13 | yes |
| `animateSheetExit` | 11 | yes |
| `animateDrawerEntry` | 6 | yes |
| `animateDrawerExit` | 8 | yes |
| `animateSectionSlide` | 3 | yes |
| `animateTabCreate` | 3 | yes |
| `animateTabSwitch` | 5 | yes |
| `animateHomeVisibility` | 4 | yes |
| `animateStagger` | 7 | yes |
| `animateColdStartReveal` | 2 | yes |
| `animateViewRemove` | 5 | yes |
| `animatePanelPop` | 2 | yes |
| `animateSelectionPop` | 8 | yes |
| `animateTerminalLine` | 3 | yes |
| `animateChipEnter` | 3 | yes |

AnimKit functions without a reduced-motion guard: none

## 2. Click listeners vs animation coverage

- Total `setOnClickListener` sites: **102**
- With an animation call inside the next 10 lines: **102** (100.0%)
- Without animation nearby: **0** (0.0%)

| File | Listeners | Animated | Raw |
|---|---:|---:|---:|
| `ControlCenterDialog.kt` | 26 | 26 | 0 |
| `BrowserMenuDialog.kt` | 17 | 17 | 0 |
| `HomeScreenManager.kt` | 17 | 17 | 0 |
| `DevToolsSheet.kt` | 10 | 10 | 0 |
| `MainActivity.kt` | 8 | 8 | 0 |
| `TabSwitcherDialog.kt` | 7 | 7 | 0 |
| `BrowserPromptController.kt` | 5 | 5 | 0 |
| `UiKit.kt` | 4 | 4 | 0 |
| `VisualSearchDialog.kt` | 3 | 3 | 0 |
| `OnboardingDialog.kt` | 2 | 2 | 0 |
| `CookieDialogs.kt` | 1 | 1 | 0 |
| `SearchEngineDialogs.kt` | 1 | 1 | 0 |
| `SlideNotice.kt` | 1 | 1 | 0 |

### Raw listeners (no animation in the next 10 lines)

None.

## 3. UI packs / modes

- **CLASSIC**: toolbar=bottom, menu=classic, settings=classic, descriptions=on, pinDevTools=off, radius=1.0x, density=1.0x, text=1.0x
- **DEVELOPER**: toolbar=bottom, menu=compact, settings=compact, descriptions=off, pinDevTools=on, radius=0.35x, density=0.88x, text=0.94x
- **MINIMAL**: toolbar=bottom, menu=compact, settings=compact, descriptions=off, pinDevTools=off, radius=1.35x, density=0.94x, text=0.95x

## 4. Static error checks

- Kotlin files scanned: **41**
- Bracket-balance failures: **0**
- `TODO`/`FIXME`/`XXX` markers: **0**
- UI-pack-bypassing `Color.parseColor(...)` calls: **0**
- Fixed `AccentOption` swatches in `PrefsManager.kt` remain intentional user-selectable accent presets and are not counted as active-view color bypasses.
- Custom UI packs include semantic tokens for scrims, danger/success surfaces, wallpaper overlays, tab badges, terminal output, and switch tracks.

## 5. Limits

- This is a static scan only. Build and unit-test results are in `docs/build-report.md`.
- Nothing here proves a button works at runtime. Device/emulator input testing is still needed.
- 'Animated' means an `AnimKit` call appears within 10 lines of the listener in source; it does not prove the branch runs.
