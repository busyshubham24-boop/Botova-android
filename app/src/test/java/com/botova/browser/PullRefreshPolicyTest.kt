package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullRefreshPolicyTest {
    @Test
    fun refreshRequiresARealPageTopPullPastThreshold() {
        assertTrue(PullRefreshPolicy.shouldTrigger(true, true, 80f, 0f, 80f))
        assertFalse(PullRefreshPolicy.shouldTrigger(true, true, 79.9f, 0f, 80f))
    }

    @Test
    fun refreshCannotStartOutsideThePageOrWhenPageWasNotAtTop() {
        assertFalse(PullRefreshPolicy.shouldTrigger(false, true, 120f, 0f, 80f))
        assertFalse(PullRefreshPolicy.shouldTrigger(true, false, 120f, 0f, 80f))
    }

    @Test
    fun horizontalOrDiagonalMotionDoesNotBecomeRefresh() {
        assertFalse(PullRefreshPolicy.shouldTrigger(true, true, 100f, 90f, 80f))
        assertFalse(PullRefreshPolicy.isVerticalPull(40f, 45f, 8f))
        assertTrue(PullRefreshPolicy.isVerticalPull(10f, 45f, 8f))
    }

    @Test
    fun touchSlopIsRemovedBeforeProgressAndTriggerDistance() {
        assertEquals(0f, PullRefreshPolicy.distanceAfterTouchSlop(7f, 8f), 0.001f)
        assertEquals(32f, PullRefreshPolicy.distanceAfterTouchSlop(40f, 8f), 0.001f)
        assertEquals(0.5f, PullRefreshPolicy.progress(40f, 80f), 0.001f)
        assertEquals(1f, PullRefreshPolicy.progress(120f, 80f), 0.001f)
    }
}
