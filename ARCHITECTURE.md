# Botova Browser Architecture & Subsystem Boundaries

Botova is a **fast, private, customizable GeckoView browser for Android**—not an unbounded all-in-one suite. To prevent changes in one feature (such as UI customization or DevTools) from breaking core browsing, extensions, or security, Botova separates capabilities into **three strict architectural rings**.

## The 3-Ring Boundary Model

| Ring | Subsystems | What It Means for Users | Technical Boundary |
| :--- | :--- | :--- | :--- |
| **Ring 1: Trusted Core** | Navigation & Tabs (`GeckoRuntime` / `GeckoSession`), Privacy & Filtering (`libbotova_core.so`, `NetworkPrivacy`, `FingerprintProtectionPolicy`), Verified Updater (`GitHubUpdateManager`) | Core browsing, privacy shields, and update verification stay reliable and cannot be weakened or hidden by themes or add-ons. | Always active, minimal surface area, highest test and review bar. No Ring 2 feature may override or suppress Ring 1 security chrome. |
| **Ring 2: Isolated Features** | Layout Studio & JSON UI Packs (`LayoutSchema`), Firefox WebExtensions (`AddonManager`), On-Device DevTools (`DevToolsSheet`), Omnibar Image Paste & Visual Search | Power tools stay out of your way until you open them, and a bug in one feature never crashes normal web browsing. | Opt-in / lazy-loaded. Communicates with Ring 1 through narrow policies/adapters and fails closed without mutating core state. |
| **Ring 3: OS-Delegated Services** | System Autofill, Passkeys & External Credential Managers | You keep using your trusted password manager (Bitwarden, Proton Pass, KeePassDX, Google Password Manager) instead of trusting a browser-owned vault. | Delegates credential security to Android platform boundaries; local credential code remains strictly isolated from page DOM, extensions, and UI packs. |

## Five Hard Cross-Subsystem Invariants

1. **Protected Security Chrome (UI Packs vs. Security)**
   - Runtime JSON UI packs and Layout Studio can style surfaces, spacing, density, and toolbar placement, but **cannot** hide, zero-size, or obscure security-critical controls (URL origin, lock/security indicators, permission/download prompts, or Safe-Mode reset). Invalid schemas fall back to the built-in safe layout.
2. **Quarantined Engine Updates (GeckoView vs. Extensions)**
   - Botova pins a reviewed GeckoView release (`162.0.20261204170453` in 4.0). New GeckoView candidates are quarantined for automated evidence gathering and explicit human review before promotion—never silently pushed just because a new Maven artifact exists.
3. **Zero-Injection-When-Closed (DevTools vs. Page Rendering)**
   - On-device DevTools and its shell-style JavaScript terminal stay detached during normal browsing so page rendering, memory, and site compatibility are unaffected when DevTools is closed.
4. **Single Source of Truth for Tabs (Session Restore vs. Previews)**
   - Session restore owns navigation state (`URL`, history, `GeckoSession` state). Tab page-state records and previews are derived read-only artifacts that never block or overwrite session restoration.
5. **Fail-Closed Update & Signing Verification (Updater vs. Distribution)**
   - Local-midnight update checks verify APK SHA-256, package identity (`com.botova.browser`), `versionCode`, signer certificate (`1ffc11bf95bcc1a28c55a26b134ea464b4b57e4a29d8e791db1b61dfb9055dad`), and live revocation/kill-switch policy before offering installation. If policy cannot be verified, updates fail closed.
