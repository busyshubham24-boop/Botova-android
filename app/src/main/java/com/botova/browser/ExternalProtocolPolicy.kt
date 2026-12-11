package com.botova.browser

/**
 * Policy for handling navigation requests to non-HTTP(S) URI schemes.
 * Fails closed on dangerous/internal schemes and requires explicit user confirmation
 * before handing off to external Android apps.
 */
object ExternalProtocolPolicy {

    enum class Action {
        /** Standard browser-handled web/internal schemes. */
        ALLOW_INTERNAL,
        /** Must never be launched via external Android intents. */
        BLOCK,
        /** Safe to hand off to an external app only after explicit user confirmation. */
        CONFIRM_EXTERNAL
    }

    private val INTERNAL_SCHEMES = setOf("http", "https", "about", "blob", "data")

    private val BLOCKED_SCHEMES = setOf(
        "file",
        "content",
        "javascript",
        "vbscript",
        "jar",
        "android-app",
        "chrome",
        "resource",
        "view-source"
    )

    private val SCHEME_REGEX = Regex("^[a-z][a-z0-9+.-]{0,31}$")

    fun extractScheme(rawUri: String?): String? {
        if (rawUri.isNullOrBlank()) return null
        val trimmed = rawUri.trim()
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return null
        val scheme = trimmed.substring(0, colonIdx).lowercase()
        return if (SCHEME_REGEX.matches(scheme)) scheme else null
    }

    fun classify(rawUri: String?): Action {
        val scheme = extractScheme(rawUri) ?: return Action.BLOCK
        if (scheme in INTERNAL_SCHEMES) return Action.ALLOW_INTERNAL
        if (scheme in BLOCKED_SCHEMES) return Action.BLOCK
        return Action.CONFIRM_EXTERNAL
    }

    fun formatConfirmationTarget(rawUri: String): String {
        val trimmed = rawUri.trim()
        val clean = trimmed.replace(Regex("[\\r\\n\\t]+"), " ")
        return if (clean.length > 140) clean.take(137) + "..." else clean
    }
}
