package com.botova.browser

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

data class AmoAddon(
    val guid: String,
    val slug: String,
    val name: String,
    val summary: String,
    val version: String,
    val iconUrl: String,
    val xpiUrl: String,
    val supportsAndroid: Boolean,
    val supportsFirefox: Boolean,
    val averageRating: Double,
    val reviewCount: Int,
    val dailyUsers: Int,
    val amoUrl: String
) {
    val compatibilityLabel: String
        get() = when {
            supportsAndroid -> "Android compatible"
            supportsFirefox -> "Desktop only"
            else -> "Unknown compatibility"
        }

    val installUrl: String
        get() = xpiUrl.takeIf { it.isNotBlank() }
            ?: "https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi"
}

data class ExtensionUpdateStatus(
    val checked: Int,
    val updated: Int,
    val available: Int,
    val summary: String
)

/**
 * Pure AMO (addons.mozilla.org) API parsing helpers. The Android-compatible
 * discovery endpoint is searched with app=android, and compatibility badges
 * come from current_version.compatibility keys (android / firefox).
 */
object AmoApi {
    const val BASE = "https://addons.mozilla.org/api/v5/addons"
    const val PAGE_SIZE = 20

    fun searchUrl(query: String, page: Int = 1): String {
        val q = query.trim()
        val encoded = URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        val pageSafe = page.coerceIn(1, 100)
        return if (q.isEmpty()) {
            "$BASE/search/?app=android&type=extension&page_size=$PAGE_SIZE&page=$pageSafe&sort=users"
        } else {
            "$BASE/search/?app=android&type=extension&page_size=$PAGE_SIZE&page=$pageSafe&q=$encoded"
        }
    }

    fun detailUrl(idOrSlug: String): String {
        val encoded = URLEncoder.encode(idOrSlug.trim(), "UTF-8").replace("+", "%20")
        return "$BASE/addon/$encoded/?app=android"
    }

    fun localized(value: Any?): String {
        return when (value) {
            null -> ""
            is String -> value
            is JSONObject -> {
                val keys = listOf("en-US", "en", "en-GB")
                var result = ""
                for (k in keys) {
                    val v = value.optString(k, "")
                    if (v.isNotBlank()) {
                        result = v
                        break
                    }
                }
                if (result.isEmpty()) {
                    val it = value.keys()
                    while (it.hasNext()) {
                        val v = value.optString(it.next(), "")
                        if (v.isNotBlank()) {
                            result = v
                            break
                        }
                    }
                }
                result
            }
            else -> value.toString()
        }
    }

    fun parseAddon(o: JSONObject?): AmoAddon? {
        if (o == null) return null
        val guid = o.optString("guid", "").trim()
        val slug = o.optString("slug", "").trim()
        if (guid.isEmpty() && slug.isEmpty()) return null
        val cv = o.optJSONObject("current_version")
        val compat = cv?.optJSONObject("compatibility")
        val androidCompat = compat?.optJSONObject("android")
        val firefoxCompat = compat?.optJSONObject("firefox")
        val file = cv?.optJSONObject("file")
        val rawXpi = file?.optString("url", "").orEmpty().trim()
        val xpiUrl = if (rawXpi.startsWith("https://")) rawXpi else ""
        val name = localized(o.opt("name")).trim().ifBlank { slug.ifBlank { guid } }
        val summary = localized(o.opt("summary")).trim()
        val version = cv?.optString("version", "").orEmpty().trim()
        val ratingObj = o.optJSONObject("ratings")
        val listing = if (slug.isNotBlank()) {
            "https://addons.mozilla.org/android/addon/$slug/"
        } else {
            "https://addons.mozilla.org/android/"
        }
        return AmoAddon(
            guid = guid.ifBlank { slug },
            slug = slug,
            name = name,
            summary = summary,
            version = version,
            iconUrl = o.optString("icon_url", "").orEmpty().takeIf { it.startsWith("https://") } ?: "",
            xpiUrl = xpiUrl,
            supportsAndroid = androidCompat != null,
            supportsFirefox = firefoxCompat != null,
            averageRating = ratingObj?.optDouble("average", 0.0) ?: 0.0,
            reviewCount = ratingObj?.optInt("count", 0) ?: 0,
            dailyUsers = o.optInt("average_daily_users", 0),
            amoUrl = listing
        )
    }

    fun parseSearch(raw: String): List<AmoAddon> {
        val out = ArrayList<AmoAddon>()
        try {
            val root = JSONObject(raw)
            val results = root.optJSONArray("results") ?: return emptyList()
            for (i in 0 until results.length()) {
                parseAddon(results.optJSONObject(i))?.let { out.add(it) }
            }
        } catch (_: Exception) {}
        return out
    }

