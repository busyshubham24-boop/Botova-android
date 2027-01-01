package com.botova.browser

import kotlin.math.abs

/**
 * Gesture rules shared by the refresh host and regression tests.
 *
 * Refresh is deliberately stricter than a generic browser swipe: the gesture must
 * begin inside the rendered page while the page is already at its top, remain
 * predominantly vertical, and cross the full pull distance after touch slop.
 */
object PullRefreshPolicy {
    const val THRESHOLD_DP = 80f
    const val DIRECTION_DOMINANCE = 1.2f

    fun isVerticalPull(dx: Float, dy: Float, touchSlopPx: Float): Boolean =
        dy > touchSlopPx && dy > abs(dx) * DIRECTION_DOMINANCE

    fun distanceAfterTouchSlop(dy: Float, touchSlopPx: Float): Float =
        (dy - touchSlopPx).coerceAtLeast(0f)

    fun shouldTrigger(
        startedInsidePage: Boolean,
        pageWasAtTop: Boolean,
        pullDistancePx: Float,
        horizontalDistancePx: Float,
        thresholdPx: Float
    ): Boolean {
        if (!startedInsidePage || !pageWasAtTop) return false
        if (thresholdPx <= 0f || pullDistancePx < thresholdPx) return false
        return pullDistancePx > abs(horizontalDistancePx) * DIRECTION_DOMINANCE
    }

    fun progress(pullDistancePx: Float, thresholdPx: Float): Float =
        if (thresholdPx <= 0f) 0f
        else (pullDistancePx / thresholdPx).coerceIn(0f, 1f)
}
