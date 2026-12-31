package com.botova.browser

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.mozilla.geckoview.StorageController

/**
 * Slide-out Side Tab for Bookmarks, History, and one-tap Quick Clear
 * (Clear History, Clear Cookies, Clear All).
 */
class HomeSideTabController(
    private val context: Context,
    private val app: BotovaApp,
    private val host: FrameLayout,
    private val onNavigate: (String) -> Unit,
    private val onDataChanged: () -> Unit
) {
    var isOpen: Boolean = false
        private set

    private var activeTab: Int = 0 // 0 = Bookmarks, 1 = History
    private var rootOverlay: FrameLayout? = null
    private var drawerPanel: LinearLayout? = null
    private var listContainer: LinearLayout? = null
    private var tabBookmarksBtn: TextView? = null
    private var tabHistoryBtn: TextView? = null
    private var countLabel: TextView? = null

    fun open(initialTab: Int = 0) {
        activeTab = initialTab.coerceIn(0, 1)
        if (isOpen && rootOverlay != null) {
            refreshContent()
            return
        }
        UiKit.syncTheme(context, app.prefs)
        isOpen = true
        host.removeAllViews()
        host.visibility = View.VISIBLE

        val dm = context.resources.displayMetrics
        val sideSchema = app.prefs.activeUiThemeSpec().sideTab
        val onRight = sideSchema.side == "right"
        val style = sideSchema.style.ifBlank { "drawer" }
        val widthPct = sideSchema.widthPercent.coerceIn(60, 95)
        val drawerW = if (style == "full") dm.widthPixels else
            (dm.widthPixels * (widthPct / 100f)).toInt().coerceIn(UiKit.dp(context, 220), dm.widthPixels)
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex

        val scrim = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(128, 0, 0, 0))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { close() }
        }

        val panelRadius = if (style == "full") 0 else if (style == "floating") 20 else 18
        val panelMargins = when (style) {
            "full" -> 0
            "floating" -> UiKit.dp(context, 10)
            else -> UiKit.dp(context, 8)
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = if (style == "full") {
                android.graphics.drawable.ColorDrawable(UiKit.BG_SURFACE)
            } else {
                UiKit.roundedBg(context, if (style == "floating") UiKit.BG_GLASS else UiKit.BG_SURFACE, panelRadius, UiKit.BORDER_LIGHT)
            }
            elevation = if (style == "full") 0f else UiKit.dp(context, 14).toFloat()
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                if (style == "full") FrameLayout.LayoutParams.MATCH_PARENT else drawerW,
                FrameLayout.LayoutParams.MATCH_PARENT,
                if (onRight) Gravity.END else Gravity.START
            ).apply {
                val vertical = if (style == "full") 0 else UiKit.dp(context, 12)
                topMargin = vertical
                bottomMargin = vertical
                if (!onRight) marginStart = panelMargins else marginEnd = panelMargins
            }
            setPadding(UiKit.dp(context, 14), UiKit.dp(context, 14), UiKit.dp(context, 14), UiKit.dp(context, 12))
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(UiKit.label(context, "Library", 16f, UiKit.TEXT_PRIMARY, bold = true))
        val cntTv = UiKit.label(context, "", 11f, UiKit.TEXT_MUTED)
        countLabel = cntTv
        titleCol.addView(cntTv)
        header.addView(titleCol)

        val closeBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 10, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32))
            contentDescription = "Close side tab"
            setOnClickListener { AnimKit.animateTap(this) { close() } }
        }
        header.addView(closeBtn)
        panel.addView(header)
        panel.addView(UiKit.spacer(context, 10))

        // Segmented switcher: Bookmarks | History
        val segRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 12, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val bmTab = UiKit.label(context, "Bookmarks", 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(context, 8), 0, UiKit.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                activeTab = 0
                refreshContent()
            }
        }
        val histTab = UiKit.label(context, "History", 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, UiKit.dp(context, 8), 0, UiKit.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                activeTab = 1
                refreshContent()
            }
        }
        tabBookmarksBtn = bmTab
        tabHistoryBtn = histTab
        segRow.addView(bmTab)
        segRow.addView(histTab)
        panel.addView(segRow)
        panel.addView(UiKit.spacer(context, 10))

        // One-tap Quick Clear strip (History | Cookies | Clear All)
        val quickRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        fun quickChip(label: String, danger: Boolean, onTap: () -> Unit): TextView {
            return UiKit.label(
                context,
                label,
                11f,
                if (danger) UiKit.COLOR_DANGER else UiKit.TEXT_PRIMARY,
                bold = true
            ).apply {
                gravity = Gravity.CENTER
                background = UiKit.roundedBg(
                    context,
                    if (danger) Color.argb(32, 244, 63, 94) else UiKit.BG_CARD,
                    10,
                    if (danger) UiKit.COLOR_DANGER else UiKit.BORDER_SUBTLE
                )
                setPadding(UiKit.dp(context, 8), UiKit.dp(context, 7), UiKit.dp(context, 8), UiKit.dp(context, 7))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { AnimKit.animateTap(this, onTap) }
            }
        }
        val clearHistBtn = quickChip("Clear history", false) {
            app.prefs.clearHistory()
            SlideNotice.show(context, "History cleared", "trash")
            refreshContent()
            onDataChanged()
        }
        val clearCookiesBtn = quickChip("Clear cookies", false) {
            clearCookiesOnly()
            SlideNotice.show(context, "Cookies cleared", "shield")
            onDataChanged()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = UiKit.dp(context, 6)
        }
        val clearAllBtn = quickChip("Clear all", true) {
            app.prefs.clearHistory()
            clearCookiesAndSiteData()
            SlideNotice.show(context, "History & cookies cleared", "trash", UiKit.COLOR_DANGER)
            refreshContent()
            onDataChanged()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = UiKit.dp(context, 6)
        }
        quickRow.addView(clearHistBtn)
        quickRow.addView(clearCookiesBtn)
        quickRow.addView(clearAllBtn)
        panel.addView(quickRow)
        panel.addView(UiKit.spacer(context, 10))

        // Scrollable list body
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        listContainer = body
        scroll.addView(body)
        panel.addView(scroll)

        scrim.addView(panel)
        host.addView(scrim)
        rootOverlay = scrim
        drawerPanel = panel

        refreshContent()

        panel.translationX = if (onRight) drawerW.toFloat() else -drawerW.toFloat()
        panel.alpha = 0.7f
        panel.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(220L)
            .setInterpolator(AnimKit.EMPHASIZED_DECEL)
            .start()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        val panel = drawerPanel
        val w = (panel?.width ?: UiKit.dp(context, 300)).toFloat()
        val onRight = app.prefs.activeUiThemeSpec().sideTab.side == "right"
        if (panel != null) {
            panel.animate()
                .translationX(if (onRight) w else -w)
                .alpha(0f)
                .setDuration(170L)
                .withEndAction {
                    if (!isOpen) {
                        host.removeAllViews()
                        host.visibility = View.GONE
                        rootOverlay = null
                        drawerPanel = null
                        listContainer = null
                    }
                }
                .start()
        } else {
            host.removeAllViews()
            host.visibility = View.GONE
            rootOverlay = null
            drawerPanel = null
            listContainer = null
        }
    }

    fun refreshContent() {
        val body = listContainer ?: return
        body.removeAllViews()
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex

        tabBookmarksBtn?.apply {
            background = if (activeTab == 0) UiKit.roundedBg(context, soft, 9, accent) else null
            setTextColor(if (activeTab == 0) accent else UiKit.TEXT_SECONDARY)
        }
        tabHistoryBtn?.apply {
            background = if (activeTab == 1) UiKit.roundedBg(context, soft, 9, accent) else null
            setTextColor(if (activeTab == 1) accent else UiKit.TEXT_SECONDARY)
        }

        if (activeTab == 0) {
            val bookmarks = app.prefs.getBookmarks()
            countLabel?.text = "${bookmarks.size} saved bookmarks"
            if (bookmarks.isEmpty()) {
                body.addView(emptyStateCard("No bookmarks yet", "Tap the star icon on any page to save it here."))
                return
            }
            bookmarks.forEach { bm ->
                body.addView(
                    itemRow(
                        title = bm.title.ifBlank { ShortcutPolicy.displayHost(bm.url) },
                        subtitle = bm.url,
                        iconKind = "bookmark",
                        accent = accent,
                        onOpen = {
                            close()
                            onNavigate(bm.url)
                        },
                        onDelete = {
                            app.prefs.toggleBookmark(bm.title, bm.url)
                            SlideNotice.show(context, "Bookmark removed", "bookmark")
                            refreshContent()
                            onDataChanged()
                        }
                    )
                )
            }
        } else {
            val history = app.prefs.getHistory()
            countLabel?.text = "${history.size} recent pages"
            if (history.isEmpty()) {
                body.addView(emptyStateCard("No history yet", "Pages you visit appear here for quick access."))
                return
            }
            history.take(80).forEach { entry ->
                body.addView(
                    itemRow(
                        title = entry.title.ifBlank { ShortcutPolicy.displayHost(entry.url) },
                        subtitle = entry.url,
                        iconKind = "history",
                        accent = accent,
                        onOpen = {
                            close()
                            onNavigate(entry.url)
                        },
                        onDelete = null
                    )
                )
            }
        }
    }

    private fun emptyStateCard(title: String, subtitle: String): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 14, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 16), UiKit.dp(context, 24), UiKit.dp(context, 16), UiKit.dp(context, 24))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(context, 8) }
            addView(UiKit.label(context, title, 13.5f, UiKit.TEXT_PRIMARY, bold = true))
            addView(UiKit.spacer(context, 4))
            addView(UiKit.label(context, subtitle, 11.5f, UiKit.TEXT_MUTED).apply {
                gravity = Gravity.CENTER
            })
        }
    }

    private fun itemRow(
        title: String,
        subtitle: String,
        iconKind: String,
        accent: Int,
        onOpen: () -> Unit,
        onDelete: (() -> Unit)?
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 9), UiKit.dp(context, 8), UiKit.dp(context, 9))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = UiKit.dp(context, 7) }
            setOnClickListener { AnimKit.animateTap(this, onOpen) }
        }
        row.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable(iconKind, accent))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 16), UiKit.dp(context, 16)).apply {
                marginEnd = UiKit.dp(context, 10)
            }
        })
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(UiKit.label(context, title, 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        textCol.addView(UiKit.label(context, subtitle, 10.5f, UiKit.TEXT_MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(textCol)

        if (onDelete != null) {
            row.addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_MUTED))
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
                contentDescription = "Remove $title"
                setOnClickListener { AnimKit.animateTap(this, onDelete) }
            })
        }
        return row
    }

    private fun clearCookiesOnly() {
        try {
            if (app.isGeckoReady()) {
                app.geckoRuntime.storageController.clearData(StorageController.ClearFlags.COOKIES)
            }
        } catch (_: Exception) {}
    }

    private fun clearCookiesAndSiteData() {
        try {
            if (app.isGeckoReady()) {
                app.geckoRuntime.storageController.clearData(
                    StorageController.ClearFlags.COOKIES or
                        StorageController.ClearFlags.SITE_DATA or
                        StorageController.ClearFlags.ALL_CACHES
                )
            }
        } catch (_: Exception) {}
    }
}
