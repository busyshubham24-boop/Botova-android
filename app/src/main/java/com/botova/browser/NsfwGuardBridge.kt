package com.botova.browser

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/**
 * Native bridge for the bundled botova_nsfw_guard built-in WebExtension.
 * Keeps the adult content filter state synced in real time with zero external dependencies.
 */
class NsfwGuardBridge(
    private val runtimeProvider: () -> GeckoRuntime,
    private val prefs: PrefsManager
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var nativePort: WebExtension.Port? = null

    var onNsfwBlocked: ((url: String) -> Unit)? = null

    fun install() {
        runtimeProvider().webExtensionController
            .installBuiltIn("resource://android/assets/extensions/botova_nsfw_guard/")
            .accept(
                { ext ->
                    if (ext != null) {
                        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
                            override fun onConnect(port: WebExtension.Port) {
                                nativePort = port
                                port.setDelegate(object : WebExtension.PortDelegate {
                                    override fun onPortMessage(message: Any, p: WebExtension.Port) {
                                        val obj = message as? JSONObject ?: return
                                        when (obj.optString("type")) {
                                            "ready" -> pushState()
                                            "nsfwBlocked" -> {
                                                val u = obj.optString("url", "")
                                                mainHandler.post { onNsfwBlocked?.invoke(u) }
                                            }
                                        }
                                    }

                                    override fun onDisconnect(p: WebExtension.Port) {
                                        if (nativePort == p) nativePort = null
                                    }
                                })
                                pushState()
                            }
                        }, "botova_nsfw")
                    }
                },
                {}
            )
    }

    fun pushState() {
        val port = nativePort ?: return
        val msg = JSONObject()
            .put("cmd", "setEnabled")
            .put("enabled", prefs.nsfwFilterEnabled)
        mainHandler.post {
            try { port.postMessage(msg) } catch (_: Exception) {}
        }
    }
}
