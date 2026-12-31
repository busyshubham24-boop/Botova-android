package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerprintProtectionPolicyTest {

    // Full set of valid names from Firefox RFPTargets.inc (plus the AllTargets pseudo-target).
    private val validTargets = setOf(
        "AllTargets",
        "TouchEvents", "PointerEvents", "KeyboardEvents", "ScreenOrientation", "SpeechSynthesis",
        "CSSPrefersColorScheme", "CSSPrefersReducedMotion", "CSSPrefersContrast",
        "CanvasRandomization", "CanvasImageExtractionPrompt",
        "CanvasExtractionFromThirdPartiesIsBlocked", "CanvasExtractionBeforeUserInputIsBlocked",
        "JSLocale", "NavigatorAppVersion", "NavigatorBuildID", "NavigatorHWConcurrency",
        "NavigatorOscpu", "NavigatorPlatform", "NavigatorUserAgent", "PointerId",
        "StreamVideoFacingMode", "JSDateTimeUTC", "JSMathFdlibm", "Gamepad", "HttpUserAgent",
        "WindowOuterSize", "WindowScreenXY", "WindowInnerScreenXY", "ScreenPixelDepth",
        "ScreenRect", "ScreenAvailRect", "VideoElementMozFrames", "VideoElementMozFrameDelay",
        "VideoElementPlaybackQuality", "ReduceTimerPrecision", "WidgetEvents", "MediaDevices",
        "MediaCapabilities", "AudioSampleRate", "NetworkConnection", "WindowDevicePixelRatio",
        "MouseEventScreenPoint", "FontVisibilityBaseSystem", "FontVisibilityLangPack",
        "DeviceSensors", "FrameRate", "RoundWindowSize", "UseStandinsForNativeColors",
        "AudioContext", "MediaError", "DOMStyleOsxFontSmoothing", "CSSDeviceSize", "CSSColorInfo",
        "CSSResolution", "CSSPrefersReducedTransparency", "CSSInvertedColors",
        "CSSVideoDynamicRange", "CSSPointerCapabilities", "WebGLRenderCapability",
        "WebGLRenderInfo", "SiteSpecificZoom", "FontVisibilityRestrictGenerics", "WebVTT",
        "WebGPULimits", "WebGPUIsFallbackAdapter", "WebGPUSubgroupSizes", "JSLocalePrompt",
        "ScreenAvailToResolution", "UseHardcodedFontSubstitutes", "DiskStorageLimit", "WebCodecs"
    )

    @Test
    fun defaultIsEnabled() {
        assertTrue(FingerprintProtectionPolicy.DEFAULT_ENABLED)
    }

    @Test
    fun overridesStartFromAllTargetsAndOnlyUseValidTargetNames() {
        val tokens = FingerprintProtectionPolicy.tokens()
        assertEquals("+AllTargets", tokens.first())
        assertTrue(tokens.size > 1)
        tokens.forEach { token ->
            assertTrue("Bad token: $token", token.startsWith("+") || token.startsWith("-"))
            val name = token.substring(1)
            assertTrue("Unknown target: $name", name in validTargets)
        }
        assertEquals("Duplicate target in overrides", tokens.size, tokens.toSet().size)
    }

    @Test
    fun hardenedTargetsAreEnabled() {
        val enabled = FingerprintProtectionPolicy.tokens()
            .filter { it.startsWith("+") }
            .map { it.substring(1) }
            .toSet()
        assertEquals(setOf("AllTargets"), enabled)
        // AllTargets must not be cancelled.
        assertFalse("-AllTargets" in FingerprintProtectionPolicy.tokens())
    }

    @Test
    fun ironFoxAndroidExceptionsAreDisabled() {
        val removed = FingerprintProtectionPolicy.tokens()
            .filter { it.startsWith("-") }
            .map { it.substring(1) }
            .toSet()
        assertTrue("CSSPrefersColorScheme" in removed)
        assertTrue("FrameRate" in removed)
        assertTrue("CanvasImageExtractionPrompt" in removed)
        assertTrue("CanvasExtractionBeforeUserInputIsBlocked" in removed)
        assertTrue("JSDateTimeUTC" in removed)
        assertTrue("JSLocalePrompt" in removed)
        // JS locale spoofing stays off so navigator.language and Accept-Language agree.
        assertTrue("JSLocale" in removed)
        assertTrue("NavigatorUserAgent" in removed)
        assertTrue("HttpUserAgent" in removed)
        // Third-party canvas extraction stays blocked, and canvas noise stays on.
        assertFalse("CanvasExtractionFromThirdPartiesIsBlocked" in removed)
        assertFalse("CanvasRandomization" in removed)
    }

    @Test
    fun disabledSettingClearsOverrides() {
        assertEquals("", FingerprintProtectionPolicy.overridesFor(false))
        assertEquals(FingerprintProtectionPolicy.TARGET_OVERRIDES, FingerprintProtectionPolicy.overridesFor(true))
    }

    @Test
    fun fingerprintSettingIsRegisteredInPrivacySettings() {
        val meta = ControlCenterDialog.SETTING_REGISTRY.firstOrNull { it.key == "privacy.fingerprinting" }
        assertTrue("privacy.fingerprinting must be in SETTING_REGISTRY", meta != null)
        assertEquals("Fingerprint protection", meta!!.title)
        assertEquals("Privacy", meta.section)
    }
}
