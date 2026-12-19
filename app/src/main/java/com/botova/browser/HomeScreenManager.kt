package com.botova.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Fully customizable, brand-free Home Screen Canvas + Collapsible Right-Side Editing Sidebar:
 * - Zero Botova branding on the home screen.
 * - Uses HomeCanvasLayout (custom onLayout) to position widgets & shortcuts directly by (xFrac, yFrac)
 *   into actual layout bounds so animations (translationY) never clobber widget positions or clump at top.
 * - Edit Mode stays active while the right-side sidebar can be freely closed & reopened so users can
 *   see the entire home canvas while dragging, adding, or removing items, with automatic saving.
 */
object MediaWidgetVisibilityPolicy {
    fun shouldShow(widgetEnabled: Boolean, isMusicActive: Boolean, isEditing: Boolean): Boolean {
        if (!widgetEnabled) return false
        return isEditing || isMusicActive
    }
}

/**
 * Keeps Home widget and shortcut vertical coordinates anchored to the full non-IME
 * canvas height so opening the soft keyboard under adjustResize never compresses or
 * collides widgets. Resets cleanly when canvas width changes (e.g. orientation change).
 */
object HomeCanvasHeightPolicy {
    fun resolveLayoutHeight(
        currentWidth: Int,
        currentHeight: Int,
        lastWidth: Int,
        stableHeight: Int
    ): Int {
        if (currentWidth <= 0 || currentHeight <= 0) return stableHeight.coerceAtLeast(0)
        return if (lastWidth > 0 && currentWidth != lastWidth) {
            currentHeight
        } else {
            maxOf(stableHeight, currentHeight)
        }
    }
}

