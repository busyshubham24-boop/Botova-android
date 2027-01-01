package com.botova.browser

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.concurrent.Executors
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AddonCatalogItem(
    val id: String,
    val slug: String,
    val name: String,
    val matchKeyword: String,
    val desc: String,
    val xpiUrl: String
)

enum class SettingsPage(val title: String) {
    ROOT("Settings"),
    SEARCH_ENGINE("Search engine"),
    PASSWORDS("Passwords"),
    DOWNLOADS("Downloads"),
    HISTORY_BOOKMARKS("History & bookmarks"),
    THEME_COLORS("Theme & colors"),
    HOME_WALLPAPER("Home & wallpaper"),
    TOOLBAR_LAYOUT("Browser controls"),
    PRIVACY_SHIELD("Privacy & shield"),
    TABS_STARTUP("Tabs & startup"),
    EXTENSIONS("Extensions"),
    POWER_TOOLS("Power tools")
}

data class SettingMeta(
    val key: String,
    val title: String,
    val section: String
)

/**
 * Interactive Settings Controller hosted directly in MainActivity's overlay FrameLayout:
 * - Floating, draggable, and corner-resizable window mode with 100% live browser interaction behind it.
 * - One-tap toggle between Floating and Standard docked modes.
 * - Directional horizontal sliding transitions (with optional GPU motion blur) between sections.
 * - Remove unwanted settings into a dedicated Removed section with one-tap restore.
 * - Multiple fully customizable UI Profiles with instant live switching.
 *
 * Tabs: 0 = Privacy, 1 = Design, 2 = Profiles, 3 = Library, 4 = Blocklists, 5 = Removed
 */
