package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.WebRequestError

class BrowserErrorPageBuilderTest {

    @Test
    fun offlineInterceptionAppliesOnlyToRemoteHttpUrls() {
        assertTrue(BrowserErrorPageBuilder.shouldShowOfflinePage("https://example.com/news", isOnline = false))
        assertTrue(BrowserErrorPageBuilder.shouldShowOfflinePage("http://example.org", isOnline = false))
        assertFalse(BrowserErrorPageBuilder.shouldShowOfflinePage("https://example.com/news", isOnline = true))
        assertFalse(BrowserErrorPageBuilder.shouldShowOfflinePage("http://localhost:8080/", isOnline = false))
        assertFalse(BrowserErrorPageBuilder.shouldShowOfflinePage("http://127.0.0.1:3000/", isOnline = false))
        assertFalse(BrowserErrorPageBuilder.shouldShowOfflinePage("about:blank", isOnline = false))
        assertFalse(BrowserErrorPageBuilder.shouldShowOfflinePage("data:text/html,hi", isOnline = false))
    }

    @Test
    fun classifiesOfflineDnsUnreachableAndSecurityErrors() {
        assertEquals(
            BrowserErrorPageBuilder.ErrorKind.OFFLINE,
            BrowserErrorPageBuilder.classify(WebRequestError.ERROR_UNKNOWN_HOST, isOffline = true)
        )
        assertEquals(
            BrowserErrorPageBuilder.ErrorKind.OFFLINE,
            BrowserErrorPageBuilder.classify(WebRequestError.ERROR_OFFLINE, isOffline = false)
        )
        assertEquals(
            BrowserErrorPageBuilder.ErrorKind.DNS,
            BrowserErrorPageBuilder.classify(WebRequestError.ERROR_UNKNOWN_HOST, isOffline = false)
        )
        assertEquals(
            BrowserErrorPageBuilder.ErrorKind.UNREACHABLE,
            BrowserErrorPageBuilder.classify(WebRequestError.ERROR_NET_TIMEOUT, isOffline = false)
        )
        assertEquals(
            BrowserErrorPageBuilder.ErrorKind.UNREACHABLE,
            BrowserErrorPageBuilder.classify(WebRequestError.ERROR_CONNECTION_REFUSED, isOffline = false)
        )
        assertEquals(
            BrowserErrorPageBuilder.ErrorKind.SECURITY,
            BrowserErrorPageBuilder.classify(WebRequestError.ERROR_SECURITY_BAD_CERT, isOffline = false)
        )
    }

    @Test
    fun offlinePageExplainsNonBlockingBehaviorAndEscapesHtml() {
        val html = BrowserErrorPageBuilder.buildErrorPageHtml(
            failedUrl = "https://example.com/?q=<script>alert(1)</script>",
            errorCode = WebRequestError.ERROR_OFFLINE,
            isOffline = true,
            isLightMode = false,
            accentHex = "#3B82F6"
        )
        assertTrue(html.contains("data-error-kind=\"OFFLINE\""))
        assertTrue(html.contains("No internet connection"))
        assertTrue(html.contains("Only web browsing is paused"))
        assertFalse(html.contains("<script>alert(1)</script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
    }

    @Test
    fun dnsAndUnreachablePagesRenderDedicatedScreens() {
        val dnsHtml = BrowserErrorPageBuilder.buildErrorPageHtml(
            failedUrl = "https://nonexistent.invalid/page",
            errorCode = WebRequestError.ERROR_UNKNOWN_HOST,
            isOffline = false,
            isLightMode = true,
            accentHex = "#2563EB"
        )
        assertTrue(dnsHtml.contains("data-error-kind=\"DNS\""))
        assertTrue(dnsHtml.contains("DNS ERROR"))
        assertTrue(dnsHtml.contains("nonexistent.invalid"))

        val timeoutHtml = BrowserErrorPageBuilder.buildErrorPageHtml(
            failedUrl = "https://slow.example.com/",
            errorCode = WebRequestError.ERROR_NET_TIMEOUT,
            isOffline = false,
            isLightMode = false,
            accentHex = "#2563EB"
        )
        assertTrue(timeoutHtml.contains("data-error-kind=\"UNREACHABLE\""))
        assertTrue(timeoutHtml.contains("Website took too long to respond"))
    }
}
