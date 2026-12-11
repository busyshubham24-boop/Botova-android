package com.botova.browser

import java.net.URI

/**
 * Typed metadata for a search provider.
 *
 * Capability flags ([supportsSuggestions], [supportsSafeSearch]) strictly reflect
 * verified provider behavior — unsupported parameters are never inferred.
 */
data class SearchProvider(
    val id: String,
    val displayName: String,
    val description: String,
    val queryTemplate: String,
    val suggestionEndpoint: String? = null,
    val safeSearchParam: Pair<String, String>? = null,
    val isBuiltIn: Boolean = true,
    val isCustom: Boolean = false
) {
    val supportsSuggestions: Boolean get() = !suggestionEndpoint.isNullOrBlank()
    val supportsSafeSearch: Boolean get() = safeSearchParam != null
}

/** Validation outcome for a custom search provider definition. */
sealed class SearchTemplateValidation {
    data class Valid(val normalizedTemplate: String, val previewUrl: String) : SearchTemplateValidation()
    data class Invalid(val reason: String) : SearchTemplateValidation()
}

/**
 * Single source of truth for built-in and custom search providers.
 * Pure Kotlin (no Android framework dependencies) for full JVM testability.
 */
object SearchProviderRegistry {

    const val DEFAULT_PROVIDER_ID = "google"
    const val PREVIEW_TEST_QUERY = "botova privacy + café"

    val BUILT_IN_PROVIDERS: List<SearchProvider> = listOf(
        SearchProvider(
            id = SearchEngine.GOOGLE.id,
            displayName = "Google",
            description = "Broad web index with fast results",
            queryTemplate = "https://www.google.com/search?q={searchTerms}",
            suggestionEndpoint = "https://suggestqueries.google.com/complete/search?client=firefox&q={searchTerms}",
            safeSearchParam = "safe" to "active"
        ),
        SearchProvider(
            id = SearchEngine.DUCKDUCKGO.id,
            displayName = "DuckDuckGo",
            description = "Privacy-focused search with no user profiling",
            queryTemplate = "https://duckduckgo.com/?q={searchTerms}",
            suggestionEndpoint = "https://duckduckgo.com/ac/?q={searchTerms}&type=list",
            safeSearchParam = "kp" to "1"
        ),
        SearchProvider(
            id = SearchEngine.BRAVE.id,
            displayName = "Brave",
            description = "Independent privacy-preserving web index",
            queryTemplate = "https://search.brave.com/search?q={searchTerms}",
            suggestionEndpoint = "https://search.brave.com/api/suggest?q={searchTerms}",
            safeSearchParam = null
        ),
        SearchProvider(
            id = SearchEngine.STARTPAGE.id,
            displayName = "Startpage",
            description = "Private proxy for Google search results",
            queryTemplate = "https://www.startpage.com/sp/search?query={searchTerms}",
            suggestionEndpoint = null,
            safeSearchParam = null
        ),
        SearchProvider(
            id = SearchEngine.BING.id,
            displayName = "Bing",
            description = "Microsoft web search with SafeSearch support",
            queryTemplate = "https://www.bing.com/search?q={searchTerms}",
            suggestionEndpoint = "https://api.bing.com/osjson.aspx?query={searchTerms}",
            safeSearchParam = "adlt" to "strict"
        ),
        SearchProvider(
            id = SearchEngine.ECOSIA.id,
            displayName = "Ecosia",
            description = "Search engine funding reforestation projects",
            queryTemplate = "https://www.ecosia.org/search?q={searchTerms}",
            suggestionEndpoint = "https://ac.ecosia.org/autocomplete?q={searchTerms}&type=list",
            safeSearchParam = null
        ),
        SearchProvider(
            id = SearchEngine.QWANT.id,
            displayName = "Qwant",
            description = "European privacy-oriented search engine",
            queryTemplate = "https://www.qwant.com/?q={searchTerms}",
            suggestionEndpoint = "https://api.qwant.com/v3/suggest?q={searchTerms}",
            safeSearchParam = null
        ),
        SearchProvider(
            id = SearchEngine.KAGI.id,
            displayName = "Kagi",
            description = "Ad-free subscription search engine (account required)",
            queryTemplate = "https://kagi.com/search?q={searchTerms}",
            suggestionEndpoint = null,
            safeSearchParam = null
        ),
        SearchProvider(
            id = SearchEngine.MOJEEK.id,
            displayName = "Mojeek",
            description = "Independent crawler-based search engine",
            queryTemplate = "https://www.mojeek.com/search?q={searchTerms}",
            suggestionEndpoint = null,
            safeSearchParam = "safe" to "1"
        ),
        SearchProvider(
            id = SearchEngine.YAHOO.id,
            displayName = "Yahoo",
            description = "Web search powered by Yahoo Search",
            queryTemplate = "https://search.yahoo.com/search?p={searchTerms}",
            suggestionEndpoint = "https://search.yahoo.com/sugg/gossip/gossip-us-ura/?output=fxjson&command={searchTerms}",
            safeSearchParam = null
        )
    )

