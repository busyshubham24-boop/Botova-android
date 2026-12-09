# Contributing to Botova Browser

Thanks for your interest in contributing to **Botova Browser for Android**!

## Development Setup

1. Install **JDK 17** and **Android SDK (API 35, Build Tools 35.0.0)**.
2. Clone the repository:
   ```bash
   git clone https://github.com/busyshubham24-boop/Botova-android.git
   cd Botova-android
   ```
3. Build a debug APK:
   ```bash
   gradle assembleDebug
   ```

## Guidelines

- **Keep it privacy-first**: Never add telemetry, analytics, or unrequested network calls.
- **Never commit secrets**: Keystores (`.jks`, `.keystore`), `keystore.properties`, `local.properties`, and personal tokens are strictly forbidden in commits.
- **Focused pull requests**: Keep changes scoped to a single bug fix or feature, and verify `gradle assembleDebug` / `gradle assembleRelease` before opening a PR.
- **Test on device when changing UI or lifecycle**: Mention the Android version and device tested in your PR description.
