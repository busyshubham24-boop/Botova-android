package com.botova.browser

import org.mozilla.geckoview.WebRequestError
import java.net.URI
import java.net.URLEncoder

/**
 * Pure, unit-testable error page classifier and HTML builder for Botova's in-tab error screens.
 *
 * Covers three dedicated browsing states without ever blocking browser chrome, tabs, vault,
 * bookmarks, or settings:
 * - OFFLINE: Device has no active internet connection while trying to browse a remote site.
 * - DNS: Domain name resolution failed (ERROR_UNKNOWN_HOST / proxy host).
 * - UNREACHABLE: Website did not respond (timeout, connection refused, reset, interrupt, etc.).
 */
object BrowserErrorPageBuilder {

    enum class ErrorKind {
        OFFLINE,
        DNS,
        UNREACHABLE,
        SECURITY,
        GENERIC
    }

    data class ErrorPresentation(
        val kind: ErrorKind,
        val badge: String,
        val title: String,
        val subtitle: String,
        val guidance: String,
        val checklist: List<String>,
        val accentWarningHex: String
    )

    private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]", "0.0.0.0")

    /**
     * Returns true only when the browser is offline AND the user is navigating to a remote
     * http(s) address. Local/internal addresses (about:, data:, file:, localhost) are never
     * intercepted so local DevTools, offline pages, and internal views keep working.
     */
    fun shouldShowOfflinePage(rawUrl: String?, isOnline: Boolean): Boolean {
        if (isOnline) return false
        val u = rawUrl?.trim().orEmpty()
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val host = extractHost(u).lowercase()
        if (host.isEmpty() || host in LOCAL_HOSTS || host.endsWith(".local")) {
            return false
        }
        return true
    }

    fun classify(errorCode: Int, isOffline: Boolean = false): ErrorKind {
        if (isOffline || errorCode == WebRequestError.ERROR_OFFLINE) {
            return ErrorKind.OFFLINE
        }
        return when (errorCode) {
            WebRequestError.ERROR_UNKNOWN_HOST,
            WebRequestError.ERROR_UNKNOWN_PROXY_HOST -> ErrorKind.DNS

            WebRequestError.ERROR_NET_TIMEOUT,
            WebRequestError.ERROR_CONNECTION_REFUSED,
            WebRequestError.ERROR_NET_RESET,
            WebRequestError.ERROR_NET_INTERRUPT,
            WebRequestError.ERROR_PROXY_CONNECTION_REFUSED,
            WebRequestError.ERROR_REDIRECT_LOOP,
            WebRequestError.ERROR_PORT_BLOCKED -> ErrorKind.UNREACHABLE

            WebRequestError.ERROR_SECURITY_SSL,
            WebRequestError.ERROR_SECURITY_BAD_CERT -> ErrorKind.SECURITY

            else -> ErrorKind.GENERIC
        }
    }

    fun describe(failedUrl: String, errorCode: Int, isOffline: Boolean = false): ErrorPresentation {
        val host = extractHost(failedUrl).ifBlank { failedUrl }
        return when (classify(errorCode, isOffline)) {
            ErrorKind.OFFLINE -> ErrorPresentation(
                kind = ErrorKind.OFFLINE,
                badge = "OFFLINE · BROWSING PAUSED",
                title = "No internet connection",
                subtitle = "Botova couldn't detect an active internet connection for $host.",
                guidance = "Only web browsing is paused. Your tabs, bookmarks, settings, and local vault remain fully usable while offline.",
                checklist = listOf(
                    "Turn on Wi-Fi or mobile data, or disable Airplane mode.",
                    "If you use a VPN or firewall, check that it allows internet access.",
                    "Tap Try again once your connection is back."
                ),
                accentWarningHex = "#F59E0B"
            )

            ErrorKind.DNS -> ErrorPresentation(
                kind = ErrorKind.DNS,
                badge = "DNS ERROR · HOST NOT FOUND",
                title = "Site address couldn't be found",
                subtitle = "The DNS server could not resolve $host.",
                guidance = BrowserUiLabels.errorGuidance(WebRequestError.ERROR_UNKNOWN_HOST),
                checklist = listOf(
                    "Check the web address for typos.",
                    "Check your Private DNS, VPN, or local ad-blocker DNS rules.",
                    "Try switching between Wi-Fi and mobile data."
                ),
                accentWarningHex = "#EF4444"
            )

            ErrorKind.UNREACHABLE -> {
                val reason = when (errorCode) {
                    WebRequestError.ERROR_NET_TIMEOUT -> "Website took too long to respond"
                    WebRequestError.ERROR_CONNECTION_REFUSED -> "Website refused the connection"
                    WebRequestError.ERROR_NET_RESET,
                    WebRequestError.ERROR_NET_INTERRUPT -> "Connection was interrupted"
                    WebRequestError.ERROR_REDIRECT_LOOP -> "Too many redirects"
                    else -> "Website didn't respond"
                }
                ErrorPresentation(
                    kind = ErrorKind.UNREACHABLE,
                    badge = "NO RESPONSE · CODE $errorCode",
                    title = reason,
                    subtitle = "$host did not respond in time or closed the connection.",
                    guidance = BrowserUiLabels.errorGuidance(errorCode),
                    checklist = listOf(
                        "The website may be temporarily down or overloaded.",
                        "Check if a firewall, proxy, or VPN is blocking this host.",
                        "Wait a moment and tap Try again."
                    ),
                    accentWarningHex = "#E11D48"
                )
            }

            ErrorKind.SECURITY -> ErrorPresentation(
                kind = ErrorKind.SECURITY,
                badge = "SECURITY BLOCK · TLS",
                title = "Secure connection failed",
                subtitle = "Botova could not verify the security certificate for $host.",
                guidance = BrowserUiLabels.errorGuidance(errorCode),
                checklist = listOf(
                    "Check that your device date and time are accurate.",
                    "Avoid entering passwords on untrusted or public Wi-Fi portals."
                ),
                accentWarningHex = "#DC2626"
            )

            ErrorKind.GENERIC -> ErrorPresentation(
                kind = ErrorKind.GENERIC,
                badge = "LOAD ERROR · CODE $errorCode",
                title = "Page could not be loaded",
                subtitle = "Botova encountered an error while loading $host.",
                guidance = BrowserUiLabels.errorGuidance(errorCode),
                checklist = listOf(
                    "Check the address and your network connection, then try again."
                ),
                accentWarningHex = "#E11D48"
            )
        }
    }

    fun buildErrorPageHtml(
        failedUrl: String,
        errorCode: Int,
        isOffline: Boolean,
        isLightMode: Boolean,
        accentHex: String
    ): String {
        val pres = describe(failedUrl, errorCode, isOffline)
        val safeUrl = htmlEscape(failedUrl)
        val safeBadge = htmlEscape(pres.badge)
        val safeTitle = htmlEscape(pres.title)
        val safeSubtitle = htmlEscape(pres.subtitle)
        val safeGuidance = htmlEscape(pres.guidance)
        val safeAccent = if (accentHex.matches(Regex("^#[0-9A-Fa-f]{6}$"))) accentHex else "#3B82F6"
        val bg = if (isLightMode) "#F3F4F8" else "#0D0F14"
        val cardBg = if (isLightMode) "#FFFFFF" else "#161923"
        val txt = if (isLightMode) "#111622" else "#E6E9F0"
        val sub = if (isLightMode) "#4B5568" else "#949EB2"
        val border = if (isLightMode) "rgba(17,22,34,0.12)" else "rgba(255,255,255,0.12)"
        val listHtml = pres.checklist.joinToString("") { "<li>${htmlEscape(it)}</li>" }
        val iconSvg = when (pres.kind) {
            ErrorKind.OFFLINE ->
                """<svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="${pres.accentWarningHex}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><line x1="1" y1="1" x2="23" y2="23"/><path d="M16.72 11.06A10.94 10.94 0 0 1 19 12.55"/><path d="M5 12.55a10.94 10.94 0 0 1 5.17-2.39"/><path d="M10.71 5.05A16 16 0 0 1 22.58 9"/><path d="M1.42 9a15.91 15.91 0 0 1 4.7-2.88"/><path d="M8.53 16.11a6 6 0 0 1 6.95 0"/><line x1="12" y1="20" x2="12.01" y2="20"/></svg>"""
            ErrorKind.DNS ->
                """<svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="${pres.accentWarningHex}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="8"/><line x1="21" y1="21" x2="16.65" y2="16.65"/><line x1="8" y1="11" x2="14" y2="11"/></svg>"""
            else ->
                """<svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="${pres.accentWarningHex}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg>"""
        }

        return """
            <!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>$safeTitle</title>
            <style>
            body{margin:0;background:$bg;color:$txt;font-family:system-ui,-apple-system,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;padding:24px;box-sizing:border-box}
            .card{max-width:440px;width:100%;background:$cardBg;border:1px solid $border;border-radius:18px;padding:24px;box-sizing:border-box}
            .top{display:flex;align-items:center;gap:12px;margin-bottom:14px}
            .badge{display:inline-block;font-size:11px;font-weight:700;letter-spacing:0.06em;color:${pres.accentWarningHex};background:rgba(128,128,128,0.12);padding:4px 10px;border-radius:999px}
            h2{margin:0 0 8px;font-size:20px;color:$txt}
            p{margin:0 0 12px;color:$sub;font-size:14px;line-height:1.55;word-break:break-word}
            ul{margin:0 0 14px;padding-left:18px;color:$sub;font-size:13px;line-height:1.6}
            .addr{font-family:ui-monospace,monospace;font-size:12px;background:rgba(128,128,128,0.1);padding:8px 10px;border-radius:8px;color:$txt;word-break:break-all;margin-bottom:16px}
            .actions{display:flex;gap:10px;flex-wrap:wrap}
            a.btn{display:inline-flex;align-items:center;justify-content:center;min-height:44px;background:$safeAccent;color:#FFFFFF;font-weight:600;text-decoration:none;padding:0 18px;border-radius:10px;font-size:14px}
            a.btn-sec{background:transparent;color:$txt;border:1px solid $border}
            </style></head><body><div class="card" role="alert" data-error-kind="${pres.kind.name}">
            <div class="top">$iconSvg<span class="badge">$safeBadge</span></div>
            <h2>$safeTitle</h2>
            <p>$safeSubtitle</p>
            <p>$safeGuidance</p>
            <ul>$listHtml</ul>
            <div class="addr">$safeUrl</div>
            <div class="actions">
              <a class="btn" href="$safeUrl">Try again</a>
              <a class="btn btn-sec" href="javascript:history.back()">Go back</a>
            </div>
            </div></body></html>
        """.trimIndent()
    }

    fun buildErrorPageDataUri(
        failedUrl: String,
        errorCode: Int,
        isOffline: Boolean,
        isLightMode: Boolean,
        accentHex: String
    ): String {
        val html = buildErrorPageHtml(failedUrl, errorCode, isOffline, isLightMode, accentHex)
        val encoded = URLEncoder.encode(html, "UTF-8").replace("+", "%20")
        return "data:text/html;charset=utf-8,$encoded"
    }

    internal fun extractHost(rawUrl: String): String {
        return try {
            URI(rawUrl.trim()).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    internal fun htmlEscape(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}
