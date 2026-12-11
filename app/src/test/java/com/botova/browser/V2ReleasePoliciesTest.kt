package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2ReleasePoliciesTest {

    @Test
    fun backNavigationDebouncesBounceAndEscapesHistoryTraps() {
        val tracker = BackNavigationTracker(bounceWindowMs = 200L, stuckWindowMs = 1600L)
        val stuckUrl = "https://trap.example.com/page"

        assertEquals(BackNavigationAction.GO_BACK, tracker.onBackRequested(1000L, stuckUrl, canGoBack = true))
        // Bounce within 200ms ignored
        assertEquals(BackNavigationAction.IGNORE_BOUNCE, tracker.onBackRequested(1120L, stuckUrl, canGoBack = true))
        // 2nd press while stuck stops & retries goBack
        assertEquals(BackNavigationAction.STOP_AND_GO_BACK, tracker.onBackRequested(1350L, stuckUrl, canGoBack = true))
        // 3rd press while still stuck escapes cleanly to Home
        assertEquals(BackNavigationAction.ESCAPE_TO_HOME, tracker.onBackRequested(1700L, stuckUrl, canGoBack = true))
    }

    @Test
    fun backNavigationResetsStreakWhenUrlChanges() {
        val tracker = BackNavigationTracker()
        assertEquals(BackNavigationAction.GO_BACK, tracker.onBackRequested(1000L, "https://a.example", true))
        assertEquals(BackNavigationAction.STOP_AND_GO_BACK, tracker.onBackRequested(1300L, "https://a.example", true))
        tracker.onLocationChanged("https://b.example")
        assertEquals(BackNavigationAction.GO_BACK, tracker.onBackRequested(1600L, "https://b.example", true))
        assertEquals(BackNavigationAction.ESCAPE_TO_HOME, tracker.onBackRequested(1900L, "https://b.example", false))
    }

    @Test
    fun postOAuthGoogleIsolationOnlyTriggersAfterSettlingOnThirdPartyHost() {
        assertFalse(
            GoogleSsoIsolationPolicy.shouldSchedulePostOAuthPurge(
                isolateGoogleAuth = true,
                tabVisitedGoogleAuth = true,
                settledUrl = "https://accounts.google.com/o/oauth2/v2/auth"
            )
        )
        assertFalse(
            GoogleSsoIsolationPolicy.shouldSchedulePostOAuthPurge(
                isolateGoogleAuth = true,
                tabVisitedGoogleAuth = true,
                settledUrl = "https://www.google.com/search?q=botova"
            )
        )
        assertTrue(
            GoogleSsoIsolationPolicy.shouldSchedulePostOAuthPurge(
                isolateGoogleAuth = true,
                tabVisitedGoogleAuth = true,
                settledUrl = "https://github.com/dashboard"
            )
        )
        assertFalse(
            GoogleSsoIsolationPolicy.shouldSchedulePostOAuthPurge(
                isolateGoogleAuth = false,
                tabVisitedGoogleAuth = true,
                settledUrl = "https://github.com/dashboard"
            )
        )
        assertFalse(
            GoogleSsoIsolationPolicy.shouldSchedulePostOAuthPurge(
                isolateGoogleAuth = true,
                tabVisitedGoogleAuth = false,
                settledUrl = "https://github.com/dashboard"
            )
        )
    }

    @Test
    fun downloadFilenameSanitizerBlocksTraversalAndPreservesExtension() {
        assertEquals("passwd", DownloadFilenameSanitizer.sanitize("../../etc/passwd"))
        assertEquals("report_2026.pdf", DownloadFilenameSanitizer.sanitize("..\\\\dir/report:2026.pdf"))
        assertEquals("download.bin", DownloadFilenameSanitizer.sanitize("   ...  "))
        val longName = "a".repeat(160) + ".apk"
        val sanitized = DownloadFilenameSanitizer.sanitize(longName)
        assertTrue(sanitized.length <= 120)
        assertTrue(sanitized.endsWith(".apk"))
    }

    @Test
    fun menuDragLayoutPolicyResolvesExactAndNearestSlotsAcrossSections() {
        val slots = listOf(
            MenuDragSlot(MenuLayoutPolicy.SECTION_QUICK, 0, 0f, 0f, 150f, 60f),
            MenuDragSlot(MenuLayoutPolicy.SECTION_QUICK, 1, 160f, 0f, 310f, 60f),
            MenuDragSlot(MenuLayoutPolicy.SECTION_LIBRARY, 0, 0f, 100f, 310f, 150f),
            MenuDragSlot(MenuLayoutPolicy.SECTION_LIBRARY, 1, 0f, 155f, 310f, 205f)
        )
        assertEquals(MenuLayoutPolicy.SECTION_QUICK to 1, MenuDragLayoutPolicy.resolveTargetSlot(200f, 30f, slots))
        assertEquals(MenuLayoutPolicy.SECTION_LIBRARY to 1, MenuDragLayoutPolicy.resolveTargetSlot(120f, 180f, slots))
        assertEquals(MenuLayoutPolicy.SECTION_LIBRARY to 0, MenuDragLayoutPolicy.resolveTargetSlot(120f, 92f, slots))
        assertNull(MenuDragLayoutPolicy.resolveTargetSlot(10f, 10f, emptyList()))
    }
}
