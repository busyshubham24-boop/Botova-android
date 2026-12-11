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
    fun coldStartRevealIsFastAndNeverStartsOpaqueBlack() {
        assertTrue(AnimKit.COLD_START_REVEAL_DURATION_MS in 100L..180L)
        assertTrue(AnimKit.COLD_START_START_ALPHA >= 0.85f)
        assertTrue(AnimKit.COLD_START_START_SCALE >= 0.96f)
    }
}
