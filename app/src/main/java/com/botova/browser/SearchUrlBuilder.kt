package com.botova.browser

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Hardened search URL and query encoder.
 *
 * Guarantees:
 * - UTF-8 encodes raw search terms exactly once (no double-encoding, percent signs preserved safely).
 * - Enforces HTTPS-only for all remote search providers with a secure fallback.
 * - Rejects empty/whitespace-only queries and caps oversized queries cleanly.
 * - Applies provider SafeSearch parameters strictly from verified provider metadata.
 */
internal object SearchUrlBuilder {

    const val FALLBACK_TEMPLATE = "https://www.google.com/search?q={searchTerms}"
    const val MAX_RAW_QUERY_LENGTH = 2048

    /**
     * Normalizes whitespace and UTF-8 percent-encodes [rawQuery] exactly once.
     * Spaces encode to `%20`, `+` to `%2B`, `%` to `%25`, and all non-ASCII scripts / emoji to UTF-8 bytes.
     * Returns `null` for empty or whitespace-only queries.
     */
    fun encodeQuery(rawQuery: String): String? {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return null
        val bounded = if (trimmed.length > MAX_RAW_QUERY_LENGTH) {
            trimmed.substring(0, MAX_RAW_QUERY_LENGTH)
        } else {
            trimmed
        }
        return URLEncoder.encode(bounded, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
    }

    /**
     * Builds a final HTTPS search URL for [provider] and [rawQuery].
     * Returns `null` if [rawQuery] is empty/whitespace.
     */
    fun buildUrl(
        provider: SearchProvider,
        rawQuery: String,
        enforceSafeSearch: Boolean = false
    ): String? {
        val safeParam = if (enforceSafeSearch) provider.safeSearchParam else null
        return buildSearchUrl(provider.queryTemplate, rawQuery, safeParam)
    }

    /**
     * Builds a final HTTPS search URL from a raw [template] and [rawQuery].
     * Falls back to [FALLBACK_TEMPLATE] if [template] is non-HTTPS or malformed.
     */
    fun buildSearchUrl(
        template: String,
        rawQuery: String,
        safeSearchParam: Pair<String, String>? = null
    ): String? {
        val encoded = encodeQuery(rawQuery) ?: return null
        val trimmedTemplate = template.trim().ifBlank { FALLBACK_TEMPLATE }
        val candidate = applyTemplate(trimmedTemplate, encoded)
        val baseUrl = if (candidate != null && isHttpsUrl(candidate)) {
            candidate
        } else {
            applyTemplate(FALLBACK_TEMPLATE, encoded)!!
        }
        return if (safeSearchParam != null) {
            appendQueryParamIfMissing(baseUrl, safeSearchParam.first, safeSearchParam.second)
        } else {
            baseUrl
        }
    }

    /**
     * Compatibility entry point accepting a pre-encoded query string.
     * Strictly enforces HTTPS-only remote providers with a secure fallback.
     */
    fun resolve(engine: SearchEngine, customTemplate: String, encodedQuery: String): String {
        val cleanEncoded = encodedQuery.trim()
        val template = if (engine == SearchEngine.CUSTOM) {
            customTemplate.trim().ifBlank { FALLBACK_TEMPLATE }
        } else {
            SearchProviderRegistry.builtInById(engine.id)?.queryTemplate ?: engine.queryUrl
        }
        val candidate = applyTemplate(template, cleanEncoded)
        return if (candidate != null && isHttpsUrl(candidate)) {
            candidate
        } else {
            applyTemplate(FALLBACK_TEMPLATE, cleanEncoded)!!
        }
    }

    internal fun applyTemplate(template: String, encodedQuery: String): String? {
        val trimmed = template.trim()
        if (trimmed.isEmpty()) return null
        return when {
            trimmed.contains("{searchTerms}") -> trimmed.replace("{searchTerms}", encodedQuery)
            trimmed.contains("%s") -> trimmed.replace("%s", encodedQuery)
            else -> appendQuery(trimmed, encodedQuery)
        }
    }

    private fun appendQuery(template: String, encodedQuery: String): String {
        val fragmentIndex = template.indexOf('#')
        val beforeFragment = if (fragmentIndex >= 0) template.substring(0, fragmentIndex) else template
        val fragment = if (fragmentIndex >= 0) template.substring(fragmentIndex) else ""
        val suffix = when {
            beforeFragment.endsWith("?") || beforeFragment.endsWith("&") || beforeFragment.endsWith("=") -> ""
            beforeFragment.contains('?') -> "&q="
            else -> "?q="
        }
        return beforeFragment + suffix + encodedQuery + fragment
    }

    internal fun appendQueryParamIfMissing(url: String, key: String, value: String): String {
        val fragmentIndex = url.indexOf('#')
        val beforeFragment = if (fragmentIndex >= 0) url.substring(0, fragmentIndex) else url
        val fragment = if (fragmentIndex >= 0) url.substring(fragmentIndex) else ""
        val queryPart = beforeFragment.substringAfter('?', "")
        val hasParam = queryPart.split('&').any { param ->
            param.substringBefore('=').equals(key, ignoreCase = true)
        }
        if (hasParam) return url
        val sep = if (beforeFragment.contains('?')) {
            if (beforeFragment.endsWith('?') || beforeFragment.endsWith('&')) "" else "&"
        } else {
            "?"
        }
        val encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8.name())
        val encodedVal = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
        return "$beforeFragment$sep$encodedKey=$encodedVal$fragment"
    }

    internal fun isHttpsUrl(value: String): Boolean = try {
        val uri = URI(value)
        uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo.isNullOrEmpty()
    } catch (_: Exception) {
        false
    }
}