class HomeScreenManager(
    private val context: Context,
    private val app: BotovaApp,
    private val homeOverlay: FrameLayout,
    private val onNavigate: (String) -> Unit,
    private val onVoiceSearch: () -> Unit,
    private val onVisualSearch: () -> Unit,
    private val onPickSearchEngine: () -> Unit,
    private val onOpenSettings: (tabIndex: Int) -> Unit,
    private val onAddShortcutRequested: (onAdded: () -> Unit) -> Unit,
    private val onPrivateSearchToggled: () -> Unit = {}
) {
    /**
     * Custom FrameLayout that places tagged children directly at their saved (xFrac, yFrac)
     * layout coordinates during onLayout(), completely decoupling placement from translationX/Y
     * animations and eliminating top-clumping or layout race conditions.
     */
    private class HomeCanvasLayout(ctx: Context) : FrameLayout(ctx) {
        private var lastWidth: Int = 0
        var stableHeight: Int = 0
            private set

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            val resolvedH = HomeCanvasHeightPolicy.resolveLayoutHeight(
                currentWidth = w,
                currentHeight = h,
                lastWidth = lastWidth,
                stableHeight = stableHeight
            )
            if (w > 0 && h > 0) {
                lastWidth = w
                stableHeight = resolvedH
            }
            val effectiveSpec = if (resolvedH > h && resolvedH > 0) {
                MeasureSpec.makeMeasureSpec(resolvedH, MeasureSpec.EXACTLY)
            } else {
                heightMeasureSpec
            }
            super.onMeasure(widthMeasureSpec, effectiveSpec)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            val cw = right - left
            val ch = bottom - top
            if (cw <= 0 || ch <= 0) return

            val layoutH = HomeCanvasHeightPolicy.resolveLayoutHeight(
                currentWidth = cw,
                currentHeight = ch,
                lastWidth = lastWidth,
                stableHeight = stableHeight
            )
            lastWidth = cw
            stableHeight = layoutH

            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val pair = child.tag as? Pair<*, *> ?: continue
                val xf = pair.first as? Float ?: continue
                val yf = pair.second as? Float ?: continue
                val w = child.measuredWidth
                val h = child.measuredHeight
                if (w <= 0 || h <= 0) continue

                val maxX = (cw - w).coerceAtLeast(0)
                val maxY = (layoutH - h).coerceAtLeast(0)
                val l = (xf * cw - w * 0.5f).toInt().coerceIn(0, maxX)
                val t = (yf * layoutH - h * 0.5f).toInt().coerceIn(0, maxY)
                child.layout(l, t, l + w, t + h)
            }
        }
    }

    private val homeWallpaper: ImageView
    private val homeScrim: View
    private val homeCanvasScroll: ScrollView
    private val homeCanvas: HomeCanvasLayout
    private val editTopBarHost: FrameLayout
    private val sidebarHost: FrameLayout

    private var customWallpaperBitmap: Bitmap? = null
    private var customWallpaperLoadedTs: Long = -1L
    private var presetWallpaperBitmap: Bitmap? = null
    private var presetWallpaperLoadedRes: Int = 0
    private var hasCompletedInitialBuild: Boolean = false
    private val wallpaperExecutor = Executors.newSingleThreadExecutor()
    private var statBlockedTv: TextView? = null
    private var statRulesTv: TextView? = null
    private var statRamTv: TextView? = null
    private var clockTimeTv: TextView? = null
    private var clockDateTv: TextView? = null
    private var homeSearchInput: EditText? = null
    private var builtKey: String = ""
    private val mediaPollHandler = Handler(Looper.getMainLooper())
    private var lastObservedMusicActive: Boolean = false
    private var mediaWidgetCard: View? = null
    private var mediaPlayPauseIv: ImageView? = null
    private var mediaSourceTv: TextView? = null
    private var mediaTitleTv: TextView? = null

    private val mediaPollRunnable = object : Runnable {
        override fun run() {
            if (!homeOverlay.isAttachedToWindow || homeOverlay.visibility != View.VISIBLE) {
                return
            }
            if (app.prefs.homeMediaPlayerEnabled) {
                syncLiveMediaState()
                mediaPollHandler.postDelayed(this, 1200L)
            }
        }
    }

    private fun startMediaPolling() {
        mediaPollHandler.removeCallbacks(mediaPollRunnable)
        if (app.prefs.homeMediaPlayerEnabled && homeOverlay.visibility == View.VISIBLE) {
            mediaPollHandler.postDelayed(mediaPollRunnable, 1200L)
        }
    }

    private fun stopMediaPolling() {
        mediaPollHandler.removeCallbacks(mediaPollRunnable)
    }

    private fun syncLiveMediaState() {
        val nowPlaying = isMediaPlaybackActive()
        val shouldShow = MediaWidgetVisibilityPolicy.shouldShow(
            widgetEnabled = app.prefs.homeMediaPlayerEnabled,
            isMusicActive = nowPlaying,
            isEditing = isEditing
        )
        if (nowPlaying != lastObservedMusicActive) {
            lastObservedMusicActive = nowPlaying
            if (!shouldShow) {
                mediaWidgetCard?.visibility = View.GONE
            }
            refresh(forceRebuild = true)
            return
        }
        if (shouldShow && mediaWidgetCard != null) {
            val (src, title) = detectMediaSourceAndTitle()
            mediaSourceTv?.text = src
            mediaTitleTv?.text = title
            mediaPlayPauseIv?.setImageDrawable(
                UiKit.iconDrawable(if (nowPlaying) "pause" else "play", UiKit.ON_ACCENT)
            )
        }
    }

    var isEditing: Boolean = false
        private set
    private var isSidebarOpen: Boolean = false

    private var sidebarPanel: LinearLayout? = null
    private var sidebarBody: LinearLayout? = null
    private var sidebarToggleBtn: TextView? = null

    init {
        homeWallpaper = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        homeScrim = View(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(UiKit.WALLPAPER_OVERLAY_DARK)
        }
        homeCanvas = HomeCanvasLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            clipChildren = false
            clipToPadding = false
            isLongClickable = true
            setOnLongClickListener {
                if (!isEditing) {
                    enterEditMode()
                }
                true
            }
        }
        homeCanvasScroll = ScrollView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            addView(homeCanvas)
        }
        editTopBarHost = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
            visibility = View.GONE
        }
        sidebarHost = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }

        homeOverlay.removeAllViews()
        homeOverlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { startMediaPolling() }
            override fun onViewDetachedFromWindow(v: View) { stopMediaPolling() }
        })
        homeOverlay.addView(homeWallpaper)
        homeOverlay.addView(homeScrim)
        homeOverlay.addView(homeCanvasScroll)
        homeOverlay.addView(editTopBarHost)
        homeOverlay.addView(sidebarHost)
    }

    /**
     * Keeps Home shortcuts visible when the soft keyboard opens instead of leaving them
     * below the fold under the IME. Scrolls smoothly to reveal shortcuts on IME open
     * and returns to the top when the keyboard closes.
     */
    fun onImeVisibilityChanged(imeBottomPx: Int) {
        if (homeOverlay.visibility != View.VISIBLE) return
        homeCanvasScroll.post {
            if (imeBottomPx > 0) {
                val maxScroll = (homeCanvas.height - homeCanvasScroll.height).coerceAtLeast(0)
                if (maxScroll > 0) {
                    val targetY = (maxScroll * 0.72f).toInt().coerceIn(0, maxScroll)
                    homeCanvasScroll.smoothScrollTo(0, targetY)
                }
            } else {
                homeCanvasScroll.smoothScrollTo(0, 0)
            }
        }
    }

    fun destroy() {
        customWallpaperBitmap?.recycle()
        customWallpaperBitmap = null
        presetWallpaperBitmap?.recycle()
        presetWallpaperBitmap = null
        presetWallpaperLoadedRes = 0
    }

    fun focusSearchInput() {
        homeSearchInput?.requestFocus()
    }

    fun enterEditMode() {
        if (isEditing) {
            if (!isSidebarOpen) openRightEditingSidebar()
            return
        }
        isEditing = true
        isSidebarOpen = false
        showEditTopBar()
        refresh(forceRebuild = true)
        openRightEditingSidebar()
        SlideNotice.show(context, "Drag items freely — changes auto-save", "edit")
    }

    fun exitEditMode() {
        if (!isEditing) return
        isEditing = false
        closeRightEditingSidebar(animated = true)
        hideEditTopBar()
        app.prefs.syncCurrentToActiveProfile()
        refresh(forceRebuild = true)
        SlideNotice.show(context, "Home layout saved", "check")
    }

    fun toggleRightEditingSidebar() {
        if (!isEditing) {
            enterEditMode()
            return
        }
        if (isSidebarOpen) {
            closeRightEditingSidebar(animated = true)
        } else {
            openRightEditingSidebar()
        }
    }

    fun refreshStatsAndClock() {
        val ram = app.tabManager.getRamSnapshot()
        val rules = app.adBlockSync.getStatus().domainCount
        statBlockedTv?.text = "${app.prefs.totalBlockedCount}"
        statRulesTv?.text = "$rules"
        statRamTv?.text = "${ram.jvmUsedMb + ram.nativeUsedMb} MB"

        val now = Date()
        clockTimeTv?.text = ClockFormatPolicy.formatTime(now, app.prefs.clockUse24Hour)
        clockDateTv?.text = ClockFormatPolicy.formatDate(now)
    }

    fun refresh(forceRebuild: Boolean = false) {
        // Ensure homeOverlay is never left shifted by any cancelled transition
        homeOverlay.translationX = 0f
        homeOverlay.translationY = 0f

        val activeTab = app.tabManager.getActiveTab()
        val widgets = app.prefs.getHomeWidgets()
        val shortcuts = app.prefs.getHomeShortcuts()
        val customTs = if (app.prefs.wallpaper == WallpaperOption.CUSTOM) app.prefs.customWallpaperFile().lastModified() else 0L
        val widgetSig = widgets.joinToString(",") { "${it.id}:${it.enabled}:${"%.3f".format(it.xFrac)}:${"%.3f".format(it.yFrac)}" }
        val shortcutSig = shortcuts.joinToString(",") { "${it.id}:${it.title}:${it.url}:${"%.3f".format(it.xFrac)}:${"%.3f".format(it.yFrac)}" }
        val mediaActive = isMediaPlaybackActive()
        lastObservedMusicActive = mediaActive
        if (app.prefs.homeMediaPlayerEnabled && homeOverlay.visibility == View.VISIBLE) {
            startMediaPolling()
        } else {
            stopMediaPolling()
        }
        val key = "${app.prefs.wallpaper.id}|$customTs|${app.prefs.accent.id}|${app.prefs.activeSearchProvider.id}|${app.prefs.activeSearchProvider.displayName}|${activeTab?.isPrivate == true}|${UiKit.isLightMode}|${app.prefs.uiDensity.id}|${app.prefs.iconTheme.id}|$isEditing|$mediaActive|${app.prefs.homeMediaPlayerEnabled}|${app.prefs.clockUse24Hour}|${app.prefs.shortcutStyle.id}|${app.prefs.showUrlShortcuts}|${app.prefs.adBlockEnabled}|${app.prefs.httpsOnly}|${app.prefs.nsfwFilterEnabled}|${app.prefs.showHomeDesignPill}|${app.prefs.showHomeEditPill}|${app.prefs.showHomeShortcutPill}|${app.prefs.privateSearchMode}|$widgetSig|$shortcutSig"
        if (!forceRebuild && key == builtKey && homeCanvas.childCount > 0) {
            refreshStatsAndClock()
            return
        }
        builtKey = key
        mediaWidgetCard = null
        mediaPlayPauseIv = null
        mediaSourceTv = null
        mediaTitleTv = null

        // Wallpaper (decode custom wallpapers off the main thread so Frame 1 is instantaneous)
        val wp = app.prefs.wallpaper
        if (wp == WallpaperOption.CUSTOM && app.prefs.hasCustomWallpaper()) {
            val cachedBmp = customWallpaperBitmap
            if (cachedBmp != null && !cachedBmp.isRecycled && customWallpaperLoadedTs == customTs) {
                homeWallpaper.setImageBitmap(cachedBmp)
            } else {
                homeWallpaper.setImageResource(WallpaperOption.OBSIDIAN_DUSK.drawableRes)
                val f = app.prefs.customWallpaperFile()
                val reqTs = customTs
                val dm = context.resources.displayMetrics
                val targetW = dm.widthPixels.coerceAtLeast(720)
                val targetH = dm.heightPixels.coerceAtLeast(1280)
                wallpaperExecutor.execute {
                    val decoded = try {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(f.absolutePath, bounds)
                        var sample = 1
                        while ((bounds.outWidth / (sample * 2)) >= targetW && (bounds.outHeight / (sample * 2)) >= targetH) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        BitmapFactory.decodeFile(f.absolutePath, opts)
                    } catch (_: Throwable) {
                        null
                    }
                    if (decoded != null) {
                        mediaPollHandler.post {
                            if (app.prefs.wallpaper == WallpaperOption.CUSTOM && homeOverlay.isAttachedToWindow) {
                                val old = customWallpaperBitmap
                                customWallpaperBitmap = decoded
                                customWallpaperLoadedTs = reqTs
                                homeWallpaper.setImageBitmap(decoded)
                                if (old != null && old !== decoded && !old.isRecycled) old.recycle()
                            } else {
                                decoded.recycle()
                            }
                        }
                    }
                }
            }
        } else {
            val targetRes = wp.drawableRes
            val cachedPreset = presetWallpaperBitmap
            if (cachedPreset != null && !cachedPreset.isRecycled && presetWallpaperLoadedRes == targetRes) {
                homeWallpaper.setImageBitmap(cachedPreset)
            } else {
                // Instant zero-decode base color on Frame 1; decode JPEG off main thread in RGB_565
                homeWallpaper.setImageDrawable(null)
                homeWallpaper.setBackgroundColor(if (wp.isLightWallpaper) UiKit.WALLPAPER_LIGHT_SURFACE else UiKit.BG_BASE)
                wallpaperExecutor.execute {
                    val decoded = try {
                        val opts = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                        BitmapFactory.decodeResource(context.resources, targetRes, opts)
                    } catch (_: Throwable) {
                        null
                    }
                    if (decoded != null) {
                        mediaPollHandler.post {
                            if (app.prefs.wallpaper.drawableRes == targetRes && homeOverlay.isAttachedToWindow) {
                                val old = presetWallpaperBitmap
                                presetWallpaperBitmap = decoded
                                presetWallpaperLoadedRes = targetRes
                                homeWallpaper.setImageBitmap(decoded)
                                if (old != null && old !== decoded && !old.isRecycled) old.recycle()
                            } else {
                                decoded.recycle()
                            }
                        }
                    }
                }
            }
        }

        val isLightWp = wp.isLightWallpaper && wp != WallpaperOption.CUSTOM
        homeScrim.setBackgroundColor(
            when {
                isLightWp -> UiKit.WALLPAPER_OVERLAY_LIGHT
                wp == WallpaperOption.CUSTOM -> UiKit.WALLPAPER_OVERLAY_CUSTOM
                else -> UiKit.WALLPAPER_OVERLAY_DARK
            }
        )

        homeCanvas.removeAllViews()
        statBlockedTv = null
        statRulesTv = null
        statRamTv = null
        clockTimeTv = null
        clockDateTv = null
        homeSearchInput = null

        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        val textOnWp = if (isLightWp) UiKit.WALLPAPER_TEXT_ON_LIGHT else UiKit.WALLPAPER_TEXT_ON_DARK
        var animIdx = 0

        // Private session subtle indicator (no Botova branding)
        if (activeTab?.isPrivate == true && !isEditing) {
            val privPill = UiKit.label(context, "Private session", 11f, UiKit.COLOR_WARN, bold = true).apply {
                background = UiKit.roundedBg(context, UiKit.BG_GLASS, 12, UiKit.COLOR_WARN, 1)
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 4), UiKit.dp(context, 12), UiKit.dp(context, 4))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL
                ).apply {
                    topMargin = UiKit.dp(context, 14)
                }
            }
            homeCanvas.addView(privPill)
        }

        val canvasW = homeCanvas.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val wideWidgetW = (canvasW * 0.88f).toInt().coerceAtMost(UiKit.dp(context, 420))

        // Render each enabled individual widget
        widgets.filter { it.enabled }.forEach { w ->
            val widgetView = when (w.id) {
                PrefsManager.WIDGET_CLOCK -> buildClockWidget(textOnWp, accent)
                PrefsManager.WIDGET_STATS -> buildStatsWidget(accent)
                PrefsManager.WIDGET_SEARCH -> buildSearchWidget(accent, soft, wideWidgetW)
                PrefsManager.WIDGET_ENGINE -> buildEngineSwitcherWidget(accent)
                PrefsManager.WIDGET_ACTIONS -> buildQuickActionsWidget(accent)
                PrefsManager.WIDGET_MEDIA -> buildMediaPlayerWidget(accent, soft, wideWidgetW)
                PrefsManager.WIDGET_SHIELD -> buildShieldStatusWidget(accent)
                else -> null
            } ?: return@forEach

            val wrapped = wrapEditableItem(
                content = widgetView,
                accent = accent,
                onRemove = {
                    app.prefs.setHomeWidgetEnabled(w.id, false)
                    app.prefs.syncCurrentToActiveProfile()
                    refresh(forceRebuild = true)
                    if (isSidebarOpen) rebuildSidebarContent()
                    SlideNotice.show(context, "Removed ${w.label}", "trash")
                }
            )
            attachFreePlacement(
                view = wrapped,
                xFrac = w.xFrac,
                yFrac = w.yFrac,
                onDropped = { nx, ny ->
                    app.prefs.setHomeWidgetPos(w.id, nx, ny)
                    app.prefs.syncCurrentToActiveProfile()
                    builtKey = ""
                }
            )
            homeCanvas.addView(wrapped)
            if (!isEditing && hasCompletedInitialBuild) AnimKit.animateStagger(wrapped, animIdx++)
        }

        // Render each individual freely-positioned shortcut in the active ShortcutStyle mode
        val shortcutStyle = app.prefs.shortcutStyle
        val tileSize = UiKit.dp(context, 86)
        if (!app.prefs.showUrlShortcuts && !isEditing) {
            // Shortcuts hidden by preference
        } else if (shortcuts.isEmpty() && !isEditing) {
            val emptyAddPill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.glassBg(context, UiKit.BG_GLASS, accent, 20, UiKit.BORDER_SUBTLE)
                setPadding(UiKit.dp(context, 14), UiKit.dp(context, 9), UiKit.dp(context, 16), UiKit.dp(context, 9))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        onAddShortcutRequested {
                            app.prefs.syncCurrentToActiveProfile()
                            refresh(forceRebuild = true)
                            if (isSidebarOpen) rebuildSidebarContent()
                        }
                    }
                }
                addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("plus", accent))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 15), UiKit.dp(context, 15)).apply {
                        marginEnd = UiKit.dp(context, 7)
                    }
                })
                addView(UiKit.label(context, "Add shortcut", 12.5f, UiKit.TEXT_PRIMARY, bold = true))
            }
            attachFreePlacement(emptyAddPill, 0.50f, 0.65f) { _, _ -> }
            homeCanvas.addView(emptyAddPill)
            if (hasCompletedInitialBuild) AnimKit.animateStagger(emptyAddPill, animIdx++)
        } else {
            shortcuts.forEach { sc ->
                val tile = buildShortcutTile(sc, shortcutStyle, accent, soft, tileSize)
                val wrapped = wrapEditableItem(
                    content = tile,
                    accent = accent,
                    onRemove = {
                        app.prefs.removeHomeShortcutById(sc.id)
                        app.prefs.syncCurrentToActiveProfile()
                        refresh(forceRebuild = true)
                        if (isSidebarOpen) rebuildSidebarContent()
                        SlideNotice.show(context, "Removed ${sc.title}", "trash")
                    }
                )
                attachFreePlacement(
                    view = wrapped,
                    xFrac = sc.xFrac,
                    yFrac = sc.yFrac,
                    onDropped = { nx, ny ->
                        app.prefs.setHomeShortcutPos(sc.id, nx, ny)
                        app.prefs.syncCurrentToActiveProfile()
                        builtKey = ""
                    }
                )
                homeCanvas.addView(wrapped)
                if (!isEditing && hasCompletedInitialBuild) AnimKit.animateStagger(wrapped, animIdx++)
            }
        }

        hasCompletedInitialBuild = true
        homeCanvas.requestLayout()
        if (isEditing) showEditTopBar()
        if (isSidebarOpen) rebuildSidebarContent()
    }

    private fun buildClockWidget(textColor: Int, accent: Int): View {
        val now = Date()
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(UiKit.dp(context, 14), UiKit.dp(context, 6), UiKit.dp(context, 14), UiKit.dp(context, 6))
        }
        val timeTv = UiKit.label(context, ClockFormatPolicy.formatTime(now, app.prefs.clockUse24Hour), 38f, textColor, bold = true).apply {
            letterSpacing = -0.03f
            gravity = Gravity.CENTER
        }
        val dateTv = UiKit.label(context, ClockFormatPolicy.formatDate(now), 12.5f, accent, bold = true).apply {
            gravity = Gravity.CENTER
        }
        clockTimeTv = timeTv
        clockDateTv = dateTv
        col.addView(timeTv)
        col.addView(dateTv)
        return col
    }

    private fun buildStatsWidget(accent: Int): View {
        val ram = app.tabManager.getRamSnapshot()
        val rules = app.adBlockSync.getStatus().domainCount
        val statsCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 14, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 16), UiKit.sdp(context, 9), UiKit.dp(context, 16), UiKit.sdp(context, 9))
            setOnClickListener {
                if (!isEditing) AnimKit.animateTap(this) { onOpenSettings(4) }
            }
        }
        val c1 = statChip("${app.prefs.totalBlockedCount}", "Blocked", accent)
        val c2 = statChip("$rules", "Rules", UiKit.COLOR_SUCCESS)
        val c3 = statChip("${ram.jvmUsedMb + ram.nativeUsedMb} MB", "Memory", UiKit.TEXT_PRIMARY)
        statBlockedTv = c1.getChildAt(0) as? TextView
        statRulesTv = c2.getChildAt(0) as? TextView
        statRamTv = c3.getChildAt(0) as? TextView
        statsCard.addView(c1)
        statsCard.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 20), 1) })
        statsCard.addView(c2)
        statsCard.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 20), 1) })
        statsCard.addView(c3)
        return statsCard
    }

    private fun buildSearchWidget(accent: Int, soft: Int, widthPx: Int): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 22, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 14), UiKit.dp(context, 4), UiKit.dp(context, 8), UiKit.dp(context, 4))
            layoutParams = FrameLayout.LayoutParams(widthPx, FrameLayout.LayoutParams.WRAP_CONTENT)
        }
        row.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("search", UiKit.TEXT_SECONDARY))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18)).apply {
                marginEnd = UiKit.dp(context, 9)
            }
        })
        val input = EditText(context).apply {
            hint = if (app.prefs.privateSearchMode) "Private search · ${app.prefs.activeSearchProvider.displayName}" else "Search with ${app.prefs.activeSearchProvider.displayName}"
            setHintTextColor(UiKit.TEXT_SECONDARY)
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = UiKit.font(context)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            background = null
            isEnabled = !isEditing
            isFocusable = !isEditing
            isFocusableInTouchMode = !isEditing
            setPadding(0, UiKit.sdp(context, 10), UiKit.dp(context, 6), UiKit.sdp(context, 10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, event ->
                val isEnter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE || isEnter) {
                    val q = text.toString().trim()
                    if (q.isNotEmpty()) {
                        setText("")
                        onNavigate(q)
                    }
                    true
                } else false
            }
        }
        homeSearchInput = input

        val privSearchActive = app.prefs.privateSearchMode
        val privBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("incognito", if (privSearchActive) UiKit.ON_ACCENT else UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(context, if (privSearchActive) UiKit.COLOR_WARN else UiKit.BG_CARD, 16)
            setPadding(UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 34), UiKit.dp(context, 34)).apply {
                marginEnd = UiKit.dp(context, 6)
            }
            contentDescription = "Toggle private searching"
            isClickable = !isEditing
            setOnClickListener {
                if (!isEditing) {
                    AnimKit.animateTap(this) {
                        val next = !app.prefs.privateSearchMode
                        app.prefs.privateSearchMode = next
                        onPrivateSearchToggled()
                        refresh(forceRebuild = true)
                        SlideNotice.show(
                            context,
                            if (next) "Private search on" else "Private search off",
                            "incognito",
                            if (next) UiKit.COLOR_WARN else null
                        )
                    }
                }
            }
        }

        val micBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("mic", UiKit.TEXT_PRIMARY))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 16)
            setPadding(UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 34), UiKit.dp(context, 34)).apply {
                marginEnd = UiKit.dp(context, 6)
            }
            contentDescription = "Voice search"
            isClickable = !isEditing
            setOnClickListener { if (!isEditing) AnimKit.animateTap(this) { onVoiceSearch() } }
        }

        val lensBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("lens", accent))
            background = UiKit.roundedBg(context, soft, 16)
            setPadding(UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 34), UiKit.dp(context, 34))
            contentDescription = "Visual search"
            isClickable = !isEditing
            setOnClickListener { if (!isEditing) AnimKit.animateTap(this) { onVisualSearch() } }
        }

        row.addView(input)
        row.addView(privBtn)
        row.addView(micBtn)
        row.addView(lensBtn)
        return row
    }

    private fun buildEngineSwitcherWidget(accent: Int): View {
        val pillH = UiKit.dp(context, 36)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 12, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 12), 0, UiKit.dp(context, 14), 0)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, pillH)
            isClickable = !isEditing
            setOnClickListener { if (!isEditing) AnimKit.animateTap(this) { onPickSearchEngine() } }
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("search", accent))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 14), UiKit.dp(context, 14)).apply {
                    marginEnd = UiKit.dp(context, 7)
                }
            })
            addView(UiKit.label(context, app.prefs.activeSearchProvider.displayName, 12.5f, UiKit.TEXT_PRIMARY, bold = true))
        }
    }

    private fun buildQuickActionsWidget(accent: Int): View? {
        val showDesign = app.prefs.showHomeDesignPill
        val showEdit = app.prefs.showHomeEditPill
        val showShortcut = app.prefs.showHomeShortcutPill
        if (!showDesign && !showEdit && !showShortcut && !isEditing) return null

        val pillH = UiKit.dp(context, 36)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        if (showDesign) {
            val designPill = UiKit.label(context, "Design", 12.5f, accent, bold = true).apply {
                gravity = Gravity.CENTER
                background = UiKit.roundedBg(context, UiKit.BG_GLASS, 12, UiKit.BORDER_SUBTLE)
                setPadding(UiKit.dp(context, 14), 0, UiKit.dp(context, 14), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, pillH)
                isClickable = !isEditing
                setOnClickListener { if (!isEditing) AnimKit.animateTap(this) { onOpenSettings(1) } }
            }
            row.addView(designPill)
        }
        if (showShortcut) {
            val scPill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = UiKit.roundedBg(context, UiKit.BG_GLASS, 12, UiKit.BORDER_SUBTLE)
                setPadding(UiKit.dp(context, 11), 0, UiKit.dp(context, 12), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, pillH).apply {
                    if (row.childCount > 0) marginStart = UiKit.dp(context, 8)
                }
                contentDescription = "Add home shortcut"
                isClickable = !isEditing
                setOnClickListener {
                    if (!isEditing) {
                        AnimKit.animateTap(this) {
                            onAddShortcutRequested {
                                app.prefs.syncCurrentToActiveProfile()
                                refresh(forceRebuild = true)
                                if (isSidebarOpen) rebuildSidebarContent()
                            }
                        }
                    }
                }
                addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("plus", accent))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 14), UiKit.dp(context, 14)).apply {
                        marginEnd = UiKit.dp(context, 5)
                    }
                })
                addView(UiKit.label(context, "Shortcut", 12f, UiKit.TEXT_PRIMARY, bold = true))
            }
            row.addView(scPill)
        }
        if (showEdit) {
            val editBtn = FrameLayout(context).apply {
                background = UiKit.roundedBg(context, UiKit.BG_GLASS, 12, UiKit.BORDER_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(pillH, pillH).apply {
                    if (row.childCount > 0) marginStart = UiKit.dp(context, 8)
                }
                contentDescription = "Customize home screen"
                isClickable = !isEditing
                setOnClickListener { if (!isEditing) AnimKit.animateTap(this) { enterEditMode() } }
            }
            editBtn.addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("edit", accent))
                layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 16), UiKit.dp(context, 16), Gravity.CENTER)
            })
            row.addView(editBtn)
        }
        return if (row.childCount > 0) row else null
    }

    private fun isMediaPlaybackActive(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return am?.isMusicActive == true
    }

    private fun detectMediaSourceAndTitle(): Pair<String, String> {
        val ytTab = app.tabManager.tabs.firstOrNull {
            val u = it.url.lowercase()
            u.contains("youtube.com") || u.contains("youtu.be")
        }
        val spTab = app.tabManager.tabs.firstOrNull { it.url.lowercase().contains("spotify.com") }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val playing = am?.isMusicActive == true
        return when {
            spTab != null -> "Spotify" to (spTab.title.ifBlank { "Spotify playback" })
            ytTab != null -> "YouTube" to (ytTab.title.removeSuffix(" - YouTube").ifBlank { "YouTube playback" })
            playing -> "Spotify / Media" to "Now playing on device"
            else -> "Spotify / YouTube" to "Shows automatically when playing"
        }
    }

    private fun dispatchMediaKey(keyCode: Int) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        } catch (_: Exception) {}
    }

    private fun buildMediaPlayerWidget(accent: Int, soft: Int, widthPx: Int): View? {
        val active = isMediaPlaybackActive()
        if (!MediaWidgetVisibilityPolicy.shouldShow(app.prefs.homeMediaPlayerEnabled, active, isEditing)) {
            return null
        }

        val (source, title) = detectMediaSourceAndTitle()
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var isPlaying = am?.isMusicActive == true

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 16, UiKit.BORDER_SUBTLE, 1)
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
            layoutParams = FrameLayout.LayoutParams(widthPx, FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        val iconBox = FrameLayout(context).apply {
            background = UiKit.roundedBg(context, soft, 12)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 38), UiKit.dp(context, 38)).apply {
                marginEnd = UiKit.dp(context, 10)
            }
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("music", accent))
                layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18), Gravity.CENTER)
            })
        }
        card.addView(iconBox)

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        }
        val srcTv = UiKit.label(context, source, 10.5f, accent, bold = true)
        val ttlTv = UiKit.label(context, title, 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        mediaSourceTv = srcTv
        mediaTitleTv = ttlTv
        infoCol.addView(srcTv)
        infoCol.addView(ttlTv)
        card.addView(infoCol)

        fun mediaCtrlBtn(icon: String, tint: Int, bg: Int, onClick: (ImageView) -> Unit): ImageView {
            return ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable(icon, tint))
                background = UiKit.roundedBg(context, bg, 14)
                setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32)).apply {
                    marginStart = UiKit.dp(context, 5)
                }
                isClickable = !isEditing
                setOnClickListener {
                    if (!isEditing) AnimKit.animateTap(this) { onClick(this) }
                }
            }
        }

        card.addView(mediaCtrlBtn("skip_prev", UiKit.TEXT_PRIMARY, UiKit.BG_CARD) {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        })
        val ppBtn = mediaCtrlBtn(if (isPlaying) "pause" else "play", UiKit.ON_ACCENT, accent) { iv ->
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            isPlaying = !isPlaying
            iv.setImageDrawable(UiKit.iconDrawable(if (isPlaying) "pause" else "play", UiKit.ON_ACCENT))
            mediaPollHandler.postDelayed({ syncLiveMediaState() }, 400L)
            mediaPollHandler.postDelayed({ syncLiveMediaState() }, 1000L)
        }
        mediaPlayPauseIv = ppBtn
        card.addView(ppBtn)
        card.addView(mediaCtrlBtn("skip_next", UiKit.TEXT_PRIMARY, UiKit.BG_CARD) {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            mediaPollHandler.postDelayed({ syncLiveMediaState() }, 400L)
        })
        mediaWidgetCard = card
        return card
    }

    private fun buildShieldStatusWidget(accent: Int): View {
        val active = app.prefs.adBlockEnabled
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 14, if (active) accent else UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 13), UiKit.dp(context, 8), UiKit.dp(context, 14), UiKit.dp(context, 8))
            isClickable = !isEditing
            setOnClickListener { if (!isEditing) AnimKit.animateTap(this) { onOpenSettings(0) } }
        }
        card.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable(if (active) "shield" else "shield_off", if (active) accent else UiKit.TEXT_MUTED))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 17), UiKit.dp(context, 17)).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        })
        val statusText = buildString {
            append(if (active) "Shield active" else "Shield paused")
            if (app.prefs.httpsOnly) append("  •  HTTPS-only")
        }
        card.addView(UiKit.label(context, statusText, 12f, UiKit.TEXT_PRIMARY, bold = true))
        return card
    }

    private fun buildShortcutTile(
        sc: HomeShortcutItem,
        style: ShortcutStyle,
        accent: Int,
        soft: Int,
        tileSize: Int
    ): View {
        val letter = ShortcutPolicy.badgeLetter(sc.title, sc.url)
        fun attachCommonClicks(v: View) {
            v.isClickable = !isEditing
            v.setOnClickListener {
                if (!isEditing) {
                    AnimKit.animateShortcutTap(v) { onNavigate(sc.url) }
                }
            }
            v.setOnLongClickListener {
                if (!isEditing) enterEditMode()
                true
            }
        }

        return when (style) {
            ShortcutStyle.PILL -> {
                // Short horizontal pill button
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.roundedBg(context, UiKit.BG_GLASS, 20, UiKit.BORDER_LIGHT)
                    setPadding(UiKit.dp(context, 8), UiKit.dp(context, 6), UiKit.dp(context, 12), UiKit.dp(context, 6))
                    minimumWidth = UiKit.dp(context, 92)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        UiKit.dp(context, 40)
                    )
                    attachCommonClicks(this)
                    addView(UiKit.label(context, letter, 12.5f, accent, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = UiKit.roundedBg(context, soft, 12)
                        layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 24), UiKit.dp(context, 24)).apply {
                            marginEnd = UiKit.dp(context, 8)
                        }
                    })
                    addView(UiKit.label(context, sc.title, 12f, UiKit.TEXT_PRIMARY, bold = true).apply {
                        maxLines = 1
                        maxWidth = UiKit.dp(context, 96)
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
            }
            ShortcutStyle.ICON_ONLY -> {
                // Ultra-compact square icon chip
                FrameLayout(context).apply {
                    background = UiKit.roundedBg(context, UiKit.BG_GLASS, 14, UiKit.BORDER_LIGHT)
                    layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 48), UiKit.dp(context, 48))
                    contentDescription = sc.title
                    attachCommonClicks(this)
                    addView(UiKit.label(context, letter, 16f, accent, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = UiKit.roundedBg(context, soft, 10)
                        layoutParams = FrameLayout.LayoutParams(
                            UiKit.dp(context, 34),
                            UiKit.dp(context, 34),
                            Gravity.CENTER
                        )
                    })
                }
            }
            ShortcutStyle.WIDE_BAR -> {
                // Wide horizontal button with title + domain subtitle
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.roundedBg(context, UiKit.BG_GLASS, 14, UiKit.BORDER_LIGHT)
                    setPadding(UiKit.dp(context, 10), UiKit.dp(context, 7), UiKit.dp(context, 12), UiKit.dp(context, 7))
                    layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 168), UiKit.dp(context, 48))
                    attachCommonClicks(this)
                    addView(UiKit.label(context, letter, 14f, accent, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = UiKit.roundedBg(context, soft, 10)
                        layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30)).apply {
                            marginEnd = UiKit.dp(context, 9)
                        }
                    })
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(UiKit.label(context, sc.title, 12f, UiKit.TEXT_PRIMARY, bold = true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    col.addView(UiKit.label(context, ShortcutPolicy.displayHost(sc.url), 10f, UiKit.TEXT_MUTED).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(col)
                }
            }
            ShortcutStyle.TILE -> {
                // Classic compact vertical tile
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = UiKit.roundedBg(context, UiKit.BG_GLASS, 14, UiKit.BORDER_LIGHT)
                    setPadding(UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 9))
                    layoutParams = FrameLayout.LayoutParams(tileSize, FrameLayout.LayoutParams.WRAP_CONTENT)
                    attachCommonClicks(this)
                    addView(UiKit.label(context, letter, 15.5f, accent, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = UiKit.roundedBg(context, soft, 10)
                        layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 36), UiKit.dp(context, 36))
                    })
                    addView(UiKit.spacer(context, 5))
                    addView(UiKit.label(context, sc.title, 11f, UiKit.TEXT_PRIMARY, bold = true).apply {
                        maxLines = 1
                        gravity = Gravity.CENTER
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
            }
        }
    }

    private fun wrapEditableItem(
        content: View,
        accent: Int,
        onRemove: () -> Unit
    ): FrameLayout {
        var delBtnRef: View? = null
        val delHitSlop = UiKit.dp(context, 10)
        val wrap = object : FrameLayout(context) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (!isEditing) return super.onInterceptTouchEvent(ev)
                val del = delBtnRef
                if (del != null && del.visibility == View.VISIBLE) {
                    val x = ev.x
                    val y = ev.y
                    if (x >= del.left - delHitSlop && x <= del.right + delHitSlop &&
                        y >= del.top - delHitSlop && y <= del.bottom + delHitSlop
                    ) {
                        return false
                    }
                }
                return true
            }
        }.apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            )
            if (isEditing) {
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 6))
                content.foreground = UiKit.roundedBg(context, Color.TRANSPARENT, 14, accent, 2)
            }
        }
        wrap.addView(content)
        if (isEditing) {
            val delBtn = ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", Color.WHITE))
                background = UiKit.roundedBg(context, UiKit.COLOR_DANGER, 11)
                setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
                elevation = UiKit.dp(context, 4).toFloat()
                layoutParams = FrameLayout.LayoutParams(
                    UiKit.dp(context, 22),
                    UiKit.dp(context, 22),
                    Gravity.TOP or Gravity.END
                )
                setOnClickListener {
                    AnimKit.animateViewRemove(wrap) { onRemove() }
                }
            }
            delBtnRef = delBtn
            wrap.addView(delBtn)
        }
        return wrap
    }

    private fun attachFreePlacement(
        view: View,
        xFrac: Float,
        yFrac: Float,
        onDropped: (nx: Float, ny: Float) -> Unit
    ) {
        view.tag = xFrac to yFrac
        if (!isEditing) return

        val dragThreshold = (ViewConfiguration.get(context).scaledTouchSlop * 0.5f).coerceAtLeast(4f)
        var downRawX = 0f
        var downRawY = 0f
        var dragging = false
        val baseElevation = view.elevation

        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    dragging = false
                    v.elevation = UiKit.dp(context, 14).toFloat()
                    v.animate().scaleX(1.03f).scaleY(1.03f).setDuration(90L).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragging && (kotlin.math.abs(dx) > dragThreshold || kotlin.math.abs(dy) > dragThreshold)) {
                        dragging = true
                    }
                    if (dragging) {
                        val cw = homeCanvas.width.coerceAtLeast(1)
                        val ch = homeCanvas.stableHeight.takeIf { it > 0 } ?: homeCanvas.height.coerceAtLeast(1)
                        val minTx = -v.left.toFloat()
                        val maxTx = (cw - v.right).toFloat()
                        val minTy = (UiKit.dp(context, 56) - v.top).toFloat()
                        val maxTy = (ch - v.bottom).toFloat()
                        v.translationX = dx.coerceIn(minOf(minTx, maxTx), maxOf(minTx, maxTx))
                        v.translationY = dy.coerceIn(minOf(minTy, maxTy), maxOf(minTy, maxTy))
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    v.elevation = baseElevation
                    v.animate().scaleX(1f).scaleY(1f).setDuration(130L).setInterpolator(AnimKit.EXPRESSIVE_FAST_SPATIAL).start()
                    if (dragging) {
                        val cw = homeCanvas.width.coerceAtLeast(1)
                        val ch = homeCanvas.stableHeight.takeIf { it > 0 } ?: homeCanvas.height.coerceAtLeast(1)
                        val finalCenterX = v.left + v.translationX + v.width * 0.5f
                        val finalCenterY = v.top + v.translationY + v.height * 0.5f
                        val cxFrac = (finalCenterX / cw.toFloat()).coerceIn(0.06f, 0.94f)
                        val cyFrac = (finalCenterY / ch.toFloat()).coerceIn(0.10f, 0.92f)
                        val newL = (cxFrac * cw - v.width * 0.5f).toInt().coerceIn(0, (cw - v.width).coerceAtLeast(0))
                        val newT = (cyFrac * ch - v.height * 0.5f).toInt().coerceIn(0, (ch - v.height).coerceAtLeast(0))
                        v.translationX = 0f
                        v.translationY = 0f
                        v.tag = cxFrac to cyFrac
                        v.layout(newL, newT, newL + v.width, newT + v.height)
                        homeCanvas.requestLayout()
                        onDropped(cxFrac, cyFrac)
                    }
                    true
                }
                else -> false
            }
        }
    }

    // ==================== FLOATING EDIT TOP BAR ====================
    private fun showEditTopBar() {
        editTopBarHost.removeAllViews()
        editTopBarHost.visibility = View.VISIBLE

        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 16, UiKit.BORDER_SUBTLE, 1)
            elevation = UiKit.dp(context, 8).toFloat()
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                setMargins(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), 0)
            }
        }

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        infoCol.addView(UiKit.label(context, "Edit Home", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
        infoCol.addView(UiKit.label(context, "Drag items · Auto-saved", 10f, UiKit.COLOR_SUCCESS, bold = true))
        bar.addView(infoCol)

        val panelBtn = UiKit.pillButton(
            context,
            if (isSidebarOpen) "Hide panel" else "Widgets",
            soft,
            accent,
            accent
        ) {
            toggleRightEditingSidebar()
        }
        sidebarToggleBtn = panelBtn
        bar.addView(panelBtn)
        bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        bar.addView(UiKit.pillButton(context, "Done", accent, UiKit.ON_ACCENT) {
            exitEditMode()
        })

        editTopBarHost.addView(bar)
    }

    private fun hideEditTopBar() {
        editTopBarHost.removeAllViews()
        editTopBarHost.visibility = View.GONE
        sidebarToggleBtn = null
    }

    private fun syncSidebarToggleLabel() {
        sidebarToggleBtn?.text = if (isSidebarOpen) "Hide panel" else "Widgets"
    }

    // ==================== COLLAPSIBLE RIGHT-SIDE EDITING SIDEBAR ====================
    private fun openRightEditingSidebar() {
        isSidebarOpen = true
        syncSidebarToggleLabel()
        sidebarHost.removeAllViews()
        sidebarHost.visibility = View.VISIBLE

        val dm = context.resources.displayMetrics
        val sideW = (dm.widthPixels * 0.58f).toInt().coerceIn(UiKit.dp(context, 208), UiKit.dp(context, 248))

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 20, UiKit.BORDER_SUBTLE, 1)
            elevation = UiKit.dp(context, 14).toFloat()
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12))
            layoutParams = FrameLayout.LayoutParams(
                sideW,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.END
            ).apply {
                setMargins(0, UiKit.dp(context, 64), UiKit.dp(context, 8), UiKit.dp(context, 10))
            }
        }
        sidebarPanel = panel

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(UiKit.label(context, "Customize", 14.5f, UiKit.TEXT_PRIMARY, bold = true))
        titleCol.addView(UiKit.label(context, "Hide to drag freely", 10f, UiKit.TEXT_SECONDARY))
        header.addView(titleCol)

        header.addView(UiKit.pillButton(context, "Hide", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            closeRightEditingSidebar(animated = true)
        })
        panel.addView(header)
        panel.addView(UiKit.spacer(context, 8))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        sidebarBody = body
        scroll.addView(body)
        panel.addView(scroll)

        sidebarHost.addView(panel)
        rebuildSidebarContent()
        AnimKit.animateDrawerEntry(panel, fromRight = true)
    }

    private fun closeRightEditingSidebar(animated: Boolean) {
        isSidebarOpen = false
        syncSidebarToggleLabel()
        val panel = sidebarPanel
        sidebarPanel = null
        sidebarBody = null
        if (panel != null && animated) {
            AnimKit.animateDrawerExit(panel, toRight = true) {
                if (!isSidebarOpen) {
                    sidebarHost.removeAllViews()
                    sidebarHost.visibility = View.GONE
                }
            }
        } else {
            sidebarHost.removeAllViews()
            sidebarHost.visibility = View.GONE
        }
    }

    private fun rebuildSidebarContent() {
        val body = sidebarBody ?: return
        body.removeAllViews()
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex

        body.addView(UiKit.sectionHeader(context, "Widgets"))
        val wGroup = UiKit.groupCard(context)
        val widgets = app.prefs.getHomeWidgets()
        widgets.forEachIndexed { idx, w ->
            if (idx > 0) wGroup.addView(UiKit.divider(context, 10))
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 9), UiKit.dp(context, 10), UiKit.dp(context, 9))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        app.prefs.setHomeWidgetEnabled(w.id, !w.enabled)
                        app.prefs.syncCurrentToActiveProfile()
                        refresh(forceRebuild = true)
                        rebuildSidebarContent()
                    }
                }
            }
            row.addView(UiKit.label(context, w.label, 12.5f, UiKit.TEXT_PRIMARY, bold = w.enabled).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(UiKit.label(
                context,
                if (w.enabled) "Added" else "Add",
                10.5f,
                if (w.enabled) accent else UiKit.TEXT_SECONDARY,
                bold = true
            ).apply {
                background = UiKit.roundedBg(context, if (w.enabled) soft else UiKit.BG_SURFACE, 7, if (w.enabled) accent else UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 8), UiKit.dp(context, 3), UiKit.dp(context, 8), UiKit.dp(context, 3))
            })
            wGroup.addView(row)
        }
        body.addView(wGroup)
        body.addView(UiKit.spacer(context, 10))

        body.addView(UiKit.sectionHeader(context, "Home controls"))
        val ctrlGroup = UiKit.groupCard(context)
        fun quickToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
            return LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 9), UiKit.dp(context, 10), UiKit.dp(context, 9))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        onToggle(!checked)
                        app.prefs.syncCurrentToActiveProfile()
                        refresh(forceRebuild = true)
                        rebuildSidebarContent()
                    }
                }
                addView(UiKit.label(context, label, 12.5f, UiKit.TEXT_PRIMARY, bold = checked).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(UiKit.label(
                    context,
                    if (checked) "Shown" else "Hidden",
                    10.5f,
                    if (checked) accent else UiKit.TEXT_MUTED,
                    bold = true
                ).apply {
                    background = UiKit.roundedBg(context, if (checked) soft else UiKit.BG_SURFACE, 7, if (checked) accent else UiKit.BORDER_LIGHT)
                    setPadding(UiKit.dp(context, 8), UiKit.dp(context, 3), UiKit.dp(context, 8), UiKit.dp(context, 3))
                })
            }
        }
        ctrlGroup.addView(quickToggleRow("Design button", app.prefs.showHomeDesignPill) { app.prefs.showHomeDesignPill = it })
        ctrlGroup.addView(UiKit.divider(context, 10))
        ctrlGroup.addView(quickToggleRow("Shortcut button", app.prefs.showHomeShortcutPill) { app.prefs.showHomeShortcutPill = it })
        ctrlGroup.addView(UiKit.divider(context, 10))
        ctrlGroup.addView(quickToggleRow("Edit button", app.prefs.showHomeEditPill) { app.prefs.showHomeEditPill = it })
        ctrlGroup.addView(UiKit.divider(context, 10))
        ctrlGroup.addView(
            UiKit.clockFormatPickerRow(
                context = context,
                use24Hour = app.prefs.clockUse24Hour,
                accentColor = accent,
                softAccentColor = soft,
                compact = true
            ) { use24 ->
                app.prefs.clockUse24Hour = use24
                app.prefs.syncCurrentToActiveProfile()
                refreshStatsAndClock()
                refresh(forceRebuild = true)
            }
        )
        ctrlGroup.addView(UiKit.divider(context, 10))
        ctrlGroup.addView(quickToggleRow("Spotify / YT player", app.prefs.homeMediaPlayerEnabled) { app.prefs.homeMediaPlayerEnabled = it })
        body.addView(ctrlGroup)
        body.addView(UiKit.spacer(context, 10))

        body.addView(UiKit.sectionHeader(context, "Shortcuts"))
        val modeGroup = UiKit.groupCard(context).apply {
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
        }
        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val curStyle = app.prefs.shortcutStyle
        ShortcutStyle.values().forEachIndexed { idx, st ->
            val selected = st == curStyle
            val chip = UiKit.label(
                context,
                st.shortLabel,
                11f,
                if (selected) accent else UiKit.TEXT_SECONDARY,
                bold = selected
            ).apply {
                gravity = Gravity.CENTER
                background = if (selected) UiKit.roundedBg(context, soft, 8, accent, 1)
                else UiKit.roundedBg(context, UiKit.BG_SURFACE, 8, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 4), UiKit.dp(context, 7), UiKit.dp(context, 4), UiKit.dp(context, 7))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = UiKit.dp(context, 4)
                }
                setOnClickListener {
                    if (app.prefs.shortcutStyle != st) {
                        AnimKit.animateTap(this) {
                            app.prefs.shortcutStyle = st
                            app.prefs.tidyShortcutsOnly()
                            app.prefs.syncCurrentToActiveProfile()
                            refresh(forceRebuild = true)
                            rebuildSidebarContent()
                            SlideNotice.show(context, "Shortcuts: ${st.label}", "grid")
                        }
                    }
                }
            }
            modeRow.addView(chip)
        }
        modeGroup.addView(modeRow)
        body.addView(modeGroup)
        body.addView(UiKit.spacer(context, 8))
        body.addView(UiKit.pillButton(context, "+ Add shortcut", soft, accent, accent) {
            onAddShortcutRequested {
                app.prefs.syncCurrentToActiveProfile()
                refresh(forceRebuild = true)
                rebuildSidebarContent()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })
        body.addView(UiKit.spacer(context, 8))

        val shortcuts = app.prefs.getHomeShortcuts()
        if (shortcuts.isEmpty()) {
            body.addView(UiKit.label(context, "No shortcuts yet.", 11.5f, UiKit.TEXT_MUTED).apply {
                setPadding(UiKit.dp(context, 4), 0, 0, 0)
            })
        } else {
            val scGroup = UiKit.groupCard(context)
            shortcuts.forEachIndexed { idx, sc ->
                if (idx > 0) scGroup.addView(UiKit.divider(context, 10))
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8))
                }
                row.addView(UiKit.label(context, sc.title, 12f, UiKit.TEXT_PRIMARY, bold = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("close", UiKit.COLOR_DANGER))
                    setPadding(UiKit.dp(context, 5), UiKit.dp(context, 5), UiKit.dp(context, 5), UiKit.dp(context, 5))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 24), UiKit.dp(context, 24))
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            app.prefs.removeHomeShortcutById(sc.id)
                            app.prefs.syncCurrentToActiveProfile()
                            refresh(forceRebuild = true)
                            rebuildSidebarContent()
                            SlideNotice.show(context, "Removed ${sc.title}", "trash")
                        }
                    }
                })
                scGroup.addView(row)
            }
            body.addView(scGroup)
        }

        body.addView(UiKit.spacer(context, 12))
        body.addView(UiKit.sectionHeader(context, "Layout"))
        body.addView(UiKit.pillButton(context, "Tidy grid", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_SUBTLE) {
            app.prefs.tidyHomeLayout()
            app.prefs.syncCurrentToActiveProfile()
            refresh(forceRebuild = true)
            SlideNotice.show(context, "Home layout tidied", "grid")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })
        body.addView(UiKit.spacer(context, 6))
        body.addView(UiKit.pillButton(context, "Reset layout", UiKit.DANGER_FAINT, UiKit.COLOR_DANGER) {
            app.prefs.resetAllLayoutPositions()
            app.prefs.syncCurrentToActiveProfile()
            refresh(forceRebuild = true)
            rebuildSidebarContent()
            SlideNotice.show(context, "Home layout reset", "restore")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })
    }

    private fun statChip(value: String, label: String, color: Int): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(UiKit.label(context, value, 13.5f, color, bold = true))
            addView(UiKit.label(context, label, 10f, UiKit.TEXT_SECONDARY))
        }
    }
}
