package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DevToolsLayoutPolicyTest {
    @Test
    fun resolvesHalfHeightInsideAvailableWindow() {
        assertEquals(
            400,
            DevToolsLayoutPolicy.resolveHeight(
                parentHeightPx = 1_000,
                heightMode = 1,
                reservedSpacePx = 130,
                smallMinPx = 210,
                halfMinPx = 260,
                fullMinPx = 320
            )
        )
    }

    @Test
    fun preferredMinimumNeverExceedsAvailableHeight() {
        for (height in listOf(0, 1, 80, 130, 220, 300)) {
            for (mode in 0..2) {
                val resolved = DevToolsLayoutPolicy.resolveHeight(
                    parentHeightPx = height,
                    heightMode = mode,
                    reservedSpacePx = 130,
                    smallMinPx = 210,
                    halfMinPx = 260,
                    fullMinPx = 320
                )
                assertTrue("height=$height mode=$mode resolved=$resolved", resolved >= 1)
                assertTrue(
                    "height=$height mode=$mode resolved=$resolved",
                    resolved <= (height - 130).coerceAtLeast(1)
                )
            }
        }
    }

    @Test
    fun unknownModeUsesFullHeightProfileWithoutThrowing() {
        val resolved = DevToolsLayoutPolicy.resolveHeight(
            parentHeightPx = 900,
            heightMode = 99,
            reservedSpacePx = 100,
            smallMinPx = 100,
            halfMinPx = 150,
            fullMinPx = 250
        )
        assertEquals(544, resolved)
    }
}