    private val builtInById: Map<String, SearchProvider> = BUILT_IN_PROVIDERS.associateBy { it.id }

    fun builtInById(id: String?): SearchProvider? = id?.let { builtInById[it] }

    fun defaultProvider(): SearchProvider = builtInById.getValue(DEFAULT_PROVIDER_ID)

    fun allProviders(
        customProviders: List<SearchProvider> = emptyList(),
        disabledBuiltInIds: Set<String> = emptySet(),
        includeDisabled: Boolean = false
    ): List<SearchProvider> {
        val builtIns = if (includeDisabled) {
            BUILT_IN_PROVIDERS
        } else {
            BUILT_IN_PROVIDERS.filter { it.id !in disabledBuiltInIds }
        }
        val validCustoms = customProviders.filter { isValidHttpsTemplate(it.queryTemplate) }
        val combined = builtIns + validCustoms
        return if (combined.isEmpty()) listOf(defaultProvider()) else combined
    }

    fun resolveActive(
        activeId: String?,
        customProviders: List<SearchProvider> = emptyList(),
        disabledBuiltInIds: Set<String> = emptySet()
    ): SearchProvider {
        val enabled = allProviders(customProviders, disabledBuiltInIds, includeDisabled = false)
        if (!activeId.isNullOrBlank()) {
            enabled.firstOrNull { it.id == activeId }?.let { return it }
            // If legacy "custom" was selected, pick the first saved custom provider if available.
            if (activeId == SearchEngine.CUSTOM.id) {
                customProviders.firstOrNull { isValidHttpsTemplate(it.queryTemplate) }?.let { return it }
            }
        }
        return enabled.firstOrNull { it.id == DEFAULT_PROVIDER_ID } ?: enabled.first()
    }

