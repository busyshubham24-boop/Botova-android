package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TabUndoPolicyTest {

    @Test
    fun capturesNormalNonHomeTab() {
        val snap = TabUndoPolicy.captureIfEligible(
            url = "https://example.com/article",
            title = "Example Article",
            isPrivate = false,
            isHomePage = false
        )
        assertNotNull(snap)
        assertEquals("https://example.com/article", snap!!.url)
        assertEquals("Example Article", snap.title)
    }

    @Test
    fun neverCapturesPrivateTab() {
        val snap = TabUndoPolicy.captureIfEligible(
            url = "https://private.example.com",
            title = "Secret",
            isPrivate = true,
            isHomePage = false
        )
        assertNull(snap)
    }

    @Test
    fun neverCapturesHomeOrBlankTab() {
        assertNull(TabUndoPolicy.captureIfEligible("https://example.com", "Home", isPrivate = false, isHomePage = true))
        assertNull(TabUndoPolicy.captureIfEligible("", "New Tab", isPrivate = false, isHomePage = false))
        assertNull(TabUndoPolicy.captureIfEligible("about:blank", "Blank", isPrivate = false, isHomePage = false))
    }

    @Test
    fun fallsBackToUrlWhenTitleIsBlank() {
        val snap = TabUndoPolicy.captureIfEligible(
            url = "https://botova.dev",
            title = "   ",
            isPrivate = false,
            isHomePage = false
        )
        assertNotNull(snap)
        assertEquals("https://botova.dev", snap!!.title)
    }
}
