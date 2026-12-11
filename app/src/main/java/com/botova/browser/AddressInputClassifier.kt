package com.botova.browser

import java.net.URI

/** Result of classifying raw text entered in the address bar or home search box. */
sealed class AddressInputAction {
    object Empty : AddressInputAction()
    data class Navigate(val url: String) : AddressInputAction()
    data class Search(val query: String) : AddressInputAction()
}

/**
 * Classifies address-bar input into direct URL navigation vs. search query.
 *
 * Security & correctness guarantees:
 * - Empty or whitespace-only inputs produce [AddressInputAction.Empty] (never send a request).
 * - Dangerous/non-web schemes (javascript:, file:, content:, intent:, data:, blob:) are never
 *   executed directly from the address bar; they are routed to Search.
 * - Numeric decimals (e.g. "2.7.0", "3.14") and malformed dot strings ("foo..bar") are routed
 *   to Search instead of being misread as domains.
 */
object AddressInputClassifier {

    private val ALLOWED_ABOUT_PAGES = setOf("about:blank", "about:config", "about:support", "about:buildconfig")
    private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(:\\d{1,5})?(/.*)?$")
    private val LOCALHOST_REGEX = Regex("^localhost(:\\d{1,5})?(/.*)?$", RegexOption.IGNORE_CASE)
    private val SCHEME_PREFIX_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$")
    private val HOST_LABEL_REGEX = Regex("^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$")
    private val TLD_REGEX = Regex("^([a-zA-Z]{2,24}|xn--[a-zA-Z0-9-]{2,59})$")

    fun classify(rawInput: String): AddressInputAction {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return AddressInputAction.Empty

        // Any whitespace means it is a search query.
        if (trimmed.any { it.isWhitespace() }) {
            return AddressInputAction.Search(trimmed)
        }

        val lower = trimmed.lowercase()

        // Explicitly allow a small set of safe internal about: pages.
        if (lower in ALLOWED_ABOUT_PAGES) {
            return AddressInputAction.Navigate(lower)
        }

        // Check explicit scheme prefix (e.g. https://, http://, javascript:, file:, host:8080).
        val schemeMatch = SCHEME_PREFIX_REGEX.matchEntire(trimmed)
        if (schemeMatch != null) {
            val scheme = schemeMatch.groupValues[1].lowercase()
            val rest = schemeMatch.groupValues[2]
            when (scheme) {
                "http", "https" -> {
                    if (rest.startsWith("//") && isValidWebUri(trimmed)) {
                        return AddressInputAction.Navigate(trimmed)
                    }
                    return AddressInputAction.Search(trimmed)
                }
                // "localhost:3000" matches scheme regex with scheme="localhost" and rest="3000..."
                "localhost" -> {
                    if (LOCALHOST_REGEX.matches(trimmed)) {
                        return AddressInputAction.Navigate("http://$trimmed")
                    }
                    return AddressInputAction.Search(trimmed)
                }
                else -> {
                    // Reject javascript:, file:, content:, intent:, data:, blob:, custom schemes.
                    return AddressInputAction.Search(trimmed)
                }
            }
        }

        // Bare localhost or IPv4 (e.g., localhost, 127.0.0.1:8080, 192.168.1.1/admin)
        if (LOCALHOST_REGEX.matches(trimmed)) {
            return AddressInputAction.Navigate("http://$trimmed")
        }
        val ipMatch = IPV4_REGEX.matchEntire(trimmed)
        if (ipMatch != null) {
            val octets = (1..4).mapNotNull { ipMatch.groupValues[it].toIntOrNull() }
            if (octets.size == 4 && octets.all { it in 0..255 }) {
                return AddressInputAction.Navigate("http://$trimmed")
            }
            return AddressInputAction.Search(trimmed)
        }

        // Bare domain name with optional port/path/query/fragment (e.g., example.com/path?a=1).
        if (looksLikeDomainUrl(trimmed)) {
            return AddressInputAction.Navigate("https://$trimmed")
        }

        return AddressInputAction.Search(trimmed)
    }

    private fun looksLikeDomainUrl(input: String): Boolean {
        if (!input.contains('.')) return false
        if (input.startsWith('.') || input.endsWith('.') || input.contains("..")) return false
        // Exclude email addresses (user@example.com) from direct navigation.
        val authorityEnd = input.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) input.length else it }
        val authority = input.substring(0, authorityEnd)
        if (authority.contains('@')) return false

        val hostPart = authority.substringBefore(':')
        if (hostPart.length > 253) return false
        val portPart = if (authority.contains(':')) authority.substringAfter(':') else null
        if (portPart != null) {
            val port = portPart.toIntOrNull() ?: return false
            if (port !in 1..65535) return false
        }

        val labels = hostPart.split('.')
        if (labels.size < 2) return false
        val tld = labels.last()
        if (!TLD_REGEX.matches(tld)) return false
        if (labels.dropLast(1).any { !HOST_LABEL_REGEX.matches(it) }) return false

        return isValidWebUri("https://$input")
    }

    private fun isValidWebUri(candidate: String): Boolean = try {
        val uri = URI(candidate)
        (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
            !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }
}
