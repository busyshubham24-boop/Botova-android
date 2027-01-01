package com.botova.browser

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * 2-column visual Tab Grid with top-fitted page screenshots, Home wallpaper previews,
 * memory telemetry, private tabs, single-tap memory clearing, and smooth in-place
 * tab closing + active-tab switch animations without dismissing the tab display.
 */
class TabSwitcherDialog(
    private val context: Context,
    private val app: BotovaApp,
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit,
    private val onNewTab: (isPrivate: Boolean) -> Unit,
    private val onBurnAll: () -> Unit
) {
    companion object {
        private val previewHandler = Handler(Looper.getMainLooper())
        private val previewExecutor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "botova-tab-preview").apply { isDaemon = true }
        }
    }

    fun show() {
        UiKit.syncTheme(context, app.prefs)
        val dialog = Dialog(context, R.style.BotovaDrawerDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex

        val scrim = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { AnimKit.animateSheetExit(getChildAt(0)) { dialog.dismiss() } }
        }
        val panelW = (context.resources.displayMetrics.widthPixels * 0.94f).toInt()
        val savedPos = app.prefs.getPanelPos("tabs")
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 20, UiKit.BORDER_SUBTLE)
            elevation = UiKit.dp(context, 14).toFloat()
            setPadding(UiKit.sdp(context, 14), UiKit.sdp(context, 14), UiKit.sdp(context, 14), UiKit.sdp(context, 14))
            layoutParams = if (savedPos != null) {
                FrameLayout.LayoutParams(panelW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
            } else {
                FrameLayout.LayoutParams(panelW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = UiKit.dp(context, 12)
                }
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val countTitle: TextView = UiKit.label(context, "", 17f, UiKit.TEXT_PRIMARY, bold = true)
        val ramSubtitle: TextView = UiKit.label(context, "", 11.5f, UiKit.TEXT_SECONDARY)
        titleCol.addView(countTitle)
        titleCol.addView(ramSubtitle)
        header.addView(titleCol)

        fun updateHeaderStats() {
            val ram = app.tabManager.getRamSnapshot()
            val tabCount = app.tabManager.tabs.size
            countTitle.text = "$tabCount ${if (tabCount == 1) "Tab" else "Tabs"}"
            ramSubtitle.text = "${ram.jvmUsedMb + ram.nativeUsedMb} MB used  |  ${ram.liveTabs} active, ${ram.hibernatedTabs} sleeping"
        }
        updateHeaderStats()

        val freeBtn = UiKit.pillButton(context, "Free memory", soft, accent) {}
        freeBtn.setOnClickListener {
            AnimKit.animateTap(freeBtn) {
                freeBtn.isEnabled = false
                freeBtn.text = "Clearing..."
                app.tabManager.trimMemory { count, finalMb ->
                    updateHeaderStats()
                    freeBtn.isEnabled = true
                    freeBtn.text = "Free memory"
                    SlideNotice.show(context, "Cleared cache ($finalMb MB, $count sleeping)", "check")
                }
            }
        }
        val moveBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("move", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 9, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30)).apply {
                marginStart = UiKit.dp(context, 6)
            }
        }
        UiKit.attachPanelDrag(header, root, scrim) { nx, ny -> app.prefs.setPanelPos("tabs", nx, ny) }
        UiKit.attachPanelDrag(moveBtn, root, scrim) { nx, ny -> app.prefs.setPanelPos("tabs", nx, ny) }
        val closeSheetBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 9, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            UiKit.setA11yLabel(this, "Close tabs")
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30)).apply {
                marginStart = UiKit.dp(context, 6)
            }
            setOnClickListener {
                AnimKit.animateSheetExit(root) { dialog.dismiss() }
            }
        }
        header.addView(freeBtn)
        header.addView(moveBtn)
        header.addView(closeSheetBtn)
        root.addView(header)
        root.addView(UiKit.spacer(context, 10))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (context.resources.displayMetrics.heightPixels * 0.50f).toInt()
            )
        }
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var tabSnapshot = emptyList<TabItem>()
        var renderedTabCount = 0
        var pendingHighlightId: String? = null
        lateinit var renderGrid: (highlightActiveId: String?) -> Unit

        fun appendMoreTabRows() {
            if (renderedTabCount >= tabSnapshot.size) return
            // Keep the initial tab-switcher frame light. Only build the next six rows
            // when the user approaches the end of the content already rendered.
            val end = (renderedTabCount + 12).coerceAtMost(tabSnapshot.size)
            var idx = renderedTabCount
            while (idx < end) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                for (column in 0 until 2) {
                    val tab = tabSnapshot.getOrNull(idx + column)
                    if (tab != null) {
                        val card = buildTabCard(
                            tab = tab,
                            dialog = dialog,
                            accent = accent,
                            soft = soft,
                            onClosedInPlace = { closedId ->
                                val prevActiveId = app.tabManager.activeTabId
                                onCloseTab(closedId)
                                val newActiveId = app.tabManager.activeTabId
                                renderGrid(if (newActiveId != prevActiveId) newActiveId else null)
                            }
                        )
                        card.layoutParams = LinearLayout.LayoutParams(
                            0,
                            UiKit.dp(context, 196),
                            1f
                        ).apply {
                            if (column == 0) marginEnd = UiKit.dp(context, 8)
                        }
                        row.addView(card)
                        if (pendingHighlightId == tab.id) {
                            AnimKit.animateTabSwitch(card, direction = 1)
                            pendingHighlightId = null
                        }
                    } else {
                        row.addView(View(context).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                        })
                    }
                }
                grid.addView(row)
                grid.addView(UiKit.spacer(context, 8))
                idx += 2
            }
            renderedTabCount = end
        }

        renderGrid = { highlightActiveId ->
            grid.removeAllViews()
            scroll.scrollTo(0, 0)
            updateHeaderStats()
            tabSnapshot = app.tabManager.tabs.toList()
            renderedTabCount = 0
            pendingHighlightId = highlightActiveId
            appendMoreTabRows()
            scroll.post {
                if (scroll.isShown && renderedTabCount < tabSnapshot.size) {
                    val content = scroll.getChildAt(0)
                    val remaining = (content?.bottom ?: 0) - scroll.height
                    if (remaining <= scroll.height) appendMoreTabRows()
                }
            }
        }

        scroll.addView(grid)
        scroll.setOnScrollChangeListener { view, _, scrollY, _, _ ->
            val content = (view as? ScrollView)?.getChildAt(0) ?: return@setOnScrollChangeListener
            val remaining = content.bottom - (view.height + scrollY)
            if (remaining <= view.height * 1.5f) appendMoreTabRows()
        }
        renderGrid(null)
        root.addView(scroll)
        root.addView(UiKit.spacer(context, 10))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(UiKit.pillButton(context, "New tab", accent, UiKit.ON_ACCENT) {
            dialog.dismiss()
            onNewTab(false)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        actions.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 8), 1) })
        actions.addView(UiKit.pillButton(context, "Private", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_SUBTLE) {
            dialog.dismiss()
            onNewTab(true)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        actions.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 8), 1) })
        val moreBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("more_vert", UiKit.TEXT_PRIMARY))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, UiKit.BORDER_SUBTLE, 1)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
            UiKit.setA11yLabel(this, "More tab options")
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 42), UiKit.dp(context, 42))
            setOnClickListener { anchor ->
                AnimKit.animateSelectionPop(this)
                val menuBox = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 14, UiKit.BORDER_SUBTLE, 1)
                    elevation = UiKit.dp(context, 12).toFloat()
                    setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
                }
                val popup = PopupWindow(
                    menuBox,
                    UiKit.dp(context, 224),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    true
                ).apply {
                    isOutsideTouchable = true
                    elevation = UiKit.dp(context, 12).toFloat()
                }

                fun addMenuOption(icon: String, label: String, color: Int, onClick: () -> Unit) {
                    if (menuBox.childCount > 0) menuBox.addView(UiKit.divider(context, 10))
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
                        setOnClickListener {
                            AnimKit.animateTap(this) {
                                popup.dismiss()
                                onClick()
                            }
                        }
                    }
                    row.addView(ImageView(context).apply {
                        setImageDrawable(UiKit.iconDrawable(icon, color))
                        layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 16), UiKit.dp(context, 16)).apply {
                            marginEnd = UiKit.dp(context, 10)
                        }
                    })
                    row.addView(UiKit.label(context, label, 13f, color, bold = true))
                    menuBox.addView(row)
                }

                addMenuOption("lock", "Clear cookies & site data…", UiKit.TEXT_PRIMARY) {
                    CookieDialogs.showClearBrowsingDataDialog(context, app)
                }
                addMenuOption("moon", "Sleep background tabs", UiKit.TEXT_PRIMARY) {
                    val slept = app.tabManager.hibernateBackgroundTabs()
                    renderGrid(null)
                    SlideNotice.show(
                        context,
                        if (slept > 0) "Put $slept background tab(s) to sleep" else "No active background tabs to sleep",
                        "check"
                    )
                }
                addMenuOption("trash", "Clear all tabs", UiKit.COLOR_DANGER) {
                    val confirm = UiKit.label(
                        context,
                        "Close all open tabs and clear browsing data? This cannot be undone.",
                        13f,
                        UiKit.TEXT_SECONDARY
                    )
                    UiKit.showModalDialog(
                        context = context,
                        title = "Clear all tabs?",
                        content = confirm,
                        positiveText = "Clear all",
                        negativeText = "Cancel",
                        accentColor = UiKit.COLOR_DANGER,
                        onPositive = {
                            dialog.dismiss()
                            onBurnAll()
                        }
                    )
                }

                menuBox.measure(
                    View.MeasureSpec.makeMeasureSpec(UiKit.dp(context, 224), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
                val xOff = anchor.width - UiKit.dp(context, 224)
                val yOff = -(anchor.height + menuBox.measuredHeight + UiKit.dp(context, 8))
                popup.showAsDropDown(anchor, xOff, yOff)
            }
        }
        actions.addView(moreBtn)
        root.addView(actions)

        // Compute guaranteed safe-area insets from both the host Activity's live root insets
        // and Android system bar dimens so 3-button and gesture nav bars never overlap the
        // bottom action row even if a Dialog window reports zero insets on OEM Android 15/16.
        val hostActivityInsets = (context as? Activity)?.window?.decorView?.let { decor ->
            ViewCompat.getRootWindowInsets(decor)?.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
        }
        val statusResId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val navResId = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val fallbackTop = if (statusResId > 0) context.resources.getDimensionPixelSize(statusResId) else UiKit.dp(context, 32)
        val fallbackBottom = if (navResId > 0) context.resources.getDimensionPixelSize(navResId) else UiKit.dp(context, 48)
        val extraBottomBreath = UiKit.dp(context, 10)

        fun applySafePadding(left: Int, top: Int, right: Int, bottom: Int) {
            val safeTop = maxOf(top, hostActivityInsets?.top ?: 0, fallbackTop)
            val safeBottom = maxOf(bottom, hostActivityInsets?.bottom ?: 0, fallbackBottom) + extraBottomBreath
            val safeLeft = maxOf(left, hostActivityInsets?.left ?: 0)
            val safeRight = maxOf(right, hostActivityInsets?.right ?: 0)
            scrim.setPadding(safeLeft, safeTop, safeRight, safeBottom)
            if (savedPos != null && scrim.width > 0 && root.height > 0) {
                val minX = safeLeft.toFloat()
                val maxX = (scrim.width - safeRight - root.width).coerceAtLeast(safeLeft).toFloat()
                val minY = safeTop.toFloat()
                val maxY = (scrim.height - safeBottom - root.height).coerceAtLeast(safeTop).toFloat()
                root.x = savedPos.first.coerceIn(minX, maxX)
                root.y = savedPos.second.coerceIn(minY, maxY)
            }
        }

        applySafePadding(0, 0, 0, 0)
        ViewCompat.setOnApplyWindowInsetsListener(scrim) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            applySafePadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        scrim.addView(root)
        dialog.setContentView(scrim)
        dialog.window?.let { win ->
            WindowCompat.setDecorFitsSystemWindows(win, false)
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        dialog.setOnShowListener {
            SlideNotice.bindDialogWindow(dialog.window)
            ViewCompat.requestApplyInsets(scrim)
        }
        dialog.setOnDismissListener { SlideNotice.unbindDialogWindow(dialog.window) }
        dialog.show()
        if (savedPos != null) {
            root.post {
                val minX = scrim.paddingLeft.toFloat()
                val maxX = (scrim.width - scrim.paddingRight - root.width).coerceAtLeast(scrim.paddingLeft).toFloat()
                val minY = scrim.paddingTop.toFloat()
                val maxY = (scrim.height - scrim.paddingBottom - root.height).coerceAtLeast(scrim.paddingTop).toFloat()
                root.x = savedPos.first.coerceIn(minX, maxX)
                root.y = savedPos.second.coerceIn(minY, maxY)
            }
        } else {
            UiKit.animateSheetEntry(root)
        }
    }

    /** ImageView that scales a page screenshot cleanly to fit full width from the top edge */
    private fun createTopCropPreview(bmp: Bitmap): ImageView {
        return object : ImageView(context) {
            override fun setFrame(l: Int, t: Int, r: Int, b: Int): Boolean {
                val changed = super.setFrame(l, t, r, b)
                applyTopCropMatrix(this, bmp)
                return changed
            }
        }.apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.MATRIX
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
    }

    private fun applyTopCropMatrix(iv: ImageView, bmp: Bitmap) {
        val vw = iv.width.toFloat()
        val vh = iv.height.toFloat()
        if (vw <= 0f || vh <= 0f || bmp.width <= 0 || bmp.height <= 0) return
        val scale = maxOf(vw / bmp.width.toFloat(), vh / bmp.height.toFloat())
        val dx = (vw - bmp.width * scale) * 0.5f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, 0f)
        }
        iv.imageMatrix = matrix
    }

    private fun buildTabCard(
        tab: TabItem,
        dialog: Dialog,
        accent: Int,
        soft: Int,
        onClosedInPlace: (String) -> Unit
    ): LinearLayout {
        val isActive = tab.id == app.tabManager.activeTabId
        val borderColor = when {
            isActive -> accent
            tab.isPrivate -> UiKit.COLOR_WARN
            else -> UiKit.BORDER_LIGHT
        }

        val cardTitleText = tab.title.ifBlank { if (tab.isHome) "Home" else "Tab" }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = (if (tab.isPrivate) "Private tab: " else "Tab: ") + cardTitleText +
                when {
                    tab.isCrashed -> " (crashed, tap to reload)"
                    tab.isHibernated -> " (sleeping)"
                    else -> ""
                }
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 14, borderColor, if (isActive) 2 else 1)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            setOnClickListener {
                AnimKit.animateTap(this) {
                    dialog.dismiss()
                    onSelectTab(tab.id)
                }
            }
        }

        val host = try {
            (Uri.parse(tab.url).host ?: "").removePrefix("www.")
        } catch (_: Exception) { "" }
        val hostLetter = (host.firstOrNull() ?: 'B').uppercase()

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 2), 0, 0, UiKit.dp(context, 6))
        }
        val badge = UiKit.label(context, if (tab.isPrivate) "P" else hostLetter, 10f, if (tab.isPrivate) UiKit.COLOR_WARN else accent, bold = true).apply {
            gravity = Gravity.CENTER
            background = UiKit.roundedBg(context, soft, 6)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 19), UiKit.dp(context, 19)).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        }
        val title = UiKit.label(context, tab.title.ifBlank { if (tab.isHome) "Home" else host.ifBlank { "Tab" } }, 11.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            contentDescription = "Close tab: $cardTitleText"
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32))
            setOnClickListener {
                // Animate card removal and switch active tab without closing the tab display
                isEnabled = false
                AnimKit.animateViewRemove(card) {
                    onClosedInPlace(tab.id)
                }
            }
        }
        topBar.addView(badge)
        topBar.addView(title)
        topBar.addView(closeBtn)
        card.addView(topBar)

        val previewFrame = FrameLayout(context).apply {
            background = UiKit.roundedBg(context, UiKit.BG_BASE, 10, UiKit.BORDER_LIGHT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            clipToOutline = true
        }

        // Disk-backed previews are loaded asynchronously below. Never decode JPEGs
        // while the tab grid is being built on the main thread.
        val thumb = tab.thumbnail?.takeUnless { it.isRecycled }
        val needsDiskPreview = !tab.isPrivate && !tab.isHome &&
            thumb == null && !tab.previewFileName.isNullOrBlank()
        var previewPlaceholder: View? = null
        when {
            tab.isPrivate && !tab.isHome -> {
                val privCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                }
                privCol.addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("incognito", UiKit.COLOR_WARN))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
                })
                privCol.addView(UiKit.spacer(context, 6))
                privCol.addView(UiKit.label(context, "Private preview hidden", 10.5f, UiKit.TEXT_SECONDARY, bold = true))
                if (host.isNotEmpty()) {
                    privCol.addView(UiKit.label(context, host, 9.5f, UiKit.TEXT_MUTED))
                }
                previewFrame.addView(privCol)
            }
            !tab.isHome && thumb != null && !thumb.isRecycled -> {
                previewFrame.addView(createTopCropPreview(thumb))
                if (host.isNotEmpty()) {
                    val domainPill = UiKit.label(context, host, 9.5f, Color.WHITE, bold = true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        background = UiKit.roundedBg(context, UiKit.TAB_BADGE_BACKGROUND, 7)
                        setPadding(UiKit.dp(context, 7), UiKit.dp(context, 2), UiKit.dp(context, 7), UiKit.dp(context, 2))
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM or Gravity.START
                        ).apply {
                            setMargins(UiKit.dp(context, 6), 0, UiKit.dp(context, 6), UiKit.dp(context, 6))
                        }
                    }
                    previewFrame.addView(domainPill)
                }
            }
            tab.isHome -> {
                val wp = app.prefs.wallpaper
                val wpBmp = if (wp == WallpaperOption.CUSTOM && app.prefs.hasCustomWallpaper()) {
                    UiKit.getFileThumb(app.prefs.customWallpaperFile())
                } else {
                    UiKit.getWallpaperThumb(context, wp.drawableRes)
                }
                val bgIv = ImageView(context).apply {
                    if (wpBmp != null) setImageBitmap(wpBmp) else setImageResource(wp.drawableRes)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                previewFrame.addView(bgIv)
                val scrim = View(context).apply {
                    setBackgroundColor(UiKit.SCRIM)
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                previewFrame.addView(scrim)
                val centerCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER
                    )
                }
                centerCol.addView(ImageView(context).apply {
                    setImageResource(app.prefs.appIcon.mipmapRes)
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
                })
                centerCol.addView(UiKit.label(context, if (tab.isPrivate) "Private" else "Home", 10.5f, Color.WHITE, bold = true).apply {
                    setPadding(0, UiKit.dp(context, 4), 0, 0)
                })
                previewFrame.addView(centerCol)
            }
            else -> {
                val placeholder = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                val monogram = UiKit.label(context, hostLetter, 18f, accent, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = UiKit.roundedBg(context, soft, 12)
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 40), UiKit.dp(context, 40))
                }
                placeholder.addView(monogram)
                placeholder.addView(UiKit.spacer(context, 7))
                placeholder.addView(UiKit.label(context, host.ifBlank { "Web page" }, 11f, UiKit.TEXT_PRIMARY, bold = true).apply {
                    maxLines = 1
                    gravity = Gravity.CENTER
                    ellipsize = TextUtils.TruncateAt.END
                })
                val placeholderSub = when {
                    tab.pendingNavigationUrl != null || tab.pageStatus == TabPageStatus.WAITING_FOR_NETWORK.storageValue -> "Waiting for internet · page saved"
                    tab.isCrashed -> "Crashed · Tap to reload"
                    tab.isHibernated || tab.session == null ->
                        if (tab.hasRecordedPage && (thumb != null || tab.previewFileName != null)) "Sleeping · preview saved"
                        else "Sleeping"
                    tab.isLoading -> "Loading"
                    else -> "Page recorded"
                }
                placeholder.addView(UiKit.label(context, placeholderSub, 9.5f, if (tab.isCrashed) UiKit.COLOR_WARN else UiKit.TEXT_MUTED).apply {
                    setPadding(0, UiKit.dp(context, 2), 0, 0)
                })
                previewFrame.addView(placeholder)
                previewPlaceholder = placeholder
            }
        }

        val stateBadgeText = BrowserUiLabels.tabStateBadge(
            isActive = isActive,
            isPrivate = tab.isPrivate,
            isHibernated = tab.isHibernated,
            isCrashed = tab.isCrashed,
            isWaitingForNetwork = tab.pendingNavigationUrl != null ||
                tab.pageStatus == TabPageStatus.WAITING_FOR_NETWORK.storageValue
        )
        if (stateBadgeText != null) {
            val badgeColor = when {
                tab.isCrashed -> UiKit.COLOR_DANGER
                tab.pendingNavigationUrl != null || tab.pageStatus == TabPageStatus.WAITING_FOR_NETWORK.storageValue -> UiKit.COLOR_WARN
                tab.isPrivate -> UiKit.COLOR_WARN
                tab.isHibernated -> UiKit.TEXT_SECONDARY
                else -> accent
            }
            val statePill = UiKit.label(context, stateBadgeText, 8.5f, Color.WHITE, bold = true).apply {
                background = UiKit.roundedBg(context, badgeColor, 6)
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 2), UiKit.dp(context, 6), UiKit.dp(context, 2))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    setMargins(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), 0)
                }
            }
            previewFrame.addView(statePill)
        }
        card.addView(previewFrame)
        if (needsDiskPreview) {
            loadTabPreviewAsync(
                tab = tab,
                dialog = dialog,
                frame = previewFrame,
                placeholder = previewPlaceholder,
                host = host
            )
        }
        return card
    }

    private fun loadTabPreviewAsync(
        tab: TabItem,
        dialog: Dialog,
        frame: FrameLayout,
        placeholder: View?,
        host: String
    ) {
        val fileName = tab.previewFileName ?: return
        val key = "${tab.id}|$fileName"
        frame.tag = key

        // Queue against the view so the loader starts only after this grid item is attached.
        // This avoids racing dialog.show() and skips work entirely if the card is discarded first.
        frame.post frameReady@{
            if (!dialog.isShowing || !frame.isAttachedToWindow || frame.tag != key) {
                return@frameReady
            }
            try {
                previewExecutor.execute {
                    if (!dialog.isShowing || !frame.isAttachedToWindow || frame.tag != key) {
                        return@execute
                    }
                    val bitmap = try {
                        TabPreviewStore.load(
                            context.applicationContext,
                            tab.id,
                            fileName,
                            maxWidth = 360,
                            maxHeight = 720
                        )
                    } catch (_: Exception) {
                        null
                    }
                    previewHandler.post previewUpdate@{
                        val stillBelongs = bitmap != null &&
                            !bitmap.isRecycled &&
                            dialog.isShowing &&
                            frame.isAttachedToWindow &&
                            frame.tag == key &&
                            tab.previewFileName == fileName &&
                            app.tabManager.tabs.any { it.id == tab.id }
                        if (!stillBelongs) {
                            bitmap?.let { if (!it.isRecycled) it.recycle() }
                            return@previewUpdate
                        }
                        tab.thumbnail = bitmap
                        if (placeholder?.parent === frame) frame.removeView(placeholder)
                        frame.addView(createTopCropPreview(bitmap!!), 0)
                        if (host.isNotBlank()) {
                            val domainPill = UiKit.label(context, host, 9.5f, Color.WHITE, bold = true).apply {
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                                background = UiKit.roundedBg(context, UiKit.TAB_BADGE_BACKGROUND, 7)
                                setPadding(UiKit.dp(context, 7), UiKit.dp(context, 2), UiKit.dp(context, 7), UiKit.dp(context, 2))
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.WRAP_CONTENT,
                                    FrameLayout.LayoutParams.WRAP_CONTENT,
                                    Gravity.BOTTOM or Gravity.START
                                ).apply {
                                    setMargins(UiKit.dp(context, 6), 0, UiKit.dp(context, 6), UiKit.dp(context, 6))
                                }
                            }
                            frame.addView(domainPill)
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep the placeholder; the preview can be loaded when the switcher is opened again.
            }
        }
    }
}
