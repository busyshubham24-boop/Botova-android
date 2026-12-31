package com.botova.browser

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * First-class extension UI host:
 * - ActionDelegate: toolbar action strip icons with badges and popup sheets
 * - TabDelegate: tabs.create / options_ui handling
 * - per-session action delegate wiring for installed WebExtensions
 */
class ExtensionUiCoordinator(
    private val activity: Activity,
    private val app: BotovaApp,
    private val popupHost: FrameLayout,
    private val activeSessionProvider: () -> GeckoSession?,
    private val activePrivateProvider: () -> Boolean,
    private val onCreateExtensionTab: (url: String, isPrivate: Boolean) -> GeckoSession?,
    private val onOpenUrlInNewTab: (String) -> Unit,
    private val onChromeChanged: () -> Unit
) {
    val actionStrip: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        visibility = View.GONE
        setPadding(UiKit.dp(activity, 10), 0, UiKit.dp(activity, 10), UiKit.dp(activity, 3))
    }

    val indicatorButton: FrameLayout = FrameLayout(activity).apply {
        layoutParams = LinearLayout.LayoutParams(UiKit.dp(activity, 28), UiKit.dp(activity, 28))
        background = UiKit.roundedBg(activity, Color.TRANSPARENT, 9)
        alpha = 0.48f
        contentDescription = "Extension status"
        addView(UiKit.label(activity, "↓", 18f, UiKit.TEXT_SECONDARY, bold = true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            layoutParams = FrameLayout.LayoutParams(UiKit.dp(activity, 22), UiKit.dp(activity, 24), Gravity.CENTER)
        })
        setOnClickListener { openExtensionSidebar() }
    }

    private var extensionSidebar: View? = null
    val isSidebarOpen: Boolean get() = extensionSidebar != null
    private val actionDelegates = HashMap<String, WebExtension.ActionDelegate>()
    private val defaultBrowserActions = LinkedHashMap<String, WebExtension.Action>()
    private val sessionBrowserActions = LinkedHashMap<String, Pair<GeckoSession, WebExtension.Action>>()
    private val pageActions = LinkedHashMap<String, Pair<GeckoSession?, WebExtension.Action>>()
    private val attachedInstances = HashMap<String, WebExtension>()

    private var popupOverlay: FrameLayout? = null
    private var popupGeckoView: GeckoView? = null
    private var popupSession: GeckoSession? = null
    private var popupExtId: String? = null
    private var popupShowing: Boolean = false
    private var lastSig: String = ""
    @Volatile private var installedExtensionsLoaded = false
    @Volatile private var installedExtensionsLoadInFlight = false
    @Volatile private var installedExtensionsForceRefreshPending = false

    /**
     * Enumerating every installed add-on is not a resume-time operation. Load once per runtime;
     * force a refresh only after an install, removal, update, or explicit extension change.
     */
    @Synchronized
    fun syncInstalledExtensions(force: Boolean = false) {
        if (!app.isGeckoReady()) return
        if (installedExtensionsLoadInFlight) {
            if (force) installedExtensionsForceRefreshPending = true
            return
        }
        if (installedExtensionsLoaded && !force) return
        installedExtensionsLoadInFlight = true
        try {
            app.geckoRuntime.webExtensionController.list().accept(
                { list ->
                    activity.runOnUiThread {
                        val refreshAgain = synchronized(this) {
                            installedExtensionsLoadInFlight = false
                            if (list != null) installedExtensionsLoaded = true
                            val pending = installedExtensionsForceRefreshPending
                            installedExtensionsForceRefreshPending = false
                            pending
                        }
                        list?.forEach { ext ->
                            app.installedExtensionsCache[ext.id.lowercase()] = ext
                            attach(ext)
                        }
                        render()
                        if (refreshAgain) syncInstalledExtensions(force = true)
                    }
                },
                {
                    val refreshAgain = synchronized(this) {
                        installedExtensionsLoadInFlight = false
                        val pending = installedExtensionsForceRefreshPending
                        installedExtensionsForceRefreshPending = false
                        pending
                    }
                    if (refreshAgain) activity.runOnUiThread {
                        syncInstalledExtensions(force = true)
                    }
                }
            )
        } catch (_: Exception) {
            installedExtensionsLoadInFlight = false
        }
    }

    fun attach(ext: WebExtension) {
        val key = ext.id.lowercase()
        app.installedExtensionsCache[key] = ext
        // Re-attach delegates when Gecko hands us a new WebExtension instance (for example after an update).
        if (attachedInstances[key] === ext) return
        attachedInstances[key] = ext
        val actionDelegate = object : WebExtension.ActionDelegate {
            override fun onBrowserAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action
            ) {
                activity.runOnUiThread {
                    if (session == null) {
                        defaultBrowserActions[extension.id.lowercase()] = action
                    } else if (session === activeSessionProvider()) {
                        sessionBrowserActions[extension.id.lowercase()] = session to action
                    }
                    render()
                }
            }

            override fun onPageAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action
            ) {
                activity.runOnUiThread {
                    if (session == null) {
                        pageActions[extension.id.lowercase()] = null to action
                    } else if (session === activeSessionProvider()) {
                        pageActions[extension.id.lowercase()] = session to action
                    }
                    render()
                }
            }

            override fun onTogglePopup(
                extension: WebExtension,
                action: WebExtension.Action
            ): GeckoResult<GeckoSession>? = showPopup(extension, action, force = false)

            override fun onOpenPopup(
                extension: WebExtension,
                action: WebExtension.Action
            ): GeckoResult<GeckoSession>? = showPopup(extension, action, force = true)
        }
        val tabDelegate = object : WebExtension.TabDelegate {
            override fun onNewTab(
                source: WebExtension,
                createDetails: WebExtension.CreateTabDetails
            ): GeckoResult<GeckoSession>? {
                val url = createDetails.url ?: "about:blank"
                val priv = createDetails.cookieStoreId?.contains("private", true) == true ||
                    activePrivateProvider()
                val session = onCreateExtensionTab(url, priv) ?: return GeckoResult.fromValue(null)
                return GeckoResult.fromValue(session)
            }

            override fun onOpenOptionsPage(source: WebExtension) {
                val url = source.metaData.optionsPageUrl
                if (!url.isNullOrBlank()) {
                    activity.runOnUiThread { onOpenUrlInNewTab(url) }
                }
            }
        }
        actionDelegates[key] = actionDelegate
        try {
            ext.setActionDelegate(actionDelegate)
        } catch (_: Exception) {}
        try {
            ext.setTabDelegate(tabDelegate)
        } catch (_: Exception) {}
    }

    fun attachToSession(session: GeckoSession) {
        val controller = try { session.webExtensionController } catch (_: Exception) { null } ?: return
        app.installedExtensionsCache.values.forEach { ext ->
            if (!ext.metaData.enabled) return@forEach
            val delegate = actionDelegates[ext.id.lowercase()] ?: return@forEach
            try {
                controller.setActionDelegate(ext, delegate)
            } catch (_: Exception) {}
        }
    }

    fun render() {
        val activeSession = activeSessionProvider()
        val keys = LinkedHashSet<String>()
        keys.addAll(defaultBrowserActions.keys)
        sessionBrowserActions.forEach { (k, pair) -> if (pair.first === activeSession) keys.add(k) }
        pageActions.forEach { (k, pair) -> if (pair.first == null || pair.first === activeSession) keys.add(k) }

        val installed = app.installedExtensionsCache.values
            .distinctBy { it.id.lowercase() }
            .sortedBy { it.metaData.name ?: it.id }
        val enabledCount = installed.count { it.metaData.enabled }
        val signature = buildString {
            append(activeSession?.hashCode() ?: 0).append('|').append(enabledCount)
            installed.forEach { append('|').append(it.id).append(':').append(it.metaData.enabled) }
            keys.forEach { append('|').append(it) }
        }
        if (signature == lastSig) return
        lastSig = signature
        actionStrip.removeAllViews()
        actionStrip.visibility = View.GONE
        indicatorButton.visibility = if (installed.isEmpty()) View.GONE else View.VISIBLE
        indicatorButton.alpha = if (installed.isEmpty()) 0.25f else 0.48f
        indicatorButton.contentDescription = "Extensions: $enabledCount active of ${installed.size}"
        if (extensionSidebar != null) openExtensionSidebar()
    }

    private fun openExtensionSidebar() {
        if (activity.isFinishing || activity.isDestroyed) return
        val activeSession = activeSessionProvider()
        extensionSidebar?.let { existing ->
            (existing.parent as? android.view.ViewGroup)?.removeView(existing)
            extensionSidebar = null
        }
        val installed = app.installedExtensionsCache.values
            .distinctBy { it.id.lowercase() }
            .sortedBy { it.metaData.name ?: it.id }
        val enabledCount = installed.count { it.metaData.enabled }
        val scrim = FrameLayout(activity).apply {
            setBackgroundColor(0x55000000)
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            setOnClickListener { closeExtensionSidebar() }
        }
        val panelWidth = minOf(UiKit.dp(activity, 320), activity.resources.displayMetrics.widthPixels - UiKit.dp(activity, 28))
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = UiKit.roundedBg(activity, UiKit.BG_SURFACE, 18, UiKit.BORDER_SUBTLE)
            elevation = UiKit.dp(activity, 18).toFloat()
            setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 14), UiKit.dp(activity, 16), UiKit.dp(activity, 12))
            layoutParams = FrameLayout.LayoutParams(panelWidth, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END).apply {
                topMargin = UiKit.dp(activity, 12)
                bottomMargin = UiKit.dp(activity, 12)
                marginEnd = UiKit.dp(activity, 8)
            }
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titleCol.addView(UiKit.label(activity, "Extensions", 16f, UiKit.TEXT_PRIMARY, bold = true))
        titleCol.addView(UiKit.label(activity, "$enabledCount active · ${installed.size} installed", 11f, UiKit.TEXT_MUTED))
        header.addView(titleCol)
        header.addView(ImageView(activity).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(activity, UiKit.BG_CARD, 9, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(activity, 7), UiKit.dp(activity, 7), UiKit.dp(activity, 7), UiKit.dp(activity, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(activity, 32), UiKit.dp(activity, 32))
            contentDescription = "Close extensions"
            setOnClickListener { closeExtensionSidebar() }
        })
        panel.addView(header)
        panel.addView(UiKit.spacer(activity, 12))
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (installed.isEmpty()) {
            list.addView(UiKit.label(activity, "No extensions installed", 13f, UiKit.TEXT_SECONDARY))
        }
        installed.forEach { ext ->
            val enabled = ext.metaData.enabled
            val action = resolveAction(ext.id.lowercase(), activeSession)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.roundedBg(activity, UiKit.BG_CARD, 12, UiKit.BORDER_SUBTLE)
                setPadding(UiKit.dp(activity, 11), UiKit.dp(activity, 10), UiKit.dp(activity, 10), UiKit.dp(activity, 10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = UiKit.dp(activity, 7) }
            }
            val textCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                if (enabled && action?.enabled != false) {
                    setOnClickListener {
                        try { action?.click() } catch (_: Exception) {}
                        closeExtensionSidebar()
                    }
                }
            }
            textCol.addView(UiKit.label(activity, ext.metaData.name?.takeIf { it.isNotBlank() } ?: ext.id, 13f, UiKit.TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            textCol.addView(UiKit.label(activity, if (!enabled) "Disabled" else if (action != null) "Enabled · tap to run" else "Enabled", 10.5f, UiKit.TEXT_MUTED))
            row.addView(textCol)

            val optionsUrl = ext.metaData.optionsPageUrl
            if (!optionsUrl.isNullOrBlank()) {
                val optionsButton = ImageView(activity).apply {
                    setImageDrawable(UiKit.iconDrawable("settings", UiKit.TEXT_SECONDARY))
                    contentDescription = "Open ${ext.metaData.name ?: "extension"} options"
                    background = UiKit.roundedBg(activity, Color.TRANSPARENT, 8)
                    setPadding(UiKit.dp(activity, 6), UiKit.dp(activity, 6), UiKit.dp(activity, 6), UiKit.dp(activity, 6))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(activity, 32), UiKit.dp(activity, 32))
                    setOnClickListener {
                        closeExtensionSidebar()
                        onOpenUrlInNewTab(optionsUrl)
                    }
                }
                row.addView(optionsButton)
            }

            if (!ext.isBuiltIn) {
                val toggle = android.widget.Switch(activity).apply {
                    isChecked = enabled
                    contentDescription = "Enable ${ext.metaData.name ?: ext.id}"
                    isEnabled = true
                }
                val listener = android.widget.CompoundButton.OnCheckedChangeListener { button, checked ->
                    button.isEnabled = false
                    val controller = try { app.geckoRuntime.webExtensionController } catch (_: Exception) {
                        button.setOnCheckedChangeListener(null)
                        button.isChecked = enabled
                        button.isEnabled = true
                        return@OnCheckedChangeListener
                    }
                    val result = try {
                        if (checked) controller.enable(ext, WebExtensionController.EnableSource.USER)
                        else controller.disable(ext, WebExtensionController.EnableSource.USER)
                    } catch (error: Exception) {
                        null
                    }
                    if (result == null) {
                        button.setOnCheckedChangeListener(null)
                        button.isChecked = enabled
                        button.isEnabled = true
                        SlideNotice.show(activity, "Could not change extension state", "close", UiKit.COLOR_DANGER)
                        return@OnCheckedChangeListener
                    }
                    result.accept(
                        { updated ->
                            activity.runOnUiThread {
                                if (updated != null) app.installedExtensionsCache[updated.id.lowercase()] = updated
                                app.extensionManager.notifyChanged()
                                render()
                            }
                        },
                        {
                            activity.runOnUiThread {
                                button.setOnCheckedChangeListener(null)
                                button.isChecked = enabled
                                button.isEnabled = true
                                SlideNotice.show(activity, "Extension change failed", "close", UiKit.COLOR_DANGER)
                            }
                        }
                    )
                }
                toggle.setOnCheckedChangeListener(listener)
                row.addView(toggle)
            } else {
                row.addView(UiKit.label(activity, if (enabled) "ON" else "OFF", 10f, if (enabled) UiKit.COLOR_SUCCESS else UiKit.TEXT_MUTED, bold = true).apply {
                    background = UiKit.roundedBg(activity, if (enabled) app.prefs.accent.softHex else UiKit.BG_SURFACE, 7)
                    setPadding(UiKit.dp(activity, 7), UiKit.dp(activity, 4), UiKit.dp(activity, 7), UiKit.dp(activity, 4))
                })
            }
            list.addView(row)
        }
        scroll.addView(list)
        panel.addView(scroll)
        val footer = UiKit.label(activity, "Manage extensions in Settings", 11f, UiKit.TEXT_MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(activity, 12), 0, UiKit.dp(activity, 4))
        }
        panel.addView(footer)
        scrim.addView(panel)
        popupHost.addView(scrim)
        popupHost.bringToFront()
        extensionSidebar = scrim
        AnimKit.animateDrawerEntry(panel, fromRight = true)
    }

    fun closeExtensionSidebar() {
        val overlay = extensionSidebar ?: return
        extensionSidebar = null
        val panel = (overlay as? FrameLayout)?.getChildAt(0)
        if (panel != null) {
            val panelWidth = panel.width.takeIf { it > 0 } ?: panel.layoutParams?.width?.coerceAtLeast(0) ?: 0
            AnimKit.animateDrawerExit(
                panel,
                toRight = true,
                shiftDistancePx = (panelWidth + UiKit.dp(activity, 24)).toFloat()
            ) {
                try { (overlay.parent as? android.view.ViewGroup)?.removeView(overlay) } catch (_: Exception) {}
            }
        }
        if (panel == null) {
            try { (overlay.parent as? android.view.ViewGroup)?.removeView(overlay) } catch (_: Exception) {}
        }
    }

    private fun resolveAction(key: String, activeSession: GeckoSession?): WebExtension.Action? {
        val pagePair = pageActions[key]
        if (pagePair != null && (pagePair.first == null || pagePair.first === activeSession)) {
            return pagePair.second
        }
        val default = defaultBrowserActions[key]
        val sessionPair = sessionBrowserActions[key]
        val override = if (sessionPair != null && sessionPair.first === activeSession) sessionPair.second else null
        return when {
            override != null && default != null -> try { override.withDefault(default) } catch (_: Exception) { override }
            override != null -> override
            else -> default
        }
    }

    private fun showPopup(
        extension: WebExtension,
        action: WebExtension.Action,
        force: Boolean
    ): GeckoResult<GeckoSession>? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val key = extension.id.lowercase()
        if (popupShowing && popupExtId == key) {
            if (!force) {
                hidePopup()
                return null
            }
            popupSession?.let { return GeckoResult.fromValue(it) }
        }
        hidePopup()
        val session = try {
            GeckoSession(
                GeckoSessionSettings.Builder()
                    .usePrivateMode(activePrivateProvider())
                    .allowJavascript(app.prefs.jsEnabled)
                    .build()
            )
        } catch (_: Exception) {
            return null
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) {
                activity.runOnUiThread { hidePopup() }
            }
        }
        try {
            session.open(app.geckoRuntime)
        } catch (_: Exception) {
            return null
        }
        val dm = activity.resources.displayMetrics
        val popupW = minOf(UiKit.dp(activity, 360), dm.widthPixels - UiKit.dp(activity, 24)).coerceAtLeast(UiKit.dp(activity, 240))
        val popupH = minOf(UiKit.dp(activity, 500), (dm.heightPixels * 0.66f).toInt()).coerceAtLeast(UiKit.dp(activity, 260))
        val accent = app.prefs.accent.hex
        val scrim = View(activity).apply {
            setBackgroundColor(0x55000000)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { hidePopup() }
        }
        val card = FrameLayout(activity).apply {
            isClickable = true
            background = UiKit.roundedBg(activity, UiKit.BG_SURFACE, 16, accent, 1)
            elevation = UiKit.dp(activity, 18).toFloat()
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(popupW, popupH, Gravity.TOP or Gravity.END).apply {
                topMargin = UiKit.dp(activity, 62)
                marginEnd = UiKit.dp(activity, 10)
            }
        }
        val geckoView = GeckoView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        geckoView.setSession(session)
        card.addView(geckoView)
        val overlay = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            addView(scrim)
            addView(card)
        }
        popupHost.addView(overlay)
        popupHost.bringToFront()
        popupOverlay = overlay
        popupGeckoView = geckoView
        popupSession = session
        popupExtId = key
        popupShowing = true
        onChromeChanged()
        return GeckoResult.fromValue(session)
    }

    fun hidePopup() {
        val overlay = popupOverlay
        popupShowing = false
        popupOverlay = null
        popupExtId = null
        if (overlay != null) {
            try { (overlay.parent as? android.view.ViewGroup)?.removeView(overlay) } catch (_: Exception) {}
        }
        try { popupGeckoView?.releaseSession() } catch (_: Exception) {}
        popupGeckoView = null
        try { popupSession?.close() } catch (_: Exception) {}
        popupSession = null
    }
}
