package com.botova.browser

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchUrlBuilderTest {

    @Test
    fun everyBuiltInProviderUsesExpectedHttpsEndpoint() {
        val expectedPrefixes = mapOf(
            "google" to "https://www.google.com/search?q=",
            "ddg" to "https://duckduckgo.com/?q=",
            "brave" to "https://search.brave.com/search?q=",
            "startpage" to "https://www.startpage.com/sp/search?query=",
            "bing" to "https://www.bing.com/search?q=",
            "ecosia" to "https://www.ecosia.org/search?q=",
            "qwant" to "https://www.qwant.com/?q=",
            "kagi" to "https://kagi.com/search?q=",
            "mojeek" to "https://www.mojeek.com/search?q=",
            "yahoo" to "https://search.yahoo.com/search?p="
        )

        assertEquals(expectedPrefixes.size, SearchProviderRegistry.BUILT_IN_PROVIDERS.size)
        SearchProviderRegistry.BUILT_IN_PROVIDERS.forEach { provider ->
            val prefix = expectedPrefixes[provider.id]
            assertNotNull("Missing expected prefix for ${provider.id}", prefix)
            val result = SearchUrlBuilder.buildUrl(provider, "browser test")
            assertNotNull(result)
            assertEquals("${prefix}browser%20test", result)
            val uri = URI(result!!)
            assertEquals("https", uri.scheme)
            assertFalse(uri.host.isNullOrBlank())
        }
    }

    @Test
    fun customTemplateSupportsPercentSAndSearchTermsPlaceholder() {
        assertEquals(
            "https://example.org/find?q=red%20fox",
            SearchUrlBuilder.buildSearchUrl("https://example.org/find?q=%s", "red fox")
        )
        assertEquals(
            "https://example.org/find?q=red%20fox",
            SearchUrlBuilder.buildSearchUrl("https://example.org/find?q={searchTerms}", "red fox")
        )
    }

    @Test
    fun customTemplateWithoutPlaceholderGetsQueryParameterAndKeepsFragment() {
        assertEquals(
            "https://example.org/search?q=red%20fox#results",
            SearchUrlBuilder.buildSearchUrl("https://example.org/search#results", "red fox")
        )
        assertEquals(
            "https://example.org/search?lang=en&q=red%20fox",
            SearchUrlBuilder.buildSearchUrl("https://example.org/search?lang=en", "red fox")
        )
    }

    @Test
    fun rejectsNonHttpsAndDangerousSchemesWithSecureFallback() {
        val badTemplates = listOf(
            "http://example.org/search?q=%s",
            "javascript:alert(1)",
            "file:///etc/passwd?q=%s",
            "content://com.example/search?q=%s",
            "intent://scan/#Intent;end",
            "data:text/html,<h1>%s</h1>",
            "https://user:pass@example.org/search?q=%s",
            "not a valid uri at all"
        )
        badTemplates.forEach { bad ->
            assertEquals(
                "Template '$bad' must fall back to HTTPS Google",
                "https://www.google.com/search?q=test",
                SearchUrlBuilder.buildSearchUrl(bad, "test")
            )
        }
    }

    @Test
    fun encodesUnicodeCjkDevanagariArabicAndEmojiOnce() {
        val queries = listOf(
            "日本語 検索",
            "भोपाल मौसम",
            "البحث الآمن",
            "privacy 🦊🔍"
        )
        val ddg = SearchProviderRegistry.builtInById("ddg")!!
        queries.forEach { q ->
            val url = SearchUrlBuilder.buildUrl(ddg, q)
            assertNotNull(url)
            val uri = URI(url!!)
            assertEquals("https", uri.scheme)
            assertEquals("duckduckgo.com", uri.host)
            assertFalse("No raw spaces allowed in $url", url.contains(" "))
        }
    }

    @Test
    fun encodesSpecialCharactersWithoutDoubleEncoding() {
        val encoded = SearchUrlBuilder.encodeQuery("c++ 100% a/b?x&y=1 #tag")
        assertEquals(
            "c%2B%2B%20100%25%20a%2Fb%3Fx%26y%3D1%20%23tag",
            encoded
        )
        // A literal "%20" typed by the user must encode '%' once as '%25' (not treated as pre-encoded).
        assertEquals("literal%2520pct", SearchUrlBuilder.encodeQuery("literal%20pct"))
    }

    @Test
    fun emptyOrWhitespaceQueryReturnsNullAndOversizedQueryIsBounded() {
        val google = SearchProviderRegistry.defaultProvider()
        assertNull(SearchUrlBuilder.buildUrl(google, ""))
        assertNull(SearchUrlBuilder.buildUrl(google, "   \t\n  "))

        val huge = "a".repeat(SearchUrlBuilder.MAX_RAW_QUERY_LENGTH + 500)
        val encoded = SearchUrlBuilder.encodeQuery(huge)
        assertNotNull(encoded)
        assertEquals(SearchUrlBuilder.MAX_RAW_QUERY_LENGTH, encoded!!.length)
    }

    @Test
    fun safeSearchOnlyAppliedToVerifiedProviders() {
        val google = SearchProviderRegistry.builtInById("google")!!
        val ddg = SearchProviderRegistry.builtInById("ddg")!!
        val brave = SearchProviderRegistry.builtInById("brave")!!
        val startpage = SearchProviderRegistry.builtInById("startpage")!!

        // All built-in search providers have SafeSearch turned off by default (Issue #21).
        assertEquals(
            "https://www.google.com/search?q=cats",
            SearchUrlBuilder.buildUrl(google, "cats", enforceSafeSearch = true)
        )
        assertEquals(
            "https://duckduckgo.com/?q=cats",
            SearchUrlBuilder.buildUrl(ddg, "cats", enforceSafeSearch = true)
        )
        // Brave and Startpage have no verified URL SafeSearch parameter — URL must remain unmodified.
        assertEquals(
            "https://search.brave.com/search?q=cats",
            SearchUrlBuilder.buildUrl(brave, "cats", enforceSafeSearch = true)
        )
        assertEquals(
            "https://www.startpage.com/sp/search?query=cats",
            SearchUrlBuilder.buildUrl(startpage, "cats", enforceSafeSearch = true)
        )
    }
}
