package com.botova.browser

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import java.util.ArrayDeque

data class ConsoleEntry(val level: String, val text: String, val timestamp: Long)
data class NetEntry(
    val url: String,
    val method: String,
    val resType: String,
    val status: Int,
    val blocked: Boolean,
    val reason: String,
    val durationMs: Int,
    val reqHeaders: String,
    val resHeaders: String,
    val hasAuth: Boolean,
    val timestamp: Long
)
data class ElementInfo(
    val tag: String,
    val id: String,
    val classes: String,
    val size: String,
    val display: String,
    val color: String,
    val bg: String,
    val font: String,
    val html: String
)
data class AuthTokenItem(
    val source: String,
    val key: String,
    val value: String,
    val decodedJwt: String
)
data class StorageSnapshot(
    val origin: String,
    val cookies: String,
    val cookiePairs: List<Pair<String, String>>,
    val local: List<Pair<String, String>>,
    val session: List<Pair<String, String>>,
    val authTokens: List<AuthTokenItem>
)
data class PageAuditInfo(
    val title: String,
    val url: String,
    val protocol: String,
    val viewport: String,
    val scripts: Int,
    val iframes: Int,
    val forms: Int,
    val links: Int,
    val images: Int,
    val cookiesCount: Int
)

class ShieldBridge(
    private val runtimeProvider: () -> GeckoRuntime,
    private val prefs: PrefsManager
) {
    companion object {
        private const val MAX_LOG_ITEMS = 160
        private const val CHUNK_SIZE = 1500
        private const val MAX_TEXT_LEN = 2048
        private const val MAX_SOURCE_LEN = 18000
        private val ALLOWED_CONSOLE_LEVELS = setOf("log", "info", "warn", "error", "result", "input")
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var nativePort: WebExtension.Port? = null
    @Volatile
    private var pendingDomains: List<String>? = null
    @Volatile
    private var pushGeneration: Int = 0
    @Volatile
    var loadedRuleCount: Int = 0
        private set
    @Volatile
    var devToolsOpen: Boolean = false
        private set

    val consoleLogs = ArrayDeque<ConsoleEntry>(MAX_LOG_ITEMS)
    val networkLogs = ArrayDeque<NetEntry>(MAX_LOG_ITEMS)
    var lastElement: ElementInfo? = null
        private set
    var lastStorage: StorageSnapshot? = null
        private set
    var lastSourceHtml: String = ""
        private set
    var lastAudit: PageAuditInfo? = null
        private set

    var onBlockedHit: ((count: Int) -> Unit)? = null
    var onConsoleUpdate: (() -> Unit)? = null
    var onNetworkUpdate: (() -> Unit)? = null
    var onElementInspected: ((ElementInfo) -> Unit)? = null
    var onStorageLoaded: ((StorageSnapshot) -> Unit)? = null
    var onSourceLoaded: ((String) -> Unit)? = null
    var onAuditLoaded: ((PageAuditInfo) -> Unit)? = null
    var onRulesSyncedToEngine: ((Int) -> Unit)? = null
    var onCredentialDetected: ((url: String, title: String, username: String, password: String) -> Unit)? = null

    fun setDevToolsOpen(open: Boolean) {
        if (devToolsOpen == open) return
        devToolsOpen = open
        pushConfig()
    }

    fun install() {
        runtimeProvider().webExtensionController
            .installBuiltIn("resource://android/assets/extensions/botova_shield/")
            .accept(
                { ext ->
                    if (ext != null) {
                        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
                            override fun onConnect(port: WebExtension.Port) {
                                nativePort = port
                                port.setDelegate(portDelegate)
                                pushConfig()
                                pendingDomains?.let { pushDomains(it) }
                            }
                        }, "botova")
                    }
                },
                { err ->
                    appendConsole("error", "Shield extension init failed: ${err?.message}")
                }
            )
    }

    private val portDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val obj = message as? JSONObject ?: return
            when (obj.optString("type")) {
                "ready" -> {
                    pushConfig()
                    pendingDomains?.let { pushDomains(it) }
                }
                "domainsReady" -> {
                    loadedRuleCount = obj.optInt("count", 0).coerceAtLeast(0)
                    mainHandler.post { onRulesSyncedToEngine?.invoke(loadedRuleCount) }
                }
                "credential_detected" -> {
                    if (prefs.passwordAutoSaveEnabled) {
                        val url = obj.optString("url", "").take(2048)
                        val title = obj.optString("title", "").take(512)
                        val user = obj.optString("username", "").take(512)
                        val pass = obj.optString("password", "").take(1024)
                        val validScheme = url.startsWith("https://") || url.startsWith("http://")
                        if (validScheme && pass.isNotEmpty()) {
                            mainHandler.post {
                                onCredentialDetected?.invoke(url, title, user, pass)
                            }
                        }
                    }
                }
                "blockedBatch" -> {
                    val c = obj.optInt("count", 1).coerceIn(1, 500)
                    prefs.totalBlockedCount = prefs.totalBlockedCount + c.toLong()
                    mainHandler.post { onBlockedHit?.invoke(c) }
                }
                "net" -> {
                    val blocked = obj.optBoolean("blocked", false)
                    if (blocked) {
                        prefs.incrementBlocked()
                        mainHandler.post { onBlockedHit?.invoke(1) }
                    }
                    if (!devToolsOpen) return
                    val entry = NetEntry(
                        url = obj.optString("url").take(2048),
                        method = obj.optString("method", "GET").take(16),
                        resType = obj.optString("resType", "other").take(32),
                        status = obj.optInt("status", 0),
                        blocked = blocked,
                        reason = obj.optString("reason", "").take(128),
                        durationMs = obj.optInt("durationMs", 0).coerceAtLeast(0),
                        reqHeaders = obj.optString("reqHeaders", "").take(4096),
                        resHeaders = obj.optString("resHeaders", "").take(4096),
                        hasAuth = obj.optBoolean("hasAuth", false),
                        timestamp = System.currentTimeMillis()
                    )
                    synchronized(networkLogs) {
                        if (networkLogs.size >= MAX_LOG_ITEMS) networkLogs.removeFirst()
                        networkLogs.addLast(entry)
                    }
                    mainHandler.post { onNetworkUpdate?.invoke() }
                }
                "console" -> {
                    if (!devToolsOpen) return
                    val lvl = obj.optString("level", "log").let {
                        if (it in ALLOWED_CONSOLE_LEVELS) it else "log"
                    }
                    appendConsole(lvl, obj.optString("text", "").take(MAX_TEXT_LEN))
                }
                "element" -> {
                    if (!devToolsOpen) return
                    val info = ElementInfo(
                        tag = obj.optString("tag").take(64),
                        id = obj.optString("id").take(128),
                        classes = obj.optString("classes").take(256),
                        size = obj.optString("size").take(64),
                        display = obj.optString("display").take(64),
                        color = obj.optString("color").take(64),
                        bg = obj.optString("bg").take(64),
                        font = obj.optString("font").take(128),
                        html = obj.optString("html").take(1200)
                    )
                    lastElement = info
                    mainHandler.post { onElementInspected?.invoke(info) }
                }
                "storage" -> {
                    if (!devToolsOpen) return
                    fun parsePairs(arr: JSONArray?): List<Pair<String, String>> {
                        val out = mutableListOf<Pair<String, String>>()
                        if (arr != null) {
                            val limit = minOf(arr.length(), 80)
                            for (i in 0 until limit) {
                                val item = arr.optJSONObject(i) ?: continue
                                out.add(item.optString("k").take(128) to item.optString("v").take(300))
                            }
                        }
                        return out
                    }
                    val tokens = mutableListOf<AuthTokenItem>()
                    val ta = obj.optJSONArray("authTokens")
                    if (ta != null) {
                        val limit = minOf(ta.length(), 30)
                        for (i in 0 until limit) {
                            val item = ta.optJSONObject(i) ?: continue
                            tokens.add(
                                AuthTokenItem(
                                    source = item.optString("src").take(32),
                                    key = item.optString("k").take(128),
                                    value = item.optString("v").take(260),
                                    decodedJwt = item.optString("jwt").take(400)
                                )
                            )
                        }
                    }
                    val snap = StorageSnapshot(
                        origin = obj.optString("origin").take(256),
                        cookies = obj.optString("cookies").take(MAX_TEXT_LEN),
                        cookiePairs = parsePairs(obj.optJSONArray("cookiePairs")),
                        local = parsePairs(obj.optJSONArray("local")),
                        session = parsePairs(obj.optJSONArray("session")),
                        authTokens = tokens
                    )
                    lastStorage = snap
                    mainHandler.post { onStorageLoaded?.invoke(snap) }
                }
                "source" -> {
                    if (!devToolsOpen) return
                    lastSourceHtml = obj.optString("html").take(MAX_SOURCE_LEN)
                    mainHandler.post { onSourceLoaded?.invoke(lastSourceHtml) }
                }
                "audit" -> {
                    if (!devToolsOpen) return
                    val audit = PageAuditInfo(
                        title = obj.optString("title").take(256),
                        url = obj.optString("url").take(2048),
                        protocol = obj.optString("protocol").take(16),
                        viewport = obj.optString("viewport").take(64),
                        scripts = obj.optInt("scripts").coerceAtLeast(0),
                        iframes = obj.optInt("iframes").coerceAtLeast(0),
                        forms = obj.optInt("forms").coerceAtLeast(0),
                        links = obj.optInt("links").coerceAtLeast(0),
                        images = obj.optInt("images").coerceAtLeast(0),
                        cookiesCount = obj.optInt("cookiesCount").coerceAtLeast(0)
                    )
                    lastAudit = audit
                    mainHandler.post { onAuditLoaded?.invoke(audit) }
                }
            }
        }

        override fun onDisconnect(port: WebExtension.Port) {
            if (nativePort == port) nativePort = null
        }
    }

    private fun appendConsole(level: String, text: String) {
        synchronized(consoleLogs) {
            if (consoleLogs.size >= MAX_LOG_ITEMS) consoleLogs.removeFirst()
            consoleLogs.addLast(ConsoleEntry(level, text, System.currentTimeMillis()))
        }
        if (devToolsOpen) {
            mainHandler.post { onConsoleUpdate?.invoke() }
        }
    }

    fun pushConfig() {
        try { BotovaApp.instance.nsfwGuardBridge.pushState() } catch (_: Exception) {}
        val port = nativePort ?: return
        val pausedArr = JSONArray()
        prefs.getPausedHosts().forEach { pausedArr.put(it) }
        val msg = JSONObject()
            .put("cmd", "config")
            .put("adBlockEnabled", prefs.adBlockEnabled)
            .put("blockGoogleSso", prefs.blockGoogleSso)
            .put("passwordAutoSaveEnabled", prefs.passwordAutoSaveEnabled)
            .put("stripTrackingParams", prefs.stripTrackingParams)
            .put("forcedDark", prefs.forcedDark)
            .put("devToolsOpen", devToolsOpen)
            .put("pausedHosts", pausedArr)
        mainHandler.post {
            try { port.postMessage(msg) } catch (_: Exception) {}
        }
    }

    fun pushDomains(domains: List<String>) {
        pendingDomains = domains
        val gen = ++pushGeneration
        mainHandler.post {
            val port = nativePort ?: return@post
            try {
                port.postMessage(JSONObject().put("cmd", "domainsReset"))
            } catch (_: Exception) {
                return@post
            }
            if (domains.isEmpty()) {
                try {
                    port.postMessage(JSONObject().put("cmd", "domainsChunk").put("data", "").put("done", true))
                } catch (_: Exception) {}
                return@post
            }
            sendNextChunk(domains, 0, gen)
        }
    }

    private fun sendNextChunk(domains: List<String>, startIdx: Int, gen: Int) {
        if (gen != pushGeneration) return
        val port = nativePort ?: return
        val end = minOf(startIdx + CHUNK_SIZE, domains.size)
        val chunk = domains.subList(startIdx, end).joinToString("\n")
        val done = end >= domains.size
        try {
            port.postMessage(
                JSONObject()
                    .put("cmd", "domainsChunk")
                    .put("data", chunk)
                    .put("done", done)
            )
        } catch (_: Exception) {
            return
        }
        if (!done) {
            mainHandler.postDelayed({ sendNextChunk(domains, end, gen) }, 20L)
        }
    }

    fun evalJs(code: String) {
        appendConsole("input", "> $code")
        sendCmd(JSONObject().put("cmd", "evalJs").put("code", code))
    }

    fun setInspector(enabled: Boolean) {
        sendCmd(JSONObject().put("cmd", "toggleInspector").put("enabled", enabled))
    }

    fun removeInspectedElement() {
        sendCmd(JSONObject().put("cmd", "removeInspected"))
    }

    fun editInspectedElement(cssText: String?, text: String?) {
        val obj = JSONObject().put("cmd", "editElement")
        if (cssText != null) obj.put("cssText", cssText)
        if (text != null) obj.put("text", text)
        sendCmd(obj)
    }

    fun requestStorage() = sendCmd(JSONObject().put("cmd", "getStorage"))
    fun setCookie(name: String, value: String) = sendCmd(JSONObject().put("cmd", "setCookie").put("name", name).put("value", value))
    fun deleteCookie(name: String) = sendCmd(JSONObject().put("cmd", "deleteCookie").put("name", name))
    fun setStorageItem(store: String, key: String, value: String) = sendCmd(JSONObject().put("cmd", "setStorageItem").put("store", store).put("key", key).put("value", value))
    fun deleteStorageItem(store: String, key: String) = sendCmd(JSONObject().put("cmd", "deleteStorageItem").put("store", store).put("key", key))
    fun clearPageStorage() = sendCmd(JSONObject().put("cmd", "clearStorage"))
    fun requestSource() = sendCmd(JSONObject().put("cmd", "getSource"))
    fun requestAudit() = sendCmd(JSONObject().put("cmd", "getAudit"))
    fun toggleReaderMode() = sendCmd(JSONObject().put("cmd", "toggleReader"))

    fun clearLogs() {
        synchronized(consoleLogs) { consoleLogs.clear() }
        synchronized(networkLogs) { networkLogs.clear() }
        onConsoleUpdate?.invoke()
        onNetworkUpdate?.invoke()
    }

    private fun sendCmd(payload: JSONObject) {
        val port = nativePort ?: return
        mainHandler.post {
            try { port.postMessage(payload) } catch (_: Exception) {}
        }
    }
}
