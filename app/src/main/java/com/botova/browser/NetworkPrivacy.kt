package com.botova.browser

import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * DNS-over-HTTPS resolver presets. Built-in endpoints come from libbotova_core.so
 * (botova_doh_preset_url) with a Kotlin fallback for previews and unit tests.
 */
enum class DohPreset(val id: String, val label: String, val summary: String) {
    OFF("off", "Off", "Use the device's default DNS resolver"),
    MULLVAD("mullvad", "Mullvad", "Mullvad encrypted DNS (no logs)"),
    QUAD9("quad9", "Quad9", "Quad9 malware-blocking resolver"),
    CLOUDFLARE("cloudflare", "Cloudflare", "Cloudflare 1.1.1.1 resolver"),
    NEXTDNS("nextdns", "NextDNS", "NextDNS with your profile ID"),
    CUSTOM("custom", "Custom", "Your own https:// DoH endpoint");

    companion object {
        fun fromId(id: String?): DohPreset = values().firstOrNull { it.id == id } ?: OFF
    }
}

data class ResolvedDohConfig(
    val enabled: Boolean,
    val mode: Int,
    val uri: String
)

/**
 * Pure policy for native GeckoView network privacy: DoH/TRR, ECH, WebRTC IP leak
 * protection. Keeps settings validation testable without Android or Gecko.
 */
object NetworkPrivacyPolicy {
    /**
     * YouTube share URLs use parameters such as "si" as part of the incoming link context.
     * Rewriting those main-frame URLs can force a second navigation before first paint.
     */
    fun shouldStripTrackingParams(url: String): Boolean {
        val host = try {
            java.net.URI(url).host?.lowercase()?.trimEnd('.')
        } catch (_: Exception) {
            null
        } ?: return true
        val isYouTubeHost = host == "youtube.com" || host.endsWith(".youtube.com") ||
            host == "youtu.be" || host.endsWith(".youtu.be") ||
            host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
        return !isYouTubeHost
    }

    const val PREF_ECH_DNS = "network.dns.echconfig.enabled"
    const val PREF_ECH_HTTP3 = "network.dns.http3_echconfig.enabled"
    const val PREF_WEBRTC_ADDRESS_ONLY = "media.peerconnection.ice.default_address_only"
    const val PREF_WEBRTC_NO_HOST = "media.peerconnection.ice.no_host"
    const val NEXTDNS_BASE = "https://dns.nextdns.io/"
    private val NEXTDNS_ID_REGEX = Regex("^[A-Za-z0-9-]{1,32}$")
    private val FALLBACK_URL_REGEX = Regex("^https://[A-Za-z0-9.\\-]+(:\\d{1,5})?(/[^\\s]*)?$")

    fun presetUrl(preset: DohPreset): String {
        if (preset == DohPreset.OFF || preset == DohPreset.CUSTOM) return ""
        val native = try {
            if (NativeCore.isLoaded) NativeCore.dohPresetUrl(preset.id) else ""
        } catch (_: Throwable) {
            ""
        }
        if (native.isNotBlank()) return native
        return when (preset) {
            DohPreset.MULLVAD -> "https://dns.mullvad.net/dns-query"
            DohPreset.QUAD9 -> "https://dns.quad9.net/dns-query"
            DohPreset.CLOUDFLARE -> "https://cloudflare-dns.com/dns-query"
            DohPreset.NEXTDNS -> NEXTDNS_BASE
            else -> ""
        }
    }

    fun nextDnsUrl(profileId: String): String {
        val clean = profileId.trim()
        return if (NEXTDNS_ID_REGEX.matches(clean)) "$NEXTDNS_BASE$clean" else NEXTDNS_BASE
    }

    fun isValidCustomUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty() || clean.length > 512) return false
        val native = try {
            if (NativeCore.isLoaded) NativeCore.validateDohUrl(clean) else false
        } catch (_: Throwable) {
            false
        }
        if (native) return true
        // Native check is authoritative; Kotlin regex fallback covers previews/tests.
        return clean.startsWith("https://") && FALLBACK_URL_REGEX.matches(clean) &&
            !clean.contains('@') && clean.substringAfter("https://").substringBefore('/').contains('.')
    }

    fun resolve(
        enabled: Boolean,
        presetId: String,
        customUrl: String,
        nextDnsProfileId: String,
        fallbackToSystem: Boolean
    ): ResolvedDohConfig {
        if (!enabled) {
            return ResolvedDohConfig(false, GeckoRuntimeSettings.TRR_MODE_OFF, "")
        }
        val preset = DohPreset.fromId(presetId)
        val uri = when (preset) {
            DohPreset.OFF -> ""
            DohPreset.NEXTDNS -> nextDnsUrl(nextDnsProfileId)
            DohPreset.CUSTOM -> customUrl.trim().takeIf { isValidCustomUrl(it) } ?: ""
            else -> presetUrl(preset)
        }
        if (uri.isBlank()) {
            return ResolvedDohConfig(false, GeckoRuntimeSettings.TRR_MODE_OFF, "")
        }
        val mode = if (fallbackToSystem) {
            GeckoRuntimeSettings.TRR_MODE_FIRST
        } else {
            GeckoRuntimeSettings.TRR_MODE_ONLY
        }
        return ResolvedDohConfig(true, mode, uri)
    }

    /**
     * Applies ECH and WebRTC leak-protection Gecko prefs on the running engine.
     * These prefs are not exposed as typed GeckoRuntimeSettings fields, so they
     * go through GeckoPreferenceController on the user branch.
     */
    fun applyRuntimePrefs(runtime: GeckoRuntime, echEnabled: Boolean, webrtcLeakProtection: Boolean) {
        try {
            GeckoPreferenceController.setGeckoPref(
                PREF_ECH_DNS,
                echEnabled,
                GeckoPreferenceController.PREF_BRANCH_USER
            )
            GeckoPreferenceController.setGeckoPref(
                PREF_ECH_HTTP3,
                echEnabled,
                GeckoPreferenceController.PREF_BRANCH_USER
            )
            GeckoPreferenceController.setGeckoPref(
                PREF_WEBRTC_ADDRESS_ONLY,
                webrtcLeakProtection,
                GeckoPreferenceController.PREF_BRANCH_USER
            )
            GeckoPreferenceController.setGeckoPref(
                PREF_WEBRTC_NO_HOST,
                webrtcLeakProtection,
                GeckoPreferenceController.PREF_BRANCH_USER
            )
        } catch (_: Throwable) {
            // Gecko may not be fully started yet; applyRuntimePrivacySettings retries later.
        }
    }

    fun applyRuntimeSettings(runtime: GeckoRuntime, doh: ResolvedDohConfig) {
        try {
            val settings = runtime.settings
            settings.setTrustedRecursiveResolverMode(doh.mode)
            settings.setTrustedRecursiveResolverUri(if (doh.enabled) doh.uri else "")
        } catch (_: Throwable) {}
    }
}
