package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColdStartLaunchPolicyTest {

    @Test
    fun homeTabNeverRequiresEagerGeckoViewOrRuntime() {
        assertFalse(
            ColdStartLaunchPolicy.shouldShowGeckoView(
                isHome = true,
                hasGeckoViewInstance = false
            )
        )
        assertFalse(
            ColdStartLaunchPolicy.shouldShowGeckoView(
                isHome = true,
                hasGeckoViewInstance = true
            )
        )
    }

    @Test
    fun webTabOnlyShowsGeckoViewOnceInstantiated() {
        assertFalse(
            ColdStartLaunchPolicy.shouldShowGeckoView(
                isHome = false,
                hasGeckoViewInstance = false
            )
        )
        assertTrue(
            ColdStartLaunchPolicy.shouldShowGeckoView(
                isHome = false,
                hasGeckoViewInstance = true
            )
        )
    }

    @Test
    fun coldStartDefersGeckoSessionWhenRuntimeNotReady() {
        assertTrue(
            ColdStartLaunchPolicy.shouldDeferSessionCreation(
                isGeckoReady = false,
                allowDeferredBoot = true
            )
        )
        assertFalse(
            ColdStartLaunchPolicy.shouldDeferSessionCreation(
                isGeckoReady = true,
                allowDeferredBoot = true
            )
        )
        assertFalse(
            ColdStartLaunchPolicy.shouldDeferSessionCreation(
                isGeckoReady = false,
                allowDeferredBoot = false
            )
        )
    }

    @Test
    fun postFrameHydrationDelayIsImmediateForWebTabAndCalmerForHomeTab() {
        assertEquals(0L, ColdStartLaunchPolicy.postFrameWarmupDelayMs(isHome = false))
        assertTrue(ColdStartLaunchPolicy.postFrameWarmupDelayMs(isHome = true) >= 500L)
    }

    @Test
    fun coldRestoreShowsRecordedPageUntilLiveContentStartsPainting() {
        assertTrue(
            ColdRestorePreviewPolicy.shouldShowRecordedPreview(
                isHome = false, isColdRestoring = true,
                hasPendingNavigation = false, isLoading = true
            )
        )
        assertTrue(
            ColdRestorePreviewPolicy.shouldKeepLiveViewVisible(
                isColdRestoring = true, hasPendingNavigation = false
            )
        )
        assertTrue(
            ColdRestorePreviewPolicy.shouldShowRecordedPreview(
                isHome = false, isColdRestoring = false,
                hasPendingNavigation = true, isLoading = false
            )
        )
        assertFalse(
            ColdRestorePreviewPolicy.shouldKeepLiveViewVisible(
                isColdRestoring = true, hasPendingNavigation = true
            )
        )
        assertFalse(
            ColdRestorePreviewPolicy.shouldShowRecordedPreview(
                isHome = true, isColdRestoring = true,
                hasPendingNavigation = false, isLoading = false
            )
        )
    }

    @Test
    fun automaticLaunchCleanupNeverPurgesReusableBrowserCache() {
        assertFalse(LaunchCacheMaintenancePolicy.shouldClearCaches(1))
        assertFalse(LaunchCacheMaintenancePolicy.shouldClearCaches(5))
        assertFalse(LaunchCacheMaintenancePolicy.shouldClearCaches(10))
    }

    @Test
    fun recentBackgroundSessionsStayWarmWhileOlderOnesAreEvicted() {
        val retained = BackgroundSessionRetentionPolicy.retainedIds(
            listOf("old" to 10L, "recent" to 40L, "middle" to 20L, "newest" to 50L)
        )
        assertEquals(setOf("recent", "middle", "newest"), retained)
        assertTrue(BackgroundSessionRetentionPolicy.retainedIds(emptyList()).isEmpty())
        assertTrue(BackgroundSessionRetentionPolicy.retainedIds(listOf("tab" to 1L), 0).isEmpty())
    }

    @Test
    fun coldStartRevealIsFastAndNeverStartsOpaqueBlack() {
        assertTrue(AnimKit.COLD_START_REVEAL_DURATION_MS in 100L..180L)
        assertTrue(AnimKit.COLD_START_START_ALPHA >= 0.85f)
    }
}
