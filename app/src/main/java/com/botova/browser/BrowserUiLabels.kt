package com.botova.browser

import org.mozilla.geckoview.WebRequestError

/**
 * Pure, unit-testable UI label and state formatting helpers for Botova's browser chrome,
 * error pages, and tab switcher. Keeps user-facing security/state language accurate and consistent.
 */
object BrowserUiLabels {

    fun addressBarHint(engineLabel: String, isPrivate: Boolean): String {
        val clean = engineLabel.trim().ifBlank { "Web" }
        return if (isPrivate) "Private · Search $clean or enter URL"
        else "Search $clean or enter URL"
    }

    fun connectionStatusLabel(url: String?): String {
        val u = url?.trim()?.lowercase().orEmpty()
        return when {
            u.startsWith("https://") -> "Encrypted connection (HTTPS) — verifies transit, not site safety"
            u.startsWith("http://") -> "Not encrypted (HTTP) — data sent in cleartext"
            u.isEmpty() || u == "about:blank" -> "Home"
            else -> "Internal page"
        }
    }

    fun shieldAccessibilityLabel(url: String?, shieldEnabled: Boolean, hostPaused: Boolean): String {
        val conn = when {
            url?.startsWith("https://", ignoreCase = true) == true -> "HTTPS connection"
            url?.startsWith("http://", ignoreCase = true) == true -> "Not encrypted HTTP"
            else -> "Home"
        }
        val shield = when {
            !shieldEnabled -> "Shield off"
            hostPaused -> "Shield paused for this site"
            else -> "Shield active"
        }
        return "$conn, $shield. Tap for site controls"
    }

    fun errorGuidance(errorCode: Int): String = when (errorCode) {
        WebRequestError.ERROR_OFFLINE -> "Your device appears to be offline. Check Wi-Fi or mobile data and try again."
        WebRequestError.ERROR_UNKNOWN_HOST -> "The server address could not be resolved. Check the URL spelling or DNS settings."
        WebRequestError.ERROR_NET_TIMEOUT -> "The server took too long to respond. The site may be busy or unreachable."
        WebRequestError.ERROR_CONNECTION_REFUSED -> "The server refused the connection."
        WebRequestError.ERROR_NET_RESET, WebRequestError.ERROR_NET_INTERRUPT -> "The network connection was interrupted while loading."
        WebRequestError.ERROR_SECURITY_SSL, WebRequestError.ERROR_SECURITY_BAD_CERT ->
            "The site's security certificate could not be verified. Botova blocked this connection to protect your data."
        WebRequestError.ERROR_REDIRECT_LOOP -> "This page redirected too many times. Try clearing site cookies or retrying later."
        WebRequestError.ERROR_MALFORMED_URI, WebRequestError.ERROR_UNKNOWN_PROTOCOL ->
            "This address is malformed or uses an unsupported protocol."
        else -> "The page could not be loaded right now. Check your connection and try again."
    }

    fun tabStateBadge(
        isActive: Boolean,
        isPrivate: Boolean,
        isHibernated: Boolean,
        isCrashed: Boolean = false,
        isWaitingForNetwork: Boolean = false
    ): String? = when {
        isPrivate && isCrashed -> "PRIVATE · CRASHED"
        isCrashed -> "CRASHED"
        isPrivate && isWaitingForNetwork -> "PRIVATE · WAITING"
        isWaitingForNetwork -> "WAITING FOR INTERNET"
        isPrivate && isActive -> "PRIVATE · ACTIVE"
        isPrivate -> "PRIVATE"
        isHibernated -> "SLEEPING"
        isActive -> "ACTIVE"
        else -> null
    }
}
