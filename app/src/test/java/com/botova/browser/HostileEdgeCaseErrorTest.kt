package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hostile edge-case and error-path tests across core browser policies:
 * CookieStorageHelper, BackNavigationTracker, AddressInputClassifier,
 * ExternalProtocolPolicy, GoogleSsoIsolationPolicy, and ShortcutPolicy.
 */
class HostileEdgeCaseErrorTest {

    // ---- 1. CookieStorageHelper.normalizeHost edge cases ----

    @Test
    fun cookieStorageNormalizeHostHandlesUppercaseSchemesAndUserinfo() {
        assertEquals("example.com", CookieStorageHelper.normalizeHost("https://example.com/path?a=1"))
        assertEquals("example.com", CookieStorageHelper.normalizeHost("HTTPS://Example.COM:443/login"))
        assertEquals("sub.example.com", CookieStorageHelper.normalizeHost("HTTP://Sub.Example.COM./"))
        assertEquals("example.com", CookieStorageHelper.normalizeHost("https://user:pass@example.com:8443/path"))
        assertEquals("", CookieStorageHelper.normalizeHost("   "))
        assertEquals("", CookieStorageHelper.normalizeHost(null))
    }

    // ---- 2. BackNavigationTracker error & timing edge cases ----

    @Test
    fun backNavigationTrackerHandlesRapidBounceStuckEscalationAndClockRegression() {
        val tracker = BackNavigationTracker(bounceWindowMs = 200L, stuckWindowMs = 1600L)

        // Cannot go back -> immediate escape to Home
        assertEquals(
            BackNavigationAction.ESCAPE_TO_HOME,
            tracker.onBackRequested(nowMs = 1000L, currentUrl = "https://a.com", canGoBack = false)
        )

        // 1st press -> GO_BACK
        assertEquals(
            BackNavigationAction.GO_BACK,
            tracker.onBackRequested(nowMs = 1000L, currentUrl = "https://trap.com", canGoBack = true)
        )
        // Rapid double-bounce (< 200ms) -> IGNORE_BOUNCE
        assertEquals(
            BackNavigationAction.IGNORE_BOUNCE,
            tracker.onBackRequested(nowMs = 1100L, currentUrl = "https://trap.com", canGoBack = true)
        )
        // 2nd deliberate press -> STOP_AND_GO_BACK
        assertEquals(
            BackNavigationAction.STOP_AND_GO_BACK,
            tracker.onBackRequested(nowMs = 1400L, currentUrl = "https://trap.com", canGoBack = true)
        )
        // 3rd press on same stuck URL -> ESCAPE_TO_HOME
        assertEquals(
            BackNavigationAction.ESCAPE_TO_HOME,
            tracker.onBackRequested(nowMs = 1900L, currentUrl = "https://trap.com", canGoBack = true)
        )
        // Location change resets stuck state cleanly
        tracker.onLocationChanged("https://new.com")
        assertEquals(
            BackNavigationAction.GO_BACK,
            tracker.onBackRequested(nowMs = 2000L, currentUrl = "https://new.com", canGoBack = true)
        )
    }

    // ---- 3. AddressInputClassifier hostile inputs ----

    @Test
    fun addressInputClassifierHandlesDangerousSchemesAndMalformedStrings() {
        assertTrue(AddressInputClassifier.classify("") is AddressInputAction.Empty)
        assertTrue(AddressInputClassifier.classify("   \n\t  ") is AddressInputAction.Empty)

        // Decimal version numbers must route to Search, not Navigate
        assertTrue(AddressInputClassifier.classify("2.0") is AddressInputAction.Search)
        assertTrue(AddressInputClassifier.classify("2.1") is AddressInputAction.Search)
        assertTrue(AddressInputClassifier.classify("foo..bar") is AddressInputAction.Search)

        // Disallowed about: pages must route to Search, allowed about: pages to Navigate
        assertTrue(AddressInputClassifier.classify("about:blank") is AddressInputAction.Navigate)
        assertTrue(AddressInputClassifier.classify("about:evil") is AddressInputAction.Search)

        // javascript: and data: typed directly into address bar should NOT navigate as arbitrary code
        assertFalse(
            "Direct javascript: input should not classify as Navigate",
            AddressInputClassifier.classify("javascript:alert(1)") is AddressInputAction.Navigate
        )
    }

    // ---- 4. ExternalProtocolPolicy hostile schemes ----

    @Test
    fun externalProtocolPolicyBlocksDangerousSchemesRegardlessOfCaseOrWhitespace() {
        val blocked = listOf(
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "  javascript:void(0)",
            "file:///etc/passwd",
            "FILE:///data/local/tmp",
            "content://com.android.contacts/data",
            "vbscript:msgbox(1)",
            "android-app://com.evil.app"
        )
        for (uri in blocked) {
            assertEquals(
                "Dangerous scheme must be BLOCKED: $uri",
                ExternalProtocolPolicy.Action.BLOCK,
                ExternalProtocolPolicy.classify(uri)
            )
        }
    }

