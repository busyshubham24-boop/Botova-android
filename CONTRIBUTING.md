# Contributing to Botova Browser

Thanks for your interest in contributing to **Botova Browser for Android**!

## Development Setup

1. Install **JDK 17** and the **Android SDK** (`compileSdk 37.2`, `buildToolsVersion 37.0.0`, `targetSdk 36`, `minSdk 26`).
2. Clone the repository:
   ```bash
   git clone https://github.com/busyshubham24-boop/Botova-android.git
   cd Botova-android
   ```
3. Run the unit test suite and build a debug APK using the pinned Gradle wrapper (`9.6.1`):
   ```bash
   export ANDROID_HOME=/path/to/android-sdk
   ./gradlew testDebugUnitTest assembleDebug
   ```

## Guidelines

- **Keep it privacy-first**: Never add telemetry, analytics, crash-upload SDKs, or unrequested network calls.
- **Never commit secrets**: Keystores (`*.jks`, `*.keystore`, `*.p12`), `keystore.properties`, `local.properties`, `.env` files, and API/GitHub tokens are strictly forbidden in commits.
- **Maintain cold-start performance**: Avoid eager view inflation, synchronous bitmap decoding, or heavy initialization on the main thread during `MainActivity.onCreate()`.
- **Test your changes**: Add or update JVM unit tests under `app/src/test/java/com/botova/browser/` for policy/logic changes, and run `./gradlew testDebugUnitTest assembleDebug` before opening a PR.
- **Focused pull requests**: Keep PRs scoped to a single fix or feature, and note the Android version and device tested when changing UI, navigation, or lifecycle behavior.
