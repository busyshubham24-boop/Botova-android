package com.botova.browser

import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure-Kotlin parser for OpenSearch JSON (`["query", ["s1", "s2", ...]]`) and
 * Qwant v3 suggest JSON (`{"data":{"items":[{"value":"..."}]}}`).
 * Zero Android framework dependencies for fast JVM unit testing.
 */
internal object SearchSuggestionParser {

    const val DEFAULT_MAX_RESULTS = 5

    fun parse(body: String, maxResults: Int = DEFAULT_MAX_RESULTS): List<String> {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || maxResults <= 0) return emptyList()
        return when {
            trimmed.startsWith("[") -> parseOpenSearchArray(trimmed, maxResults)
            trimmed.startsWith("{") -> parseObjectSuggestions(trimmed, maxResults)
            else -> emptyList()
        }
    }

    /** Parses OpenSearch JSON array `["query", ["item1", "item2", ...], ...]`. */
    private fun parseOpenSearchArray(json: String, maxResults: Int): List<String> {
        var depth = 0
        var inString = false
        var escaped = false
        var topLevelCommaCount = 0
        var secondElemStart = -1

        for (i in json.indices) {
            val c = json[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '[', '{' -> {
                    depth++
                    if (depth == 2 && topLevelCommaCount == 1 && c == '[' && secondElemStart < 0) {
                        secondElemStart = i
                        break
                    }
                }
                ']', '}' -> depth--
                ',' -> if (depth == 1) topLevelCommaCount++
            }
        }
        if (secondElemStart < 0) return emptyList()
        return extractStringsFromArray(json, secondElemStart, maxResults)
    }

    /** Parses Qwant-style JSON object containing `"value":"..."` items inside `"items":[...]`. */
    private fun parseObjectSuggestions(json: String, maxResults: Int): List<String> {
        val itemsKeyIdx = json.indexOf("\"items\"")
        if (itemsKeyIdx < 0) return emptyList()
        val arrayStart = json.indexOf('[', itemsKeyIdx)
        if (arrayStart < 0) return emptyList()

        val results = linkedSetOf<String>()
        var idx = arrayStart
        while (results.size < maxResults) {
            val valueKey = json.indexOf("\"value\"", idx)
            if (valueKey < 0) break
            val colon = json.indexOf(':', valueKey + 7)
            if (colon < 0) break
            val quoteStart = json.indexOf('"', colon + 1)
            if (quoteStart < 0) break
            val parsed = readJsonString(json, quoteStart) ?: break
            val clean = parsed.first.trim()
            if (clean.isNotEmpty()) results.add(clean)
            idx = parsed.second
        }
        return results.toList()
    }

    private fun extractStringsFromArray(json: String, arrayStart: Int, maxResults: Int): List<String> {
        val results = linkedSetOf<String>()
        var i = arrayStart + 1
        while (i < json.length && results.size < maxResults) {
            val c = json[i]
            when {
                c == ']' -> break
                c == '"' -> {
                    val parsed = readJsonString(json, i) ?: break
                    val clean = parsed.first.trim()
                    if (clean.isNotEmpty()) results.add(clean)
                    i = parsed.second
                }
                else -> i++
            }
        }
        return results.toList()
    }

    private fun readJsonString(json: String, openQuoteIdx: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = openQuoteIdx + 1
        while (i < json.length) {
            val c = json[i]
            if (c == '\\' && i + 1 < json.length) {
                when (val next = json[i + 1]) {
                    '"' -> { sb.append('"'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '/' -> { sb.append('/'); i += 2 }
                    'b' -> { sb.append('\b'); i += 2 }
                    'f' -> { sb.append('\u000C'); i += 2 }
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < json.length) {
                            val code = json.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                            i += 6
                        } else {
                            i += 2
                        }
                    }
                    else -> { sb.append(next); i += 2 }
                }
            } else if (c == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(c)
                i++
            }
        }
        return null
    }
}

/**
 * Policy gate determining whether a partial address-bar query may trigger a remote suggestion fetch.
 * Pure Kotlin for JVM unit testing.
 */
internal object SearchSuggestionPolicy {
    const val MIN_QUERY_LENGTH = 2
    const val MAX_QUERY_LENGTH = 128

    fun buildRequestUrl(
        provider: SearchProvider,
        rawInput: String,
        suggestionsEnabled: Boolean,
        isPrivateContext: Boolean
    ): String? {
        if (!suggestionsEnabled || isPrivateContext) return null
        val endpoint = provider.suggestionEndpoint ?: return null
        val trimmed = rawInput.trim()
        if (trimmed.length < MIN_QUERY_LENGTH || trimmed.length > MAX_QUERY_LENGTH) return null
        // Never send direct URLs or local hostnames to a remote suggestion service.
        if (AddressInputClassifier.classify(trimmed) !is AddressInputAction.Search) return null
        val encoded = SearchUrlBuilder.encodeQuery(trimmed) ?: return null
        val url = SearchUrlBuilder.applyTemplate(endpoint, encoded) ?: return null
        return if (SearchUrlBuilder.isHttpsUrl(url)) url else null
    }
}

/**
 * Debounced, cancellable HTTPS search-suggestion client.
 * Never logs queries, cancels stale requests on new keystrokes, and isolates offline/network errors.
 */
class SearchSuggestionClient {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val generation = AtomicLong(0L)
    @Volatile
    private var activeConnection: HttpURLConnection? = null
    private var pendingRunnable: Runnable? = null

    fun requestSuggestions(
        provider: SearchProvider,
        rawInput: String,
        suggestionsEnabled: Boolean,
        isPrivateContext: Boolean,
        debounceMs: Long = 220L,
        maxResults: Int = SearchSuggestionParser.DEFAULT_MAX_RESULTS,
        onResults: (providerName: String, suggestions: List<String>) -> Unit
    ) {
        cancel()
        val requestUrl = SearchSuggestionPolicy.buildRequestUrl(
            provider = provider,
            rawInput = rawInput,
            suggestionsEnabled = suggestionsEnabled,
            isPrivateContext = isPrivateContext
        )
        if (requestUrl == null) {
            onResults(provider.displayName, emptyList())
            return
        }

        val token = generation.incrementAndGet()
        val providerName = provider.displayName
        val task = Runnable {
            executor.execute {
                if (generation.get() != token) return@execute
                val items = fetchSuggestions(requestUrl, maxResults, token)
                if (generation.get() != token) return@execute
                mainHandler.post {
                    if (generation.get() == token) {
                        onResults(providerName, items)
                    }
                }
            }
        }
        pendingRunnable = task
        mainHandler.postDelayed(task, debounceMs)
    }

    fun cancel() {
        generation.incrementAndGet()
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRunnable = null
        val conn = activeConnection
        activeConnection = null
        if (conn != null) {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    fun shutdown() {
        cancel()
        try { executor.shutdownNow() } catch (_: Exception) {}
    }

    private fun fetchSuggestions(requestUrl: String, maxResults: Int, token: Long): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
            }
            activeConnection = conn
            if (generation.get() != token) return emptyList()
            if (conn.responseCode !in 200..299) return emptyList()
            val body = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                val buf = StringBuilder()
                val chars = CharArray(2048)
                var total = 0
                while (total < 32_768) {
                    val read = reader.read(chars)
                    if (read <= 0) break
                    buf.append(chars, 0, read)
                    total += read
                }
                buf.toString()
            }
            SearchSuggestionParser.parse(body, maxResults)
        } catch (_: Exception) {
            emptyList()
        } finally {
            if (activeConnection === conn) activeConnection = null
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }
}
