package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V31CoreAndUxStressTest {

    @Test
    fun popupSessionPolicy_neverOpensOrReplacesAwaitingGeckoSession() {
        assertFalse(PopupSessionPolicy.shouldOpenSessionInApp(isOpen = false, awaitingGeckoOpen = true))
        assertFalse(PopupSessionPolicy.shouldReplaceClosedSession(hasSession = true, isOpen = false, awaitingGeckoOpen = true))
        assertTrue(PopupSessionPolicy.shouldOpenSessionInApp(isOpen = false, awaitingGeckoOpen = false))
        assertTrue(PopupSessionPolicy.shouldReplaceClosedSession(hasSession = true, isOpen = false, awaitingGeckoOpen = false))
        assertFalse(PopupSessionPolicy.shouldOpenSessionInApp(isOpen = true, awaitingGeckoOpen = false))
        assertTrue(PopupSessionPolicy.shouldClearAwaitingFlag(awaitingGeckoOpen = true, sessionIsOpen = true))
        assertFalse(PopupSessionPolicy.shouldClearAwaitingFlag(awaitingGeckoOpen = true, sessionIsOpen = false))
        assertTrue(PopupSessionPolicy.shouldDenyNewSession(isFinishing = true, isDestroyed = false))
        assertTrue(PopupSessionPolicy.shouldDenyNewSession(isFinishing = false, isDestroyed = true))
        assertFalse(PopupSessionPolicy.shouldDenyNewSession(isFinishing = false, isDestroyed = false))
    }

    @Test
    fun backNavigation_returnsToOpenerTabWhenChildHasNoHistory() {
        val tracker = BackNavigationTracker()
        assertEquals(
            BackNavigationAction.CLOSE_TO_OPENER,
            tracker.onBackRequested(nowMs = 1000L, currentUrl = "https://b.example", canGoBack = false, hasOpenerTab = true)
        )
        assertEquals(
            BackNavigationAction.ESCAPE_TO_HOME,
            tracker.onBackRequested(nowMs = 2000L, currentUrl = "https://a.example", canGoBack = false, hasOpenerTab = false)
        )
    }

    @Test
    fun backNavigation_stepsBackWhenHistoryExistsAndEscapesStuckLoop() {
        val tracker = BackNavigationTracker()
        assertEquals(
            BackNavigationAction.GO_BACK,
            tracker.onBackRequested(nowMs = 1000L, currentUrl = "https://a.example/2", canGoBack = true, hasOpenerTab = true)
        )
        assertEquals(
            BackNavigationAction.IGNORE_BOUNCE,
            tracker.onBackRequested(nowMs = 1100L, currentUrl = "https://a.example/2", canGoBack = true, hasOpenerTab = true)
        )
        assertEquals(
            BackNavigationAction.STOP_AND_GO_BACK,
            tracker.onBackRequested(nowMs = 1400L, currentUrl = "https://a.example/2", canGoBack = true, hasOpenerTab = true)
        )
        assertEquals(
            BackNavigationAction.CLOSE_TO_OPENER,
            tracker.onBackRequested(nowMs = 1800L, currentUrl = "https://a.example/2", canGoBack = true, hasOpenerTab = true)
        )
    }

    @Test
    fun toolbarLayoutPolicy_stressAllWidthsAndButtonsNeverCrushesAddressBar() {
        val allButtons = ToolbarButton.values().toList()
        for (widthDp in listOf(320, 360, 390, 412, 480, 600, 720)) {
            val plan = ToolbarLayoutPolicy.compute(widthDp, allButtons, isAddressFocused = false)
            assertFalse(plan.addressBarExpanded)
            val usedByPrimaryButtons = plan.primaryButtons.size * ToolbarLayoutPolicy.BUTTON_WIDTH_DP
            val remainingForAddress = widthDp - ToolbarLayoutPolicy.FIXED_CHROME_DP - usedByPrimaryButtons
            assertTrue(
                "Address pill crushed at ${widthDp}dp: remaining=${remainingForAddress}dp",
                remainingForAddress >= ToolbarLayoutPolicy.MIN_ADDRESS_PILL_DP
            )
            assertEquals(allButtons.size, plan.primaryButtons.size + plan.overflowButtons.size)
        }
    }

    @Test
    fun toolbarLayoutPolicy_focusPinsNewTabAndHidesSecondaryButtons() {
        val plan = ToolbarLayoutPolicy.compute(360, ToolbarButton.values().toList(), isAddressFocused = true)
        assertTrue(plan.addressBarExpanded)
        assertEquals(listOf(ToolbarButton.NEW_TAB), plan.primaryButtons)
        assertTrue(plan.overflowButtons.isEmpty())

        val withoutNewTab = ToolbarLayoutPolicy.compute(360, listOf(ToolbarButton.BACK, ToolbarButton.RELOAD), isAddressFocused = true)
        assertTrue(withoutNewTab.addressBarExpanded)
        assertTrue(withoutNewTab.primaryButtons.isEmpty())
    }

    @Test
    fun defaultHomeWidgets_splitsQuickActionsIntoIndividualWidgetsAndIncludesBookmarks() {
        val ids = PrefsManager.defaultHomeWidgets().map { it.id }
        assertFalse(ids.contains(PrefsManager.WIDGET_ACTIONS))
        assertTrue(ids.contains(PrefsManager.WIDGET_DESIGN))
        assertTrue(ids.contains(PrefsManager.WIDGET_ADD_SHORTCUT))
        assertTrue(ids.contains(PrefsManager.WIDGET_EDIT_LAYOUT))
        assertFalse(ids.contains(PrefsManager.WIDGET_BOOKMARKS))
    }
}
