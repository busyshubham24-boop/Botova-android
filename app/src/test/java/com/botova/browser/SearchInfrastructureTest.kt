package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchInfrastructureTest {

    @Test
    fun addressClassifierDistinguishesUrlsFromSearchQueries() {
        assertEquals(AddressInputAction.Empty, AddressInputClassifier.classify(""))
        assertEquals(AddressInputAction.Empty, AddressInputClassifier.classify("   \n\t "))

        assertEquals(
            AddressInputAction.Navigate("https://example.com/path?a=1#top"),
            AddressInputClassifier.classify("https://example.com/path?a=1#top")
        )
        assertEquals(
            AddressInputAction.Navigate("http://localhost:3000/app"),
            AddressInputClassifier.classify("localhost:3000/app")
        )
        assertEquals(
            AddressInputAction.Navigate("http://127.0.0.1:8080"),
            AddressInputClassifier.classify("127.0.0.1:8080")
        )
        assertEquals(
            AddressInputAction.Navigate("https://mozilla.org"),
            AddressInputClassifier.classify("mozilla.org")
        )
        assertEquals(
            AddressInputAction.Navigate("about:blank"),
            AddressInputClassifier.classify("about:blank")
        )

        // Dangerous schemes and non-domain dot strings must route to Search, never direct Navigate.
        val mustBeSearch = listOf(
            "javascript:alert(1)",
            "file:///etc/passwd",
            "content://com.android.contacts/data",
            "intent://example#Intent;end",
            "data:text/html,hi",
            "2.7.0",
            "3.14",
            "foo..bar",
            "user@example.com",
            "botova browser android"
        )
        mustBeSearch.forEach { input ->
            assertEquals(
                "Expected Search for '$input'",
                AddressInputAction.Search(input),
                AddressInputClassifier.classify(input)
            )
        }
    }

    @Test
    fun customTemplateValidationEnforcesHttpsAndBuildsPreview() {
        val ok = SearchProviderRegistry.validateCustomTemplate(
            "https://en.wikipedia.org/w/index.php?search={searchTerms}",
            "red fox + café"
        )
        assertTrue(ok is SearchTemplateValidation.Valid)
        val valid = ok as SearchTemplateValidation.Valid
        assertEquals(
            "https://en.wikipedia.org/w/index.php?search=red%20fox%20%2B%20caf%C3%A9",
            valid.previewUrl
        )

        assertTrue(SearchProviderRegistry.validateCustomTemplate("http://insecure.org/?q=%s") is SearchTemplateValidation.Invalid)
        assertTrue(SearchProviderRegistry.validateCustomTemplate("javascript:alert(%s)") is SearchTemplateValidation.Invalid)
        assertTrue(SearchProviderRegistry.validateCustomTemplate("https://localhost/?q=%s") is SearchTemplateValidation.Invalid)
        assertTrue(SearchProviderRegistry.validateCustomTemplate("https://user:pass@example.org/?q=%s") is SearchTemplateValidation.Invalid)
    }

    @Test
    fun customProviderSerializationRoundTripsAndFiltersInvalid() {
        val p1 = SearchProviderRegistry.newCustomProvider(
            name = "Wikipedia",
            template = "https://en.wikipedia.org/w/index.php?search={searchTerms}",
            existingId = "custom_wiki"
        )!!
        val p2 = SearchProviderRegistry.newCustomProvider(
            name = "SearXNG",
            template = "https://searx.be/search?q=%s",
            existingId = "custom_searx"
        )!!
        val serialized = SearchProviderRegistry.serializeCustomProviders(listOf(p1, p2))
        val restored = SearchProviderRegistry.deserializeCustomProviders(serialized)
        assertEquals(2, restored.size)
        assertEquals("custom_wiki", restored[0].id)
        assertEquals("Wikipedia", restored[0].displayName)
        assertEquals("https://en.wikipedia.org/w/index.php?search={searchTerms}", restored[0].queryTemplate)
        assertEquals("custom_searx", restored[1].id)

        // Malicious http/javascript rows injected into persisted string must be ignored.
        val tainted = "custom_bad\tBad\tDesc\tjavascript:alert(%s)\n$serialized"
        val clean = SearchProviderRegistry.deserializeCustomProviders(tainted)
        assertEquals(2, clean.size)
        assertFalse(clean.any { it.id == "custom_bad" })
    }

    @Test
    fun suggestionParserHandlesOpenSearchAndQwantFormats() {
        val openSearchJson = """["botova",["botova browser","botova android","caf\u00e9","botova browser","item4","item5","item6"]]"""
        val parsed = SearchSuggestionParser.parse(openSearchJson, maxResults = 5)
        assertEquals(listOf("botova browser", "botova android", "café", "item4", "item5"), parsed)

        val qwantJson = """{"status":"success","data":{"items":[{"value":"kotlin coroutines"},{"value":"kotlin multiplatform"}]}}"""
        val qwantParsed = SearchSuggestionParser.parse(qwantJson, maxResults = 5)
        assertEquals(listOf("kotlin coroutines", "kotlin multiplatform"), qwantParsed)

        assertEquals(emptyList<String>(), SearchSuggestionParser.parse(""))
        assertEquals(emptyList<String>(), SearchSuggestionParser.parse("<html>error</html>"))
    }

    @Test
    fun suggestionPolicyRespectsOptInPrivateModeAndDirectUrls() {
        val ddg = SearchProviderRegistry.builtInById("ddg")!!
        val startpage = SearchProviderRegistry.builtInById("startpage")!!

        // Local-only (off) -> never sends partial queries.
        assertNull(SearchSuggestionPolicy.buildRequestUrl(ddg, "weather", suggestionsEnabled = false, isPrivateContext = false))
        // Private mode -> never sends partial queries even when suggestions are enabled.
        assertNull(SearchSuggestionPolicy.buildRequestUrl(ddg, "weather", suggestionsEnabled = true, isPrivateContext = true))
        // Provider without suggestion endpoint -> null.
        assertNull(SearchSuggestionPolicy.buildRequestUrl(startpage, "weather", suggestionsEnabled = true, isPrivateContext = false))
        // Too short (< 2 chars) -> null.
        assertNull(SearchSuggestionPolicy.buildRequestUrl(ddg, "w", suggestionsEnabled = true, isPrivateContext = false))
        // Direct URL -> never leaked to suggestion service.
        assertNull(SearchSuggestionPolicy.buildRequestUrl(ddg, "https://bank.example.com", suggestionsEnabled = true, isPrivateContext = false))
        assertNull(SearchSuggestionPolicy.buildRequestUrl(ddg, "example.com", suggestionsEnabled = true, isPrivateContext = false))

        // Valid opt-in non-private search query -> HTTPS suggestion URL.
        val url = SearchSuggestionPolicy.buildRequestUrl(ddg, "open source", suggestionsEnabled = true, isPrivateContext = false)
        assertNotNull(url)
        assertEquals("https://duckduckgo.com/ac/?q=open%20source&type=list", url)
    }
}
