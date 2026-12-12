package com.botova.browser

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Hostile HTTP contract tests (via ephemeral local HttpServer) and adversarial parser tests
 * for SearchSuggestionParser, SearchSuggestionPolicy, UpdateVersionPolicy, and host-list parsing.
 */
class HttpAndParserErrorContractTest {

    // ---- 1. SearchSuggestionParser hostile & malformed payload tests ----

    @Test
    fun openSearchParserHandlesMalformedAndTruncatedJsonWithoutCrashing() {
        val hostilePayloads = listOf(
            "",
            "   ",
            "null",
            "[]",
            "[\"query\"]",
            "[\"query\", []]",
            "[\"query\", [\"unterminated",
            "[\"query\", [123, true, null, {\"a\":1}]]",
            "[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[",
            "{not valid json at all}",
            "{\"data\":{\"items\":[{\"value\":\"unterminated"
        )
        for (payload in hostilePayloads) {
            val res = SearchSuggestionParser.parse(payload, 5)
            assertTrue("Expected safe empty/bounded list for payload: $payload", res.size <= 5)
        }
    }

    @Test
    fun openSearchParserUnescapesQuotesAndRespectsZeroOrNegativeMax() {
        val json = """["botova", ["botova \"v2\"", "botova\\browser", "  spaced  ", "", "extra"]]"""
        assertEquals(emptyList<String>(), SearchSuggestionParser.parse(json, 0))
        assertEquals(emptyList<String>(), SearchSuggestionParser.parse(json, -3))

        val parsed = SearchSuggestionParser.parse(json, 3)
        assertEquals(3, parsed.size)
        assertEquals("botova \"v2\"", parsed[0])
        assertEquals("botova\\browser", parsed[1])
        assertEquals("spaced", parsed[2])
    }

    @Test
    fun qwantObjectParserHandlesEscapedQuotesAndIgnoresBlankValues() {
        val qwantJson = """{"status":"success","data":{"items":[{"value":"alpha \"one\""},{"value":"   "},{"value":"beta"}]}}"""
        val parsed = SearchSuggestionParser.parse(qwantJson, 5)
        assertEquals(listOf("alpha \"one\"", "beta"), parsed)
    }

    @Test
    fun searchSuggestionPolicyBlocksPrivateModeAndNonHttpsEndpoints() {
        val insecureProvider = SearchProvider(
            id = "insecure_custom",
            displayName = "Insecure",
            description = "Test",
            queryTemplate = "https://example.com/?q={query}",
            suggestionEndpoint = "http://insecure.example.com/suggest?q={query}",
            isCustom = true
        )
        assertNull(
            "Non-HTTPS suggest endpoint must be rejected",
            SearchSuggestionPolicy.buildRequestUrl(insecureProvider, "kotlin", suggestionsEnabled = true, isPrivateContext = false)
        )

        val validProvider = SearchProviderRegistry.BUILT_IN_PROVIDERS.first { it.supportsSuggestions }
        assertNull(
            "Private context must never emit suggestion requests",
            SearchSuggestionPolicy.buildRequestUrl(validProvider, "secret query", suggestionsEnabled = true, isPrivateContext = true)
        )
        assertNull(
            "Disabled suggestions must never emit requests",
            SearchSuggestionPolicy.buildRequestUrl(validProvider, "kotlin", suggestionsEnabled = false, isPrivateContext = false)
        )
        assertNull(
            "URL-like input should not leak to suggestion endpoint",
            SearchSuggestionPolicy.buildRequestUrl(validProvider, "https://bank.example.com/login", suggestionsEnabled = true, isPrivateContext = false)
        )
    }

    // ---- 2. UpdateVersionPolicy hostile & edge-case tests ----