    fun parseDetail(raw: String): AmoAddon? {
        return try {
            parseAddon(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    private fun versionParts(raw: String): List<Long> {
        return raw.trim()
            .removePrefix("v")
            .split(Regex("[^0-9]+"))
            .filter { it.isNotEmpty() }
            .map { it.toLongOrNull() ?: 0L }
    }

    /** Returns true when [remote] is a newer numeric version than [installed]. */
    fun isNewerVersion(remote: String, installed: String): Boolean {
        val a = versionParts(remote)
        val b = versionParts(installed)
        if (a.isEmpty()) return false
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val av = a.getOrElse(i) { 0L }
            val bv = b.getOrElse(i) { 0L }
            if (av != bv) return av > bv
        }
        return false
    }
}

/**
 * WebExtensionController integration for AMO discovery, one-tap install, .xpi
 * sideloading, compatibility badges, and foreground background-style update checks.
 */
class ExtensionManager(private val app: BotovaApp) {
    companion object {
        const val UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val MAX_XPI_BYTES = 50L * 1024L * 1024L
    }

    private val executor = Executors.newSingleThreadExecutor()

    /** Invoked on the main thread after the installed extension set changes. */
    var onExtensionsChanged: (() -> Unit)? = null

    fun remember(ext: WebExtension) {
        app.installedExtensionsCache[ext.id.lowercase()] = ext
    }

    fun notifyChanged() {
        onExtensionsChanged?.invoke()
    }

    fun controller(): WebExtensionController = app.geckoRuntime.webExtensionController

    fun isCompatible(addon: AmoAddon): Boolean = addon.supportsAndroid

    fun compatibilityBadge(addon: AmoAddon): Pair<String, Boolean> {
        return when {
            addon.supportsAndroid -> "Android compatible" to true
            addon.supportsFirefox -> "Desktop only" to false
            else -> "Unknown compatibility" to false
        }
    }

    fun compatibilityBadge(ext: WebExtension): Pair<String, Boolean> {
        val cached = app.prefs.getExtensionMeta(ext.id)
        if (cached != null) {
            return when (cached.first) {
                "android" -> "Android compatible" to true
                "desktop" -> "Desktop only" to false
                else -> "Unknown compatibility" to false
            }
        }
        val signed = ext.metaData.signedState
        return when (signed) {
            WebExtension.SignedStateFlags.SIGNED,
            WebExtension.SignedStateFlags.SYSTEM,
            WebExtension.SignedStateFlags.PRIVILEGED -> "Signed add-on" to true
            WebExtension.SignedStateFlags.PRELIMINARY -> "Unverified sideload" to false
            else -> "Unknown source" to false
        }
    }

    fun cachedAddonFor(ext: WebExtension): AmoAddon? = null

    private fun encodeCompat(addon: AmoAddon) {
        val label = when {
            addon.supportsAndroid -> "android"
            addon.supportsFirefox -> "desktop"
            else -> "unknown"
        }
        val keys = listOf(extKey(addon.guid), extKey(addon.slug)).filter { it.isNotBlank() }.distinct()
        keys.forEach { app.prefs.setExtensionMeta(it, label, addon.version) }
    }

    private fun extKey(id: String): String = id.trim().lowercase()

    fun cacheAddon(addon: AmoAddon) {
        encodeCompat(addon)
        val ext = app.installedExtensionsCache[extKey(addon.guid)]
            ?: app.installedExtensionsCache.values.firstOrNull { it.id.equals(addon.guid, true) }
        if (ext != null) remember(ext)
    }

    fun searchAmo(query: String, onDone: (List<AmoAddon>?) -> Unit) {
        executor.execute {
            val res = try {
                val (code, body) = httpGet(AmoApi.searchUrl(query))
                if (code in 200..299 && body != null) {
                    val parsed = AmoApi.parseSearch(body)
                    parsed.forEach { encodeCompat(it) }
                    parsed
                } else null
            } catch (_: Exception) {
                null
            }
            app.mainHandler.post { onDone(res) }
        }
    }

    private fun lookupBlocking(idOrSlug: String): AmoAddon? {
        val clean = idOrSlug.trim()
        if (clean.isEmpty()) return null
        try {
            val (code, body) = httpGet(AmoApi.detailUrl(clean))
            if (code in 200..299 && body != null) {
                AmoApi.parseDetail(body)?.let {
                    encodeCompat(it)
                    return it
                }
            }
        } catch (_: Exception) {}
        // Fallback: search by GUID/id when the detail endpoint does not accept it.
        try {
            val (code, body) = httpGet(AmoApi.searchUrl(clean))
            if (code in 200..299 && body != null) {
                val match = AmoApi.parseSearch(body).firstOrNull {
                    it.guid.equals(clean, true) || it.slug.equals(clean, true)
                }
                if (match != null) {
                    encodeCompat(match)
                    return match
                }
            }
        } catch (_: Exception) {}
        return null
    }

    fun lookupAmo(idOrSlug: String, onDone: (AmoAddon?) -> Unit) {
        executor.execute {
            val addon = lookupBlocking(idOrSlug)
            app.mainHandler.post { onDone(addon) }
        }
    }

    private fun enableAndStore(ext: WebExtension, onDone: (WebExtension?, Throwable?) -> Unit) {
        remember(ext)
        // Resolve the AMO compatibility badge and latest version in the background.
        lookupAmo(ext.id) { addon ->
            if (addon != null) {
                encodeCompat(addon)
                app.mainHandler.post { notifyChanged() }
            }
        }
        try {
            controller().setAllowedInPrivateBrowsing(ext, true)
        } catch (_: Exception) {}
        controller().enable(ext, WebExtensionController.EnableSource.USER).accept(
            { enabledExt ->
                val finalExt = enabledExt ?: ext
                remember(finalExt)
                app.mainHandler.post {
                    notifyChanged()
                    onDone(finalExt, null)
                }
            },
            { err ->
                app.mainHandler.post {
                    notifyChanged()
                    onDone(ext, err)
                }
            }
        )
    }

    fun installFromAmo(addon: AmoAddon, onDone: (WebExtension?, Throwable?) -> Unit) {
        val url = addon.installUrl
        if (!url.startsWith("https://")) {
            onDone(null, IllegalArgumentException("AMO did not return an https .xpi URL"))
            return
        }
        controller().install(url).accept(
            { ext ->
                if (ext != null) {
                    encodeCompat(addon)
                    enableAndStore(ext, onDone)
                } else {
                    onDone(null, IllegalStateException("Install returned no extension"))
                }
            },
            { err -> onDone(null, err) }
        )
    }

    fun installFromUrl(url: String, onDone: (WebExtension?, Throwable?) -> Unit) {
        val clean = url.trim()
        if (!clean.startsWith("https://")) {
            onDone(null, IllegalArgumentException("Enter a valid https:// .xpi URL"))
            return
        }
        controller().install(clean).accept(
            { ext ->
                if (ext != null) {
                    // Mark as sideloaded; AMO lookup on update check will refine the badge.
                    app.prefs.setExtensionMeta(extKey(ext.id), "unknown", ext.metaData.version ?: "")
                    enableAndStore(ext, onDone)
                } else {
                    onDone(null, IllegalStateException("Install returned no extension"))
                }
            },
            { err -> onDone(null, err) }
        )
    }

    fun isXpiFileName(name: String?): Boolean = name?.endsWith(".xpi", ignoreCase = true) == true

    private fun copyUriToCache(uri: Uri): File? {
        return try {
            val resolver = app.contentResolver
            val display = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "sideload.xpi"
            val safeName = display.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
            val dir = File(app.cacheDir, "xpi").apply { mkdirs() }
            val outFile = File(dir, if (safeName.endsWith(".xpi", true)) safeName else "$safeName.xpi")
            val input = resolver.openInputStream(uri) ?: return null
            input.use { ins ->
                outFile.outputStream().use { out ->
                    val buf = ByteArray(16384)
                    var total = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_XPI_BYTES) return null
                        out.write(buf, 0, n)
                    }
                }
            }
            if (outFile.length() < 4) null else outFile
        } catch (_: Exception) {
            null
        }
    }