class ControlCenterDialog(
    private val context: Context,
    private val app: BotovaApp,
    private val overlayHost: FrameLayout,
    private val onThemeOrLayoutChanged: () -> Unit,
    private val onForceDarkChanged: () -> Unit,
    private val onNsfwChanged: (Boolean) -> Unit,
    private val onEditHomeLayout: () -> Unit,
    private val onPickCustomWallpaper: (onSaved: () -> Unit) -> Unit,
    private val onOpenPresets: () -> Unit,
    private val onOpenUrl: (String) -> Unit,
    private val onImportPasswordsCsv: (onDone: () -> Unit) -> Unit = {},
    private val onAddShortcutRequested: (onAdded: () -> Unit) -> Unit = {},
    private val onPickXpiFile: () -> Unit = {},
    private val onOpenExtensionOptions: (String) -> Unit = {},
    private val onPickLayoutFile: () -> Unit = {},
    private val onSaveLayoutFile: (json: String, name: String) -> Unit = { _, _ -> },
    private val onVisibilityChanged: (visible: Boolean) -> Unit = {}
) {
    private var layoutStudio: LayoutStudio? = null
    private var uiPackRefresh: (() -> Unit)? = null
    private val installingExtIds = mutableSetOf<String>()
    private var amoSearchQuery: String = ""
    private var amoSearchResults: List<AmoAddon> = emptyList()
    private var amoSearchInFlight: Boolean = false
    private var amoSearchAttempted: Boolean = false
    private var extensionUpdateSummary: String = ""
    private var passwordSearchQuery: String = ""
    private val revealedPasswordIds = mutableSetOf<String>()
    private var selectedTab = 0
    private var librarySubTab = "downloads"
    private var pendingScrollToExtensions = false
    private var extensionsAnchorView: View? = null
    private var isCustomizeRemoveMode = false
    private val thumbExecutor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val extensionSettingsUi by lazy {
        ExtensionSettingsUi(context, app, uiHandler, onPickXpiFile, onOpenExtensionOptions)
    }

    private var scrimView: View? = null
    private var panelContainer: FrameLayout? = null
    private var isShowing = false

    companion object {
        val SETTING_REGISTRY = listOf(
            SettingMeta("privacy.ad_block", "Block ads & trackers", "Privacy"),
            SettingMeta("privacy.google_sso", "Hide sign-in popups", "Privacy"),
            SettingMeta("privacy.clean_links", "Clean shared links", "Privacy"),
            SettingMeta("privacy.https_only", "Always use HTTPS", "Privacy"),
            SettingMeta("privacy.fingerprinting", "Fingerprint protection", "Privacy"),
            SettingMeta("privacy.doh", "Secure DNS (DoH)", "Privacy"),
            SettingMeta("privacy.ech", "Encrypted Client Hello (ECH)", "Privacy"),
            SettingMeta("privacy.webrtc_leak", "Block WebRTC IP leaks", "Privacy"),
            SettingMeta("privacy.nsfw", "Block adult content", "Privacy"),
            SettingMeta("privacy.new_tab_restart", "Start with a new tab", "Privacy"),
            SettingMeta("privacy.sleep_tabs", "Sleep unused tabs", "Privacy"),
            SettingMeta("privacy.clear_history_exit", "Clear search history on every exit", "Privacy"),
            SettingMeta("privacy.forced_dark", "Dark mode for websites", "Privacy"),
            SettingMeta("privacy.presets", "Quick setup presets", "Privacy"),
            SettingMeta("design.descriptions", "Show setting descriptions", "Design"),
            SettingMeta("design.motion_blur", "Motion blur", "Design"),
            SettingMeta("design.glass_mode", "Glass mode", "Design"),
            SettingMeta("design.clock_24h", "Clock format", "Design"),
            SettingMeta("design.notifications", "In-app notices", "Design"),
            SettingMeta("design.home_placement", "Home screen customization", "Design"),
            SettingMeta("design.theme", "Color theme", "Design"),
            SettingMeta("design.density", "Control size", "Design"),
            SettingMeta("design.icons_menu", "Icons & side menu", "Design"),
            SettingMeta("design.wallpaper", "Home wallpaper", "Design"),
            SettingMeta("design.accent", "Accent color", "Design"),
            SettingMeta("design.app_icon", "App icon", "Design"),
            SettingMeta("design.toolbar", "Browser controls", "Interface"),
            SettingMeta("design.search_engine", "Search engine", "Design"),
            SettingMeta("design.extensions", "Extensions", "Design"),
            SettingMeta("blocklists.easylist", "EasyList", "Blocklists"),
            SettingMeta("blocklists.easyprivacy", "EasyPrivacy", "Blocklists"),
            SettingMeta("blocklists.oisd", "OISD Big", "Blocklists"),
            SettingMeta("blocklists.adaway", "AdAway hosts", "Blocklists"),
            SettingMeta("blocklists.anudeep", "AnudeepND servers", "Blocklists"),
            SettingMeta("blocklists.stevenblack", "StevenBlack unified", "Blocklists"),
            SettingMeta("blocklists.custom_url", "Custom list URL", "Blocklists")
        )
    }

    private val extensionCatalog = listOf(
        AddonCatalogItem(
            id = "uBlock0@raymondhill.net",
            slug = "ublock-origin",
            name = "uBlock Origin",
            matchKeyword = "ublock",
            desc = "Advanced ad and cosmetic blocker",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
        ),
        AddonCatalogItem(
            id = "addon@darkreader.org",
            slug = "darkreader",
            name = "Dark Reader",
            matchKeyword = "dark reader",
            desc = "Custom dark themes for any site",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/darkreader/latest.xpi"
        ),
        AddonCatalogItem(
            id = "jid1-MnnxcxisBPnSXQ@jetpack",
            slug = "privacy-badger17",
            name = "Privacy Badger",
            matchKeyword = "privacy badger",
            desc = "Automatically learns to block trackers",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/privacy-badger17/latest.xpi"
        ),
        AddonCatalogItem(
            id = "sponsorBlocker@ajay.app",
            slug = "sponsorblock",
            name = "SponsorBlock",
            matchKeyword = "sponsorblock",
            desc = "Skips sponsored parts in YouTube videos",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/sponsorblock/latest.xpi"
        ),
        AddonCatalogItem(
            id = "{aecec67f-0d10-4fa7-b7c7-609a2db280cf}",
            slug = "violentmonkey",
            name = "Violentmonkey",
            matchKeyword = "violentmonkey",
            desc = "Run custom userscripts on web pages",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/violentmonkey/latest.xpi"
        )
    )

    private var activeRefresh: (() -> Unit)? = null
    private var currentPage: SettingsPage = SettingsPage.ROOT
    private var activeBackHandler: (() -> Boolean)? = null

    fun isOpen(): Boolean = isShowing

    fun destroy() {
        try { layoutStudio?.dismiss() } catch (_: Exception) {}
        layoutStudio = null
        ViewCompat.setOnApplyWindowInsetsListener(overlayHost, null)
        uiHandler.removeCallbacksAndMessages(null)
        try { thumbExecutor.shutdownNow() } catch (_: Exception) {}
    }

    fun handleBack(): Boolean {
        if (!isShowing) return false
        val handled = activeBackHandler?.invoke() ?: false
        if (handled) return true
        dismiss(animated = true)
        return true
    }

    fun refreshIfOpen() {
        if (isShowing) {
            activeRefresh?.invoke()
        }
    }

    fun dismiss(animated: Boolean = true) {
        if (!isShowing) return
        isShowing = false
        app.passwordManager.lockVault()
        revealedPasswordIds.clear()
        val panel = panelContainer
        val scrim = scrimView
        // The IME listener is scoped to this overlay instance; detach it before
        // removing the panel so a later keyboard event cannot resize stale views.
        ViewCompat.setOnApplyWindowInsetsListener(overlayHost, null)
        activeRefresh = null
        activeBackHandler = null
        currentPage = SettingsPage.ROOT
        panelContainer = null
        scrimView = null
        onVisibilityChanged(false)
        if (scrim != null) {
            scrim.animate().alpha(0f).setDuration(140L).withEndAction {
                overlayHost.removeView(scrim)
            }.start()
        }
        if (panel != null) {
            if (animated) {
                AnimKit.animateSheetExit(panel) { overlayHost.removeView(panel) }
            } else {
                overlayHost.removeView(panel)
            }
        }
    }

    fun show(
        initialTab: Int = 0,
        initialLibrarySection: String = "downloads",
        scrollToExtensions: Boolean = false
    ) {
        if (isShowing) {
            dismiss(animated = false)
        }
        UiKit.syncTheme(context, app.prefs)
        val compact = app.prefs.compactSettings
        val compactNavigation = CompactSettingsNavigationState(
            initialDestination = if (
                initialTab == 0 && !scrollToExtensions && initialLibrarySection == "downloads"
            ) CompactSettingsDestination.HOME else CompactSettingsDestination.CATEGORY
        )
        currentPage = when {
            scrollToExtensions -> SettingsPage.EXTENSIONS
            initialTab == 1 -> SettingsPage.THEME_COLORS
            initialTab == 2 || initialTab == 4 || initialTab == 5 -> SettingsPage.POWER_TOOLS
            initialTab == 3 && initialLibrarySection == "passwords" -> SettingsPage.PASSWORDS
            initialTab == 3 && initialLibrarySection == "downloads" -> SettingsPage.DOWNLOADS
            initialTab == 3 -> SettingsPage.HISTORY_BOOKMARKS
            else -> SettingsPage.ROOT
        }
        selectedTab = initialTab.coerceIn(0, 5)
        librarySubTab = initialLibrarySection
        pendingScrollToExtensions = scrollToExtensions
        isCustomizeRemoveMode = false
        isShowing = true

        val dm = context.resources.displayMetrics
        val hostW = overlayHost.width.takeIf { it > 0 } ?: dm.widthPixels
        val hostH = overlayHost.height.takeIf { it > 0 } ?: dm.heightPixels
        var imeBottomInset = 0
        var standardPanelTop = Float.NaN

        val scrim = View(context).apply {
            setBackgroundColor(UiKit.SCRIM_MODAL)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                val panel = panelContainer
                if (panel != null) AnimKit.animateTap(panel) { dismiss(animated = true) } else dismiss(animated = true)
            }
        }
        scrimView = scrim

        val panelWrap = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            elevation = UiKit.dp(context, 16).toFloat()
            clipToOutline = true
        }
        panelContainer = panelWrap

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(UiKit.sdp(context, 14), UiKit.sdp(context, 12), UiKit.sdp(context, 14), UiKit.sdp(context, 12))
        }

        // Header: Back (sub-pages) + Title + Done (floating/declutter tucked into Power tools)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, UiKit.dp(context, 2))
        }
        val headerBackBtn = ImageView(context).apply {
            contentDescription = "Back to Settings"
            visibility = View.GONE
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 34), UiKit.dp(context, 34)).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = UiKit.label(context, "Settings", 18f, UiKit.TEXT_PRIMARY, bold = true)
        val modeSubtitle = UiKit.label(context, "", 10.5f, UiKit.TEXT_MUTED)
        titleCol.addView(titleTv)
        titleCol.addView(modeSubtitle)

        val declutterBtn = ImageView(context).apply {
            contentDescription = "Hide unwanted settings"
            visibility = View.GONE
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32)).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        }

        val floatToggleBtn = ImageView(context).apply {
            contentDescription = "Switch floating and standard mode"
            visibility = View.GONE
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32)).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        }

        val doneBtn = UiKit.pillButton(context, "Done", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
            dismiss(animated = true)
        }

        header.addView(headerBackBtn)
        header.addView(titleCol)
        header.addView(declutterBtn)
        header.addView(floatToggleBtn)
        header.addView(doneBtn)
        root.addView(header)
        root.addView(UiKit.spacer(context, 8))

        // Horizontally scrollable pill section bar
        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = UiKit.roundedBg(context, UiKit.BG_BASE, 11, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3))
        }
        tabScroll.addView(tabRow)

        val bodyScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, UiKit.sdp(context, 6), 0, UiKit.sdp(context, 22))
        }
        bodyScroll.addView(body)

        fun keepFocusedSettingsControlVisible() {
            val focused = (context as? android.app.Activity)?.currentFocus ?: return
            var parent: android.view.ViewParent? = focused.parent
            while (parent != null && parent !== bodyScroll) {
                parent = (parent as? View)?.parent
            }
            if (parent !== bodyScroll || focused.width <= 0 || focused.height <= 0) return
            focused.post {
                if (!focused.isAttachedToWindow || bodyScroll.height <= 0) return@post
                focused.requestRectangleOnScreen(
                    Rect(0, 0, focused.width, focused.height),
                    true
                )
            }
        }

        // Corner Resize Handle (visible in Floating Mode)
        val resizeHandle = ImageView(context).apply {
            contentDescription = "Resize settings window"
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
            layoutParams = FrameLayout.LayoutParams(
                UiKit.dp(context, 30),
                UiKit.dp(context, 30),
                Gravity.BOTTOM or Gravity.END
            ).apply {
                setMargins(0, 0, UiKit.dp(context, 4), UiKit.dp(context, 4))
            }
        }

        val tabTitles = listOf("Privacy", "Interface", "Profiles", "Library", "Blocklists", "Removed")
        val tabViewCache = HashMap<Int, LinearLayout>()
        val tabBtns = mutableListOf<TextView>()

        fun applyWindowModeLayout(animateTransition: Boolean) {
            val floating = app.prefs.settingsFloatingMode
            val accent = app.prefs.accent.hex
            val soft = app.prefs.accent.softHex

            scrim.visibility = if (floating) View.GONE else View.VISIBLE
            resizeHandle.visibility = if (floating) View.VISIBLE else View.GONE
            modeSubtitle.text = if (floating) "Floating  •  Drag header or resize corner" else "Standard mode"
            modeSubtitle.visibility = if (floating) View.VISIBLE else View.GONE
            floatToggleBtn.visibility = if (floating) View.VISIBLE else View.GONE

            floatToggleBtn.setImageDrawable(
                UiKit.iconDrawable(if (floating) "dock_window" else "float_window", if (floating) accent else UiKit.TEXT_SECONDARY)
            )
            floatToggleBtn.background = UiKit.roundedBg(
                context,
                if (floating) soft else UiKit.BG_CARD,
                9,
                if (floating) accent else UiKit.BORDER_LIGHT
            )
            resizeHandle.setImageDrawable(UiKit.iconDrawable("resize", accent))
            resizeHandle.background = UiKit.roundedBg(context, soft, 9, accent, 1)

            val curHostW = overlayHost.width.takeIf { it > 0 } ?: hostW
            val measuredHostH = overlayHost.height.takeIf { it > 0 } ?: hostH
            // Use the smaller of the resized host and the IME-adjusted baseline. This
            // handles both adjustResize and hosts that keep their full height with insets.
            val curHostH = minOf(
                measuredHostH,
                (hostH - imeBottomInset).coerceAtLeast(UiKit.dp(context, 260))
            )

            if (floating) {
                val defaultW = (curHostW * 0.80f).toInt().coerceIn(UiKit.dp(context, 270), (curHostW * 0.94f).toInt())
                val minDefaultH = UiKit.dp(context, 280)
                val maxDefaultH = maxOf(minDefaultH, (curHostH * 0.82f).toInt())
                val defaultH = (curHostH * 0.56f).toInt().coerceIn(minDefaultH, maxDefaultH)
                val w = app.prefs.settingsFloatW.takeIf { it > 0 }
                    ?.coerceIn(UiKit.dp(context, 260), (curHostW * 0.96f).toInt()) ?: defaultW
                val minPanelH = UiKit.dp(context, 260)
                val maxPanelH = maxOf(minPanelH, (curHostH * 0.86f).toInt())
                val h = app.prefs.settingsFloatH.takeIf { it > 0 }
                    ?.coerceIn(minPanelH, maxPanelH) ?: defaultH

                panelWrap.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.START)
                val maxX = (curHostW - w).coerceAtLeast(0).toFloat()
                val maxY = (curHostH - h).coerceAtLeast(0).toFloat()
                val tx = if (app.prefs.settingsFloatX >= 0f) app.prefs.settingsFloatX.coerceIn(0f, maxX) else (maxX * 0.5f)
                val ty = if (app.prefs.settingsFloatY >= 0f) app.prefs.settingsFloatY.coerceIn(0f, maxY) else (curHostH * 0.14f).coerceIn(0f, maxY)
                if (animateTransition) {
                    AnimKit.animateFloatingPanelTo(panelWrap, tx, ty, 220L, AnimKit.EMPHASIZED_DECEL)
                } else {
                    panelWrap.x = tx
                    panelWrap.y = ty
                }
            } else {
                val w = (curHostW * 0.94f).toInt()
                val h = (curHostH * 0.82f).toInt()
                panelWrap.x = 0f
                panelWrap.translationX = 0f
                panelWrap.translationY = 0f
                if (imeBottomInset > 0) {
                    // Keep the sheet's top edge stable while the keyboard is visible.
                    // Only its lower edge contracts, leaving the search field in place
                    // instead of translating the whole settings panel upward.
                    val bottomGap = UiKit.dp(context, 12)
                    val maxTop = (curHostH - UiKit.dp(context, 260) - bottomGap).coerceAtLeast(0)
                    val top = if (standardPanelTop.isFinite()) {
                        standardPanelTop.toInt().coerceIn(0, maxTop)
                    } else {
                        (curHostH - h - bottomGap).coerceIn(0, maxTop)
                    }
                    val imeAwareHeight = (curHostH - top - bottomGap)
                        .coerceAtLeast(UiKit.dp(context, 260))
                    panelWrap.layoutParams = FrameLayout.LayoutParams(
                        w,
                        imeAwareHeight,
                        Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    )
                    panelWrap.y = top.toFloat()
                } else {
                    panelWrap.y = 0f
                    panelWrap.layoutParams = FrameLayout.LayoutParams(
                        w,
                        h,
                        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    ).apply {
                        bottomMargin = UiKit.dp(context, 12)
                    }
                    standardPanelTop = (curHostH - h - UiKit.dp(context, 12))
                        .coerceAtLeast(0).toFloat()
                }
                panelWrap.requestLayout()
                if (animateTransition) {
                    AnimKit.animateSheetEntry(panelWrap)
                }
            }
        }

        // Reflow the settings window around the IME. Without this, a floating or
        // bottom-docked overlay can retain its pre-keyboard bounds and get panned.
        ViewCompat.setOnApplyWindowInsetsListener(overlayHost) { _, insets ->
            val nextImeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (nextImeBottom != imeBottomInset) {
                imeBottomInset = nextImeBottom
                applyWindowModeLayout(animateTransition = false)
                if (nextImeBottom > 0) {
                    // Keep the active extension/search field inside the resized sheet;
                    // let the inner ScrollView move instead of panning the full window.
                    panelWrap.post {
                        bodyScroll.post { keepFocusedSettingsControlVisible() }
                    }
                }
            }
            insets
        }
        ViewCompat.requestApplyInsets(overlayHost)

        // Attach drag on header (only active in floating mode)
        val dragSlop = ViewConfiguration.get(context).scaledTouchSlop
        var dragDownX = 0f
        var dragDownY = 0f
        var dragStartX = 0f
        var dragStartY = 0f
        var isDragging = false
        header.setOnTouchListener { _, ev ->
            if (!app.prefs.settingsFloatingMode) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragDownX = ev.rawX
                    dragDownY = ev.rawY
                    dragStartX = panelWrap.x
                    dragStartY = panelWrap.y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - dragDownX
                    val dy = ev.rawY - dragDownY
                    if (!isDragging && (kotlin.math.abs(dx) > dragSlop || kotlin.math.abs(dy) > dragSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val maxX = (overlayHost.width - panelWrap.width).coerceAtLeast(0).toFloat()
                        val maxY = (overlayHost.height - panelWrap.height).coerceAtLeast(0).toFloat()
                        panelWrap.x = (dragStartX + dx).coerceIn(0f, maxX)
                        panelWrap.y = (dragStartY + dy).coerceIn(0f, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        app.prefs.settingsFloatX = panelWrap.x
                        app.prefs.settingsFloatY = panelWrap.y
                    }
                    isDragging
                }
                else -> false
            }
        }

        // Attach corner resize on resizeHandle (Floating Mode)
        var resDownX = 0f
        var resDownY = 0f
        var resStartW = 0
        var resStartH = 0
        resizeHandle.setOnTouchListener { _, ev ->
            if (!app.prefs.settingsFloatingMode) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resDownX = ev.rawX
                    resDownY = ev.rawY
                    resStartW = panelWrap.width
                    resStartH = panelWrap.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val minW = UiKit.dp(context, 260)
                    val minH = UiKit.dp(context, 260)
                    val maxW = (overlayHost.width - panelWrap.x.toInt()).coerceAtLeast(minW).coerceAtMost((overlayHost.width * 0.96f).toInt())
                    val maxH = (overlayHost.height - panelWrap.y.toInt()).coerceAtLeast(minH).coerceAtMost((overlayHost.height * 0.88f).toInt())
                    val nw = (resStartW + (ev.rawX - resDownX).toInt()).coerceIn(minW, maxW)
                    val nh = (resStartH + (ev.rawY - resDownY).toInt()).coerceIn(minH, maxH)
                    val lp = panelWrap.layoutParams
                    lp.width = nw
                    lp.height = nh
                    panelWrap.layoutParams = lp
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    app.prefs.settingsFloatW = panelWrap.width
                    app.prefs.settingsFloatH = panelWrap.height
                    true
                }
                else -> false
            }
        }

        lateinit var render: (slideDir: Int, forceRebuild: Boolean) -> Unit
        render = { slideDir, forceRebuild ->
            if (forceRebuild) {
                tabViewCache.clear()
            }
            UiKit.syncTheme(context, app.prefs)
            val accent = app.prefs.accent.hex
            val soft = app.prefs.accent.softHex

            panelWrap.background = UiKit.roundedBg(
                context,
                UiKit.BG_SURFACE,
                20,
                if (app.prefs.settingsFloatingMode) accent else UiKit.BORDER_SUBTLE,
                1
            )
            titleTv.setTextColor(UiKit.TEXT_PRIMARY)
            modeSubtitle.setTextColor(UiKit.TEXT_MUTED)
            doneBtn.background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT)
            doneBtn.setTextColor(UiKit.TEXT_SECONDARY)
            tabRow.background = UiKit.roundedBg(context, UiKit.BG_BASE, 11, UiKit.BORDER_LIGHT)

            declutterBtn.setImageDrawable(
                UiKit.iconDrawable("eye_off", if (isCustomizeRemoveMode) UiKit.COLOR_DANGER else UiKit.TEXT_SECONDARY)
            )
            declutterBtn.background = UiKit.roundedBg(
                context,
                if (isCustomizeRemoveMode) UiKit.DANGER_SOFT else UiKit.BG_CARD,
                9,
                if (isCustomizeRemoveMode) UiKit.COLOR_DANGER else UiKit.BORDER_LIGHT
            )

            val removedCount = app.prefs.getRemovedSettings().size
            tabBtns.forEachIndexed { idx, tv ->
                if (idx >= tabTitles.size) return@forEachIndexed
                val baseTitle = tabTitles[idx]
                tv.text = if (idx == 5 && removedCount > 0) "$baseTitle ($removedCount)" else baseTitle
                if (idx == selectedTab && !compact) {
                    tv.setTextColor(accent)
                    tv.background = UiKit.roundedBg(context, soft, 8)
                } else {
                    tv.setTextColor(UiKit.TEXT_SECONDARY)
                    tv.background = null
                }
            }

            val isSubPage = compact && currentPage != SettingsPage.ROOT
            titleTv.text = if (compact) currentPage.title else "Settings"
            headerBackBtn.visibility = if (isSubPage) View.VISIBLE else View.GONE
            headerBackBtn.setImageDrawable(UiKit.iconDrawable("back", UiKit.TEXT_PRIMARY))
            headerBackBtn.background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT)
            declutterBtn.visibility = if (isCustomizeRemoveMode || !compact) View.VISIBLE else View.GONE

            val cacheKey = if (compact) 200 + currentPage.ordinal else selectedTab
            val tabContainer = tabViewCache.getOrPut(cacheKey) {
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }.also { container ->
                    if (selectedTab == 1 || currentPage == SettingsPage.EXTENSIONS) extensionsAnchorView = null
                    val invalidateAndRefresh = { render(0, true) }
                    activeRefresh = invalidateAndRefresh
                    if (compact) {
                        when (currentPage) {
                            SettingsPage.ROOT -> {
                                container.addView(chromeRootSettingsList(accent, soft, invalidateAndRefresh) { targetPage ->
                                    currentPage = targetPage
                                    if (targetPage == SettingsPage.DOWNLOADS) librarySubTab = "downloads"
                                    if (targetPage == SettingsPage.HISTORY_BOOKMARKS && librarySubTab != "history") librarySubTab = "bookmarks"
                                    bodyScroll.scrollTo(0, 0)
                                    render(1, true)
                                })
                            }
                            SettingsPage.SEARCH_ENGINE -> renderDesign(container, bodyScroll, accent, invalidateAndRefresh, setOf("search"))
                            SettingsPage.PASSWORDS -> renderPasswordsSubTab(container, accent, soft, invalidateAndRefresh)
                            SettingsPage.DOWNLOADS -> {
                                librarySubTab = "downloads"
                                renderLibrary(container, accent, invalidateAndRefresh, allowedTabs = emptyList())
                            }
                            SettingsPage.HISTORY_BOOKMARKS -> {
                                if (librarySubTab != "history" && librarySubTab != "bookmarks") librarySubTab = "bookmarks"
                                renderLibrary(
                                    container,
                                    accent,
                                    invalidateAndRefresh,
                                    allowedTabs = listOf("bookmarks" to "Bookmarks", "history" to "History")
                                )
                            }
                            SettingsPage.THEME_COLORS -> {
                                renderDesign(container, bodyScroll, accent, invalidateAndRefresh, setOf("theme", "accent", "app_icon", "motion"))
                                renderPrivacy(container, accent, invalidateAndRefresh, setOf("forced_dark"))
                            }
                            SettingsPage.HOME_WALLPAPER -> renderDesign(container, bodyScroll, accent, invalidateAndRefresh, setOf("wallpaper", "shortcuts"))
                            SettingsPage.TOOLBAR_LAYOUT -> renderDesign(container, bodyScroll, accent, invalidateAndRefresh, setOf("toolbar", "density", "icons_menu", "notifications"))
                            SettingsPage.PRIVACY_SHIELD -> renderPrivacy(container, accent, invalidateAndRefresh, setOf("protection", "permissions"))
                            SettingsPage.TABS_STARTUP -> renderPrivacy(container, accent, invalidateAndRefresh, setOf("tabs"))
                            SettingsPage.EXTENSIONS -> renderDesign(container, bodyScroll, accent, invalidateAndRefresh, setOf("extensions"))
                            SettingsPage.POWER_TOOLS -> renderPowerToolsPage(container, accent, soft, invalidateAndRefresh) {
                                applyWindowModeLayout(animateTransition = true)
                                render(0, true)
                            }
                        }
                    } else {
                        when (selectedTab) {
                            0 -> renderPrivacy(container, accent, invalidateAndRefresh)
                            1 -> renderDesign(container, bodyScroll, accent, invalidateAndRefresh)
                            2 -> renderProfiles(container, accent, invalidateAndRefresh)
                            3 -> renderLibrary(container, accent, invalidateAndRefresh)
                            4 -> renderBlocklists(container, accent, invalidateAndRefresh)
                            5 -> renderRemoved(container, accent, invalidateAndRefresh)
                        }
                    }
                }
            }
            if (body.childCount != 1 || body.getChildAt(0) !== tabContainer) {
                body.removeAllViews()
                (tabContainer.parent as? ViewGroup)?.removeView(tabContainer)
                body.addView(tabContainer)
            }
            if (slideDir != 0) {
                AnimKit.animateSectionSlide(bodyScroll, slideDir)
            }
        }

        headerBackBtn.setOnClickListener {
            AnimKit.animateTap(it) {
                if (currentPage != SettingsPage.ROOT) {
                    currentPage = SettingsPage.ROOT
                    bodyScroll.scrollTo(0, 0)
                    render(-1, true)
                }
            }
        }
        activeBackHandler = {
            if (compact && currentPage != SettingsPage.ROOT) {
                currentPage = SettingsPage.ROOT
                bodyScroll.scrollTo(0, 0)
                render(-1, true)
                true
            } else {
                false
            }
        }

        declutterBtn.setOnClickListener {
            AnimKit.animateTap(it) {
                isCustomizeRemoveMode = !isCustomizeRemoveMode
                render(0, true)
                if (isCustomizeRemoveMode) {
                    SlideNotice.show(context, "Tap any X to move setting to Removed", "eye_off")
                }
            }
        }

        floatToggleBtn.setOnClickListener {
            AnimKit.animateTap(it) {
                app.prefs.settingsFloatingMode = !app.prefs.settingsFloatingMode
                app.prefs.syncCurrentToActiveProfile()
                applyWindowModeLayout(animateTransition = true)
                render(0, true)
                SlideNotice.show(
                    context,
                    if (app.prefs.settingsFloatingMode) "Floating window active — interact live behind" else "Switched to standard settings",
                    if (app.prefs.settingsFloatingMode) "float_window" else "dock_window"
                )
            }
        }

        if (!compact) {
            tabTitles.forEachIndexed { idx, name ->
                val btn = UiKit.label(context, name, 11.8f, UiKit.TEXT_SECONDARY, bold = true).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setPadding(UiKit.dp(context, 11), UiKit.sdp(context, 7), UiKit.dp(context, 11), UiKit.sdp(context, 7))
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            AnimKit.animateSelectionPop(this)
                            if (selectedTab != idx) {
                                val dir = if (idx > selectedTab) 1 else -1
                                selectedTab = idx
                                bodyScroll.scrollTo(0, 0)
                                render(dir, false)
                            }
                        }
                    }
                }
                tabBtns.add(btn)
                tabRow.addView(btn)
            }
            root.addView(tabScroll)
        }
        root.addView(bodyScroll)
        panelWrap.addView(root)
        panelWrap.addView(resizeHandle)

        overlayHost.visibility = View.VISIBLE
        overlayHost.addView(scrim)
        overlayHost.addView(panelWrap)
        overlayHost.bringToFront()

        applyWindowModeLayout(animateTransition = false)
        render(0, true)
        onVisibilityChanged(true)

        if (!app.prefs.settingsFloatingMode) {
            scrim.alpha = 0f
            scrim.animate().alpha(1f).setDuration(180L).start()
        }
        AnimKit.animateSheetEntry(panelWrap)

        if (pendingScrollToExtensions && selectedTab == 1) {
            pendingScrollToExtensions = false
            bodyScroll.postDelayed({
                extensionsAnchorView?.let { anchor ->
                    bodyScroll.smoothScrollTo(0, anchor.top)
                } ?: bodyScroll.fullScroll(View.FOCUS_DOWN)
            }, 240L)
        }
    }

    private fun addRemovableSetting(
        parent: LinearLayout,
        key: String,
        content: View,
        refresh: () -> Unit
    ): Boolean {
        if (app.prefs.isSettingRemoved(key)) return false
        val meta = SETTING_REGISTRY.firstOrNull { it.key == key }
        val wrapper = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        wrapper.addView(content)

        fun triggerRemove() {
            AnimKit.animateViewRemove(wrapper) {
                app.prefs.removeSetting(key)
                app.prefs.syncCurrentToActiveProfile()
                refresh()
                SlideNotice.show(context, "Moved ${meta?.title ?: "Setting"} to Removed", "eye_off")
            }
        }

        content.setOnLongClickListener {
            triggerRemove()
            true
        }

        if (isCustomizeRemoveMode) {
            val removePill = ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", Color.WHITE))
                background = UiKit.roundedBg(context, UiKit.COLOR_DANGER, 11)
                setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
                layoutParams = FrameLayout.LayoutParams(
                    UiKit.dp(context, 22),
                    UiKit.dp(context, 22),
                    Gravity.TOP or Gravity.END
                ).apply {
                    setMargins(0, UiKit.dp(context, 4), UiKit.dp(context, 4), 0)
                }
                setOnClickListener { AnimKit.animateTap(this) { triggerRemove() } }
            }
            wrapper.addView(removePill)
        }
        parent.addView(wrapper)
        return true
    }

    private fun addRemovableGroupRow(
        group: LinearLayout,
        key: String,
        row: View,
        refresh: () -> Unit
    ) {
        if (app.prefs.isSettingRemoved(key)) return
        if (group.childCount > 0) group.addView(UiKit.divider(context, 12))
        val meta = SETTING_REGISTRY.firstOrNull { it.key == key }
        val wrapper = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        wrapper.addView(row)

        fun triggerRemove() {
            AnimKit.animateViewRemove(wrapper) {
                app.prefs.removeSetting(key)
                app.prefs.syncCurrentToActiveProfile()
                refresh()
                SlideNotice.show(context, "Moved ${meta?.title ?: "Setting"} to Removed", "eye_off")
            }
        }

        row.setOnLongClickListener {
            triggerRemove()
            true
        }

        if (isCustomizeRemoveMode) {
            val removePill = ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", Color.WHITE))
                background = UiKit.roundedBg(context, UiKit.COLOR_DANGER, 11)
                setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
                layoutParams = FrameLayout.LayoutParams(
                    UiKit.dp(context, 22),
                    UiKit.dp(context, 22),
                    Gravity.TOP or Gravity.END
                ).apply {
                    setMargins(0, UiKit.dp(context, 4), UiKit.dp(context, 6), 0)
                }
                setOnClickListener { AnimKit.animateTap(this) { triggerRemove() } }
            }
            wrapper.addView(removePill)
        }
        group.addView(wrapper)
    }

    // ==================== 0. PRIVACY ====================
    private fun renderPrivacy(body: LinearLayout, accent: Int, refresh: () -> Unit, sectionFilter: Set<String>? = null) {
        fun showSec(id: String) = sectionFilter == null || id in sectionFilter
        if (showSec("protection")) {
        val shieldGroup = UiKit.groupCard(context)
        addRemovableGroupRow(shieldGroup, "privacy.ad_block",
            UiKit.toggleRow(context, "Block ads & trackers", "Blocks ad/tracker domains. Pause per-site from the Shield icon if a page breaks.", app.prefs.adBlockEnabled, accent, grouped = true) {
                app.prefs.adBlockEnabled = it
                app.shieldBridge.pushConfig()
                onThemeOrLayoutChanged()
                SlideNotice.show(context, if (it) "Ad blocker enabled" else "Ad blocker disabled", "shield")
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.google_auth_isolation",
            UiKit.toggleRow(context, "Keep Google sign-in per site", "Stay logged into websites signed into with Google, while clearing Google's own session cookies afterward so Google can't auto-sign you in everywhere.", app.prefs.isolateGoogleAuthToSite, accent, grouped = true) {
                app.prefs.isolateGoogleAuthToSite = it
                SlideNotice.show(context, if (it) "Per-site Google sign-in isolation on" else "Per-site Google sign-in isolation off", "shield")
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.google_sso",
            UiKit.toggleRow(context, "Hide Google One Tap prompts", "Blocks passive Google One Tap sign-in popups on third-party sites.", app.prefs.blockGoogleSso, accent, grouped = true) {
                app.prefs.blockGoogleSso = it
                app.shieldBridge.pushConfig()
                SlideNotice.show(context, if (it) "Sign-in popups blocked" else "Sign-in popups allowed", "shield")
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.clean_links",
            UiKit.toggleRow(context, "Clean shared links", "Removes tracking tags from URLs", app.prefs.stripTrackingParams, accent, grouped = true) {
                app.prefs.stripTrackingParams = it
                app.shieldBridge.pushConfig()
                SlideNotice.show(context, if (it) "Link cleaning enabled" else "Link cleaning disabled", "shield")
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.https_only",
            UiKit.toggleRow(context, "Always use HTTPS", "Upgrades HTTP to HTTPS. Local or legacy HTTP-only pages may fail to load.", app.prefs.httpsOnly, accent, grouped = true) {
                app.prefs.httpsOnly = it
                app.applyRuntimePrivacySettings()
                onThemeOrLayoutChanged()
                SlideNotice.show(context, if (it) "HTTPS-only enabled" else "HTTPS-only disabled", "lock")
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.fingerprinting",
            UiKit.toggleRow(context, "Fingerprint protection", "Randomizes canvas data and limits browser and device details that websites can read. May break a few sites.", app.prefs.fingerprintProtection, accent, grouped = true) {
                app.prefs.fingerprintProtection = it
                app.applyRuntimePrivacySettings()
                SlideNotice.show(context, if (it) "Fingerprint protection on" else "Fingerprint protection off", "shield")
            }, refresh
        )
        val dohPreset = DohPreset.fromId(app.prefs.dohPresetId)
        val dohSummary = if (!app.prefs.dohEnabled) {
            "Off · uses system DNS"
        } else {
            "${dohPreset.label} · ${if (app.prefs.dohFallbackToSystem) "with fallback" else "strict DNS-over-HTTPS"}"
        }
        addRemovableGroupRow(shieldGroup, "privacy.doh",
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
                setOnClickListener {
                    AnimKit.animateTap(this) { showDohDialog(accent, app.prefs.accent.softHex, refresh) }
                }
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(UiKit.label(context, "Secure DNS (DoH)", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
                if (UiKit.showDescriptions) {
                    col.addView(UiKit.label(context, dohSummary, 11.5f, UiKit.TEXT_SECONDARY))
                }
                addView(col)
                addView(UiKit.pillButton(
                    context,
                    if (app.prefs.dohEnabled) "On" else "Off",
                    if (app.prefs.dohEnabled) app.prefs.accent.softHex else UiKit.BG_SURFACE,
                    if (app.prefs.dohEnabled) accent else UiKit.TEXT_SECONDARY,
                    if (app.prefs.dohEnabled) accent else UiKit.BORDER_LIGHT
                ) { showDohDialog(accent, app.prefs.accent.softHex, refresh) })
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.ech",
            UiKit.toggleRow(
                context,
                "Encrypted Client Hello (ECH)",
                "Hides the real site name from the network when the server supports ECH. Best with Secure DNS on.",
                app.prefs.echEnabled,
                accent,
                grouped = true
            ) {
                app.prefs.echEnabled = it
                app.applyNetworkPrivacyPrefs()
                SlideNotice.show(context, if (it) "ECH enabled" else "ECH disabled", "lock")
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.webrtc_leak",
            UiKit.toggleRow(
                context,
                "Block WebRTC IP leaks",
                "Shows only your public IP to WebRTC sites and hides local network addresses.",
                app.prefs.webrtcLeakProtection,
                accent,
                grouped = true
            ) {
                app.prefs.webrtcLeakProtection = it
                app.applyNetworkPrivacyPrefs()
                SlideNotice.show(context, if (it) "WebRTC IP leak protection on" else "WebRTC IP leak protection off", "shield")
            }, refresh
        )
        addRemovableGroupRow(shieldGroup, "privacy.nsfw",
            UiKit.toggleRow(context, "Block adult content", "Extra local domain filter (not a guarantee of complete classification) plus provider SafeSearch where supported", app.prefs.nsfwFilterEnabled, accent, grouped = true) {
                onNsfwChanged(it)
            }, refresh
        )
        if (shieldGroup.childCount > 0) {
            body.addView(UiKit.sectionHeader(context, "Protection"))
            body.addView(shieldGroup)
        }

        }
        if (showSec("tabs") || showSec("forced_dark")) {
        val startupGroup = UiKit.groupCard(context)
        if (showSec("tabs")) addRemovableGroupRow(startupGroup, "privacy.new_tab_restart",
            UiKit.toggleRow(context, "Start with a new tab", "Opens a fresh tab after closing the app", app.prefs.newTabOnRestart, accent, grouped = true) {
                app.prefs.newTabOnRestart = it
                SlideNotice.show(context, if (it) "Starts on a new tab" else "Restores previous tabs", "tabs")
            }, refresh
        )
        addRemovableGroupRow(startupGroup, "privacy.clear_history_exit",
            UiKit.toggleRow(context, "Clear search history on every exit", "Automatically wipes browsing and search history when closing Botova", app.prefs.clearHistoryOnExit, accent, grouped = true) {
                app.prefs.clearHistoryOnExit = it
                SlideNotice.show(context, if (it) "History clears on exit" else "History kept on exit", "trash")
            }, refresh
        )
        if (showSec("tabs")) addRemovableGroupRow(startupGroup, "privacy.sleep_tabs",
            UiKit.toggleRow(context, "Sleep unused tabs", "Pauses inactive tabs to save memory", app.prefs.autoHibernateTabs, accent, grouped = true) {
                app.prefs.autoHibernateTabs = it
                if (it) app.tabManager.hibernateBackgroundTabs()
                SlideNotice.show(context, if (it) "Tab sleep enabled" else "Tab sleep disabled", "check")
            }, refresh
        )
        if (showSec("forced_dark") || sectionFilter == null) addRemovableGroupRow(startupGroup, "privacy.forced_dark",
            UiKit.toggleRow(context, "Dark mode for websites", "Turns light websites dark automatically", app.prefs.forcedDark, accent, grouped = true) {
                app.prefs.forcedDark = it
                onForceDarkChanged()
            }, refresh
        )
        if (startupGroup.childCount > 0) {
            body.addView(UiKit.sectionHeader(context, if (showSec("forced_dark") && !showSec("tabs")) "Websites" else "Startup & Tabs"))
            body.addView(startupGroup)
        }
        }

        if (showSec("setup")) {
            body.addView(UiKit.sectionHeader(context, "Setup"))
            val presetRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 13, UiKit.BORDER_LIGHT)
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        if (!app.prefs.settingsFloatingMode) dismiss()
                        onOpenPresets()
                    }
                }
            }
            val pCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val activePresetTitle = PrefsManager.BUILTIN_PRESETS.firstOrNull { it.id == app.prefs.selectedPresetId }?.title ?: "Everyday browsing"
            pCol.addView(UiKit.label(context, "Quick setup presets", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
            if (UiKit.showDescriptions) {
                pCol.addView(UiKit.label(context, "Current: $activePresetTitle", 11.5f, UiKit.TEXT_SECONDARY))
            }
            presetRow.addView(pCol)
            presetRow.addView(UiKit.pillButton(context, "Choose", app.prefs.accent.softHex, accent) {
                if (!app.prefs.settingsFloatingMode) dismiss()
                onOpenPresets()
            })
            addRemovableSetting(body, "privacy.presets", presetRow, refresh)
        }

        // Browsing Data (clean single action; quick clear also available in Home Side Tab)
        if (showSec("browsing_data")) {
        body.addView(UiKit.sectionHeader(context, "Browsing data"))
        val cookieCard = UiKit.groupCard(context)
        val clearDataRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 11), UiKit.sdp(context, 10))
        }
        val clearCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        clearCol.addView(UiKit.label(context, "History, cookies & cache", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
        if (UiKit.showDescriptions) {
            clearCol.addView(UiKit.label(context, "Clear saved cookies, history, or site data anytime.", 11.5f, UiKit.TEXT_SECONDARY))
        }
        clearDataRow.addView(clearCol)
        clearDataRow.addView(
            UiKit.pillButton(context, "Clear data…", UiKit.BG_SURFACE, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                CookieDialogs.showClearBrowsingDataDialog(context, app, onCleared = refresh)
            }
        )
        cookieCard.addView(clearDataRow)
        body.addView(cookieCard)

        }
        // Site Permissions Manager
        if (showSec("permissions")) {
        val allSitePerms = app.prefs.sitePermissions.listAll()
        body.addView(UiKit.sectionHeader(context, "Site permissions (${allSitePerms.size})"))
        val permCard = UiKit.groupCard(context)
        if (allSitePerms.isEmpty()) {
            permCard.addView(UiKit.label(
                context,
                "No saved site permissions yet. When you choose 'Remember for this site' on a permission prompt, it appears here.",
                12f,
                UiKit.TEXT_SECONDARY
            ).apply {
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 11), UiKit.sdp(context, 13), UiKit.sdp(context, 11))
            })
        } else {
            allSitePerms.forEach { (origin, permMap) ->
                val shortOrigin = origin.removePrefix("https://").removePrefix("http://")
                permMap.forEach { (permType, allowed) ->
                    val permName = SitePermissionStore.permissionLabel(permType) ?: "Permission #$permType"
                    val stateText = if (allowed) "Allowed" else "Denied"
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 9), UiKit.sdp(context, 11), UiKit.sdp(context, 9))
                    }
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(UiKit.label(context, shortOrigin, 13f, UiKit.TEXT_PRIMARY, bold = true))
                    col.addView(UiKit.label(context, "$permName · $stateText", 11.5f, if (allowed) accent else UiKit.COLOR_WARN))
                    row.addView(col)
                    row.addView(UiKit.pillButton(context, "Reset", UiKit.BG_SURFACE, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                        app.prefs.sitePermissions.clearPermission(origin, permType)
                        SlideNotice.show(context, "Reset $permName for $shortOrigin", "check")
                        refresh()
                    })
                    permCard.addView(row)
                }
            }
            val resetAllRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 6), UiKit.sdp(context, 11), UiKit.sdp(context, 10))
            }
            resetAllRow.addView(UiKit.pillButton(context, "Reset all permissions", UiKit.BG_SURFACE, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                val msg = UiKit.label(
                    context,
                    "Clear all saved Allow/Deny permissions across ${allSitePerms.size} site(s)? Websites will ask again next time.",
                    13f,
                    UiKit.TEXT_SECONDARY
                )
                UiKit.showModalDialog(
                    context = context,
                    title = "Reset all site permissions?",
                    content = msg,
                    positiveText = "Reset all",
                    negativeText = "Cancel",
                    accentColor = UiKit.COLOR_DANGER,
                    onPositive = {
                        app.prefs.sitePermissions.clearAll()
                        SlideNotice.show(context, "All site permissions reset", "check")
                        refresh()
                    }
                )
            })
            permCard.addView(resetAllRow)
        }
        body.addView(permCard)
        }
    }

    // ==================== CHROME-STYLE 12-ROW SETTINGS LIST ====================
    private fun chromeRootSettingsList(
        accent: Int,
        soft: Int,
        refresh: () -> Unit,
        onOpenPage: (SettingsPage) -> Unit
    ): LinearLayout {
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 12))
        }

        fun addGroup(header: String, rows: List<Triple<String, Pair<String, String>, () -> Unit>>) {
            wrap.addView(UiKit.sectionHeader(context, header))
            val card = UiKit.groupCard(context)
            rows.forEachIndexed { idx, (icon, textPair, onClick) ->
                if (idx > 0) card.addView(UiKit.divider(context, 14))
                val (title, subtitle) = textPair
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(UiKit.sdp(context, 14), UiKit.sdp(context, 12), UiKit.sdp(context, 12), UiKit.sdp(context, 12))
                    setOnClickListener { AnimKit.animateTap(this) { onClick() } }
                }
                val iconWrap = FrameLayout(context).apply {
                    background = UiKit.roundedBg(context, soft, 10)
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 34), UiKit.dp(context, 34)).apply {
                        marginEnd = UiKit.dp(context, 12)
                    }
                    addView(ImageView(context).apply {
                        setImageDrawable(UiKit.iconDrawable(icon, accent))
                        layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18), Gravity.CENTER)
                    })
                }
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(UiKit.label(context, title, 14f, UiKit.TEXT_PRIMARY, bold = true))
                if (subtitle.isNotBlank()) {
                    col.addView(UiKit.label(context, subtitle, 11.5f, UiKit.TEXT_MUTED).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
                val chevron = ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("forward", UiKit.TEXT_MUTED))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 15), UiKit.dp(context, 15))
                }
                row.addView(iconWrap)
                row.addView(col)
                row.addView(chevron)
                card.addView(row)
            }
            wrap.addView(card)
        }

        val engineName = app.prefs.activeSearchProvider.displayName
        val pwCount = app.passwordManager.count()
        val pwSub = if (pwCount == 0) "Local encrypted vault" else "$pwCount saved"
        val bmCount = app.prefs.getBookmarks().size
        val histCount = app.prefs.getHistory().size
        val themeSub = "${app.prefs.themeMode.label} · ${app.prefs.accent.label}"
        val wpSub = app.prefs.wallpaper.label
        val barPos = if (app.prefs.bottomOmnibar) "Bottom bar" else "Top bar"
        val shieldSub = buildString {
            append(if (app.prefs.adBlockEnabled) "Shield on" else "Shield off")
            if (app.prefs.httpsOnly) append(" · HTTPS only")
        }
        val tabsSub = if (app.prefs.autoHibernateTabs) "Sleep unused tabs on" else "Keep tabs active"
        val extCount = app.installedExtensionsCache.size
        val extSub = if (extCount == 0) "Firefox add-ons" else "$extCount installed"
        val activeProfile = app.prefs.getUiProfiles().firstOrNull { it.id == app.prefs.getActiveUiProfileId() }?.name ?: "Default"

        addGroup("Basics", listOf(
            Triple("search", "Search engine" to engineName) { onOpenPage(SettingsPage.SEARCH_ENGINE) },
            Triple("lock", "Passwords" to pwSub) { onOpenPage(SettingsPage.PASSWORDS) },
            Triple("download", "Downloads" to "Saved files & transfers") { onOpenPage(SettingsPage.DOWNLOADS) },
            Triple("bookmark", "History & bookmarks" to "$bmCount bookmarks · $histCount history") { onOpenPage(SettingsPage.HISTORY_BOOKMARKS) }
        ))

        addGroup("Appearance", listOf(
            Triple("palette", "Theme & colors" to themeSub) { onOpenPage(SettingsPage.THEME_COLORS) },
            Triple("home", "Home & wallpaper" to wpSub) { onOpenPage(SettingsPage.HOME_WALLPAPER) },
            Triple("sliders", "Browser controls" to "$barPos · buttons · menus · spacing") { onOpenPage(SettingsPage.TOOLBAR_LAYOUT) }
        ))

        addGroup("Privacy & Tabs", listOf(
            Triple("shield", "Privacy & shield" to shieldSub) { onOpenPage(SettingsPage.PRIVACY_SHIELD) },
            Triple("trash", "Clear browsing data" to "History, cookies & cache") {
                CookieDialogs.showClearBrowsingDataDialog(context, app, onCleared = refresh)
            },
            Triple("tabs", "Tabs & startup" to tabsSub) { onOpenPage(SettingsPage.TABS_STARTUP) }
        ))

        addGroup("Advanced", listOf(
            Triple("extensions", "Extensions" to extSub) { onOpenPage(SettingsPage.EXTENSIONS) },
            Triple("dots", "Power tools" to "Profile: $activeProfile · Blocklists") { onOpenPage(SettingsPage.POWER_TOOLS) }
        ))

        return wrap
    }

    private fun renderPowerToolsPage(
        body: LinearLayout,
        accent: Int,
        soft: Int,
        refresh: () -> Unit,
        onFloatingToggled: () -> Unit
    ) {
        body.addView(UiKit.sectionHeader(context, "Window & Setup"))
        val advCard = UiKit.groupCard(context)
        advCard.addView(UiKit.toggleRow(
            context,
            "Floating settings window",
            "Draggable, resizable window so you can interact with pages behind it",
            app.prefs.settingsFloatingMode,
            accent,
            grouped = true
        ) { enabled ->
            app.prefs.settingsFloatingMode = enabled
            app.prefs.syncCurrentToActiveProfile()
            onFloatingToggled()
        })
        advCard.addView(UiKit.divider(context, 13))
        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
            setOnClickListener {
                AnimKit.animateTap(this) {
                    if (!app.prefs.settingsFloatingMode) dismiss()
                    onOpenPresets()
                }
            }
        }
        val activePresetTitle = PrefsManager.BUILTIN_PRESETS.firstOrNull { it.id == app.prefs.selectedPresetId }?.title ?: "Everyday browsing"
        val pCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        pCol.addView(UiKit.label(context, "Quick setup presets", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
        pCol.addView(UiKit.label(context, "Current: $activePresetTitle", 11.5f, UiKit.TEXT_SECONDARY))
        presetRow.addView(pCol)
        presetRow.addView(UiKit.pillButton(context, "Choose", soft, accent) {
            if (!app.prefs.settingsFloatingMode) dismiss()
            onOpenPresets()
        })
        advCard.addView(presetRow)
        body.addView(advCard)

        body.addView(UiKit.sectionHeader(context, "UI Profiles"))
        renderProfiles(body, accent, refresh)

        body.addView(UiKit.sectionHeader(context, "Custom Blocklists"))
        renderBlocklists(body, accent, refresh)

        if (app.prefs.getRemovedSettings().isNotEmpty()) {
            body.addView(UiKit.sectionHeader(context, "Removed Settings"))
            renderRemoved(body, accent, refresh)
        }
    }

    // ==================== COMPACT SETTINGS (4-BUTTON LAUNCHER) ====================
    private fun compactHomeView(onPick: (tab: Int, moreFlag: Boolean) -> Unit): LinearLayout {
        val accent = app.prefs.accent.hex
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, UiKit.dp(context, 4), 0, UiKit.dp(context, 8))
        }
        wrap.addView(UiKit.label(context, "Choose a category", 11.5f, UiKit.TEXT_MUTED).apply {
            setPadding(UiKit.dp(context, 2), 0, UiKit.dp(context, 2), UiKit.dp(context, 8))
        })
        val items = listOf(
            Triple("Privacy", "shield", 0),
            Triple("Interface", "sliders", 1),
            Triple("Library", "bookmark", 3),
            Triple("More", "dots", -1)
        )
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            for (c in 0 until 2) {
                val idx = i + c
                val item = items.getOrNull(idx)
                if (item != null) {
                    val title = item.first
                    val icon = item.second
                    val tab = item.third
                    val isMore = tab < 0
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        background = UiKit.roundedBg(context, UiKit.BG_CARD, 14, UiKit.BORDER_LIGHT)
                        setPadding(UiKit.dp(context, 14), UiKit.dp(context, 14), UiKit.dp(context, 14), UiKit.dp(context, 14))
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (c == 0) marginEnd = UiKit.dp(context, 8)
                        }
                        setOnClickListener {
                            AnimKit.animateTap(this) {
                                AnimKit.animateSelectionPop(this)
                                if (isMore) onPick(0, true) else onPick(tab, false)
                            }
                        }
                    }
                    AnimKit.animateChipEnter(card, idx)
                    card.addView(ImageView(context).apply {
                        setImageDrawable(UiKit.iconDrawable(icon, accent))
                        layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 24), UiKit.dp(context, 24)).apply {
                            bottomMargin = UiKit.dp(context, 8)
                        }
                    })
                    card.addView(UiKit.label(context, title, 14f, UiKit.TEXT_PRIMARY, bold = true))
                    val sub = when (title) {
                        "Privacy" -> "Shield, HTTPS, sign-in"
                        "Interface" -> "Theme, colors, browser controls"
                        "Library" -> "History, downloads, logins"
                        else -> "Profiles, blocklists, removed"
                    }
                    card.addView(UiKit.label(context, sub, 11f, UiKit.TEXT_MUTED).apply {
                        setPadding(0, UiKit.dp(context, 2), 0, 0)
                    })
                    row.addView(card)
                } else {
                    row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                }
            }
            wrap.addView(row)
            if (i + 2 < items.size) wrap.addView(UiKit.spacer(context, 8))
            i += 2
        }
        return wrap
    }

    private fun compactBackRow(onBack: () -> Unit): LinearLayout {
        val accent = app.prefs.accent.hex
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 2), UiKit.dp(context, 4), UiKit.dp(context, 2), UiKit.dp(context, 8))
            setOnClickListener { AnimKit.animateTap(this) { onBack() } }
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("back", accent))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 16), UiKit.dp(context, 16)).apply {
                    marginEnd = UiKit.dp(context, 6)
                }
            })
            addView(UiKit.label(context, "All categories", 12.5f, accent, bold = true))
        }
    }

    private fun compactMoreView(onPick: (tab: Int) -> Unit): LinearLayout {
        val wrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val entries = listOf(
            Triple("Profiles", "Save and switch UI profiles", 2),
            Triple("Blocklists", "AdAway, AnudeepND, StevenBlack", 4),
            Triple("Removed", "Restore hidden settings", 5)
        )
        val group = UiKit.groupCard(context)
        entries.forEachIndexed { idx, entry ->
            if (idx > 0) group.addView(UiKit.divider(context, 12))
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12))
                setOnClickListener { AnimKit.animateTap(this) { onPick(entry.third) } }
            }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(UiKit.label(context, entry.first, 13.5f, UiKit.TEXT_PRIMARY, bold = true))
            col.addView(UiKit.label(context, entry.second, 11f, UiKit.TEXT_MUTED))
            row.addView(col)
            row.addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("chevron_right", UiKit.TEXT_MUTED))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 16), UiKit.dp(context, 16))
            })
            group.addView(row)
        }
        wrap.addView(UiKit.sectionHeader(context, "More"))
        wrap.addView(group)
        return wrap
    }

    // ==================== RUNTIME UI PACKS ====================
    private fun buildUiPackSection(body: LinearLayout, accent: Int, soft: Int, refresh: () -> Unit) {
        body.addView(UiKit.sectionHeader(context, "UI Packs & Modes"))
        val card = UiKit.groupCard(context)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 13), UiKit.sdp(context, 10))
        }
        box.addView(UiKit.label(context, "UI mode: Classic, Developer or Minimal", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
        if (UiKit.showDescriptions) {
            box.addView(UiKit.label(context, "Runtime UI pack. It sets every color, corners, spacing, text size, toolbar side, and menu and settings layout. No rebuild needed.", 11.5f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, UiKit.dp(context, 2), 0, 0)
            })
        }
        box.addView(UiKit.spacer(context, 8))
        val current = app.prefs.activeUiThemeSpec()
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        UiThemeSpec.BUILTINS.forEachIndexed { idx, spec ->
            val selected = app.prefs.uiThemeSpecId == spec.id
            val btn = UiKit.label(context, spec.name, 12f, if (selected) accent else UiKit.TEXT_SECONDARY, bold = selected).apply {
                gravity = Gravity.CENTER
                background = if (selected) UiKit.roundedBg(context, soft, 9, accent, 1)
                else UiKit.roundedBg(context, UiKit.BG_SURFACE, 9, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 8), UiKit.dp(context, 6), UiKit.dp(context, 8))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = UiKit.dp(context, 6)
                }
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        AnimKit.animateSelectionPop(this)
                        app.prefs.applyUiThemePreset(spec.id)
                        app.prefs.syncCurrentToActiveProfile()
                        UiKit.syncTheme(context, app.prefs)
                        onThemeOrLayoutChanged()
                        refresh()
                        SlideNotice.show(context, "UI mode: ${spec.name}", "grid")
                    }
                }
            }
            row.addView(btn)
        }
        box.addView(row)
        box.addView(UiKit.spacer(context, 8))
        if (app.prefs.layoutSafeMode) {
            val reason = app.prefs.layoutSafeModeReason
            box.addView(UiKit.label(
                context,
                "Safe Mode active: hard-coded safe layout is in use." +
                    if (reason.isNotBlank()) " Reason: $reason" else "",
                11f,
                UiKit.COLOR_DANGER,
                bold = true
            ).apply {
                background = UiKit.roundedBg(context, soft, 9, accent, 1)
                setPadding(UiKit.dp(context, 8), UiKit.dp(context, 6), UiKit.dp(context, 8), UiKit.dp(context, 6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = UiKit.dp(context, 8) }
            })
        }
        val summary = UiKit.label(
            context,
            "Active: ${current.name}  ·  radius ${"%.2f".format(current.radiusScale)}x  ·  density ${"%.2f".format(current.densityScale)}x  ·  text ${"%.2f".format(current.textScale)}x",
            11f, UiKit.TEXT_MUTED
        )
        box.addView(summary)
        box.addView(UiKit.spacer(context, 8))
        val actionRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow.addView(UiKit.pillButton(context, "Layout Studio", soft, accent, accent) { openLayoutStudio(refresh) })
        actionRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        actionRow.addView(UiKit.pillButton(context, "Copy / Export", UiKit.BG_SURFACE, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) { exportUiPack() })
        actionRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        actionRow.addView(UiKit.pillButton(context, "Reset", UiKit.BG_SURFACE, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
            app.prefs.resetUiThemeSpec()
            app.prefs.compactMenu = true
            app.prefs.compactSettings = true
            app.prefs.syncCurrentToActiveProfile()
            UiKit.syncTheme(context, app.prefs)
            onThemeOrLayoutChanged()
            refresh()
            SlideNotice.show(context, "Layout reset to safe defaults", "restore")
        })
        box.addView(actionRow)
        card.addView(box)
        body.addView(card)
    }

    private fun openLayoutStudio(refresh: () -> Unit, initialJson: String? = null) {
        uiPackRefresh = refresh
        layoutStudio?.dismiss()
        val studio = LayoutStudio(
            context = context,
            app = app,
            initialJson = initialJson ?: app.prefs.activeUiThemeSpec().toJsonString(pretty = true),
            onPickLayoutFile = onPickLayoutFile,
            onSaveLayoutFile = onSaveLayoutFile,
            onApplied = {
                app.prefs.syncCurrentToActiveProfile()
                UiKit.syncTheme(context, app.prefs)
                onThemeOrLayoutChanged()
                refresh()
            },
            onSafeReset = {
                onThemeOrLayoutChanged()
                refresh()
            }
        )
        layoutStudio = studio
        studio.show()
    }

    /** Called after a .botova-ui file is read by the host activity. */
    fun importLayoutText(raw: String) {
        val studio = layoutStudio
        if (studio != null && studio.isShowing()) studio.loadJson(raw) else openLayoutStudio(uiPackRefresh ?: {}, raw)
    }

    private fun showUiPackEditor(refresh: () -> Unit) {
        val editor = EditText(context).apply {
            setText(app.prefs.activeUiThemeSpec().toJsonString(pretty = true))
            setTextColor(UiKit.TEXT_PRIMARY)
            setHintTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = android.graphics.Typeface.MONOSPACE
            background = UiKit.roundedBg(context, UiKit.BG_BASE, 10, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
            gravity = Gravity.TOP or Gravity.START
            minLines = 10
            isVerticalScrollBarEnabled = false
            setHorizontallyScrolling(false)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(context, 300))
            addView(editor)
        }
        UiKit.showModalDialog(
            context = context,
            title = "UI pack JSON",
            content = scroll,
            positiveText = "Apply",
            negativeText = "Cancel",
            neutralText = "Copy",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val applied = app.prefs.applyCustomUiThemeSpec(editor.text.toString())
                if (applied != null) {
                    app.prefs.syncCurrentToActiveProfile()
                    UiKit.syncTheme(context, app.prefs)
                    onThemeOrLayoutChanged()
                    refresh()
                    SlideNotice.show(context, "UI pack applied: ${applied.name}", "check")
                } else {
                    SlideNotice.show(context, "Invalid UI pack JSON", "close", UiKit.COLOR_DANGER)
                }
            },
            onNeutral = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Botova UI pack", editor.text.toString()))
                SlideNotice.show(context, "UI pack JSON copied", "check")
            }
        )
    }

    private fun exportUiPack() {
        val json = app.prefs.activeUiThemeSpec().toJsonString(pretty = true)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Botova UI pack", json))
        SlideNotice.show(context, "UI pack JSON copied — paste it to save or share", "check")
    }

    // ==================== 1. DESIGN ====================
    private fun renderDesign(body: LinearLayout, bodyScroll: ScrollView, accent: Int, refresh: () -> Unit, sectionFilter: Set<String>? = null) {
        val soft = app.prefs.accent.softHex
        fun showSec(id: String) = sectionFilter == null || id in sectionFilter

        // Animations & Motion Blur + Readability
        if (showSec("motion")) {
        val motionGroup = UiKit.groupCard(context)
        addRemovableGroupRow(motionGroup, "design.glass_mode",
            UiKit.toggleRow(
                context,
                "Glass mode",
                "Translucent glass surfaces across the browser, with short velocity-based blur during movement",
                app.prefs.glassModeEnabled,
                accent,
                grouped = true,
                alwaysShowSubtitle = true
            ) {
                app.prefs.glassModeEnabled = it
                if (it) app.prefs.motionBlurEnabled = true
                app.prefs.syncCurrentToActiveProfile()
                UiKit.syncTheme(context, app.prefs)
                onThemeOrLayoutChanged()
                refresh()
                SlideNotice.show(context, if (it) "Glass mode enabled · motion blur on" else "Glass mode disabled", "layers")
            }, refresh
        )
        addRemovableGroupRow(motionGroup, "design.motion_blur",
            UiKit.toggleRow(
                context,
                "Motion blur",
                if (app.prefs.glassModeEnabled) "Enabled automatically while Glass mode is on" else "Optional directional GPU blur during fast transitions",
                app.prefs.motionBlurEnabled || app.prefs.glassModeEnabled,
                accent,
                grouped = true
            ) {
                val enabled = it || app.prefs.glassModeEnabled
                app.prefs.motionBlurEnabled = enabled
                AnimKit.motionBlurEnabled = enabled
                app.prefs.syncCurrentToActiveProfile()
                UiKit.syncTheme(context, app.prefs)
                refresh()
                SlideNotice.show(context, if (enabled) "Motion blur enabled" else "Motion blur disabled", "blur")
            }, refresh
        )
        addRemovableGroupRow(motionGroup, "design.clock_24h",
            UiKit.clockFormatPickerRow(
                context = context,
                use24Hour = app.prefs.clockUse24Hour,
                accentColor = accent,
                softAccentColor = soft,
                compact = false
            ) { use24 ->
                app.prefs.clockUse24Hour = use24
                onThemeOrLayoutChanged()
                SlideNotice.show(context, if (use24) "Clock set to 24-hour" else "Clock set to 12-hour", "check")
            }, refresh
        )
        addRemovableGroupRow(motionGroup, "design.descriptions",
            UiKit.toggleRow(
                context,
                "Show setting descriptions",
                "Display short explanations under each option",
                app.prefs.showDescriptions,
                accent,
                grouped = true,
                alwaysShowSubtitle = true
            ) {
                app.prefs.showDescriptions = it
                app.prefs.syncCurrentToActiveProfile()
                UiKit.syncTheme(context, app.prefs)
                refresh()
                SlideNotice.show(context, if (it) "Descriptions shown" else "Descriptions hidden", "sliders")
            }, refresh
        )
        if (motionGroup.childCount > 0) {
            body.addView(UiKit.sectionHeader(context, "Motion & readability"))
            body.addView(motionGroup)
        }

        // Home Shortcuts & Display Mode
        }
        if (showSec("shortcuts")) {
        body.addView(UiKit.sectionHeader(context, "Home shortcuts"))
        val shortcutCard = UiKit.groupCard(context)
        val styleBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 13), UiKit.sdp(context, 10))
        }
        styleBox.addView(UiKit.label(context, "Shortcut display mode", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
        if (UiKit.showDescriptions) {
            styleBox.addView(UiKit.label(context, "Switch between short horizontal pills, compact tiles, icon chips, or wide buttons", 11.5f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, UiKit.dp(context, 2), 0, 0)
            })
        }
        styleBox.addView(UiKit.spacer(context, 8))
        val styleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val activeStyle = app.prefs.shortcutStyle
        ShortcutStyle.values().forEachIndexed { idx, st ->
            val selected = st == activeStyle
            val btn = UiKit.label(context, st.shortLabel, 12f, if (selected) accent else UiKit.TEXT_SECONDARY, bold = selected).apply {
                gravity = Gravity.CENTER
                background = if (selected) UiKit.roundedBg(context, soft, 9, accent, 1)
                else UiKit.roundedBg(context, UiKit.BG_SURFACE, 9, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 8), UiKit.dp(context, 6), UiKit.dp(context, 8))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = UiKit.dp(context, 6)
                }
                setOnClickListener {
                    if (app.prefs.shortcutStyle != st) {
                        AnimKit.animateTap(this) {
                            app.prefs.shortcutStyle = st
                            app.prefs.tidyShortcutsOnly()
                            app.prefs.syncCurrentToActiveProfile()
                            onThemeOrLayoutChanged()
                            refresh()
                            SlideNotice.show(context, "Shortcuts: ${st.label}", "grid")
                        }
                    }
                }
            }
            styleRow.addView(btn)
        }
        styleBox.addView(styleRow)
        shortcutCard.addView(styleBox)
        shortcutCard.addView(UiKit.divider(context, 12))

        val scActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
        }
        val currentShortcuts = app.prefs.getHomeShortcuts()
        scActionRow.addView(UiKit.label(context, "Pinned shortcuts (${currentShortcuts.size})", 13f, UiKit.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        scActionRow.addView(UiKit.pillButton(context, "+ Add shortcut", soft, accent, accent) {
            onAddShortcutRequested {
                app.prefs.syncCurrentToActiveProfile()
                onThemeOrLayoutChanged()
                refresh()
            }
        })
        shortcutCard.addView(scActionRow)

        currentShortcuts.forEach { sc ->
            shortcutCard.addView(UiKit.divider(context, 12))
            val scRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 8), UiKit.sdp(context, 10), UiKit.sdp(context, 8))
            }
            val scTextCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            scTextCol.addView(UiKit.label(context, sc.title, 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            scTextCol.addView(UiKit.label(context, ShortcutPolicy.displayHost(sc.url), 11f, UiKit.TEXT_MUTED).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            scRow.addView(scTextCol)
            scRow.addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", UiKit.COLOR_DANGER))
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        app.prefs.removeHomeShortcutById(sc.id)
                        app.prefs.syncCurrentToActiveProfile()
                        onThemeOrLayoutChanged()
                        refresh()
                        SlideNotice.show(context, "Removed ${sc.title}", "trash")
                    }
                }
            })
            shortcutCard.addView(scRow)
        }
        body.addView(shortcutCard)

        // Runtime UI Packs & Modes
        buildUiPackSection(body, accent, soft, refresh)

        }
        // In-App Notifications
        if (showSec("notifications")) {
            body.addView(UiKit.sectionHeader(context, "Notifications"))
            val noticeGroup = UiKit.groupCard(context)
            noticeGroup.addView(UiKit.toggleRow(
                context,
                "Show in-app notices",
                "Slide-in alerts (click-through except downloads)",
                app.prefs.notificationsEnabled,
                accent,
                grouped = true
            ) {
                app.prefs.notificationsEnabled = it
                if (it) SlideNotice.show(context, "Notifications enabled", "check", forceShow = true)
                else SlideNotice.clearImmediate()
            })
            noticeGroup.addView(UiKit.divider(context, 12))
            val opBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 9), UiKit.sdp(context, 13), UiKit.sdp(context, 9))
            }
            val opLabel = UiKit.label(context, "Notice opacity: ${app.prefs.notificationOpacity}%", 12.5f, UiKit.TEXT_PRIMARY, bold = true)
            val opSlider = SeekBar(context).apply {
                max = 90
                progress = (app.prefs.notificationOpacity - 10).coerceIn(0, 90)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        val pct = p + 10
                        opLabel.text = "Notice opacity: $pct%"
                        app.prefs.notificationOpacity = pct
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        SlideNotice.show(context, "Notice opacity: ${app.prefs.notificationOpacity}%", "sliders")
                    }
                })
            }
            opBox.addView(opLabel)
            opBox.addView(UiKit.spacer(context, 4))
            opBox.addView(opSlider)
            noticeGroup.addView(opBox)
            noticeGroup.addView(UiKit.divider(context, 12))
            val posBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 13), UiKit.sdp(context, 10))
            }
            posBox.addView(UiKit.label(context, "Notification position", 12.5f, UiKit.TEXT_PRIMARY, bold = true))
            posBox.addView(UiKit.spacer(context, 6))
            val posGrid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val allPos = NotificationPosition.values().toList()
            for (rowStart in allPos.indices step 3) {
                val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                for (c in 0 until 3) {
                    val p = allPos.getOrNull(rowStart + c) ?: continue
                    val sel = app.prefs.notificationPosition == p
                    r.addView(UiKit.pillButton(
                        context,
                        p.label,
                        if (sel) soft else UiKit.BG_SURFACE,
                        if (sel) accent else UiKit.TEXT_SECONDARY,
                        if (sel) accent else UiKit.BORDER_LIGHT
                    ) {
                        app.prefs.notificationPosition = p
                        refresh()
                        SlideNotice.show(context, "Position: ${p.label}", "check", forceShow = true)
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (c < 2) marginEnd = UiKit.dp(context, 5)
                        }
                    })
                }
                posGrid.addView(r)
                if (rowStart + 3 < allPos.size) posGrid.addView(UiKit.spacer(context, 5))
            }
            posBox.addView(posGrid)
            posBox.addView(UiKit.spacer(context, 10))
            posBox.addView(UiKit.label(context, "Slide origin", 12.5f, UiKit.TEXT_PRIMARY, bold = true))
            posBox.addView(UiKit.spacer(context, 6))
            val origRow = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val origInner = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            NotificationOrigin.values().forEachIndexed { idx, o ->
                val sel = app.prefs.notificationOrigin == o
                origInner.addView(UiKit.pillButton(
                    context,
                    o.label,
                    if (sel) soft else UiKit.BG_SURFACE,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    app.prefs.notificationOrigin = o
                    refresh()
                    SlideNotice.show(context, "Origin: ${o.label}", "check", forceShow = true)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        if (idx < NotificationOrigin.values().lastIndex) marginEnd = UiKit.dp(context, 6)
                    }
                })
            }
            origRow.addView(origInner)
            posBox.addView(origRow)
            noticeGroup.addView(posBox)

            addRemovableSetting(body, "design.notifications", noticeGroup, refresh)
        }

        // Home Screen Editing Sidebar & Reset
        if (showSec("home")) {
            body.addView(UiKit.sectionHeader(context, "Home Screen"))
            val placeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            placeRow.addView(UiKit.pillButton(context, "Customize home", soft, accent) {
                if (!app.prefs.settingsFloatingMode) dismiss()
                onEditHomeLayout()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 6)
                }
            })
            placeRow.addView(UiKit.pillButton(context, "Reset layout", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                val msg = UiKit.label(context, "Reset all Home widget positions and custom layout spacing to defaults?", 13f, UiKit.TEXT_SECONDARY)
                UiKit.showModalDialog(
                    context = context,
                    title = "Reset layout?",
                    content = msg,
                    positiveText = "Reset",
                    negativeText = "Cancel",
                    accentColor = UiKit.COLOR_DANGER,
                    onPositive = {
                        app.prefs.resetAllLayoutPositions()
                        app.prefs.syncCurrentToActiveProfile()
                        onThemeOrLayoutChanged()
                        SlideNotice.show(context, "All layouts & positions reset", "check")
                    }
                )
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addRemovableSetting(body, "design.home_placement", placeRow, refresh)
        }

        // Theme Mode
        if (showSec("theme")) {
            body.addView(UiKit.sectionHeader(context, "Color Theme"))
            val themeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            ThemeMode.values().forEachIndexed { idx, mode ->
                val sel = app.prefs.themeMode == mode
                themeRow.addView(UiKit.pillButton(
                    context, mode.label,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    app.prefs.themeMode = mode
                    if (mode == ThemeMode.LIGHT_ONLY && !app.prefs.wallpaper.isLightWallpaper && app.prefs.wallpaper != WallpaperOption.CUSTOM) {
                        app.prefs.wallpaper = WallpaperOption.ALABASTER_PAPER
                    } else if (mode == ThemeMode.DARK_ONLY && app.prefs.wallpaper.isLightWallpaper) {
                        app.prefs.wallpaper = WallpaperOption.OBSIDIAN_DUSK
                    }
                    app.prefs.syncCurrentToActiveProfile()
                    app.applyRuntimePrivacySettings()
                    onThemeOrLayoutChanged()
                    refresh()
                    SlideNotice.show(context, "Theme: ${mode.label}", if (mode == ThemeMode.LIGHT_ONLY) "sun" else "moon")
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < ThemeMode.values().lastIndex) marginEnd = UiKit.dp(context, 6)
                    }
                })
            }
            addRemovableSetting(body, "design.theme", themeRow, refresh)
        }

        // Control Size / Spacing
        if (showSec("density")) {
            body.addView(UiKit.sectionHeader(context, "Spacing & control size"))
            val densityRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            UiDensity.values().forEachIndexed { idx, d ->
                val sel = app.prefs.uiDensity == d
                densityRow.addView(UiKit.pillButton(
                    context, d.label,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    app.prefs.uiDensity = d
                    app.prefs.syncCurrentToActiveProfile()
                    onThemeOrLayoutChanged()
                    refresh()
                    SlideNotice.show(context, "Control size: ${d.label}", "sliders")
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < UiDensity.values().lastIndex) marginEnd = UiKit.dp(context, 6)
                    }
                })
            }
            addRemovableSetting(body, "design.density", densityRow, refresh)
        }

        // Icon Style & Side Menu
        if (showSec("icons_menu")) {
            body.addView(UiKit.sectionHeader(context, "Menu & icon style"))
            val iconCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val iconThemeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            IconTheme.values().forEachIndexed { idx, itm ->
                val sel = app.prefs.iconTheme == itm
                iconThemeRow.addView(UiKit.pillButton(
                    context, itm.label,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    app.prefs.iconTheme = itm
                    app.prefs.syncCurrentToActiveProfile()
                    onThemeOrLayoutChanged()
                    refresh()
                    SlideNotice.show(context, "Icons: ${itm.label}", "star")
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < IconTheme.values().lastIndex) marginEnd = UiKit.dp(context, 6)
                    }
                })
            }
            iconCol.addView(iconThemeRow)
            iconCol.addView(UiKit.spacer(context, 6))

            val sideRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            MenuSide.values().forEachIndexed { idx, side ->
                val sel = app.prefs.menuSide == side
                sideRow.addView(UiKit.pillButton(
                    context, "Menu: ${side.label}",
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    app.prefs.menuSide = side
                    app.prefs.syncCurrentToActiveProfile()
                    refresh()
                    SlideNotice.show(context, "Menu opens on ${side.label.lowercase()}", "menu")
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx == 0) marginEnd = UiKit.dp(context, 6)
                    }
                })
            }
            iconCol.addView(sideRow)
            addRemovableSetting(body, "design.icons_menu", iconCol, refresh)
        }

        // Home Wallpaper
        if (showSec("wallpaper")) {
            body.addView(UiKit.sectionHeader(context, "Home Wallpaper"))
            val wpScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val wpRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

            val hasCustom = app.prefs.hasCustomWallpaper()
            val customSelected = app.prefs.wallpaper == WallpaperOption.CUSTOM && hasCustom
            val thumbW = UiKit.dp(context, 66)
            val thumbH = UiKit.dp(context, 92)

            val uploadCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, if (customSelected) accent else UiKit.BORDER_LIGHT, if (customSelected) 2 else 1)
                setPadding(UiKit.dp(context, 5), UiKit.dp(context, 5), UiKit.dp(context, 5), UiKit.dp(context, 6))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        onPickCustomWallpaper {
                            app.prefs.wallpaper = WallpaperOption.CUSTOM
                            app.prefs.syncCurrentToActiveProfile()
                            onThemeOrLayoutChanged()
                            refresh()
                        }
                    }
                }
            }
            if (hasCustom) {
                val customFile = app.prefs.customWallpaperFile()
                val cached = UiKit.getCachedFileThumb(customFile)
                val thumb = ImageView(context).apply {
                    if (cached != null) setImageBitmap(cached) else setImageDrawable(UiKit.iconDrawable("upload", accent))
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = LinearLayout.LayoutParams(thumbW, thumbH)
                    clipToOutline = true
                    background = UiKit.roundedBg(context, UiKit.BG_BASE, 9)
                }
                if (cached == null) {
                    thumbExecutor.execute {
                        val decoded = UiKit.getFileThumb(customFile)
                        if (decoded != null) {
                            uiHandler.post { if (!decoded.isRecycled) thumb.setImageBitmap(decoded) }
                        }
                    }
                }
                uploadCard.addView(thumb)
            } else {
                val box = LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedBg(context, UiKit.BG_BASE, 9, UiKit.BORDER_LIGHT)
                    layoutParams = LinearLayout.LayoutParams(thumbW, thumbH)
                }
                box.addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("upload", accent))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 20), UiKit.dp(context, 20)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                })
                box.addView(UiKit.label(context, "Upload", 10.5f, accent, bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, UiKit.dp(context, 5), 0, 0)
                })
                uploadCard.addView(box)
            }
            uploadCard.addView(UiKit.label(context, if (hasCustom) "Custom" else "Add photo", 10f, if (customSelected) accent else UiKit.TEXT_SECONDARY, bold = customSelected).apply {
                gravity = Gravity.CENTER
                setPadding(0, UiKit.dp(context, 4), 0, 0)
                layoutParams = LinearLayout.LayoutParams(thumbW, LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            wpRow.addView(uploadCard)
            wpRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 7), 1) })

            WallpaperOption.values().filter { it != WallpaperOption.CUSTOM }.forEach { wp ->
                val selected = app.prefs.wallpaper == wp
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, if (selected) accent else UiKit.BORDER_LIGHT, if (selected) 2 else 1)
                    setPadding(UiKit.dp(context, 5), UiKit.dp(context, 5), UiKit.dp(context, 5), UiKit.dp(context, 6))
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            app.prefs.wallpaper = wp
                            app.prefs.syncCurrentToActiveProfile()
                            onThemeOrLayoutChanged()
                            refresh()
                            SlideNotice.show(context, "Wallpaper: ${wp.label}", "wallpaper")
                        }
                    }
                }
                val cachedWp = UiKit.getCachedWallpaperThumb(wp.drawableRes)
                val thumb = ImageView(context).apply {
                    if (cachedWp != null) setImageBitmap(cachedWp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = LinearLayout.LayoutParams(thumbW, thumbH)
                    clipToOutline = true
                    background = UiKit.roundedBg(context, UiKit.BG_BASE, 9)
                }
                if (cachedWp == null) {
                    val resId = wp.drawableRes
                    thumbExecutor.execute {
                        val decoded = UiKit.getWallpaperThumb(context, resId)
                        if (decoded != null) {
                            uiHandler.post { if (!decoded.isRecycled) thumb.setImageBitmap(decoded) }
                        }
                    }
                }
                card.addView(thumb)
                card.addView(UiKit.label(context, wp.label, 10f, if (selected) accent else UiKit.TEXT_SECONDARY, bold = selected).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, UiKit.dp(context, 4), 0, 0)
                    layoutParams = LinearLayout.LayoutParams(thumbW, LinearLayout.LayoutParams.WRAP_CONTENT)
                })
                wpRow.addView(card)
                wpRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 7), 1) })
            }
            wpScroll.addView(wpRow)
            addRemovableSetting(body, "design.wallpaper", wpScroll, refresh)
        }

        // Accent Colors
        if (showSec("accent")) {
            body.addView(UiKit.sectionHeader(context, "Accent Color"))
            val accScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val accRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            AccentOption.values().forEach { opt ->
                val selected = app.prefs.accent == opt
                val dot = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32)).apply {
                        marginEnd = UiKit.dp(context, 9)
                    }
                    background = UiKit.roundedBg(
                        context,
                        opt.hex,
                        16,
                        if (selected) UiKit.TEXT_PRIMARY else Color.TRANSPARENT,
                        2
                    )
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            AnimKit.animateSelectionPop(this)
                            app.prefs.accent = opt
                            app.prefs.syncCurrentToActiveProfile()
                            onThemeOrLayoutChanged()
                            refresh()
                            SlideNotice.show(context, "Accent: ${opt.label}", "check", opt.hex)
                        }
                    }
                }
                accRow.addView(dot)
            }
            accScroll.addView(accRow)
            addRemovableSetting(body, "design.accent", accScroll, refresh)
        }

        // App Launcher Icons
        if (showSec("app_icon")) {
            body.addView(UiKit.sectionHeader(context, "App Icon"))
            val iconScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val iconRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            AppIconOption.values().forEach { ico ->
                val selected = app.prefs.appIcon == ico
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, if (selected) accent else UiKit.BORDER_LIGHT, if (selected) 2 else 1)
                    setPadding(UiKit.dp(context, 8), UiKit.dp(context, 7), UiKit.dp(context, 8), UiKit.dp(context, 6))
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            switchAppIcon(ico)
                            refresh()
                        }
                    }
                }
                card.addView(ImageView(context).apply {
                    setImageResource(ico.mipmapRes)
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 40), UiKit.dp(context, 40))
                })
                card.addView(UiKit.label(context, ico.label, 10f, if (selected) accent else UiKit.TEXT_SECONDARY, bold = selected).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, UiKit.dp(context, 4), 0, 0)
                })
                iconRow.addView(card)
                iconRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 7), 1) })
            }
            iconScroll.addView(iconRow)
            addRemovableSetting(body, "design.app_icon", iconScroll, refresh)
        }

        // Browser controls: separate address-bar placement from the buttons shown there.
        if (showSec("toolbar")) {
            val barGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            barGroup.addView(UiKit.sectionHeader(context, "Address bar placement"))
            val positionCard = UiKit.groupCard(context)
            val posRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 14), UiKit.dp(context, 11), UiKit.dp(context, 14), UiKit.dp(context, 11))
            }
            val posCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 10)
                }
            }
            posCol.addView(UiKit.label(context, "Address bar position", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
            posCol.addView(UiKit.label(context, "Choose where the address and search field sits", 11f, UiKit.TEXT_MUTED))
            posRow.addView(posCol)

            fun posPill(label: String, isBottomTarget: Boolean): TextView {
                val active = app.prefs.bottomOmnibar == isBottomTarget
                return UiKit.pillButton(
                    context, label,
                    if (active) soft else UiKit.BG_SURFACE,
                    if (active) accent else UiKit.TEXT_SECONDARY,
                    if (active) accent else UiKit.BORDER_LIGHT
                ) {
                    if (app.prefs.bottomOmnibar != isBottomTarget) {
                        app.prefs.bottomOmnibar = isBottomTarget
                        app.prefs.syncCurrentToActiveProfile()
                        onThemeOrLayoutChanged()
                        refresh()
                        SlideNotice.show(context, if (isBottomTarget) "Address bar moved to bottom" else "Address bar moved to top", if (isBottomTarget) "hide_down" else "hide_up")
                    }
                }
            }
            val topBtn = posPill("Top", false).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = UiKit.dp(context, 6) }
            }
            posRow.addView(topBtn)
            posRow.addView(posPill("Bottom", true))
            positionCard.addView(posRow)
            barGroup.addView(positionCard)

            fun addControlGroup(title: String, items: List<Triple<String, String, Pair<Boolean, (Boolean) -> Unit>>>) {
                barGroup.addView(UiKit.sectionHeader(context, title))
                val card = UiKit.groupCard(context)
                items.forEachIndexed { index, item ->
                    if (index > 0) card.addView(UiKit.divider(context, 12))
                    val (name, description, stateAndAction) = item
                    val (enabled, action) = stateAndAction
                    card.addView(UiKit.toggleRow(context, name, description, enabled, accent, grouped = true) {
                        action(it)
                        app.prefs.syncCurrentToActiveProfile()
                        onThemeOrLayoutChanged()
                        SlideNotice.show(context, "$name: ${if (it) "on" else "off"}", "sliders")
                    })
                }
                barGroup.addView(card)
            }

            addControlGroup("Navigation buttons", listOf(
                Triple("Back button", "Show the back navigation control", app.prefs.showBarBackBtn to { app.prefs.showBarBackBtn = it }),
                Triple("New tab button", "Show the control for opening a new tab", app.prefs.showBarNewTabBtn to { app.prefs.showBarNewTabBtn = it }),
                Triple("Home button", "Show the home screen shortcut", app.prefs.showBarHomeBtn to { app.prefs.showBarHomeBtn = it })
            ))
            addControlGroup("Page actions", listOf(
                Triple("Reload button", "Show the page refresh control", app.prefs.showBarReloadBtn to { app.prefs.showBarReloadBtn = it }),
                Triple("Bookmark button", "Show the save-bookmark control", app.prefs.showBarBookmarkBtn to { app.prefs.showBarBookmarkBtn = it })
            ))
            addControlGroup("Toolbar behavior", listOf(
                Triple("Lock hidden address bar", "Prevent gestures and page loads from reopening a hidden bar", app.prefs.lockHiddenToolbar to { app.prefs.lockHiddenToolbar = it }),
                Triple("Developer tools shortcut", "Show a shortcut to DevTools in the browser controls", app.prefs.showBarDevToolsBtn to { app.prefs.showBarDevToolsBtn = it })
            ))
            addRemovableSetting(body, "design.toolbar", barGroup, refresh)
        }

        // Search Engine
        if (showSec("search")) {
            body.addView(UiKit.sectionHeader(context, "Search Engine"))
            val engWrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val enabledProviders = app.prefs.enabledSearchProviders()
            val activeProvider = app.prefs.activeSearchProvider

            val engScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val engRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            enabledProviders.forEach { provider ->
                val sel = activeProvider.id == provider.id
                engRow.addView(UiKit.pillButton(
                    context, provider.displayName,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    app.prefs.activeSearchProviderId = provider.id
                    onThemeOrLayoutChanged()
                    refresh()
                    SlideNotice.show(context, "Search engine: ${provider.displayName}", "search")
                })
                engRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            }
            engScroll.addView(engRow)
            engWrap.addView(engScroll)
            engWrap.addView(UiKit.spacer(context, 8))

            // Active provider summary + honest capability reporting
            val capCard = UiKit.groupCard(context).apply {
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10))
            }
            capCard.addView(UiKit.label(context, "${activeProvider.displayName} — ${activeProvider.description}", 12f, UiKit.TEXT_PRIMARY, bold = true))
            val safeStatus = "Provider SafeSearch: Off"
            val suggestStatus = when {
                !app.prefs.searchSuggestionsEnabled -> "Suggestions: Off"
                activeProvider.supportsSuggestions -> "Suggestions: Sends partial queries to ${activeProvider.displayName} (disabled in Private tabs)"
                else -> "Suggestions: Not supported by ${activeProvider.displayName}"
            }
            capCard.addView(UiKit.label(context, safeStatus, 11.5f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, UiKit.dp(context, 4), 0, 0)
            })
            capCard.addView(UiKit.label(context, suggestStatus, 11.5f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, UiKit.dp(context, 2), 0, 0)
            })
            engWrap.addView(capCard)
            engWrap.addView(UiKit.spacer(context, 8))

            // Default engine for the Visual Search sheet (image search)
            val activeImageEngine = app.prefs.imageSearchEngine
            val imgScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val imgRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            ImageSearchEngine.values().forEach { engine ->
                val sel = activeImageEngine == engine
                imgRow.addView(UiKit.pillButton(
                    context, engine.displayName,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    app.prefs.imageSearchEngine = engine
                    refresh()
                    SlideNotice.show(context, "Image search engine: ${engine.displayName}", "lens")
                })
                imgRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            }
            imgScroll.addView(imgRow)
            engWrap.addView(UiKit.label(context, "Image search engine", 12f, UiKit.TEXT_SECONDARY, bold = true))
            engWrap.addView(UiKit.spacer(context, 4))
            engWrap.addView(imgScroll)
            engWrap.addView(UiKit.spacer(context, 8))

            // Opt-in remote search suggestions toggle
            val suggestSubtitle = if (activeProvider.supportsSuggestions) {
                "Sends partial queries to ${activeProvider.displayName} while typing. Off in Private tabs."
            } else {
                "Local-only when off. ${activeProvider.displayName} does not provide a suggestion endpoint."
            }
            engWrap.addView(
                UiKit.toggleRow(
                    context,
                    "Search suggestions (opt-in)",
                    suggestSubtitle,
                    app.prefs.searchSuggestionsEnabled,
                    accent
                ) { enabledNow ->
                    app.prefs.searchSuggestionsEnabled = enabledNow
                    refresh()
                    SlideNotice.show(
                        context,
                        if (enabledNow) "Suggestions on (${activeProvider.displayName})" else "Suggestions off (local-only)",
                        "search"
                    )
                }
            )
            engWrap.addView(UiKit.spacer(context, 8))

            // Custom search engines CRUD + Manage built-in providers button row
            val actionsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            actionsRow.addView(UiKit.pillButton(context, "+ Add custom engine", soft, accent, accent) {
                SearchEngineDialogs.showCustomProviderEditor(context, app, existing = null) {
                    onThemeOrLayoutChanged()
                    refresh()
                }
            })
            actionsRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 8), 1) })
            actionsRow.addView(UiKit.pillButton(context, "Manage engines", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                val mgrWrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                val mgrScroll = ScrollView(context).apply {
                    isVerticalScrollBarEnabled = false
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(context, 340))
                }
                val mgrCard = UiKit.groupCard(context)
                SearchProviderRegistry.BUILT_IN_PROVIDERS.forEachIndexed { idx, p ->
                    if (idx > 0) mgrCard.addView(UiKit.divider(context, 12))
                    val isEnabled = p.id !in app.prefs.disabledSearchProviderIds
                    mgrCard.addView(
                        UiKit.toggleRow(
                            context,
                            p.displayName,
                            p.description,
                            isEnabled,
                            accent,
                            grouped = true
                        ) { next ->
                            val ok = app.prefs.setBuiltInSearchProviderEnabled(p.id, next)
                            if (!ok) {
                                SlideNotice.show(context, "Keep at least one search engine enabled", "close", UiKit.COLOR_WARN)
                            }
                            onThemeOrLayoutChanged()
                            refresh()
                        }
                    )
                }
                mgrScroll.addView(mgrCard)
                mgrWrap.addView(mgrScroll)
                UiKit.showModalDialog(
                    context = context,
                    title = "Manage built-in engines",
                    content = mgrWrap,
                    positiveText = "Done",
                    accentColor = accent
                )
            })
            engWrap.addView(actionsRow)

            // Saved custom search providers list (Edit / Delete)
            val customList = app.prefs.customSearchProviders
            if (customList.isNotEmpty()) {
                engWrap.addView(UiKit.spacer(context, 8))
                val customCard = UiKit.groupCard(context)
                customList.forEachIndexed { idx, cp ->
                    if (idx > 0) customCard.addView(UiKit.divider(context, 12))
                    val cRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(UiKit.dp(context, 12), UiKit.dp(context, 9), UiKit.dp(context, 10), UiKit.dp(context, 9))
                    }
                    val cInfo = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    cInfo.addView(UiKit.label(context, cp.displayName, 13f, UiKit.TEXT_PRIMARY, bold = true))
                    cInfo.addView(UiKit.label(context, cp.queryTemplate, 11f, UiKit.TEXT_SECONDARY).apply {
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    cRow.addView(cInfo)
                    cRow.addView(UiKit.pillButton(context, "Edit", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                        SearchEngineDialogs.showCustomProviderEditor(context, app, existing = cp) {
                            onThemeOrLayoutChanged()
                            refresh()
                        }
                    })
                    cRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
                    cRow.addView(UiKit.pillButton(context, "Delete", UiKit.BG_CARD, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                        app.prefs.deleteCustomSearchProvider(cp.id)
                        onThemeOrLayoutChanged()
                        refresh()
                        SlideNotice.show(context, "Deleted ${cp.displayName}", "trash")
                    })
                    customCard.addView(cRow)
                }
                engWrap.addView(customCard)
            }
            addRemovableSetting(body, "design.search_engine", engWrap, refresh)
        }

        // Extensions
        if (showSec("extensions")) {
            val extHeader = UiKit.sectionHeader(context, "Extensions")
            extensionsAnchorView = extHeader
            body.addView(extHeader)
            val extWrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            extWrap.addView(UiKit.toggleRow(context, "Enable Firefox add-ons", "Install Firefox-compatible .xpi extensions", app.prefs.extensionsUnlocked, accent) { enabledNow ->
                app.prefs.extensionsUnlocked = enabledNow
                if (!enabledNow) {
                    val ctrl = app.geckoRuntime.webExtensionController
                    val seen = linkedMapOf<String, WebExtension>()
                    app.installedExtensionsCache.values.forEach { seen[it.id.lowercase()] = it }
                    ctrl.list().accept(
                        { installedList ->
                            installedList?.forEach { seen[it.id.lowercase()] = it }
                            seen.values.forEach { ext ->
                                try {
                                    ctrl.disable(ext, WebExtensionController.EnableSource.USER).accept(
                                        { updated ->
                                            if (updated != null) app.installedExtensionsCache[updated.id.lowercase()] = updated
                                        },
                                        { }
                                    )
                                } catch (_: Exception) {}
                            }
                        },
                        {
                            seen.values.forEach { ext ->
                                try {
                                    ctrl.disable(ext, WebExtensionController.EnableSource.USER)
                                } catch (_: Exception) {}
                            }
                        }
                    )
                    refresh()
                    SlideNotice.show(context, "Turned off all extensions", "extensions")
                } else {
                    refresh()
                    SlideNotice.show(context, "Firefox add-ons enabled", "extensions")
                }
            })

            if (app.prefs.extensionsUnlocked) {
                extWrap.addView(UiKit.spacer(context, 8))
                val extContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                extWrap.addView(extContainer)

                var lastRenderedSig = ""
                fun mergedCachedExtensions(fresh: List<WebExtension>? = null): List<WebExtension> {
                    val map = linkedMapOf<String, WebExtension>()
                    app.installedExtensionsCache.values.forEach { map[it.id.lowercase()] = it }
                    fresh?.forEach { ext ->
                        app.installedExtensionsCache[ext.id.lowercase()] = ext
                        map[ext.id.lowercase()] = ext
                    }
                    return map.values.toList()
                }

                fun sigOf(list: List<WebExtension>): String {
                    return list.sortedBy { it.id.lowercase() }
                        .joinToString("|") { "${it.id.lowercase()}:${it.metaData.enabled}" } +
                        "#${installingExtIds.sorted().joinToString(",")}"
                }

                lateinit var reloadExtensionsUi: (forceImmediate: Boolean) -> Unit
                reloadExtensionsUi = { forceImmediate ->
                    val cached = mergedCachedExtensions()
                    val cachedSig = sigOf(cached)
                    if (forceImmediate || extContainer.childCount == 0 || cachedSig != lastRenderedSig) {
                        lastRenderedSig = cachedSig
                        extensionSettingsUi.render(extContainer, cached, accent) { reloadExtensionsUi(true) }
                    }
                    app.geckoRuntime.webExtensionController.list().accept(
                        { installedList ->
                            val merged = mergedCachedExtensions(installedList)
                            val nextSig = sigOf(merged)
                            extContainer.post {
                                if (!extContainer.isAttachedToWindow) return@post
                                if (nextSig != lastRenderedSig) {
                                    lastRenderedSig = nextSig
                                    extensionSettingsUi.render(extContainer, merged, accent) { reloadExtensionsUi(true) }
                                }
                                if (pendingScrollToExtensions) {
                                    pendingScrollToExtensions = false
                                    bodyScroll.post {
                                        extensionsAnchorView?.let { anchor ->
                                            bodyScroll.smoothScrollTo(0, anchor.top)
                                        }
                                    }
                                }
                            }
                        },
                        { }
                    )
                }
                reloadExtensionsUi(true)
            }
            addRemovableSetting(body, "design.extensions", extWrap, refresh)
        }
    }

    // ==================== 2. UI PROFILES ====================
    private fun renderProfiles(body: LinearLayout, accent: Int, refresh: () -> Unit) {
        val soft = app.prefs.accent.softHex
        val profiles = app.prefs.getUiProfiles()
        val activeId = app.prefs.getActiveUiProfileId()

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiKit.dp(context, 4), 0, UiKit.dp(context, 8))
        }
        val hdrCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        hdrCol.addView(UiKit.label(context, "UI Profiles (${profiles.size})", 14.5f, UiKit.TEXT_PRIMARY, bold = true))
        if (UiKit.showDescriptions) {
            hdrCol.addView(UiKit.label(context, "Each profile saves theme, toolbar, home layout, motion & hidden settings.", 11f, UiKit.TEXT_SECONDARY))
        }
        topRow.addView(hdrCol)
        topRow.addView(UiKit.pillButton(context, "New profile", accent, UiKit.ON_ACCENT) {
            showCreateProfilePrompt(refresh)
        })
        body.addView(topRow)

        profiles.forEach { prof ->
            val isActive = prof.id == activeId
            val profAccent = AccentOption.fromId(prof.accentId).hex
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedBg(
                    context,
                    if (isActive) soft else UiKit.BG_CARD,
                    14,
                    if (isActive) accent else UiKit.BORDER_LIGHT,
                    if (isActive) 2 else 1
                )
                setPadding(UiKit.dp(context, 13), UiKit.dp(context, 11), UiKit.dp(context, 13), UiKit.dp(context, 11))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = UiKit.dp(context, 8)
                }
                setOnClickListener {
                    if (!isActive) {
                        AnimKit.animateTap(this) {
                            app.prefs.switchToUiProfile(prof.id)
                            app.applyRuntimePrivacySettings()
                            onThemeOrLayoutChanged()
                            refresh()
                            SlideNotice.show(context, "Switched to ${prof.name} profile", "profile")
                        }
                    }
                }
            }

            val head = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(View(context).apply {
                background = UiKit.roundedBg(context, profAccent, 7)
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 14), UiKit.dp(context, 14)).apply {
                    marginEnd = UiKit.dp(context, 9)
                }
            })
            val nameCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            nameCol.addView(UiKit.label(context, prof.name, 14f, UiKit.TEXT_PRIMARY, bold = true))
            val themeLbl = ThemeMode.fromId(prof.themeModeId).label
            val densityLbl = UiDensity.fromId(prof.uiDensityId).label
            val blurLbl = if (prof.motionBlurEnabled) "Blur on" else "Blur off"
            nameCol.addView(UiKit.label(context, "$themeLbl  •  $densityLbl  •  $blurLbl", 11f, UiKit.TEXT_SECONDARY))
            head.addView(nameCol)

            if (isActive) {
                head.addView(UiKit.label(context, "Active", 10.5f, accent, bold = true).apply {
                    background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 8, accent, 1)
                    setPadding(UiKit.dp(context, 8), UiKit.dp(context, 3), UiKit.dp(context, 8), UiKit.dp(context, 3))
                })
            } else {
                head.addView(UiKit.pillButton(context, "Apply", soft, accent) {
                    app.prefs.switchToUiProfile(prof.id)
                    app.applyRuntimePrivacySettings()
                    onThemeOrLayoutChanged()
                    refresh()
                    SlideNotice.show(context, "Switched to ${prof.name} profile", "profile")
                })
            }
            card.addView(head)
            card.addView(UiKit.spacer(context, 8))

            val actionsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            actionsRow.addView(UiKit.pillButton(context, "Rename", UiKit.BG_SURFACE, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                showRenameProfilePrompt(prof, refresh)
            })
            actionsRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            actionsRow.addView(UiKit.pillButton(context, "Duplicate", UiKit.BG_SURFACE, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                val prevId = app.prefs.getActiveUiProfileId()
                app.prefs.switchToUiProfile(prof.id)
                app.prefs.createUiProfile("${prof.name} Copy", cloneCurrent = true)
                app.prefs.switchToUiProfile(prevId)
                refresh()
                SlideNotice.show(context, "Duplicated ${prof.name}", "profile")
            })
            if (profiles.size > 1) {
                actionsRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
                actionsRow.addView(UiKit.pillButton(context, "Delete", UiKit.DANGER_FAINT, UiKit.COLOR_DANGER) {
                    app.prefs.deleteUiProfile(prof.id)
                    onThemeOrLayoutChanged()
                    refresh()
                    SlideNotice.show(context, "Deleted ${prof.name}", "trash")
                })
            }
            card.addView(actionsRow)
            body.addView(card)
        }
    }

    private fun showCreateProfilePrompt(refresh: () -> Unit) {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val nameEt = UiKit.styledEditText(context, "Profile name (e.g. Night Work)")
        box.addView(nameEt)
        UiKit.showModalDialog(
            context = context,
            title = "Create UI profile",
            content = box,
            positiveText = "Clone current",
            neutralText = "Blank profile",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val created = app.prefs.createUiProfile(nameEt.text.toString().trim(), cloneCurrent = true)
                app.prefs.switchToUiProfile(created.id)
                onThemeOrLayoutChanged()
                refresh()
                SlideNotice.show(context, "Created ${created.name}", "profile")
            },
            onNeutral = {
                val created = app.prefs.createUiProfile(nameEt.text.toString().trim(), cloneCurrent = false)
                app.prefs.switchToUiProfile(created.id)
                onThemeOrLayoutChanged()
                refresh()
                SlideNotice.show(context, "Created ${created.name}", "profile")
            }
        )
    }

    private fun showRenameProfilePrompt(prof: UiProfile, refresh: () -> Unit) {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val nameEt = UiKit.styledEditText(context, "Profile name", prof.name)
        box.addView(nameEt)
        UiKit.showModalDialog(
            context = context,
            title = "Rename profile",
            content = box,
            positiveText = "Save",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val n = nameEt.text.toString().trim()
                if (n.isNotEmpty()) {
                    app.prefs.renameUiProfile(prof.id, n)
                    refresh()
                    SlideNotice.show(context, "Renamed to $n", "check")
                }
            }
        )
    }

    // ==================== 5. REMOVED SETTINGS ====================
    private fun renderRemoved(body: LinearLayout, accent: Int, refresh: () -> Unit) {
        val soft = app.prefs.accent.softHex
        val removedKeys = app.prefs.getRemovedSettings()

        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiKit.dp(context, 4), 0, UiKit.dp(context, 10))
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(UiKit.label(context, "Removed settings (${removedKeys.size})", 14.5f, UiKit.TEXT_PRIMARY, bold = true))
        col.addView(UiKit.label(context, "Restore any hidden setting back to its original section.", 11f, UiKit.TEXT_SECONDARY))
        hdr.addView(col)
        if (removedKeys.isNotEmpty()) {
            hdr.addView(UiKit.pillButton(context, "Restore all", soft, accent) {
                app.prefs.restoreAllSettings()
                app.prefs.syncCurrentToActiveProfile()
                refresh()
                SlideNotice.show(context, "All settings restored", "restore")
            })
        }
        body.addView(hdr)

        if (removedKeys.isEmpty()) {
            val emptyCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 14, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 18), UiKit.dp(context, 24), UiKit.dp(context, 18), UiKit.dp(context, 24))
            }
            emptyCard.addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("eye_off", UiKit.TEXT_MUTED))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
            })
            emptyCard.addView(UiKit.spacer(context, 8))
            emptyCard.addView(UiKit.label(context, "No removed settings", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
            emptyCard.addView(UiKit.label(context, "Long-press any setting or tap the eye icon in the header to remove options you never use.", 11.5f, UiKit.TEXT_SECONDARY).apply {
                gravity = Gravity.CENTER
                setPadding(0, UiKit.dp(context, 4), 0, 0)
            })
            body.addView(emptyCard)
            return
        }

        val group = UiKit.groupCard(context)
        val matched = SETTING_REGISTRY.filter { removedKeys.contains(it.key) }
        matched.forEachIndexed { idx, meta ->
            if (idx > 0) group.addView(UiKit.divider(context, 12))
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val info = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 8)
                }
            }
            info.addView(UiKit.label(context, meta.title, 13.5f, UiKit.TEXT_PRIMARY, bold = true))
            info.addView(UiKit.label(context, "From ${meta.section} · Adjustable here", 11f, UiKit.TEXT_MUTED))
            row.addView(info)
            row.addView(UiKit.pillButton(context, "Restore", soft, accent) {
                app.prefs.restoreSetting(meta.key)
                app.prefs.syncCurrentToActiveProfile()
                refresh()
                SlideNotice.show(context, "Restored ${meta.title}", "restore")
            })
            card.addView(row)

            // Inline live adjustment even while the setting remains in Removed
            buildRemovedInlineControl(meta.key, accent, soft, refresh)?.let { ctrl ->
                card.addView(UiKit.spacer(context, 6))
                card.addView(ctrl)
            }
            group.addView(card)
        }
        body.addView(group)
    }

    private fun findMatchingExtension(item: AddonCatalogItem, installedList: List<WebExtension>): WebExtension? {
        installedList.firstOrNull { it.id.equals(item.id, ignoreCase = true) }?.let { return it }
        installedList.firstOrNull { ext ->
            val n = ext.metaData.name?.lowercase() ?: ""
            n.contains(item.matchKeyword) || ext.id.lowercase().contains(item.matchKeyword)
        }?.let { return it }
        return app.installedExtensionsCache[item.id.lowercase()]
    }

    private fun renderExtensionsList(
        container: LinearLayout,
        installedList: List<WebExtension>,
        accent: Int,
        reloadExtensions: () -> Unit
    ) {
        container.removeAllViews()
        val soft = app.prefs.accent.softHex
        val group = UiKit.groupCard(context)

        extensionCatalog.forEachIndexed { idx, item ->
            if (idx > 0) group.addView(UiKit.divider(context, 12))
            val installed = findMatchingExtension(item, installedList)
            val enabled = installed?.metaData?.enabled == true

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
            }
            val info = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 8)
                }
            }
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(UiKit.label(context, item.name, 13f, UiKit.TEXT_PRIMARY, bold = true))
            if (installed != null) {
                titleRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
                titleRow.addView(UiKit.label(
                    context,
                    if (enabled) "Active" else "Off",
                    10f,
                    if (enabled) UiKit.COLOR_SUCCESS else UiKit.TEXT_MUTED,
                    bold = true
                ).apply {
                    background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 6, UiKit.BORDER_LIGHT)
                    setPadding(UiKit.dp(context, 6), UiKit.dp(context, 1), UiKit.dp(context, 6), UiKit.dp(context, 1))
                })
            }
            info.addView(titleRow)
            if (UiKit.showDescriptions) {
                info.addView(UiKit.label(context, item.desc, 11.5f, UiKit.TEXT_SECONDARY))
            }
            card.addView(info)

            if (installed == null) {
                val isInstalling = installingExtIds.contains(item.id.lowercase())
                val btn = UiKit.pillButton(context, if (isInstalling) "Installing..." else "Install", soft, accent) {}
                btn.isEnabled = !isInstalling
                btn.setOnClickListener {
                    AnimKit.animateSelectionPop(btn)
                    val keyId = item.id.lowercase()
                    if (installingExtIds.contains(keyId)) return@setOnClickListener
                    installingExtIds.add(keyId)
                    btn.isEnabled = false
                    btn.text = "Installing..."
                    SlideNotice.show(context, "Installing ${item.name}...", "extensions")
                    app.geckoRuntime.webExtensionController.install(item.xpiUrl).accept(
                        { ext ->
                            if (ext != null) {
                                app.installedExtensionsCache[keyId] = ext
                                app.installedExtensionsCache[ext.id.lowercase()] = ext
                                app.geckoRuntime.webExtensionController.setAllowedInPrivateBrowsing(ext, true)
                                app.geckoRuntime.webExtensionController.enable(ext, WebExtensionController.EnableSource.USER)
                                    .accept(
                                        { enabledExt ->
                                            val finalExt = enabledExt ?: ext
                                            app.installedExtensionsCache[keyId] = finalExt
                                            app.installedExtensionsCache[finalExt.id.lowercase()] = finalExt
                                            installingExtIds.remove(keyId)
                                            container.post {
                                                SlideNotice.show(context, "${item.name} installed", "check")
                                                reloadExtensions()
                                            }
                                        },
                                        {
                                            installingExtIds.remove(keyId)
                                            container.post {
                                                SlideNotice.show(context, "${item.name} installed", "check")
                                                reloadExtensions()
                                            }
                                        }
                                    )
                            } else {
                                installingExtIds.remove(keyId)
                                container.post { reloadExtensions() }
                            }
                        },
                        { err ->
                            installingExtIds.remove(keyId)
                            container.post {
                                btn.isEnabled = true
                                btn.text = "Install"
                                SlideNotice.show(context, "Install failed: ${err?.message ?: "network error"}", "close", UiKit.COLOR_DANGER)
                            }
                        }
                    )
                }
                card.addView(btn)
            } else {
                card.addView(UiKit.pillButton(
                    context,
                    if (enabled) "Disable" else "Enable",
                    if (enabled) UiKit.DANGER_SOFT else soft,
                    if (enabled) UiKit.COLOR_DANGER else accent
                ) {
                    val ctrl = app.geckoRuntime.webExtensionController
                    val res = if (enabled) {
                        ctrl.disable(installed, WebExtensionController.EnableSource.USER)
                    } else {
                        ctrl.enable(installed, WebExtensionController.EnableSource.USER)
                    }
                    res.accept(
                        { updated ->
                            if (updated != null) {
                                app.installedExtensionsCache[item.id.lowercase()] = updated
                                app.installedExtensionsCache[updated.id.lowercase()] = updated
                            }
                            container.post {
                                SlideNotice.show(context, "${item.name} ${if (enabled) "disabled" else "enabled"}", "extensions")
                                reloadExtensions()
                            }
                        },
                        { container.post { reloadExtensions() } }
                    )
                })
            }
            group.addView(card)
        }
        container.addView(group)
        container.addView(UiKit.spacer(context, 8))

        val xpiInput = UiKit.styledEditText(context, "Custom .xpi URL (https://...)")
        container.addView(xpiInput)
        container.addView(UiKit.spacer(context, 6))
        container.addView(UiKit.pillButton(context, "Install from URL", soft, accent) {
            val u = xpiInput.text.toString().trim()
            if (u.startsWith("https://")) {
                SlideNotice.show(context, "Installing extension...", "extensions")
                app.geckoRuntime.webExtensionController.install(u).accept(
                    { ext ->
                        if (ext != null) app.installedExtensionsCache[ext.id.lowercase()] = ext
                        container.post {
                            SlideNotice.show(context, "Extension installed", "check")
                            reloadExtensions()
                        }
                    },
                    { e -> container.post { SlideNotice.show(context, "Failed: ${e?.message}", "close", UiKit.COLOR_DANGER) } }
                )
            } else {
                SlideNotice.show(context, "Enter a valid https:// .xpi URL", "close", UiKit.COLOR_WARN)
            }
        })
    }

    private fun switchAppIcon(chosen: AppIconOption) {
        app.prefs.appIcon = chosen
        app.scheduleAppIconSwitch(chosen)
        SlideNotice.show(context, "App icon: ${chosen.label} (updates when you exit)", "check")
    }

    // ==================== 3. LIBRARY ====================
    private fun renderLibrary(
        body: LinearLayout,
        accent: Int,
        refresh: () -> Unit,
        allowedTabs: List<Pair<String, String>> = listOf(
            "passwords" to "Passwords",
            "downloads" to "Downloads",
            "bookmarks" to "Bookmarks",
            "history" to "History"
        )
    ) {
        val soft = app.prefs.accent.softHex
        if (allowedTabs.isNotEmpty()) {
            val subBar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            allowedTabs.forEachIndexed { idx, (key, label) ->
                val sel = librarySubTab == key
                subBar.addView(UiKit.pillButton(
                    context, label,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    librarySubTab = key
                    refresh()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < allowedTabs.lastIndex) marginEnd = UiKit.dp(context, 6)
                    }
                })
            }
            body.addView(subBar)
            body.addView(UiKit.spacer(context, 10))
        }

        when (librarySubTab) {
            "passwords" -> {
                renderPasswordsSubTab(body, accent, soft, refresh)
            }
            "downloads" -> {
                val downloads = app.prefs.getDownloads()
                val hdr = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                hdr.addView(UiKit.label(context, "Downloads (${downloads.size})", 13f, UiKit.TEXT_PRIMARY, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                hdr.addView(UiKit.pillButton(context, "Open folder", soft, accent) {
                    try {
                        context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
                    } catch (_: Exception) {
                        SlideNotice.show(context, "Saved in Android Downloads folder", "download")
                    }
                })
                if (downloads.isNotEmpty()) {
                    hdr.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
                    hdr.addView(UiKit.pillButton(context, "Clear", UiKit.BG_CARD, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                        val msg = UiKit.label(context, "Clear Botova's download history list? Downloaded files on your device will not be deleted.", 13f, UiKit.TEXT_SECONDARY)
                        UiKit.showModalDialog(
                            context = context,
                            title = "Clear download list?",
                            content = msg,
                            positiveText = "Clear",
                            negativeText = "Cancel",
                            accentColor = UiKit.COLOR_DANGER,
                            onPositive = {
                                app.prefs.clearDownloads()
                                refresh()
                                SlideNotice.show(context, "Download list cleared", "trash")
                            }
                        )
                    })
                }
                body.addView(hdr)
                body.addView(UiKit.spacer(context, 8))
                if (downloads.isEmpty()) {
                    body.addView(UiKit.label(context, "No downloads yet.", 12f, UiKit.TEXT_MUTED))
                } else {
                    val group = UiKit.groupCard(context)
                    downloads.forEachIndexed { i, dl ->
                        if (i > 0) group.addView(UiKit.divider(context, 12))
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 9), UiKit.sdp(context, 12), UiKit.sdp(context, 9))
                            setOnClickListener {
                                AnimKit.animateTap(this) {
                                    try { context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } catch (_: Exception) {}
                                }
                            }
                        }
                        row.addView(UiKit.label(context, dl.fileName, 13f, UiKit.TEXT_PRIMARY, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                        row.addView(UiKit.label(context, dl.url, 11f, UiKit.TEXT_SECONDARY).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
                        group.addView(row)
                    }
                    body.addView(group)
                }
            }
            "bookmarks" -> {
                val bookmarks = app.prefs.getBookmarks()
                body.addView(UiKit.label(context, "Bookmarks (${bookmarks.size})", 13f, UiKit.TEXT_PRIMARY, bold = true))
                body.addView(UiKit.spacer(context, 8))
                if (bookmarks.isEmpty()) {
                    body.addView(UiKit.label(context, "No bookmarks saved yet.", 12f, UiKit.TEXT_MUTED))
                } else {
                    val group = UiKit.groupCard(context)
                    bookmarks.forEachIndexed { i, bm ->
                        if (i > 0) group.addView(UiKit.divider(context, 12))
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 9), UiKit.sdp(context, 8), UiKit.sdp(context, 9))
                            setOnClickListener {
                                AnimKit.animateTap(this) {
                                    if (!app.prefs.settingsFloatingMode) dismiss()
                                    onOpenUrl(bm.url)
                                }
                            }
                        }
                        val col = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        col.addView(UiKit.label(context, bm.title, 13f, UiKit.TEXT_PRIMARY, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                        col.addView(UiKit.label(context, bm.url, 11f, UiKit.TEXT_SECONDARY).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
                        val del = ImageView(context).apply {
                            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
                            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
                            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
                            setOnClickListener {
                                AnimKit.animateTap(this) {
                                    app.prefs.toggleBookmark(bm.title, bm.url)
                                    onThemeOrLayoutChanged()
                                    refresh()
                                    SlideNotice.show(context, "Bookmark removed", "bookmark")
                                }
                            }
                        }
                        row.addView(col)
                        row.addView(del)
                        group.addView(row)
                    }
                    body.addView(group)
                }
            }
            else -> {
                val history = app.prefs.getHistory()
                val hdr = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                hdr.addView(UiKit.label(context, "History (${history.size})", 13f, UiKit.TEXT_PRIMARY, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (history.isNotEmpty()) {
                    hdr.addView(UiKit.pillButton(context, "Clear", UiKit.BG_CARD, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                        val msg = UiKit.label(context, "Permanently remove all browsing history stored in Botova?", 13f, UiKit.TEXT_SECONDARY)
                        UiKit.showModalDialog(
                            context = context,
                            title = "Clear browsing history?",
                            content = msg,
                            positiveText = "Clear history",
                            negativeText = "Cancel",
                            accentColor = UiKit.COLOR_DANGER,
                            onPositive = {
                                app.prefs.clearHistory()
                                refresh()
                                SlideNotice.show(context, "History cleared", "trash")
                            }
                        )
                    })
                }
                body.addView(hdr)
                body.addView(UiKit.spacer(context, 8))
                if (history.isEmpty()) {
                    body.addView(UiKit.label(context, "No browsing history.", 12f, UiKit.TEXT_MUTED))
                } else {
                    val group = UiKit.groupCard(context)
                    history.take(40).forEachIndexed { i, h ->
                        if (i > 0) group.addView(UiKit.divider(context, 12))
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 8), UiKit.sdp(context, 12), UiKit.sdp(context, 8))
                            setOnClickListener {
                                AnimKit.animateTap(this) {
                                    if (!app.prefs.settingsFloatingMode) dismiss()
                                    onOpenUrl(h.url)
                                }
                            }
                        }
                        row.addView(UiKit.label(context, h.title, 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                        row.addView(UiKit.label(context, h.url, 11f, UiKit.TEXT_SECONDARY).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
                        group.addView(row)
                    }
                    body.addView(group)
                }
            }
        }
    }

    private fun showDohDialog(accent: Int, soft: Int, refresh: () -> Unit) {
        var selected = if (app.prefs.dohEnabled) DohPreset.fromId(app.prefs.dohPresetId) else DohPreset.OFF
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val choicesWrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val customEt = UiKit.styledEditText(context, "Custom DoH URL (https://...)", app.prefs.dohCustomUrl)
        val nextIdEt = UiKit.styledEditText(context, "NextDNS profile ID (optional)", app.prefs.nextDnsProfileId)
        val fallbackCheck = android.widget.CheckBox(context).apply {
            text = "Allow fallback to system DNS (less strict)"
            isChecked = app.prefs.dohFallbackToSystem
            setTextColor(UiKit.TEXT_PRIMARY)
            textSize = 12.5f
        }
        fun syncFieldVisibility() {
            customEt.visibility = if (selected == DohPreset.CUSTOM) View.VISIBLE else View.GONE
            nextIdEt.visibility = if (selected == DohPreset.NEXTDNS) View.VISIBLE else View.GONE
        }
        fun renderChoices() {
            choicesWrap.removeAllViews()
            DohPreset.values().forEach { preset ->
                val isSel = preset == selected
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedBg(
                        context,
                        if (isSel) soft else UiKit.BG_CARD,
                        10,
                        if (isSel) accent else UiKit.BORDER_SUBTLE,
                        1
                    )
                    setPadding(UiKit.dp(context, 11), UiKit.dp(context, 8), UiKit.dp(context, 11), UiKit.dp(context, 8))
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            selected = preset
                            renderChoices()
                            syncFieldVisibility()
                        }
                    }
                }
                row.addView(UiKit.label(context, "${if (isSel) "●" else "○"}  ${preset.label}", 13f, if (isSel) accent else UiKit.TEXT_PRIMARY, bold = isSel))
                if (preset.summary.isNotBlank()) {
                    row.addView(UiKit.label(context, preset.summary, 11f, UiKit.TEXT_SECONDARY))
                }
                choicesWrap.addView(row)
                choicesWrap.addView(UiKit.spacer(context, 5))
            }
        }
        renderChoices()
        syncFieldVisibility()
        box.addView(choicesWrap)
        box.addView(UiKit.spacer(context, 6))
        box.addView(customEt)
        box.addView(UiKit.spacer(context, 6))
        box.addView(nextIdEt)
        box.addView(UiKit.spacer(context, 6))
        box.addView(fallbackCheck)
        box.addView(UiKit.spacer(context, 4))
        box.addView(UiKit.label(context, "DoH preset endpoints are validated by libbotova_core.so. Changes apply to open tabs after reload.", 10.5f, UiKit.TEXT_MUTED))

        val scroll = ScrollView(context).apply { addView(box) }
        UiKit.showModalDialog(
            context = context,
            title = "Secure DNS (DNS-over-HTTPS)",
            content = scroll,
            positiveText = "Save",
            negativeText = "Cancel",
            accentColor = accent,
            onPositive = {
                val customUrl = customEt.text.toString().trim()
                val nextId = nextIdEt.text.toString().trim()
                when {
                    selected == DohPreset.CUSTOM && !NetworkPrivacyPolicy.isValidCustomUrl(customUrl) ->
                        SlideNotice.show(context, "Enter a valid https:// DoH endpoint", "close", UiKit.COLOR_WARN)
                    selected == DohPreset.NEXTDNS && nextId.isNotEmpty() && !Regex("^[A-Za-z0-9-]{1,32}$").matches(nextId) ->
                        SlideNotice.show(context, "NextDNS profile ID must be letters, numbers, or dashes", "close", UiKit.COLOR_WARN)
                    else -> {
                        app.prefs.dohCustomUrl = customUrl
                        app.prefs.nextDnsProfileId = nextId
                        app.prefs.dohFallbackToSystem = fallbackCheck.isChecked
                        app.prefs.dohEnabled = selected != DohPreset.OFF
                        app.prefs.dohPresetId = if (selected == DohPreset.OFF) app.prefs.dohPresetId else selected.id
                        app.applyRuntimePrivacySettings()
                        refresh()
                        val label = if (selected == DohPreset.OFF) "Off" else selected.label
                        SlideNotice.show(context, "Secure DNS: $label", "lock")
                    }
                }
            }
        )
    }

    // ==================== 4. BLOCKLISTS ====================
    private fun renderBlocklists(body: LinearLayout, accent: Int, refresh: () -> Unit) {
        val st = app.adBlockSync.getStatus()
        val ram = app.tabManager.getRamSnapshot()
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val lastStr = if (st.lastSyncMs > 0) fmt.format(Date(st.lastSyncMs)) else "Not synced yet"

        val statusCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 13, accent)
            setPadding(UiKit.sdp(context, 13), UiKit.sdp(context, 11), UiKit.sdp(context, 13), UiKit.sdp(context, 11))
        }
        statusCard.addView(UiKit.label(context, "Active blocklists", 14f, UiKit.TEXT_PRIMARY, bold = true))
        statusCard.addView(UiKit.label(context, "${st.domainCount} rules active  |  Updated $lastStr", 12f, accent, bold = true))
        if (UiKit.showDescriptions) {
            statusCard.addView(UiKit.label(context, "${st.summary}. Syncs EasyList, EasyPrivacy, OISD and other lists once a day, or tap Sync now.", 11.5f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, UiKit.dp(context, 3), 0, 0)
            })
        }
        body.addView(statusCard)

        val repoGroup = UiKit.groupCard(context)
        addRemovableGroupRow(repoGroup, "blocklists.easylist",
            UiKit.toggleRow(context, "EasyList", "Community ad-blocking rules (ABP syntax)", app.prefs.repoEasyListEnabled, accent, grouped = true) {
                app.prefs.repoEasyListEnabled = it
                app.adBlockSync.syncIfDue(force = true)
                SlideNotice.show(context, "EasyList ${if (it) "enabled" else "disabled"}", "shield")
            }, refresh
        )
        addRemovableGroupRow(repoGroup, "blocklists.easyprivacy",
            UiKit.toggleRow(context, "EasyPrivacy", "Community tracking and analytics rules", app.prefs.repoEasyPrivacyEnabled, accent, grouped = true) {
                app.prefs.repoEasyPrivacyEnabled = it
                app.adBlockSync.syncIfDue(force = true)
                SlideNotice.show(context, "EasyPrivacy ${if (it) "enabled" else "disabled"}", "shield")
            }, refresh
        )
        addRemovableGroupRow(repoGroup, "blocklists.oisd",
            UiKit.toggleRow(context, "OISD Big", "Large multi-purpose ad, tracker, and malware list", app.prefs.repoOisdEnabled, accent, grouped = true) {
                app.prefs.repoOisdEnabled = it
                app.adBlockSync.syncIfDue(force = true)
                SlideNotice.show(context, "OISD list ${if (it) "enabled" else "disabled"}", "shield")
            }, refresh
        )
        addRemovableGroupRow(repoGroup, "blocklists.adaway",
            UiKit.toggleRow(context, "AdAway hosts", "Core ad server blocklist", app.prefs.repoAdAwayEnabled, accent, grouped = true) {
                app.prefs.repoAdAwayEnabled = it
                app.adBlockSync.syncIfDue(force = true)
                SlideNotice.show(context, "AdAway list ${if (it) "enabled" else "disabled"}", "shield")
            }, refresh
        )
        addRemovableGroupRow(repoGroup, "blocklists.anudeep",
            UiKit.toggleRow(context, "AnudeepND servers", "Extended tracker and ad hosts", app.prefs.repoAnudeepEnabled, accent, grouped = true) {
                app.prefs.repoAnudeepEnabled = it
                app.adBlockSync.syncIfDue(force = true)
                SlideNotice.show(context, "AnudeepND list ${if (it) "enabled" else "disabled"}", "shield")
            }, refresh
        )
        addRemovableGroupRow(repoGroup, "blocklists.stevenblack",
            UiKit.toggleRow(context, "StevenBlack unified", "Strict ad and malware hosts", app.prefs.repoStevenBlackEnabled, accent, grouped = true) {
                app.prefs.repoStevenBlackEnabled = it
                app.adBlockSync.syncIfDue(force = true)
                SlideNotice.show(context, "StevenBlack list ${if (it) "enabled" else "disabled"}", "shield")
            }, refresh
        )
        if (repoGroup.childCount > 0) {
            body.addView(UiKit.sectionHeader(context, "Lists"))
            body.addView(repoGroup)
        }

        var customInput: android.widget.EditText? = null
        if (true) {
            body.addView(UiKit.sectionHeader(context, "Custom List URL"))
            customInput = UiKit.styledEditText(context, "https://raw.githubusercontent.com/...", app.prefs.customRepoUrl)
            addRemovableSetting(body, "blocklists.custom_url", customInput, refresh)
        }
        body.addView(UiKit.spacer(context, 10))

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(UiKit.pillButton(context, "Sync now", accent, UiKit.ON_ACCENT) {
            customInput?.let { app.prefs.customRepoUrl = it.text.toString().trim() }
            app.adBlockSync.syncIfDue(force = true)
            SlideNotice.show(context, "Syncing blocklists...", "reload")
            body.postDelayed({ refresh() }, 1800)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 8), 1) })

        val freeMemBtn = UiKit.pillButton(context, "Free memory (${ram.jvmUsedMb + ram.nativeUsedMb} MB)", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_SUBTLE) {}
        freeMemBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        freeMemBtn.setOnClickListener {
            AnimKit.animateTap(freeMemBtn) {
                freeMemBtn.isEnabled = false
                freeMemBtn.text = "Clearing..."
                app.tabManager.trimMemory { _, finalMb ->
                    freeMemBtn.isEnabled = true
                    freeMemBtn.text = "Free memory ($finalMb MB)"
                    SlideNotice.show(context, "Memory cleared ($finalMb MB)", "check")
                }
            }
        }
        btnRow.addView(freeMemBtn)
        body.addView(btnRow)
    }

    private fun renderPasswordsSubTab(body: LinearLayout, accent: Int, soft: Int, refresh: () -> Unit) {
        if (!app.passwordManager.isAccessAllowed()) {
            val lockCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 16, UiKit.BORDER_SUBTLE, 1)
                setPadding(UiKit.dp(context, 18), UiKit.dp(context, 22), UiKit.dp(context, 18), UiKit.dp(context, 20))
            }
            lockCard.addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("lock", accent))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32))
            })
            lockCard.addView(UiKit.spacer(context, 10))
            lockCard.addView(UiKit.label(context, "Vault locked", 15.5f, UiKit.TEXT_PRIMARY, bold = true))
            lockCard.addView(UiKit.label(context, "Enter your Master Key to view or manage encrypted passwords.", 12f, UiKit.TEXT_SECONDARY).apply {
                gravity = Gravity.CENTER
                setPadding(0, UiKit.dp(context, 4), 0, UiKit.dp(context, 12))
            })
            val keyEt = UiKit.styledEditText(context, "Enter Master Key").apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            lockCard.addView(keyEt)
            lockCard.addView(UiKit.spacer(context, 10))
            lockCard.addView(UiKit.pillButton(context, "Unlock vault", accent, UiKit.ON_ACCENT) {
                val entered = keyEt.text.toString()
                if (app.passwordManager.unlockVault(entered)) {
                    refresh()
                    SlideNotice.show(context, "Vault unlocked", "check")
                } else {
                    SlideNotice.show(context, "Incorrect Master Key", "close", UiKit.COLOR_DANGER)
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            body.addView(lockCard)
            return
        }

        if (app.passwordManager.vaultHealth == VaultHealth.CORRUPTED_OR_KEY_INVALIDATED) {
            val warnCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 14, UiKit.COLOR_DANGER, 1)
                setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12))
            }
            warnCard.addView(UiKit.label(context, "Vault could not be decrypted", 13.5f, UiKit.COLOR_DANGER, bold = true))
            warnCard.addView(UiKit.label(context, "Your encrypted vault file was preserved (backed up) and was not overwritten. Reset only if the Android keystore key was invalidated.", 11.5f, UiKit.TEXT_SECONDARY))
            warnCard.addView(UiKit.spacer(context, 8))
            warnCard.addView(UiKit.pillButton(context, "Reset corrupted vault", UiKit.COLOR_DANGER, 0xFFFFFFFF.toInt()) {
                val msg = UiKit.label(context, "Create a fresh empty password vault? Your existing encrypted vault file remains backed up as .bak.", 13f, UiKit.TEXT_SECONDARY)
                UiKit.showModalDialog(
                    context = context,
                    title = "Reset corrupted vault?",
                    content = msg,
                    positiveText = "Reset vault",
                    negativeText = "Cancel",
                    accentColor = UiKit.COLOR_DANGER,
                    onPositive = {
                        app.passwordManager.resetCorruptedVault()
                        refresh()
                        SlideNotice.show(context, "Vault reset (backup kept)", "check")
                    }
                )
            })
            body.addView(warnCard)
            body.addView(UiKit.spacer(context, 10))
        }

        val allCount = app.passwordManager.count()
        val hdr = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hdrCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        hdrCol.addView(UiKit.label(context, "Passwords ($allCount)", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
        hdrCol.addView(UiKit.label(context, "Encrypted locally · AES-256-GCM", 10.5f, UiKit.COLOR_SUCCESS, bold = true))
        hdr.addView(hdrCol)
        if (app.passwordManager.hasMasterKey()) {
            hdr.addView(UiKit.pillButton(context, "Lock", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                app.passwordManager.lockVault()
                revealedPasswordIds.clear()
                refresh()
                SlideNotice.show(context, "Vault locked", "lock")
            })
            hdr.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 5), 1) })
            hdr.addView(UiKit.pillButton(context, "Master key", soft, accent) {
                showManageMasterKeyDialog(refresh)
            })
        } else {
            hdr.addView(UiKit.pillButton(context, "Set Master Key", soft, accent, accent) {
                showSetMasterKeyDialog(refresh)
            })
        }
        body.addView(hdr)
        body.addView(UiKit.spacer(context, 8))
        body.addView(UiKit.toggleRow(
            context,
            "Auto-detect & save passwords",
            "Off by default. When enabled, login fields are read to offer local encrypted saving.",
            app.prefs.passwordAutoSaveEnabled,
            accent
        ) { enabled ->
            app.prefs.passwordAutoSaveEnabled = enabled
            app.shieldBridge.pushConfig()
            SlideNotice.show(context, if (enabled) "Password detection enabled" else "Password detection off", "lock")
        })
        body.addView(UiKit.spacer(context, 8))

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actionRow.addView(UiKit.pillButton(context, "+ Add login", accent, UiKit.ON_ACCENT) {
            showAddPasswordDialog(refresh)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        actionRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        actionRow.addView(UiKit.pillButton(context, "Import .csv", soft, accent, accent) {
            onImportPasswordsCsv {
                refresh()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (allCount > 0) {
            actionRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            actionRow.addView(UiKit.pillButton(context, "Clear", UiKit.DANGER_FAINT, UiKit.COLOR_DANGER) {
                UiKit.showModalDialog(
                    context = context,
                    title = "Clear all passwords?",
                    content = UiKit.label(context, "This permanently deletes all $allCount encrypted logins from this device.", 12.5f, UiKit.TEXT_SECONDARY),
                    positiveText = "Delete all",
                    negativeText = "Cancel",
                    accentColor = UiKit.COLOR_DANGER,
                    onPositive = {
                        app.passwordManager.clearAll()
                        revealedPasswordIds.clear()
                        refresh()
                        SlideNotice.show(context, "Password vault cleared", "trash")
                    }
                )
            })
        }
        body.addView(actionRow)
        body.addView(UiKit.spacer(context, 8))

        val searchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val searchEt = UiKit.styledEditText(context, "Search sites or usernames...", passwordSearchQuery).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        searchRow.addView(searchEt)
        searchRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        searchRow.addView(UiKit.pillButton(context, "Find", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            passwordSearchQuery = searchEt.text.toString().trim()
            refresh()
        })
        body.addView(searchRow)
        body.addView(UiKit.spacer(context, 10))

        val creds = app.passwordManager.search(passwordSearchQuery)
        if (creds.isEmpty()) {
            val emptyMsg = if (allCount == 0) {
                "No saved passwords yet. Add one manually or import a .csv export from Chrome, Firefox, Edge, Brave, or Bitwarden."
            } else {
                "No passwords match \"$passwordSearchQuery\"."
            }
            body.addView(UiKit.label(context, emptyMsg, 12f, UiKit.TEXT_MUTED))
            return
        }

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val group = UiKit.groupCard(context)
        creds.forEachIndexed { idx, cred ->
            if (idx > 0) group.addView(UiKit.divider(context, 12))
            val isRevealed = revealedPasswordIds.contains(cred.id)
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
            }
            val top = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val info = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(UiKit.label(context, cred.siteName, 13.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (cred.url.isNotBlank()) {
                info.addView(UiKit.label(context, cred.host.ifBlank { cred.url }, 11f, UiKit.TEXT_MUTED).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                })
            }
            info.addView(UiKit.label(context, cred.username.ifBlank { "(no username)" }, 12f, UiKit.TEXT_SECONDARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, UiKit.dp(context, 2), 0, 0)
            })
            info.addView(UiKit.label(
                context,
                if (isRevealed) cred.password else "••••••••••••",
                12f,
                if (isRevealed) accent else UiKit.TEXT_MUTED,
                bold = isRevealed
            ).apply {
                setPadding(0, UiKit.dp(context, 2), 0, 0)
            })
            top.addView(info)

            val delBtn = ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", UiKit.COLOR_DANGER))
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        app.passwordManager.delete(cred.id)
                        revealedPasswordIds.remove(cred.id)
                        refresh()
                        SlideNotice.show(context, "Removed ${cred.siteName}", "trash")
                    }
                }
            }
            top.addView(delBtn)
            card.addView(top)
            card.addView(UiKit.spacer(context, 7))

            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            btnRow.addView(UiKit.pillButton(context, if (isRevealed) "Hide" else "Show", UiKit.BG_SURFACE, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                if (isRevealed) revealedPasswordIds.remove(cred.id) else revealedPasswordIds.add(cred.id)
                refresh()
            })
            btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            btnRow.addView(UiKit.pillButton(context, "Copy user", UiKit.BG_SURFACE, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                clipboard?.setPrimaryClip(ClipData.newPlainText("Username", cred.username))
                SlideNotice.show(context, "Username copied", "check")
            })
            btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            btnRow.addView(UiKit.pillButton(context, "Copy pass", soft, accent) {
                clipboard?.setPrimaryClip(ClipData.newPlainText("Password", cred.password))
                SlideNotice.show(context, "Password copied", "check")
            })
            if (cred.url.isNotBlank()) {
                btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
                btnRow.addView(UiKit.pillButton(context, "Open", UiKit.BG_SURFACE, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                    if (!app.prefs.settingsFloatingMode) dismiss()
                    onOpenUrl(cred.url)
                })
            }
            card.addView(btnRow)
            group.addView(card)
        }
        body.addView(group)
    }

    private fun showAddPasswordDialog(refresh: () -> Unit) {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val siteEt = UiKit.styledEditText(context, "Site name (e.g. GitHub)")
        val urlEt = UiKit.styledEditText(context, "URL (e.g. https://github.com)")
        val userEt = UiKit.styledEditText(context, "Username or email")
        val passEt = UiKit.styledEditText(context, "Password")
        box.addView(siteEt)
        box.addView(UiKit.spacer(context, 7))
        box.addView(urlEt)
        box.addView(UiKit.spacer(context, 7))
        box.addView(userEt)
        box.addView(UiKit.spacer(context, 7))
        box.addView(passEt)

        UiKit.showModalDialog(
            context = context,
            title = "Add encrypted login",
            content = box,
            positiveText = "Save",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val u = userEt.text.toString().trim()
                val p = passEt.text.toString()
                val url = urlEt.text.toString().trim()
                val name = siteEt.text.toString().trim()
                if (u.isNotEmpty() || p.isNotEmpty()) {
                    app.passwordManager.addOrUpdate(name, url, u, p)
                    refresh()
                    SlideNotice.show(context, "Password encrypted & saved", "check")
                } else {
                    SlideNotice.show(context, "Enter a username or password", "close", UiKit.COLOR_WARN)
                }
            }
        )
    }

    private fun buildRemovedInlineControl(key: String, accent: Int, soft: Int, refresh: () -> Unit): View? {
        return when (key) {
            "privacy.adblock", "privacy.ad_block" -> UiKit.toggleRow(context, "Block ads & trackers", "", app.prefs.adBlockEnabled, accent, grouped = true) {
                app.prefs.adBlockEnabled = it; app.shieldBridge.pushConfig(); onThemeOrLayoutChanged(); refresh()
            }
            "privacy.https", "privacy.https_only" -> UiKit.toggleRow(context, "Always use HTTPS", "", app.prefs.httpsOnly, accent, grouped = true) {
                app.prefs.httpsOnly = it; app.applyRuntimePrivacySettings(); onThemeOrLayoutChanged(); refresh()
            }
            "privacy.fingerprinting", "privacy.fingerprint" -> UiKit.toggleRow(context, "Fingerprint protection", "", app.prefs.fingerprintProtection, accent, grouped = true) {
                app.prefs.fingerprintProtection = it; app.applyRuntimePrivacySettings(); refresh()
            }
            "privacy.google_auth_isolation" -> UiKit.toggleRow(context, "Keep Google sign-in per site", "", app.prefs.isolateGoogleAuthToSite, accent, grouped = true) {
                app.prefs.isolateGoogleAuthToSite = it; refresh()
            }
            "privacy.sso", "privacy.google_sso" -> UiKit.toggleRow(context, "Hide Google One Tap prompts", "", app.prefs.blockGoogleSso, accent, grouped = true) {
                app.prefs.blockGoogleSso = it; app.shieldBridge.pushConfig(); refresh()
            }
            "privacy.tracking" -> UiKit.toggleRow(context, "Strip tracking parameters", "", app.prefs.stripTrackingParams, accent, grouped = true) {
                app.prefs.stripTrackingParams = it; refresh()
            }
            "privacy.nsfw" -> UiKit.toggleRow(context, "Adult-content filter", "Provider SafeSearch is applied where the search engine supports a documented URL setting", app.prefs.nsfwFilterEnabled, accent, grouped = true) {
                onNsfwChanged(it); refresh()
            }
            "privacy.js" -> UiKit.toggleRow(context, "JavaScript", "", app.prefs.jsEnabled, accent, grouped = true) {
                app.prefs.jsEnabled = it; app.applyRuntimePrivacySettings(); refresh()
            }
            "privacy.hibernate" -> UiKit.toggleRow(context, "Auto-hibernate background tabs", "", app.prefs.autoHibernateTabs, accent, grouped = true) {
                app.prefs.autoHibernateTabs = it; refresh()
            }
            "design.motion_blur" -> UiKit.toggleRow(context, "Motion blur", "", app.prefs.motionBlurEnabled || app.prefs.glassModeEnabled, accent, grouped = true) {
                val enabled = it || app.prefs.glassModeEnabled
                app.prefs.motionBlurEnabled = enabled; AnimKit.motionBlurEnabled = enabled; app.prefs.syncCurrentToActiveProfile(); UiKit.syncTheme(context, app.prefs); refresh()
            }
            "design.glass_mode" -> UiKit.toggleRow(context, "Glass mode", "Translucent browser surfaces with transient motion blur", app.prefs.glassModeEnabled, accent, grouped = true) {
                app.prefs.glassModeEnabled = it
                if (it) app.prefs.motionBlurEnabled = true
                app.prefs.syncCurrentToActiveProfile(); UiKit.syncTheme(context, app.prefs); onThemeOrLayoutChanged(); refresh()
            }
            "design.notifications" -> UiKit.toggleRow(context, "Show in-app notices", "", app.prefs.notificationsEnabled, accent, grouped = true) {
                app.prefs.notificationsEnabled = it; refresh()
            }
            "design.forced_dark" -> UiKit.toggleRow(context, "Force dark pages", "", app.prefs.forcedDark, accent, grouped = true) {
                app.prefs.forcedDark = it; onForceDarkChanged(); refresh()
            }
            "design.extensions" -> UiKit.toggleRow(context, "Enable Firefox add-ons", "", app.prefs.extensionsUnlocked, accent, grouped = true) {
                app.prefs.extensionsUnlocked = it; refresh()
            }
            "design.toolbar" -> UiKit.toggleRow(context, "Toolbar at bottom (off = top)", "", app.prefs.bottomOmnibar, accent, grouped = true) {
                app.prefs.bottomOmnibar = it; app.prefs.syncCurrentToActiveProfile(); onThemeOrLayoutChanged(); refresh()
            }
            else -> null
        }
    }

    private fun showSetMasterKeyDialog(refresh: () -> Unit) {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        box.addView(UiKit.label(context, "Create a private Master Key (at least ${PasswordManager.MIN_PASSPHRASE_LENGTH} characters). Only someone who knows this key can view your passwords.", 12f, UiKit.TEXT_SECONDARY))
        box.addView(UiKit.spacer(context, 10))
        val k1 = UiKit.styledEditText(context, "New Master Key").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val k2 = UiKit.styledEditText(context, "Confirm Master Key").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(k1)
        box.addView(UiKit.spacer(context, 8))
        box.addView(k2)

        UiKit.showModalDialog(
            context = context,
            title = "Set Master Key",
            content = box,
            positiveText = "Save key",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val a = k1.text.toString().trim()
                val b = k2.text.toString().trim()
                when {
                    a.length < PasswordManager.MIN_PASSPHRASE_LENGTH -> SlideNotice.show(context, "Key must be at least ${PasswordManager.MIN_PASSPHRASE_LENGTH} characters", "close", UiKit.COLOR_WARN)
                    a != b -> SlideNotice.show(context, "Keys do not match", "close", UiKit.COLOR_DANGER)
                    app.passwordManager.setMasterKey(a) -> {
                        refresh()
                        SlideNotice.show(context, "Master Key enabled", "lock")
                    }
                }
            }
        )
    }

    private fun showManageMasterKeyDialog(refresh: () -> Unit) {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        box.addView(UiKit.label(context, "Enter your current Master Key to change or remove vault lock.", 12f, UiKit.TEXT_SECONDARY))
        box.addView(UiKit.spacer(context, 10))
        val curEt = UiKit.styledEditText(context, "Current Master Key").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val newEt = UiKit.styledEditText(context, "New Master Key (leave blank to remove)").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(curEt)
        box.addView(UiKit.spacer(context, 8))
        box.addView(newEt)

        UiKit.showModalDialog(
            context = context,
            title = "Manage Master Key",
            content = box,
            positiveText = "Update",
            neutralText = "Remove lock",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val cur = curEt.text.toString().trim()
                val next = newEt.text.toString().trim()
                if (!app.passwordManager.verifyMasterKey(cur)) {
                    SlideNotice.show(context, "Current key is incorrect", "close", UiKit.COLOR_DANGER)
                } else if (next.length < PasswordManager.MIN_PASSPHRASE_LENGTH) {
                    SlideNotice.show(context, "New key must be at least ${PasswordManager.MIN_PASSPHRASE_LENGTH} characters", "close", UiKit.COLOR_WARN)
                } else {
                    app.passwordManager.setMasterKey(next)
                    refresh()
                    SlideNotice.show(context, "Master Key updated", "check")
                }
            },
            onNeutral = {
                val cur = curEt.text.toString().trim()
                if (app.passwordManager.removeMasterKey(cur)) {
                    refresh()
                    SlideNotice.show(context, "Master Key removed", "check")
                } else {
                    SlideNotice.show(context, "Current key is incorrect", "close", UiKit.COLOR_DANGER)
                }
            }
        )
    }
}
