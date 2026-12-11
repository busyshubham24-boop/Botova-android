package com.botova.browser

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchUrlBuilderTest {
    @Test
    fun everyBuiltInEngineUsesItsExpectedWebSearchEndpoint() {
        val expected = mapOf(
            SearchEngine.GOOGLE to "https://www.google.com/search?q=",
            SearchEngine.DUCKDUCKGO to "https://duckduckgo.com/?q=",
            SearchEngine.BRAVE to "https://search.brave.com/search?q=",
            SearchEngine.STARTPAGE to "https://www.startpage.com/sp/search?query=",
            SearchEngine.BING to "https://www.bing.com/search?q=",
            SearchEngine.ECOSIA to "https://www.ecosia.org/search?q=",
            SearchEngine.QWANT to "https://www.qwant.com/?q=",
            SearchEngine.KAGI to "https://kagi.com/search?q=",
            SearchEngine.MOJEEK to "https://www.mojeek.com/search?q=",
            SearchEngine.YAHOO to "https://search.yahoo.com/search?p="
        )

        expected.forEach { (engine, endpoint) ->
            assertEquals("${engine.label} endpoint changed", endpoint, engine.queryUrl)
            val result = SearchUrlBuilder.resolve(engine, "", "browser%20test")
            val uri = URI(result)
            assertTrue("${engine.label} must resolve to HTTP(S)", uri.scheme == "https" || uri.scheme == "http")
            assertTrue("${engine.label} must have a host", !uri.host.isNullOrBlank())
            assertTrue("${engine.label} must include the query", result.contains("browser%20test"))
        }
        assertEquals(SearchEngine.values().size - 1, expected.size)
    }

    @Test
    fun customTemplateSupportsPercentSAndSearchTermsPlaceholder() {
        assertEquals(
            "https://example.org/find?q=red%20fox",
            SearchUrlBuilder.resolve(SearchEngine.CUSTOM, "https://example.org/find?q=%s", "red%20fox")
        )
        assertEquals(
            "https://example.org/find?q=red%20fox",
            SearchUrlBuilder.resolve(SearchEngine.CUSTOM, "https://example.org/find?q={searchTerms}", "red%20fox")
        )
    }

    @Test
    fun customTemplateWithoutPlaceholderGetsAQueryParameterAndKeepsFragment() {
        assertEquals(
            "https://example.org/search?q=red%20fox#results",
            SearchUrlBuilder.resolve(SearchEngine.CUSTOM, "https://example.org/search#results", "red%20fox")
        )
        assertEquals(
            "https://example.org/search?lang=en&q=red%20fox",
            SearchUrlBuilder.resolve(SearchEngine.CUSTOM, "https://example.org/search?lang=en", "red%20fox")
        )
    }

    @Test
    fun customTemplateCannotChangeToNonWebScheme() {
        assertEquals(
            "https://www.google.com/search?q=test",
            SearchUrlBuilder.resolve(SearchEngine.CUSTOM, "javascript:alert(1)", "test")
        )
    }
}
