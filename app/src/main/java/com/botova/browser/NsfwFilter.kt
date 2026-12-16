package com.botova.browser

import android.net.Uri
import android.text.TextUtils

/**
 * Built-in local NSFW domain & SafeSearch filter.
 * Runs entirely on-device with zero external lookups.
 */
object NsfwFilter {

    private val BLOCKED_TLDS = setOf("xxx", "porn", "sex", "adult", "cam", "cams", "sexy", "webcam")

    private val BLOCKED_DOMAINS = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
        "youporn.com", "tube8.com", "spankbang.com", "eporner.com", "tnaflix.com",
        "chaturbate.com", "stripchat.com", "bongacams.com", "livejasmin.com",
        "cam4.com", "myfreecams.com", "onlyfans.com", "fansly.com",
        "brazzers.com", "bangbros.com", "naughtyamerica.com", "realitykings.com",
        "rule34.xxx", "e621.net", "nhentai.net", "hanime.tv", "hentaihaven.xxx",
        "beeg.com", "motherless.com", "txxx.com", "hqporner.com", "daftsex.com",
        "erome.com", "fapello.com", "coomer.su", "kemono.su", "literotica.com",
        "sex.com", "porn.com", "youjizz.com", "drtuber.com", "nuvid.com",
        "sunporno.com", "porntrex.com", "sxyprn.com", "xvids.com", "ixxx.com"
    )

    private val HOST_KEYWORDS = listOf(
        "porn", "hentai", "xvideos", "xnxx", "xhamster", "redtube", "youporn",
        "spankbang", "chaturbate", "stripchat", "livejasmin", "brazzers", "nsfw", "rule34"
    )

    private val SAFESEARCH_PARAMS = setOf("safe", "adlt", "kp", "safesearch")

    fun isBlockedUrl(rawUrl: String): Boolean {
        val uri = try { Uri.parse(rawUrl) } catch (_: Exception) { return false }
        val host = (uri.host ?: return false).lowercase().removePrefix("www.")
        if (host.isEmpty()) return false

        val tld = host.substringAfterLast('.', "")
        if (tld in BLOCKED_TLDS) return true

        if (BLOCKED_DOMAINS.any { host == it || host.endsWith(".$it") }) return true

        val labels = host.split('.')
        for (label in labels) {
            if (HOST_KEYWORDS.any { label.contains(it) }) return true
        }
        return false
    }

    internal fun hostMatchesDomain(host: String, domain: String): Boolean {
        val h = host.trim().lowercase().trimEnd('.')
        return h == domain || h.endsWith(".$domain")
    }

    internal fun isGoogleHost(host: String): Boolean {
        val h = host.trim().lowercase().trimEnd('.')
        val labels = h.split('.')
        if (labels.size < 2) return false
        return labels[0] == "google" || (labels.size >= 3 && labels[labels.size - 2] == "google") ||
            (labels.size >= 4 && labels[labels.size - 3] == "google" && labels[labels.size - 2].length <= 3)
    }

    fun enforceSafeSearch(url: String): String {
        return try {
            val uri = Uri.parse(url)
            val host = (uri.host ?: return url).lowercase()
            val builder = uri.buildUpon()
            when {
                isGoogleHost(host) && uri.getQueryParameter("safe") == null ->
                    builder.appendQueryParameter("safe", "active").build().toString()
                hostMatchesDomain(host, "bing.com") && uri.getQueryParameter("adlt") == null ->
                    builder.appendQueryParameter("adlt", "strict").build().toString()
                hostMatchesDomain(host, "duckduckgo.com") && uri.getQueryParameter("kp") == null ->
                    builder.appendQueryParameter("kp", "1").build().toString()
                hostMatchesDomain(host, "mojeek.com") && uri.getQueryParameter("safe") == null ->
                    builder.appendQueryParameter("safe", "1").build().toString()
                else -> url
            }
        } catch (_: Exception) {
            url
        }
    }

    /** Strips SafeSearch query parameters immediately when the user turns off the adult filter. */
    fun stripSafeSearch(url: String): String {
        return try {
            val uri = Uri.parse(url)
            val names = uri.queryParameterNames
            if (names.isEmpty() || names.none { it.lowercase() in SAFESEARCH_PARAMS }) return url
            val builder = uri.buildUpon().clearQuery()
            for (name in names) {
                if (name.lowercase() in SAFESEARCH_PARAMS) continue
                for (value in uri.getQueryParameters(name)) {
                    builder.appendQueryParameter(name, value)
                }
            }
            builder.build().toString()
        } catch (_: Exception) {
            url
        }
    }

    fun buildBlockedPageDataUri(blockedUrl: String): String {
        val safeUrl = TextUtils.htmlEncode(blockedUrl)
        val bg = if (UiKit.isLightMode) "#F5F6F9" else "#0D0F14"
        val cardBg = if (UiKit.isLightMode) "#FFFFFF" else "#161923"
        val textPrimary = if (UiKit.isLightMode) "#141821" else "#E6E9F0"
        val textSec = if (UiKit.isLightMode) "#525C70" else "#949EB2"
        val border = if (UiKit.isLightMode) "rgba(0,0,0,0.08)" else "rgba(255,255,255,0.10)"
        val html = """
            <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
            body{margin:0;background:$bg;color:$textPrimary;font-family:system-ui,-apple-system,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;padding:24px;box-sizing:border-box}
            .card{max-width:400px;width:100%;background:$cardBg;border:1px solid $border;border-radius:16px;padding:24px}
            .tag{display:inline-block;font-size:11px;font-weight:700;letter-spacing:0.06em;text-transform:uppercase;color:#E11D48;margin-bottom:8px}
            h2{margin:0 0 8px;font-size:19px;font-weight:700}
            p{margin:0 0 12px;color:$textSec;font-size:13.5px;line-height:1.5;word-break:break-word}
            .url{font-family:monospace;font-size:12px;opacity:0.8}
            </style></head><body><div class="card">
            <div class="tag">Adult Content Filter</div>
            <h2>Page blocked</h2>
            <p>Botova blocked this address because the adult content filter is turned on.</p>
            <p class="url">$safeUrl</p>
            </div></body></html>
        """.trimIndent()
        return "data:text/html;charset=utf-8," + Uri.encode(html)
    }
}
