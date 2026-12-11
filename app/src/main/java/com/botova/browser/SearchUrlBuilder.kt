package com.botova.browser

import java.net.URI

/** Builds search navigation URLs without allowing custom search templates to change schemes. */
internal object SearchUrlBuilder {
    private const val FALLBACK = "https://www.google.com/search?q="

    fun resolve(engine: SearchEngine, customTemplate: String, encodedQuery: String): String {
        val template = if (engine == SearchEngine.CUSTOM) {
            customTemplate.trim().ifBlank { FALLBACK }
        } else {
            engine.queryUrl
        }
        val candidate = when {
            template.contains("%s") -> template.replace("%s", encodedQuery)
            template.contains("{searchTerms}") -> template.replace("{searchTerms}", encodedQuery)
            else -> appendQuery(template, encodedQuery)
        }
        return if (isHttpUrl(candidate)) candidate else FALLBACK + encodedQuery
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

    private fun isHttpUrl(value: String): Boolean = try {
        val uri = URI(value)
        (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
            !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }
}
