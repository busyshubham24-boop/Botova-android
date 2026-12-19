package com.botova.browser

/**
 * Resolves a DevTools sheet height without producing invalid clamp bounds on short windows.
 *
 * The returned height always fits inside the available parent height (after reserved space),
 * even when the display is smaller than the preferred minimum height.
 */
object DevToolsLayoutPolicy {
    fun resolveHeight(
        parentHeightPx: Int,
        heightMode: Int,
        reservedSpacePx: Int,
        smallMinPx: Int,
        halfMinPx: Int,
        fullMinPx: Int
    ): Int {
        val availableHeight = (parentHeightPx - reservedSpacePx).coerceAtLeast(1)
        val (fraction, preferredMinimum) = when (heightMode) {
            0 -> 0.30f to smallMinPx
            1 -> 0.46f to halfMinPx
            else -> 0.68f to fullMinPx
        }
        val lowerBound = preferredMinimum.coerceAtLeast(1).coerceAtMost(availableHeight)
        return (availableHeight * fraction).toInt().coerceIn(lowerBound, availableHeight)
    }
}