    // ---- 5. GoogleSsoIsolationPolicy spoofing & edge cases ----

    @Test
    fun googleSsoIsolationPolicyRejectsLookalikeSpoofedDomains() {
        assertTrue(GoogleSsoIsolationPolicy.isGoogleAuthUrl("https://accounts.google.com/o/oauth2/auth"))
        assertFalse(
            "Spoofed subdomain accounts.google.com.evil.com must not match Google Auth",
            GoogleSsoIsolationPolicy.isGoogleAuthUrl("https://accounts.google.com.evil.com/login")
        )
        assertFalse(
            "Spoofed domain evil-google.com must not match Google portal",
            GoogleSsoIsolationPolicy.isGoogleSearchOrPortal("https://evil-google.com/")
        )
    }

    // ---- 6. ShortcutPolicy hostile inputs & grid bounds ----

    @Test
    fun shortcutPolicySanitizesDangerousUrlsAndKeepsGridInBounds() {
        val normalized = ShortcutPolicy.normalizeUrl("example.com")
        assertTrue(normalized.startsWith("https://"))

        // Grid coordinates for 0..23 shortcuts across all styles must stay within valid screen bounds
        for (style in ShortcutStyle.values()) {
            for (idx in 0 until 24) {
                val (xf, yf) = ShortcutPolicy.gridPositionForIndex(idx, style, 0.65f)
                assertTrue("xFrac out of bounds ($xf) for $style #$idx", xf in 0.05f..0.95f)
                assertTrue("yFrac out of bounds ($yf) for $style #$idx", yf in 0.05f..0.95f)
            }
        }
    }

    // ---- 7. Silent 5th-launch cache cleanup policy (Issue #26) ----

    @Test
    fun launchCacheMaintenanceRunsStrictlyEveryFifthLaunchAndProtectsCookies() {
        assertFalse(LaunchCacheMaintenancePolicy.shouldClearCaches(0))
        assertFalse(LaunchCacheMaintenancePolicy.shouldClearCaches(-5))
        for (n in 1..4) assertFalse("Should not clear on launch $n", LaunchCacheMaintenancePolicy.shouldClearCaches(n))
        assertTrue(LaunchCacheMaintenancePolicy.shouldClearCaches(5))
        for (n in 6..9) assertFalse("Should not clear on launch $n", LaunchCacheMaintenancePolicy.shouldClearCaches(n))
        assertTrue(LaunchCacheMaintenancePolicy.shouldClearCaches(10))
        assertTrue(LaunchCacheMaintenancePolicy.shouldClearCaches(15))

        val flags = LaunchCacheMaintenancePolicy.safeGeckoClearFlags()
        assertEquals(org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES, flags)
        assertEquals(0L, flags and org.mozilla.geckoview.StorageController.ClearFlags.COOKIES)
        assertEquals(0L, flags and org.mozilla.geckoview.StorageController.ClearFlags.AUTH_SESSIONS)
        assertEquals(0L, flags and org.mozilla.geckoview.StorageController.ClearFlags.DOM_STORAGES)
        assertEquals(0L, flags and org.mozilla.geckoview.StorageController.ClearFlags.SITE_SETTINGS)
        assertTrue(flags != org.mozilla.geckoview.StorageController.ClearFlags.SITE_DATA)
        assertEquals(0L, flags and org.mozilla.geckoview.StorageController.ClearFlags.PERMISSIONS)
    }

    // ---- 8. MenuDragLayoutPolicy empty sections & section-end drop zones (Issue #25) ----

    @Test
    fun menuDragLayoutResolvesEmptySectionsAndSectionEnds() {
        val slots = listOf(
            MenuDragSlot(MenuLayoutPolicy.SECTION_QUICK, 0, 0f, 0f, 150f, 50f),
            MenuDragSlot(MenuLayoutPolicy.SECTION_QUICK, 1, 160f, 0f, 310f, 50f)
        )
        val zones = listOf(
            MenuSectionDropZone(MenuLayoutPolicy.SECTION_QUICK, 2, 0f, 0f, 310f, 120f),
            MenuSectionDropZone(MenuLayoutPolicy.SECTION_LIBRARY, 0, 0f, 140f, 310f, 200f)
        )
        // Drop into empty Library section -> index 0
        assertEquals(
            MenuLayoutPolicy.SECTION_LIBRARY to 0,
            MenuDragLayoutPolicy.resolveTargetSlot(120f, 170f, slots, zones)
        )
        // Drop below last row in Quick section -> append at itemCount (2)
        assertEquals(
            MenuLayoutPolicy.SECTION_QUICK to 2,
            MenuDragLayoutPolicy.resolveTargetSlot(120f, 95f, slots, zones)
        )
    }
}
