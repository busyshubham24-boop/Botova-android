# Contributing to Botova Browser

Thanks for your interest in contributing to **Botova Browser for Android**!

## Development Setup

1. Install **JDK 17** and the **Android SDK** (`compileSdk 37.2`, `buildToolsVersion 37.0.0`, `targetSdk 36`, `minSdk 26`).
2. Clone the repository:
   ```bash
   git clone https://github.com/busyshubham24-boop/Botova-android.git
   cd Botova-android
   ```
3. Run the static UI audit, JVM unit tests, and debug APK build using the pinned Gradle wrapper (`9.6.1`):
   ```bash
   export ANDROID_HOME=/path/to/android-sdk
   python3 tools/ui_audit.py
   ./gradlew testDebugUnitTest assembleDebug
   ```

## Subsystem Boundary Rules

Before adding or modifying features, review [ARCHITECTURE.md](ARCHITECTURE.md):

- **Respect the 3-Ring model**: Do not let Ring 2 features (UI packs, Layout Studio, WebExtensions, DevTools, visual search) weaken or hide Ring 1 Trusted Core controls (security indicators, permission prompts, update verification).
- **Keep DevTools lazy**: Never attach DevTools page hooks during normal page loads when DevTools is closed.
- **Keep previews read-only**: Tab preview capture must never block or mutate session restoration state.
- **Do not bypass GeckoView quarantine**: Engine bumps go through the gated review workflow (`gecko-autoupdate.yml`), not ad-hoc version bumps.

## General Guidelines

- **Keep it privacy-first**: Never add telemetry, analytics, crash-upload SDKs, or unrequested network calls.
- **Never commit secrets**: Keystores (`*.jks`, `*.keystore`, `*.p12`), `keystore.properties`, `local.properties`, `.env` files, and API/GitHub tokens are strictly forbidden in commits.
- **Maintain cold-start performance**: Avoid eager view inflation, synchronous bitmap decoding, or heavy initialization on the main thread during `MainActivity.onCreate()`.
- **Test your changes**: Add or update JVM unit tests under `app/src/test/java/com/botova/browser/` for policy/logic changes, and run `python3 tools/ui_audit.py` plus `./gradlew testDebugUnitTest assembleDebug` before opening a PR.
- **Focused pull requests**: Keep PRs scoped to a single fix or feature, and note the Android version and device tested when changing UI, navigation, or lifecycle behavior.
