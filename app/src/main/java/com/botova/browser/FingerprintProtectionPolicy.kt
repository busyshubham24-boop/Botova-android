package com.botova.browser

/**
 * GeckoView Fingerprinting Protection (FPP) policy.
 *
 * GeckoView exposes Firefox's FPP through [org.mozilla.geckoview.GeckoRuntimeSettings]:
 * - setFingerprintingProtection / setFingerprintingProtectionPrivateBrowsing
 * - setFingerprintingProtectionOverrides
 * - setFdlibmMathEnabled
 *
 * The default FPP target set is small. [TARGET_OVERRIDES] hardens it toward Firefox
 * Resist Fingerprinting (RFP), modeled on IronFox's Android defaults, with these
 * exceptions so common sites keep working and the identity stays consistent:
 * - Keep CSS prefers-color-scheme working (so dark mode still applies).
 * - Do not cap page rendering at 60 FPS.
 * - Allow first-party canvas extraction (Android has no canvas prompt UI); canvas
 *   data is still randomized, and third-party extraction stays blocked.
 * - Keep the local timezone and date (no UTC spoofing). The device time zone is
 *   the only time zone the page sees.
 * - Keep the JS locale equal to the browser locale from GeckoRuntimeSettings.locales,
 *   so navigator.language and the HTTP Accept-Language header agree.
 * - Do not prompt to change the JS locale (no prompt UI on Android).
 * - Do not override the user agent; [UserAgentPolicy] pins a standard Firefox 162
 *   UA for mobile and desktop mode, on both HTTP and JS.
 *
 * Target names come from Firefox toolkit/components/resistfingerprinting/RFPTargets.inc.
 * FPP defaults also cover efficient canvas randomization and touch-point collapse.
 *
 * Known gaps accepted for GeckoView 162 release: WebGL vendor/renderer strings,
 * audio, and speech voices are not hidden. See SECURITY.md.
 */
object FingerprintProtectionPolicy {
    const val DEFAULT_ENABLED = true

    const val TARGET_OVERRIDES =
        "+AllTargets," +
            "-CSSPrefersColorScheme," +
            "-FrameRate," +
            "-CanvasImageExtractionPrompt," +
            "-CanvasExtractionBeforeUserInputIsBlocked," +
            "-JSDateTimeUTC," +
            "-JSLocale," +
            "-JSLocalePrompt," +
            "-NavigatorUserAgent," +
            "-HttpUserAgent"

    fun overridesFor(enabled: Boolean): String = if (enabled) TARGET_OVERRIDES else ""

    fun tokens(overrides: String = TARGET_OVERRIDES): List<String> =
        overrides.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}
