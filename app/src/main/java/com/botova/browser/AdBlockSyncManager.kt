package com.botova.browser

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class AdRepoSource(
    val id: String,
    val name: String,
    val repoSlug: String,
    val rawUrl: String
)

data class SyncStatus(
    val domainCount: Int,
    val lastSyncMs: Long,
    val syncing: Boolean,
    val summary: String
)

/**
 * Foreground-only GitHub ad-block filter list synchronizer powered by Rust + C (libbotova_core.so).
 * Syncs automatically when opening the app at most once a day (zero background services).
 * The user can force a manual refresh anytime with "Sync now".
 */
class AdBlockSyncManager(
    private val context: Context,
    private val prefs: PrefsManager
) {
    companion object {
        const val SYNC_INTERVAL_MS = 24L * 60L * 60L * 1000L // 24 hours (daily)
        private const val MAX_DOMAINS_CAP = 60_000
        private const val CACHE_FILE = "botova_adblock_domains.txt"

        val REPO_EASYLIST = AdRepoSource(
            id = "easylist",
            name = "EasyList",
            repoSlug = "easylist/easylist",
            rawUrl = "https://easylist.to/easylist/easylist.txt"
        )
        val REPO_EASYPRIVACY = AdRepoSource(
            id = "easyprivacy",
            name = "EasyPrivacy",
            repoSlug = "easylist/easyprivacy",
            rawUrl = "https://easylist.to/easylist/easyprivacy.txt"
        )
        val REPO_OISD = AdRepoSource(
            id = "oisd",
            name = "OISD Big",
            repoSlug = "sjhgvr/oisd",
            rawUrl = "https://big.oisd.nl/"
        )

        val REPO_ADAWAY = AdRepoSource(
            id = "adaway",
            name = "AdAway Hosts",
            repoSlug = "AdAway/adaway.github.io",
            rawUrl = "https://raw.githubusercontent.com/AdAway/adaway.github.io/master/hosts.txt"
        )
        val REPO_ANUDEEP = AdRepoSource(
            id = "anudeep",
            name = "AnudeepND AdServers",
            repoSlug = "anudeepND/blacklist",
            rawUrl = "https://raw.githubusercontent.com/anudeepND/blacklist/master/adservers.txt"
        )
        val REPO_STEVENBLACK = AdRepoSource(
            id = "stevenblack",
            name = "StevenBlack Unified",
            repoSlug = "StevenBlack/hosts",
            rawUrl = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
        )
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val isSyncing = AtomicBoolean(false)
    @Volatile
    private var cachedDomains: List<String> = emptyList()
    @Volatile
    private var lastSummary: String = "Rust shield active"

    private val listeners = mutableListOf<(SyncStatus, List<String>?) -> Unit>()

    fun addListener(l: (SyncStatus, List<String>?) -> Unit) {
        synchronized(listeners) { listeners.add(l) }
    }

    fun getStatus(): SyncStatus = SyncStatus(
        domainCount = cachedDomains.size,
        lastSyncMs = prefs.lastAdSyncTimeMs,
        syncing = isSyncing.get(),
        summary = lastSummary
    )

    fun loadInitialAsync(onLoaded: (List<String>) -> Unit) {
        executor.execute {
            val file = File(context.filesDir, CACHE_FILE)
            val sb = StringBuilder(65536)
            appendBundledFallback(sb)
            if (file.exists() && file.length() > 0) {
                try {
                    sb.append('\n').append(file.readText())
                } catch (_: Exception) {}
            }
            val list = parseViaNativeCore(sb.toString())
            lastSummary = if (file.exists()) "Cached ${list.size} rules (Rust)" else "Offline shield (${list.size} rules)"
            cachedDomains = list
            notifyListeners(list)
            onLoaded(list)
        }
    }

    fun syncIfDue(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val elapsed = now - prefs.lastAdSyncTimeMs
        if (!force && elapsed < SYNC_INTERVAL_MS) return
        // Large filter-list downloads can compete with page loads on metered mobile data.
        // Automatic sync waits for Wi-Fi/unmetered access; an explicit "Sync now" still works.
        if (!force && !isUnmeteredNetworkAvailable()) return
        if (!isNetworkAvailable()) {
            if (force) {
                lastSummary = "Offline — using cached rules"
                notifyListeners(null)
            }
            return
        }
        if (!isSyncing.compareAndSet(false, true)) return

        lastSummary = "Syncing EasyList, EasyPrivacy, OISD..."
        notifyListeners(null)

        executor.execute {
            try {
                val sources = getActiveSources()
                val sb = StringBuilder(131072)
                appendBundledFallback(sb)

                var fetchedCount = 0
                var updatedAny = false

                for (src in sources) {
                    val repoCache = File(context.filesDir, "repo_${src.id}.txt")
                    val fetched = fetchRepoToFile(src, repoCache)
                    if (fetched) {
                        updatedAny = true
                        fetchedCount++
                    } else if (repoCache.exists()) {
                        fetchedCount++
                    }
                    if (repoCache.exists()) {
                        try {
                            sb.append('\n').append(repoCache.readText())
                        } catch (_: Exception) {}
                    }
                }

                val finalList = parseViaNativeCore(sb.toString())

                val tmp = File(context.filesDir, "$CACHE_FILE.tmp")
                val target = File(context.filesDir, CACHE_FILE)
                tmp.writeText(finalList.joinToString("\n"))
                if (target.exists()) target.delete()
                tmp.renameTo(target)

                cachedDomains = finalList
                prefs.lastAdSyncTimeMs = System.currentTimeMillis()
                lastSummary = if (updatedAny) {
                    "Synced ${finalList.size} rules from $fetchedCount GitHub repos"
                } else {
                    "Up to date (${finalList.size} rules)"
                }
                notifyListeners(finalList)
            } catch (e: Exception) {
                lastSummary = "Sync skipped: ${e.message ?: "network error"}"
                notifyListeners(null)
            } finally {
                isSyncing.set(false)
                notifyListeners(null)
            }
        }
    }

    private fun parseViaNativeCore(rawText: String): List<String> {
        if (NativeCore.isLoaded) {
            val joined = NativeCore.parseAndLoadHosts(rawText, MAX_DOMAINS_CAP)
            if (joined.isNotEmpty()) {
                return joined.split('\n')
            }
        }
        return AdBlockHostParser.parseHosts(rawText, MAX_DOMAINS_CAP)
    }

    private fun getActiveSources(): List<AdRepoSource> {
        val list = mutableListOf<AdRepoSource>()
        if (prefs.repoEasyListEnabled) list.add(REPO_EASYLIST)
        if (prefs.repoEasyPrivacyEnabled) list.add(REPO_EASYPRIVACY)
        if (prefs.repoOisdEnabled) list.add(REPO_OISD)
        if (prefs.repoAdAwayEnabled) list.add(REPO_ADAWAY)
        if (prefs.repoAnudeepEnabled) list.add(REPO_ANUDEEP)
        if (prefs.repoStevenBlackEnabled) list.add(REPO_STEVENBLACK)
        val custom = prefs.customRepoUrl
        if (custom.startsWith("https://")) {
            list.add(AdRepoSource("custom", "Custom GitHub List", "Custom", custom))
        }
        return list
    }

    private fun fetchRepoToFile(src: AdRepoSource, dest: File): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(src.rawUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 12000
                requestMethod = "GET"
                // Preserve If-None-Match below: it avoids downloading unchanged filter lists.
                val etag = prefs.getEtag(src.id)
                if (!etag.isNullOrEmpty() && dest.exists()) {
                    setRequestProperty("If-None-Match", etag)
                }
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) return false
            if (code in 200..299) {
                val tmp = File(dest.parentFile, "${dest.name}.tmp")
                val maxBytes = 12L * 1024L * 1024L
                var totalRead = 0L
                var exceeded = false
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            totalRead += n
                            if (totalRead > maxBytes) {
                                exceeded = true
                                break
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }
                if (exceeded) {
                    tmp.delete()
                    return false
                }
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
                conn.getHeaderField("ETag")?.let { prefs.setEtag(src.id, it) }
                true
            } else false
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun appendBundledFallback(out: StringBuilder) {
        try {
            BufferedReader(InputStreamReader(context.assets.open("adblock_fallback.txt"))).use {
                out.append(it.readText())
            }
        } catch (_: Exception) {}
    }

    private fun isUnmeteredNetworkAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (_: Exception) {
            false
        }
    }

    private fun isNetworkAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    private fun notifyListeners(domains: List<String>?) {
        val status = getStatus()
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { it(status, domains) }
    }
}