    fun sideloadFromUri(uri: Uri, onDone: (WebExtension?, Throwable?) -> Unit) {
        executor.execute {
            val file = copyUriToCache(uri)
            app.mainHandler.post {
                if (file == null) {
                    onDone(null, IllegalArgumentException("Could not read .xpi file (max 50 MB)"))
                    return@post
                }
                val fileUri = "file://${file.absolutePath}"
                val install = try {
                    try {
                        controller().install(fileUri, WebExtensionController.INSTALLATION_METHOD_FROM_FILE)
                    } catch (_: Throwable) {
                        controller().install(fileUri)
                    }
                } catch (t: Throwable) {
                    onDone(null, t)
                    return@post
                }
                install.accept(
                    { ext ->
                        if (ext != null) {
                            app.prefs.setExtensionMeta(extKey(ext.id), "unknown", ext.metaData.version ?: "")
                            enableAndStore(ext, onDone)
                        } else {
                            onDone(null, IllegalStateException("Sideload returned no extension"))
                        }
                    },
                    { err -> onDone(null, err) }
                )
            }
        }
    }

    fun sideloadFromFile(file: File, onDone: (WebExtension?, Throwable?) -> Unit) {
        sideloadFromUri(Uri.fromFile(file), onDone)
    }

    fun uninstall(ext: WebExtension, onDone: (Boolean, Throwable?) -> Unit) {
        controller().uninstall(ext).accept(
            {
                app.installedExtensionsCache.remove(ext.id.lowercase())
                app.mainHandler.post {
                    notifyChanged()
                    onDone(true, null)
                }
            },
            { err ->
                app.mainHandler.post { onDone(false, err) }
            }
        )
    }

