package com.botova.browser

import android.content.SharedPreferences
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import java.net.URI

/**
 * Origin-scoped site permission store.
 * Persists explicit user Allow/Deny decisions for non-private browsing sessions only.
 * Unknown or invalid origins always fail closed.
 */
class SitePermissionStore(private val prefs: SharedPreferences) {

    companion object {
        private const val KEY_SITE_PERMS_JSON = "site_permissions_v1_json"
        const val PERMISSION_MEDIA_CAMERA = 9001
        const val PERMISSION_MEDIA_MICROPHONE = 9002

        fun normalizeOrigin(rawUri: String?): String? {
            if (rawUri.isNullOrBlank()) return null
            return try {
                val u = URI(rawUri.trim())
                val scheme = u.scheme?.lowercase() ?: return null
                if (scheme != "https" && scheme != "http") return null
                val host = u.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
                val port = u.port
                val defaultPort = (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
                if (port > 0 && !defaultPort) "$scheme://$host:$port" else "$scheme://$host"
            } catch (_: Exception) {
                null
            }
        }

        fun permissionLabel(permissionType: Int): String? = when (permissionType) {
            GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> "Location"
            GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "Notifications"
            GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "Persistent storage"
            GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS -> "Cross-site storage access"
            GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "Protected media playback (DRM)"
            GeckoSession.PermissionDelegate.PERMISSION_XR -> "Virtual/Augmented Reality (XR)"
            GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> "Local device access"
            GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> "Local network access"
            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> "Autoplay with sound"
            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> "Muted autoplay"
            PERMISSION_MEDIA_CAMERA -> "Camera"
            PERMISSION_MEDIA_MICROPHONE -> "Microphone"
            else -> null
        }

        fun isKnownPromptablePermission(permissionType: Int): Boolean =
            permissionLabel(permissionType) != null
    }

    @Volatile
    private var cachedRoot: JSONObject? = null

    private fun saveRoot(root: JSONObject) {
        cachedRoot = root
        prefs.edit().putString(KEY_SITE_PERMS_JSON, root.toString()).apply()
    }

    @Synchronized
    fun getDecision(rawUri: String?, permissionType: Int): Boolean? {
        val origin = normalizeOrigin(rawUri) ?: return null
        val root = loadJson()
        val siteObj = root.optJSONObject(origin) ?: return null
        val key = permissionType.toString()
        return if (siteObj.has(key)) siteObj.optBoolean(key) else null
    }

    @Synchronized
    fun saveDecision(rawUri: String?, permissionType: Int, allowed: Boolean, privateMode: Boolean) {
        if (privateMode) return
        val origin = normalizeOrigin(rawUri) ?: return
        val root = loadJson()
        val siteObj = root.optJSONObject(origin) ?: JSONObject().also { root.put(origin, it) }
        siteObj.put(permissionType.toString(), allowed)
        saveRoot(root)
    }

    @Synchronized
    fun clearPermission(rawUri: String?, permissionType: Int) {
        val origin = normalizeOrigin(rawUri) ?: return
        val root = loadJson()
        val siteObj = root.optJSONObject(origin) ?: return
        val key = permissionType.toString()
        if (siteObj.has(key)) {
            siteObj.remove(key)
            if (siteObj.length() == 0) {
                root.remove(origin)
            }
            saveRoot(root)
        }
    }

    @Synchronized
    fun clearOrigin(rawUri: String?) {
        val origin = normalizeOrigin(rawUri) ?: return
        val root = loadJson()
        if (root.has(origin)) {
            root.remove(origin)
            saveRoot(root)
        }
    }

    @Synchronized
    fun clearAll() {
        cachedRoot = JSONObject()
        prefs.edit().remove(KEY_SITE_PERMS_JSON).apply()
    }

    @Synchronized
    fun listAll(): Map<String, Map<Int, Boolean>> {
        val root = loadJson()
        val out = linkedMapOf<String, Map<Int, Boolean>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val origin = keys.next()
            val obj = root.optJSONObject(origin) ?: continue
            val perms = linkedMapOf<Int, Boolean>()
            val pKeys = obj.keys()
            while (pKeys.hasNext()) {
                val pk = pKeys.next()
                val pInt = pk.toIntOrNull() ?: continue
                perms[pInt] = obj.optBoolean(pk, false)
            }
            if (perms.isNotEmpty()) out[origin] = perms
        }
        return out
    }

    private fun loadJson(): JSONObject {
        cachedRoot?.let { return it }
        val raw = prefs.getString(KEY_SITE_PERMS_JSON, null)
        val parsed = if (raw.isNullOrBlank()) {
            JSONObject()
        } else {
            try {
                JSONObject(raw)
            } catch (_: Exception) {
                JSONObject()
            }
        }
        cachedRoot = parsed
        return parsed
    }
}