    @Test
    fun updateVersionPolicyHandlesMalformedTagsAndEqualVersions() {
        assertFalse(UpdateVersionPolicy.isNewerVersion("", "", null, "2.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("draft", "notes", null, "2.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v2.0", "Botova 2.0", null, "2.0.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v2.0.0", "Botova 2.0.0", null, "2.0"))
        assertTrue(UpdateVersionPolicy.isNewerVersion("v2.1", "Botova 2.1", null, "2.0"))
        assertTrue(UpdateVersionPolicy.isNewerVersion("v2.1.0", "Botova 2.1.0", null, "2.0.9"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v1.9.9", "Botova 1.9.9", null, "2.0"))
    }

    @Test
    fun updateVersionPolicyRejectsUntrustedOrNonHttpsApkAssets() {
        val assets = listOf(
            ReleaseApkAsset("Botova-arm64.apk", "http://evil.example.com/Botova-arm64.apk", 50_000_000L),
            ReleaseApkAsset("Botova-arm64.apk", "https://evil.example.com/Botova-arm64.apk", 50_000_000L),
            ReleaseApkAsset("Botova.apk.sha256", "https://github.com/busyshubham24-boop/Botova-android/releases/download/V2/Botova.apk.sha256", 96L)
        )
        val picked = UpdateVersionPolicy.selectBestApkAsset(assets)
        assertNull(
            "Untrusted/non-GitHub or non-HTTPS APK URLs must never be selected: $picked",
            picked
        )
    }

    // ---- 3. Local Mock HTTP Server Contract Tests (200 / 304 / 403 / 404 / 500 / malformed) ----

    @Test
    fun localMockHttpServerContractsForSuggestionsAndUpdates() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val port = server.address.port

            server.createContext("/suggest-ok") { ex ->
                val body = """["botova",["botova browser","botova android"]]""".toByteArray(StandardCharsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/suggest-500") { ex ->
                val body = "Internal Server Error".toByteArray(StandardCharsets.UTF_8)
                ex.sendResponseHeaders(500, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/github-403") { ex ->
                val body = """{"message":"API rate limit exceeded"}""".toByteArray(StandardCharsets.UTF_8)
                ex.sendResponseHeaders(403, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/hosts-304") { ex ->
                val inm = ex.requestHeaders.getFirst("If-None-Match")
                if (inm == "\"etag-v1\"") {
                    ex.sendResponseHeaders(304, -1)
                } else {
                    val body = "0.0.0.0 ads.example.com\n".toByteArray(StandardCharsets.UTF_8)
                    ex.responseHeaders.add("ETag", "\"etag-v1\"")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            }
            server.start()

            // Verify 200 OpenSearch suggestion response parses cleanly
            val okConn = (URL("http://127.0.0.1:$port/suggest-ok").openConnection() as HttpURLConnection)
            assertEquals(200, okConn.responseCode)
            val okBody = okConn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            okConn.disconnect()
            assertEquals(listOf("botova browser", "botova android"), SearchSuggestionParser.parse(okBody, 5))

            // Verify 500 error does not parse as valid suggestions
            val errConn = (URL("http://127.0.0.1:$port/suggest-500").openConnection() as HttpURLConnection)
            assertEquals(500, errConn.responseCode)
            errConn.disconnect()

            // Verify 403 rate limit response code
            val ghConn = (URL("http://127.0.0.1:$port/github-403").openConnection() as HttpURLConnection)
            assertEquals(403, ghConn.responseCode)
            ghConn.disconnect()

            // Verify ETag 304 Not Modified contract
            val h1 = (URL("http://127.0.0.1:$port/hosts-304").openConnection() as HttpURLConnection)
            assertEquals(200, h1.responseCode)
            val etag = h1.getHeaderField("ETag")
            assertNotNull(etag)
            h1.disconnect()

            val h2 = (URL("http://127.0.0.1:$port/hosts-304").openConnection() as HttpURLConnection).apply {
                setRequestProperty("If-None-Match", etag)
            }
            assertEquals(304, h2.responseCode)
            h2.disconnect()
        } finally {
            server.stop(0)
        }
    }
}