    fun installCatalogItem(url: String, onDone: (WebExtension?, Throwable?) -> Unit) {
        installFromUrl(url, onDone)
    }

    /**
     * Checks AMO for newer versions of all installed non-built-in extensions.
     * Foreground-only and throttled to once a day unless [force] is true.
     */
    fun checkForUpdates(force: Boolean, onDone: (ExtensionUpdateStatus) -> Unit = {}) {
        if (!app.isGeckoReady()) {
            onDone(ExtensionUpdateStatus(0, 0, 0, "Browser engine is not ready yet"))
            return
        }
        // Background add-on checks are non-urgent and can compete with page traffic on
        // metered mobile networks. User-triggered checks (force=true) remain available.
        if (!force && !hasUnmeteredNetwork()) {
            onDone(ExtensionUpdateStatus(0, 0, 0, "Automatic check deferred until Wi-Fi"))
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - app.prefs.lastExtensionUpdateCheckMs < UPDATE_INTERVAL_MS) {
            onDone(ExtensionUpdateStatus(0, 0, 0, "Up to date"))
            return
        }
        controller().list().accept(
            { installed ->
                if (installed.isNullOrEmpty()) {
                    app.prefs.lastExtensionUpdateCheckMs = now
                    onDone(ExtensionUpdateStatus(0, 0, 0, "No installed extensions"))
                    return@accept
                }
                val targets = installed.filter { !it.isBuiltIn }
                if (targets.isEmpty()) {
                    app.prefs.lastExtensionUpdateCheckMs = now
                    onDone(ExtensionUpdateStatus(0, 0, 0, "No user extensions installed"))
                    return@accept
                }
                executor.execute {
                    var checked = 0
                    val available = ArrayList<Pair<WebExtension, AmoAddon>>()
                    for (ext in targets) {
                        val addon = lookupBlocking(ext.id) ?: continue
                        checked++
                        val current = ext.metaData.version.orEmpty()
                        if (AmoApi.isNewerVersion(addon.version, current)) {
                            available.add(ext to addon)
                        }
                    }
                    app.mainHandler.post {
                        app.prefs.lastExtensionUpdateCheckMs = System.currentTimeMillis()
                        if (available.isEmpty()) {
                            onDone(ExtensionUpdateStatus(checked, 0, 0, if (checked == 0) "AMO check unavailable" else "All extensions up to date"))
                            return@post
                        }
                        var completed = 0
                        var updated = 0
                        for ((ext, addon) in available) {
                            controller().update(ext).accept(
                                { updatedExt ->
                                    if (updatedExt != null) {
                                        remember(updatedExt)
                                        encodeCompat(addon)
                                        updated++
                                    }
                                    completed++
                                    if (completed >= available.size) {
                                        notifyChanged()
                                        onDone(ExtensionUpdateStatus(checked, updated, available.size, "Updated $updated extension(s)"))
                                    }
                                },
                                {
                                    completed++
                                    if (completed >= available.size) {
                                        notifyChanged()
                                        onDone(ExtensionUpdateStatus(checked, updated, available.size, "Update failed for ${available.size - updated} extension(s)"))
                                    }
                                }
                            )
                        }
                    }
                }
            },
            { err ->
                onDone(ExtensionUpdateStatus(0, 0, 0, "Update check failed: ${err?.message ?: "network error"}"))
            }
        )
    }

    private fun hasUnmeteredNetwork(): Boolean {
        return try {
            val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (_: Exception) {
            false
        }
    }

    private fun httpGet(url: String, timeoutMs: Int = 12000): Pair<Int, String?> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
                // AMO's search/detail API already responds with JSON; use HttpURLConnection defaults.
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val stream = conn.inputStream
                val bytes = stream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > 3 * 1024 * 1024) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                code to String(bytes, Charsets.UTF_8)
            } else {
                code to null
            }
        } catch (_: Exception) {
            0 to null
        } finally {
            conn?.disconnect()
        }
    }
}
