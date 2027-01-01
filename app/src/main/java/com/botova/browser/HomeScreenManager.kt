package com.botova.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

object MediaWidgetVisibilityPolicy {
    fun shouldShow(widgetEnabled: Boolean, isMusicActive: Boolean, isEditing: Boolean): Boolean {
        if (!widgetEnabled) return false
        return isEditing || isMusicActive
    }
}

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

/**
 * Clean, Chrome/Safari-style New Tab Page:
 * - Quiet top-left Library pill (Bookmarks, History & one-tap Clear Data).
 * - Calm, centered clock & date header (no duplicate center search bar; omnibar handles search).
 * - Auto-aligned 4-column shortcut grid with an inline "+" tile and long-press removal.
 * - Full wallpaper and light/dark theme support with zero launcher-style widget bloat.
 */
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
    private val onPrivateSearchToggled: () -> Unit = {},
    private val onOpenSideTab: (initialTab: Int) -> Unit = {}
) {
    var isEditing: Boolean = false
        private set

    private var builtKey: String = ""
    private var clockTv: TextView? = null
    private var dateTv: TextView? = null
    @Volatile private var cachedWallpaperBitmap: Bitmap? = null
    @Volatile private var cachedWallpaperTs: Long = -1L
    @Volatile private var wallpaperDecodeTsInFlight: Long = -1L
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var destroyed = false

    fun enterEditMode() {
        if (!isEditing) {
            isEditing = true
            refresh(forceRebuild = true)
            SlideNotice.show(context, "Tap any shortcut to remove it", "edit")
        }
    }

    fun exitEditMode() {
        if (isEditing) {
            isEditing = false
            refresh(forceRebuild = true)
        }
    }

    fun onImeVisibilityChanged(imeBottomPx: Int) {
        // Structured ScrollView layout adapts cleanly without coordinate shifting.
    }

    fun refreshStatsAndClock() {
        val now = Date()
        val timeFmt = if (app.prefs.clockUse24Hour) "HH:mm" else "h:mm"
        clockTv?.text = SimpleDateFormat(timeFmt, Locale.getDefault()).format(now)
        dateTv?.text = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now)
    }

    fun destroy() {
        destroyed = true
        bgExecutor.shutdownNow()
        cachedWallpaperBitmap = null
    }

    fun refresh(forceRebuild: Boolean = false) {
        if (destroyed) return
        val activeTab = app.tabManager.getActiveTab()
        val isPrivate = activeTab?.isPrivate == true
        val shortcuts = app.prefs.getHomeShortcuts()
        val customTs = if (app.prefs.wallpaper == WallpaperOption.CUSTOM) {
            app.prefs.customWallpaperFile().lastModified()
        } else 0L
        val shortcutSig = shortcuts.joinToString(",") { "${it.id}:${it.title}:${it.url}" }
        val homeSchema = app.prefs.activeUiThemeSpec().home
        val homeSchemaSig = "${homeSchema.columns}:${homeSchema.widgets.joinToString(",")}"
        val key = "${app.prefs.wallpaper.id}|$customTs|${app.prefs.accent.id}|$isPrivate|${UiKit.isLightMode}|${app.prefs.uiDensity.id}|${app.prefs.clockUse24Hour}|$isEditing|$shortcutSig|$homeSchemaSig"
        if (!forceRebuild && key == builtKey && homeOverlay.childCount > 0) {
            refreshStatsAndClock()
            return
        }
        builtKey = key

        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        val textOnWp = if (UiKit.isLightMode) UiKit.TEXT_PRIMARY else Color.WHITE
        val subOnWp = if (UiKit.isLightMode) UiKit.TEXT_SECONDARY else Color.argb(190, 255, 255, 255)

        homeOverlay.removeAllViews()
        applyWallpaper(isPrivate)

        val rootFrame = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Scrollable centered content column
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(
                UiKit.dp(context, 20),
                UiKit.dp(context, 76),
                UiKit.dp(context, 20),
                UiKit.dp(context, 36)
            )
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Calm centered clock & date header
        val clock = TextView(context).apply {
            textSize = 44f
            setTextColor(textOnWp)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
            letterSpacing = -0.02f
        }
        val date = TextView(context).apply {
            textSize = 13f
            setTextColor(subOnWp)
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 32))
        }
        clockTv = clock
        dateTv = date
        refreshStatsAndClock()

        // Auto-aligned shortcut grid (columns come from .botova-ui home.columns) + inline "+" tile
        val gridWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val tiles = mutableListOf<View>()
        shortcuts.forEach { sc ->
            tiles.add(buildShortcutTile(sc, accent, soft, textOnWp))
        }
        tiles.add(buildAddShortcutTile(accent, subOnWp))

        val cols = homeSchema.columns.coerceIn(3, 5)
        var i = 0
        while (i < tiles.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = UiKit.dp(context, 16)
                }
            }
            for (c in 0 until cols) {
                val tile = tiles.getOrNull(i + c)
                if (tile != null) {
                    tile.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    row.addView(tile)
                } else {
                    row.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                    })
                }
            }
            gridWrap.addView(row)
            i += cols
        }
        scroll.addView(content)
        rootFrame.addView(scroll)

        // Top-left quiet Library pill (Bookmarks, History & Quick Clear)
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                setMargins(UiKit.dp(context, 14), UiKit.dp(context, 14), UiKit.dp(context, 14), 0)
            }
        }

        val libraryPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 14, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 11), UiKit.dp(context, 7), UiKit.dp(context, 12), UiKit.dp(context, 7))
            contentDescription = "Open bookmarks and history"
            setOnClickListener { AnimKit.animateTap(this) { onOpenSideTab(0) } }
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("bookmark", accent))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 14), UiKit.dp(context, 14)).apply {
                    marginEnd = UiKit.dp(context, 6)
                }
            })
            addView(UiKit.label(context, "Library", 12f, UiKit.TEXT_PRIMARY, bold = true))
        }

        // Widget order from .botova-ui home.widgets. The default pack keeps the classic
        // top-left Library pill; custom orders place widgets in the content column.
        val legacyHome = homeSchema.widgets == UiThemeSpec.DEFAULT_HOME_WIDGETS
        if (legacyHome) {
            content.addView(clock)
            content.addView(date)
            content.addView(gridWrap)
            topRow.addView(libraryPill)
        } else {
            val clockBlock = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(clock)
                addView(date)
            }
            val seen = HashSet<String>()
            homeSchema.widgets.ifEmpty { UiThemeSpec.DEFAULT_HOME_WIDGETS }.forEach { widgetId ->
                if (!seen.add(widgetId)) return@forEach
                when (widgetId) {
                    "clock" -> content.addView(clockBlock)
                    "library" -> {
                        (libraryPill.layoutParams as? LinearLayout.LayoutParams)?.let {
                            it.bottomMargin = UiKit.dp(context, 18)
                        }
                        content.addView(libraryPill)
                    }
                    "shortcuts" -> content.addView(gridWrap)
                }
            }
        }

        topRow.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })

        if (isEditing) {
            topRow.addView(UiKit.pillButton(context, "Done", accent, UiKit.ON_ACCENT) {
                exitEditMode()
            })
        } else if (isPrivate) {
            val privBadge = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.roundedBg(context, Color.argb(40, 168, 85, 247), 14, Color.rgb(192, 132, 252))
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 6), UiKit.dp(context, 10), UiKit.dp(context, 6))
                addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("incognito", Color.rgb(192, 132, 252)))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 13), UiKit.dp(context, 13)).apply {
                        marginEnd = UiKit.dp(context, 5)
                    }
                })
                addView(UiKit.label(context, "Private", 11.5f, Color.rgb(192, 132, 252), bold = true))
            }
            topRow.addView(privBadge)
        }

        if (topRow.childCount > 1) rootFrame.addView(topRow)
        homeOverlay.addView(rootFrame)
    }

    private fun buildShortcutTile(
        shortcut: HomeShortcutItem,
        accent: Int,
        soft: Int,
        labelColor: Int
    ): View {
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
            setOnTouchListener { _, event ->
                if (!isEditing && event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    app.speculativeConnect(shortcut.url)
                }
                false
            }
            setOnClickListener {
                AnimKit.animateTap(this) {
                    if (isEditing) {
                        confirmRemoveShortcut(shortcut)
                    } else {
                        onNavigate(shortcut.url)
                    }
                }
            }
            setOnLongClickListener {
                confirmRemoveShortcut(shortcut)
                true
            }
        }

        val badgeSize = UiKit.dp(context, 52)
        val badgeFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(badgeSize, badgeSize).apply {
                bottomMargin = UiKit.dp(context, 6)
            }
        }

        val initial = shortcut.title.trim().firstOrNull()?.uppercaseChar()?.toString()
            ?: shortcut.url.removePrefix("https://").removePrefix("http://").removePrefix("www.")
                .firstOrNull()?.uppercaseChar()?.toString()
            ?: "?"

        val iconBox = FrameLayout(context).apply {
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 16, UiKit.BORDER_SUBTLE)
            layoutParams = FrameLayout.LayoutParams(badgeSize, badgeSize)
            addView(TextView(context).apply {
                text = initial
                textSize = 18f
                setTextColor(accent)
                gravity = Gravity.CENTER
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            })
        }
        badgeFrame.addView(iconBox)

        if (isEditing) {
            val removeDot = ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", Color.WHITE))
                background = UiKit.roundedBg(context, UiKit.COLOR_DANGER, 10)
                setPadding(UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3))
                layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18), Gravity.TOP or Gravity.END)
            }
            badgeFrame.addView(removeDot)
        }

        val titleTv = TextView(context).apply {
            text = shortcut.title.ifBlank { shortcut.url }
            textSize = 11.5f
            setTextColor(labelColor)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        tile.addView(badgeFrame)
        tile.addView(titleTv)
        return tile
    }

    private fun buildAddShortcutTile(accent: Int, labelColor: Int): View {
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
            contentDescription = "Add shortcut"
            setOnClickListener {
                AnimKit.animateTap(this) {
                    onAddShortcutRequested {
                        app.prefs.syncCurrentToActiveProfile()
                        refresh(forceRebuild = true)
                    }
                }
            }
        }
        val badgeSize = UiKit.dp(context, 52)
        val iconBox = FrameLayout(context).apply {
            background = UiKit.roundedBg(context, UiKit.BG_GLASS, 16, UiKit.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(badgeSize, badgeSize).apply {
                bottomMargin = UiKit.dp(context, 6)
            }
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("plus", accent))
                layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 20), UiKit.dp(context, 20), Gravity.CENTER)
            })
        }
        val titleTv = TextView(context).apply {
            text = "Add"
            textSize = 11.5f
            setTextColor(labelColor)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        tile.addView(iconBox)
        tile.addView(titleTv)
        return tile
    }

    private fun confirmRemoveShortcut(shortcut: HomeShortcutItem) {
        val msg = UiKit.label(
            context,
            "Remove \"${shortcut.title.ifBlank { shortcut.url }}\" from your home screen?",
            13f,
            UiKit.TEXT_SECONDARY
        )
        UiKit.showModalDialog(
            context = context,
            title = "Remove shortcut",
            content = msg,
            positiveText = "Remove",
            negativeText = "Cancel",
            accentColor = UiKit.COLOR_DANGER,
            onPositive = {
                app.prefs.removeHomeShortcutById(shortcut.id)
                app.prefs.syncCurrentToActiveProfile()
                refresh(forceRebuild = true)
                SlideNotice.show(context, "Shortcut removed", "trash")
            }
        )
    }

    private fun applyWallpaper(isPrivate: Boolean) {
        if (isPrivate) {
            homeOverlay.setBackgroundColor(UiKit.BG_BASE)
            return
        }
        val wp = app.prefs.wallpaper
        if (wp == WallpaperOption.CUSTOM) {
            val file = app.prefs.customWallpaperFile()
            val ts = file.lastModified()
            if (file.exists() && cachedWallpaperBitmap != null && cachedWallpaperTs == ts) {
                homeOverlay.background = BitmapDrawable(context.resources, cachedWallpaperBitmap)
                return
            }
            homeOverlay.setBackgroundResource(WallpaperOption.OBSIDIAN_DUSK.drawableRes)
            if (file.exists() && wallpaperDecodeTsInFlight != ts) {
                wallpaperDecodeTsInFlight = ts
                bgExecutor.execute {
                    val bmp = try {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, bounds)
                        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                            null
                        } else {
                            val dm = context.resources.displayMetrics
                            val reqW = dm.widthPixels.coerceAtLeast(1)
                            val reqH = dm.heightPixels.coerceAtLeast(1)
                            // Decode close to the actual cover size. A fixed 2x width AND
                            // height budget can retain ~4x the pixels needed for the screen.
                            val screenAspect = reqW.toFloat() / reqH.toFloat()
                            val imageAspect = bounds.outWidth.toFloat() / bounds.outHeight.toFloat()
                            val coverW: Float
                            val coverH: Float
                            if (imageAspect > screenAspect) {
                                coverH = reqH.toFloat()
                                coverW = coverH * imageAspect
                            } else {
                                coverW = reqW.toFloat()
                                coverH = coverW / imageAspect
                            }
                            val decodeW = coverW * 1.20f
                            val decodeH = coverH * 1.20f
                            var sample = 1
                            while ((bounds.outWidth / sample) > decodeW ||
                                (bounds.outHeight / sample) > decodeH
                            ) {
                                sample *= 2
                            }
                            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                                inSampleSize = sample
                                inPreferredConfig = Bitmap.Config.RGB_565
                            })
                        }
                    } catch (_: Exception) { null }
                    if (bmp != null && !destroyed) {
                        val previous = cachedWallpaperBitmap
                        cachedWallpaperBitmap = bmp
                        cachedWallpaperTs = ts
                        uiHandler.post {
                            if (!destroyed && app.prefs.wallpaper == WallpaperOption.CUSTOM &&
                                file.exists() && file.lastModified() == ts
                            ) {
                                homeOverlay.background = BitmapDrawable(context.resources, bmp)
                                if (previous != null && previous !== bmp && !previous.isRecycled) {
                                    previous.recycle()
                                }
                            } else {
                                if (bmp !== cachedWallpaperBitmap && !bmp.isRecycled) bmp.recycle()
                                if (wallpaperDecodeTsInFlight == ts) wallpaperDecodeTsInFlight = -1L
                            }
                        }
                    } else {
                        bmp?.let { if (!it.isRecycled) it.recycle() }
                        if (wallpaperDecodeTsInFlight == ts) wallpaperDecodeTsInFlight = -1L
                    }
                }
            }
        } else {
            homeOverlay.setBackgroundResource(wp.drawableRes)
        }
    }
}
