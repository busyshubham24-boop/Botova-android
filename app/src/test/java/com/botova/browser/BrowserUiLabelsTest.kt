package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.WebRequestError

class BrowserUiLabelsTest {

    @Test
    fun addressBarHintReflectsSearchEngineAndPrivateMode() {
        assertEquals("Search DuckDuckGo or enter URL", BrowserUiLabels.addressBarHint("DuckDuckGo", false))
        assertEquals("Private · Search Brave or enter URL", BrowserUiLabels.addressBarHint("Brave", true))
        assertEquals("Search Web or enter URL", BrowserUiLabels.addressBarHint("   ", false))
    }

    @Test
    fun connectionStatusDoesNotClaimHttpsIsSafe() {
        val httpsLabel = BrowserUiLabels.connectionStatusLabel("https://example.com")
        assertTrue(httpsLabel.contains("HTTPS"))
        assertTrue(httpsLabel.contains("not site safety"))

        val httpLabel = BrowserUiLabels.connectionStatusLabel("http://example.com")
        assertTrue(httpLabel.contains("Not encrypted"))
        assertFalse(httpLabel.contains("HTTPS"))
    }

    @Test
    fun errorGuidanceCoversOfflineDnsAndSslClearly() {
        assertTrue(BrowserUiLabels.errorGuidance(WebRequestError.ERROR_OFFLINE).contains("offline"))
        assertTrue(BrowserUiLabels.errorGuidance(WebRequestError.ERROR_UNKNOWN_HOST).contains("DNS"))
        assertTrue(BrowserUiLabels.errorGuidance(WebRequestError.ERROR_SECURITY_BAD_CERT).contains("certificate"))
    }

    @Test
    fun tabStateBadgesDistinguishPrivateActiveAndHibernated() {
        assertEquals("PRIVATE · ACTIVE", BrowserUiLabels.tabStateBadge(isActive = true, isPrivate = true, isHibernated = false))
        assertEquals("PRIVATE", BrowserUiLabels.tabStateBadge(isActive = false, isPrivate = true, isHibernated = false))
        assertEquals("SLEEPING", BrowserUiLabels.tabStateBadge(isActive = false, isPrivate = false, isHibernated = true))
        assertEquals("ACTIVE", BrowserUiLabels.tabStateBadge(isActive = true, isPrivate = false, isHibernated = false))
        assertNull(BrowserUiLabels.tabStateBadge(isActive = false, isPrivate = false, isHibernated = false))
    }
}
