package com.botova.browser

import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.StorageController

/**
 * Explicit, user-configurable cookie behavior policy mapped to GeckoView's
 * [ContentBlocking.CookieBehavior] constants with transparent privacy/compatibility trade-offs.
 */
enum class CookiePolicy(
    val id: String,
    val title: String,
    val shortLabel: String,
    val description: String,
    val geckoBehavior: Int
) {
    STANDARD_ISOLATED(
        id = "standard_isolated",
        title = "Total Cookie Protection",
        shortLabel = "Total Cookie Protection",
        description = "Recommended. Isolates third-party cookies per site so trackers cannot follow you while most logins work.",
        geckoBehavior = ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
    ),
    BLOCK_TRACKERS(
        id = "block_trackers",
        title = "Cross-site login compatible",
        shortLabel = "Block tracker cookies",
        description = "Blocks known tracking cookies but allows non-tracker third-party cookies for legacy SSO and payment iframes.",
        geckoBehavior = ContentBlocking.CookieBehavior.ACCEPT_NON_TRACKERS
    ),
    FIRST_PARTY_ONLY(
        id = "first_party_only",
        title = "First-party cookies only",
        shortLabel = "First-party only",
        description = "Blocks all third-party cookies. May break embedded sign-in widgets, CAPTCHAs, or cross-site checkouts.",
        geckoBehavior = ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
    ),
    BLOCK_ALL(
        id = "block_all",
        title = "Block all cookies",
        shortLabel = "Block all cookies",
        description = "Prevents all websites from saving cookies. Most websites will not be able to keep you signed in.",
        geckoBehavior = ContentBlocking.CookieBehavior.ACCEPT_NONE
    );

    companion object {
        fun fromId(raw: String?): CookiePolicy =
            values().firstOrNull { it.id == raw } ?: STANDARD_ISOLATED

        fun defaultForPreset(presetId: String?): CookiePolicy = when (presetId) {
            "privacy", "family" -> STANDARD_ISOLATED
            "everyday", "developer", "reading" -> STANDARD_ISOLATED
            else -> STANDARD_ISOLATED
        }

        fun cookiePurgingForPreset(presetId: String?, policy: CookiePolicy): Boolean {
            if (policy == BLOCK_ALL) return false
            return presetId == "privacy" || presetId == "family"
        }
    }
}

/**
 * Centralizes GeckoView [StorageController] data-clearing operations for per-site
 * and granular global browsing-data deletion.
 */
object CookieStorageHelper {

    fun normalizeHost(rawHostOrUrl: String?): String {
        val raw = rawHostOrUrl?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val lower = raw.lowercase()
        val afterScheme = if ("://" in lower) lower.substringAfter("://") else lower
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        val hostPort = if ('@' in authority) authority.substringAfterLast('@') else authority
        val host = if (hostPort.startsWith("[")) {
            hostPort.substringBefore("]") + "]"
        } else {
            hostPort.substringBefore(':')
        }
        return host.trim().trimEnd('.')
    }

    fun clearHostCookies(
        runtime: GeckoRuntime,
        host: String,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val cleanHost = normalizeHost(host)
        if (cleanHost.isEmpty()) {
            onComplete(false)
            return
        }
        val flags = StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.AUTH_SESSIONS
        try {
            runtime.storageController.clearDataFromHost(cleanHost, flags)
                .accept({ onComplete(true) }, { onComplete(false) })
        } catch (_: Exception) {
            onComplete(false)
        }
    }

    fun clearHostSiteData(
        runtime: GeckoRuntime,
        host: String,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val cleanHost = normalizeHost(host)
        if (cleanHost.isEmpty()) {
            onComplete(false)
            return
        }
        val flags = StorageController.ClearFlags.SITE_DATA or StorageController.ClearFlags.AUTH_SESSIONS
        try {
            runtime.storageController.clearDataFromHost(cleanHost, flags)
                .accept({ onComplete(true) }, { onComplete(false) })
        } catch (_: Exception) {
            onComplete(false)
        }
    }

    fun clearSelectedGlobalData(
        runtime: GeckoRuntime,
        clearCookiesAndAuth: Boolean,
        clearDomStorage: Boolean,
        clearCaches: Boolean,
        onComplete: (Boolean) -> Unit = {}
    ) {
        var flags = 0L
        if (clearCookiesAndAuth) {
            flags = flags or StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.AUTH_SESSIONS
        }
        if (clearDomStorage) {
            flags = flags or StorageController.ClearFlags.DOM_STORAGES
        }
        if (clearCaches) {
            flags = flags or StorageController.ClearFlags.ALL_CACHES
        }
        if (flags == 0L) {
            onComplete(true)
            return
        }
        try {
            runtime.storageController.clearData(flags)
                .accept({ onComplete(true) }, { onComplete(false) })
        } catch (_: Exception) {
            onComplete(false)
        }
    }
}