    /**
     * Validates a custom search template for HTTPS-only safety, valid host, and preview generation.
     */
    fun validateCustomTemplate(
        rawTemplate: String,
        testQuery: String = PREVIEW_TEST_QUERY
    ): SearchTemplateValidation {
        val trimmed = rawTemplate.trim()
        if (trimmed.isEmpty()) {
            return SearchTemplateValidation.Invalid("Enter an HTTPS search URL template.")
        }
        if (trimmed.any { it.isWhitespace() }) {
            return SearchTemplateValidation.Invalid("Search URL template cannot contain spaces.")
        }

        val probeUrl = SearchUrlBuilder.applyTemplate(trimmed, "probe")
            ?: return SearchTemplateValidation.Invalid("Invalid URL format.")

        val uri = try {
            URI(probeUrl)
        } catch (_: Exception) {
            return SearchTemplateValidation.Invalid("Malformed search URL template.")
        }

        val scheme = uri.scheme?.lowercase() ?: ""
        if (scheme != "https") {
            return SearchTemplateValidation.Invalid(
                if (scheme.isEmpty()) "URL must start with https://"
                else "Only https:// search providers are allowed (found $scheme:)."
            )
        }
        val host = uri.host
        if (host.isNullOrBlank() || !host.contains('.')) {
            return SearchTemplateValidation.Invalid("Search URL must include a valid domain host.")
        }
        if (!uri.userInfo.isNullOrEmpty()) {
            return SearchTemplateValidation.Invalid("Search URL cannot include embedded credentials.")
        }

        val preview = SearchUrlBuilder.buildSearchUrl(
            template = trimmed,
            rawQuery = testQuery.ifBlank { PREVIEW_TEST_QUERY },
            safeSearchParam = null
        ) ?: return SearchTemplateValidation.Invalid("Could not build a valid preview URL.")

        return SearchTemplateValidation.Valid(
            normalizedTemplate = trimmed,
            previewUrl = preview
        )
    }

    fun isValidHttpsTemplate(template: String): Boolean =
        validateCustomTemplate(template) is SearchTemplateValidation.Valid

    fun newCustomProvider(
        name: String,
        template: String,
        description: String = "",
        existingId: String? = null
    ): SearchProvider? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return null
        val validated = validateCustomTemplate(template) as? SearchTemplateValidation.Valid ?: return null
        val slug = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "engine" }
        val id = existingId?.takeIf { it.startsWith("custom_") }
            ?: "custom_${slug}_${System.currentTimeMillis() and 0xFFFF}"
        val desc = description.trim().ifEmpty {
            val host = try { URI(validated.previewUrl).host } catch (_: Exception) { null }
            if (!host.isNullOrBlank()) "Custom HTTPS search on $host" else "Custom HTTPS search provider"
        }
        return SearchProvider(
            id = id,
            displayName = cleanName,
            description = desc,
            queryTemplate = validated.normalizedTemplate,
            suggestionEndpoint = null,
            safeSearchParam = null,
            isBuiltIn = false,
            isCustom = true
        )
    }

    /**
     * Compact, dependency-free serialization for custom providers (escaped TSV per line).
     * Avoids Android-only org.json runtime dependency so persistence round-trips are JVM-testable.
     */
    fun serializeCustomProviders(providers: List<SearchProvider>): String {
        if (providers.isEmpty()) return ""
        return providers.filter { it.isCustom && isValidHttpsTemplate(it.queryTemplate) }
            .joinToString("\n") { p ->
                listOf(p.id, p.displayName, p.description, p.queryTemplate)
                    .joinToString("\t") { escapeField(it) }
            }
    }

    fun deserializeCustomProviders(raw: String?): List<SearchProvider> {
        if (raw.isNullOrBlank()) return emptyList()
        val seenIds = linkedSetOf<String>()
        val result = mutableListOf<SearchProvider>()
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val parts = line.split('\t')
            if (parts.size < 4) return@forEach
            val id = unescapeField(parts[0]).trim()
            val name = unescapeField(parts[1]).trim()
            val desc = unescapeField(parts[2]).trim()
            val template = unescapeField(parts[3]).trim()
            if (id.isEmpty() || name.isEmpty() || !seenIds.add(id)) return@forEach
            if (!isValidHttpsTemplate(template)) return@forEach
            result.add(
                SearchProvider(
                    id = id,
                    displayName = name,
                    description = desc.ifEmpty { "Custom HTTPS search provider" },
                    queryTemplate = template,
                    suggestionEndpoint = null,
                    safeSearchParam = null,
                    isBuiltIn = false,
                    isCustom = true
                )
            )
        }
        return result
    }

    private fun escapeField(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\t", "\\t")
        .replace("\n", "\\n")
        .replace("\r", "")

    private fun unescapeField(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    '\\' -> sb.append('\\')
                    else -> sb.append(value[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