/**
 * Pure, unit-testable fallback host-list parser handling hosts-file lines,
 * inline `#` comments, tab/space delimiters, and loopback exclusions.
 */
object AdBlockHostParser {
    private val IGNORED_HOSTS = setOf(
        "0.0.0.0", "127.0.0.1", "localhost", "localhost.localdomain",
        "local", "broadcasthost", "ip6-localhost", "ip6-loopback"
    )
    private val HOST_TOKEN_REGEX = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    fun parseHosts(rawText: String, maxCap: Int): List<String> {
        if (rawText.isBlank() || maxCap <= 0) return emptyList()
        val set = LinkedHashSet<String>(minOf(maxCap, 4096))
        rawText.lineSequence().forEach { rawLine ->
            if (set.size >= maxCap) return@forEach
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!") || trimmed.startsWith("[") || trimmed.startsWith("@@")) {
                return@forEach
            }
            // Skip cosmetic & procedural rules before stripping '#' comments (fixes BOT-010).
            if (trimmed.contains("##") || trimmed.contains("#@#") || trimmed.contains("#?#")) {
                return@forEach
            }
            val withoutComment = trimmed.substringBefore('#').trim().lowercase()
            if (withoutComment.length < 4) return@forEach
            if (withoutComment.startsWith("||")) {
                val rest = withoutComment.substring(2)
                val end = rest.indexOfAny(charArrayOf('^', '/', '$')).let { if (it < 0) rest.length else it }
                val candidate = rest.substring(0, end).trimEnd('.')
                if (candidate.length in 4..253 && candidate !in IGNORED_HOSTS && HOST_TOKEN_REGEX.matches(candidate)) {
                    set.add(candidate)
                }
                return@forEach
            }
            val parts = withoutComment.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) return@forEach
            val rawCandidate = when {
                parts.size == 1 -> parts[0]
                parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::1" || parts[0] == "::" -> parts[1]
                else -> parts.last()
            }
            val candidate = rawCandidate.substringBefore('^').substringBefore('/').substringBefore('$').trimEnd('.')
            if (candidate.length in 4..253 && candidate !in IGNORED_HOSTS && HOST_TOKEN_REGEX.matches(candidate)) {
                set.add(candidate)
            }
        }
        return set.toList()
    }
}
