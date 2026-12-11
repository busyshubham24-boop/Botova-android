package com.botova.browser

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Responsive Obsidian Browser Menu:
 * - Responsive width: max 420dp with 16dp horizontal screen margins, preventing overflow/clipping.
 * - Viewport-aware height: pinned compact header + independently scrollable body + pinned Settings footer,
 *   accounting for system safe areas and the browser's bottom toolbar in portrait & landscape.
 * - Obsidian design language: restrained violet accents, minimal borders, flat grouped lists, hairline dividers.
 * - Decreased surface opacity when browsing a webpage so the page remains softly visible behind the menu.
 * - Built-in Menu Editor: remove unwanted items from the menu bar and restore them anytime.
 */
class BrowserMenuDialog(
    private val context: Context,
    private val app: BotovaApp,
    private val activeTab: TabItem?,
    private val onBack: () -> Unit,
    private val onForward: () -> Unit,
    private val onReload: () -> Unit,
    private val onToggleBookmark: () -> Unit,
    private val onShare: () -> Unit,
    private val onNewTab: (isPrivate: Boolean) -> Unit,
    private val onOpenLibrary: (section: String) -> Unit,
    private val onFindInPage: () -> Unit,
    private val onToggleDesktop: () -> Unit,
    private val onToggleForceDark: () -> Unit,
    private val onToggleShield: () -> Unit,
    private val onToggleNsfw: () -> Unit,
    private val onOpenDevTools: () -> Unit,
    private val onOpenExtensions: () -> Unit,
    private val onEditHomeLayout: () -> Unit,
    private val onOpenSettings: (tab: Int) -> Unit,
    private val onOpenUrl: (String) -> Unit
) {
    private data class MenuItemMeta(val key: String, val label: String)

    private val allMenuItems = listOf(
        MenuItemMeta("nav_strip", "Navigation strip"),
        MenuItemMeta("qa_new_tab", "New tab"),
        MenuItemMeta("qa_private", "Private tab"),
        MenuItemMeta("qa_share", "Share page"),
        MenuItemMeta("qa_find", "Find in page"),
        MenuItemMeta("lib_history", "History"),
        MenuItemMeta("lib_bookmarks", "Bookmarks"),
        MenuItemMeta("lib_downloads", "Downloads"),
        MenuItemMeta("lib_passwords", "Passwords"),
        MenuItemMeta("tog_shield", "Ad & tracker shield"),
        MenuItemMeta("tog_desktop", "Desktop site"),
        MenuItemMeta("tog_dark", "Force dark pages"),
        MenuItemMeta("tog_nsfw", "NSFW filter"),
        MenuItemMeta("tool_devtools", "Developer tools"),
        MenuItemMeta("tool_extensions", "Firefox add-ons"),
        MenuItemMeta("tool_edit_home", "Customize home screen")
    )

    private var isEditMode = false

    fun show() {
        UiKit.syncTheme(context, app.prefs)
        val dialog = Dialog(context, R.style.BotovaDrawerDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val fromRight = app.prefs.menuSide == MenuSide.RIGHT
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        val isBrowsingPage = activeTab != null && !activeTab.isHome
        val hasUrl = activeTab != null && activeTab.url.startsWith("http")
        val isBookmarked = hasUrl && app.prefs.isBookmarked(activeTab!!.url)

        val dm = context.resources.displayMetrics
        val margin16 = UiKit.dp(context, 16)
        val drawerWidth = (dm.widthPixels - margin16 * 2)
            .coerceAtMost(UiKit.dp(context, 420))
            .coerceAtLeast(UiKit.dp(context, 240))

        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val statusH = if (isLandscape) UiKit.dp(context, 12) else maxOf(getStatusBarHeight(), UiKit.dp(context, 36))
        val navH = if (isLandscape) UiKit.dp(context, 12) else maxOf(getNavBarHeight(), UiKit.dp(context, 16))
        val toolbarReserve = if (app.prefs.bottomOmnibar && !isLandscape) UiKit.dp(context, 56) else UiKit.dp(context, 12)
        val initialSafeTop = statusH + UiKit.dp(context, 16)
        val initialSafeBottom = navH + toolbarReserve
        var dynamicMaxDrawerH = (dm.heightPixels - initialSafeTop - initialSafeBottom - UiKit.dp(context, 12))
            .coerceAtLeast(UiKit.dp(context, 220))

        val scrim = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(margin16, initialSafeTop, margin16, initialSafeBottom)
            clipToPadding = true
            setBackgroundColor(if (isBrowsingPage) Color.parseColor("#3D06080D") else Color.parseColor("#5C06080D"))
            setOnClickListener {
                AnimKit.animateDrawerExit(getChildAt(0), fromRight) { dialog.dismiss() }
            }
        }

        val surfaceColor = if (isBrowsingPage) UiKit.BG_SURFACE_TRANSLUCENT else UiKit.BG_SURFACE
        val savedPos = app.prefs.getPanelPos("menu")
        val isNarrow = dm.widthPixels <= UiKit.dp(context, 460)

        val drawer = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val avail = if (scrim.height > 0) {
                    (scrim.height - scrim.paddingTop - scrim.paddingBottom - UiKit.dp(context, 8))
                        .coerceAtLeast(UiKit.dp(context, 200))
                } else dynamicMaxDrawerH
                val maxSpec = MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, maxSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(context, surfaceColor, 18, UiKit.BORDER_SUBTLE, 1)
            elevation = UiKit.dp(context, 12).toFloat()
            setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12))
            isClickable = true
            isFocusable = true
            if (isBrowsingPage) {
                alpha = 0.94f
            }
            layoutParams = if (savedPos != null) {
                FrameLayout.LayoutParams(drawerWidth, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
            } else {
                val horizGravity = when {
                    isNarrow -> Gravity.CENTER_HORIZONTAL
                    fromRight -> Gravity.END
                    else -> Gravity.START
                }
                FrameLayout.LayoutParams(
                    drawerWidth,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    horizGravity or Gravity.BOTTOM
                )
            }
        }

        fun clampDrawerToSafeBounds() {
            if (scrim.height <= 0 || drawer.height <= 0) return
            val minX = scrim.paddingLeft.toFloat()
            val maxX = (scrim.width - scrim.paddingRight - drawer.width).coerceAtLeast(scrim.paddingLeft).toFloat()
            val minY = scrim.paddingTop.toFloat()
            val maxY = (scrim.height - scrim.paddingBottom - drawer.height).coerceAtLeast(scrim.paddingTop).toFloat()
            if (drawer.x < minX || drawer.x > maxX) drawer.x = drawer.x.coerceIn(minX, maxX)
            if (drawer.y < minY || drawer.y > maxY) drawer.y = drawer.y.coerceIn(minY, maxY)
        }

        ViewCompat.setOnApplyWindowInsetsListener(scrim) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val safeL = maxOf(bars.left, margin16)
            val safeR = maxOf(bars.right, margin16)
            val safeT = if (isLandscape) {
                UiKit.dp(context, 12)
            } else {
                maxOf(bars.top, statusH) + UiKit.dp(context, 16)
            }
            val safeB = if (isLandscape) {
                UiKit.dp(context, 12)
            } else {
                maxOf(bars.bottom, navH) + toolbarReserve
            }
            v.setPadding(safeL, safeT, safeR, safeB)
            dynamicMaxDrawerH = (dm.heightPixels - safeT - safeB - UiKit.dp(context, 12))
                .coerceAtLeast(UiKit.dp(context, 200))
            drawer.requestLayout()
            drawer.post { clampDrawerToSafeBounds() }
            insets
        }

        // ---- 1. PINNED COMPACT HEADER ----
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 2), 0, UiKit.dp(context, 2), UiKit.dp(context, 8))
        }
        val brandIcon = ImageView(context).apply {
            setImageResource(app.prefs.appIcon.mipmapRes)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 22), UiKit.dp(context, 22)).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        }
        val titleTv = UiKit.label(context, "Menu", 15f, UiKit.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val editBtn = UiKit.pillButton(context, "Edit", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {}
        val moveBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("move", UiKit.TEXT_MUTED))
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30)).apply {
                marginStart = UiKit.dp(context, 4)
            }
            contentDescription = "Drag menu"
        }
        val closeBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30)).apply {
                marginStart = UiKit.dp(context, 2)
            }
            contentDescription = "Close menu"
            setOnClickListener {
                AnimKit.animateTap(this) {
                    AnimKit.animateDrawerExit(drawer, fromRight) { dialog.dismiss() }
                }
            }
        }
        UiKit.attachPanelDrag(header, drawer, scrim) { nx, ny -> app.prefs.setPanelPos("menu", nx, ny) }
        UiKit.attachPanelDrag(moveBtn, drawer, scrim) { nx, ny -> app.prefs.setPanelPos("menu", nx, ny) }

        header.addView(brandIcon)
        header.addView(titleTv)
        header.addView(editBtn)
        header.addView(moveBtn)
        header.addView(closeBtn)
        drawer.addView(header)
        drawer.addView(hairline())

        // ---- 2. INDEPENDENTLY SCROLLABLE BODY ----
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
            setPadding(0, UiKit.dp(context, 8), 0, UiKit.dp(context, 8))
        }
        scroll.addView(body)
        drawer.addView(scroll)

        fun closeThen(action: () -> Unit) {
            AnimKit.animateDrawerExit(drawer, fromRight) {
                dialog.dismiss()
                action()
            }
        }

        lateinit var renderBody: () -> Unit
        renderBody = {
            body.removeAllViews()
            editBtn.text = if (isEditMode) "Done" else "Edit"
            editBtn.setTextColor(if (isEditMode) UiKit.ON_ACCENT else UiKit.TEXT_SECONDARY)
            editBtn.background = UiKit.roundedBg(
                context,
                if (isEditMode) accent else UiKit.BG_CARD,
                10,
                if (isEditMode) Color.TRANSPARENT else UiKit.BORDER_LIGHT
            )

            // Compact Navigation Strip
            if (!app.prefs.isMenuItemHidden("nav_strip")) {
                val navWrap = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.roundedBg(context, UiKit.BG_CARD, 12)
                    setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
                }
                navWrap.addView(navIconBtn("back", activeTab?.canGoBack == true, accent) { closeThen(onBack) })
                navWrap.addView(navIconBtn("forward", activeTab?.canGoForward == true, accent) { closeThen(onForward) })
                navWrap.addView(navIconBtn("reload", true, accent) { closeThen(onReload) })
                navWrap.addView(navIconBtn(if (isBookmarked) "bookmark_filled" else "bookmark", hasUrl, if (isBookmarked) accent else UiKit.TEXT_PRIMARY) {
                    closeThen(onToggleBookmark)
                })
                if (isEditMode) {
                    navWrap.addView(removeChip {
                        app.prefs.setMenuItemHidden("nav_strip", true)
                        renderBody()
                    })
                }
                body.addView(navWrap)
                body.addView(UiKit.spacer(context, 10))
            }

            // 2-Column Quick Actions Grid (visually lighter, flat integrated tiles)
            val quickEntries = mutableListOf<Triple<String, Pair<String, String>, () -> Unit>>()
            if (!app.prefs.isMenuItemHidden("qa_new_tab")) {
                quickEntries.add(Triple("qa_new_tab", "plus" to "New tab") { closeThen { onNewTab(false) } })
            }
            if (!app.prefs.isMenuItemHidden("qa_private")) {
                quickEntries.add(Triple("qa_private", "incognito" to "Private") { closeThen { onNewTab(true) } })
            }
            if (!app.prefs.isMenuItemHidden("qa_share")) {
                quickEntries.add(Triple("qa_share", "share" to "Share") { if (hasUrl) closeThen(onShare) })
            }
            if (!app.prefs.isMenuItemHidden("qa_find")) {
                quickEntries.add(Triple("qa_find", "search" to "Find in page") { if (hasUrl) closeThen(onFindInPage) })
            }

            if (quickEntries.isNotEmpty()) {
                var i = 0
                while (i < quickEntries.size) {
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    }
                    for (c in 0 until 2) {
                        val item = quickEntries.getOrNull(i + c)
                        if (item != null) {
                            val tileEnabled = when (item.first) {
                                "qa_share", "qa_find" -> hasUrl
                                else -> true
                            }
                            val tile = quickActionTile(
                                icon = item.second.first,
                                label = item.second.second,
                                enabled = tileEnabled,
                                onClick = item.third,
                                onRemove = if (isEditMode) {
                                    {
                                        app.prefs.setMenuItemHidden(item.first, true)
                                        renderBody()
                                    }
                                } else null
                            )
                            tile.layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(context, 44), 1f).apply {
                                if (c == 0) marginEnd = UiKit.dp(context, 8)
                            }
                            row.addView(tile)
                        } else {
                            row.addView(View(context).apply {
                                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                            })
                        }
                    }
                    body.addView(row)
                    body.addView(UiKit.spacer(context, 8))
                    i += 2
                }
            }

            // Flat Grouped Navigation List — Library
            val libRows = mutableListOf<View>()
            if (!app.prefs.isMenuItemHidden("lib_history")) {
                libRows.add(flatMenuRow("history", "History", null, null, isEditMode, {
                    app.prefs.setMenuItemHidden("lib_history", true); renderBody()
                }) { closeThen { onOpenLibrary("history") } })
            }
            if (!app.prefs.isMenuItemHidden("lib_bookmarks")) {
                libRows.add(flatMenuRow("bookmark", "Bookmarks", null, null, isEditMode, {
                    app.prefs.setMenuItemHidden("lib_bookmarks", true); renderBody()
                }) { closeThen { onOpenLibrary("bookmarks") } })
            }
            if (!app.prefs.isMenuItemHidden("lib_downloads")) {
                libRows.add(flatMenuRow("download", "Downloads", null, null, isEditMode, {
                    app.prefs.setMenuItemHidden("lib_downloads", true); renderBody()
                }) { closeThen { onOpenLibrary("downloads") } })
            }
            if (!app.prefs.isMenuItemHidden("lib_passwords")) {
                val pwBadge = if (!app.passwordManager.isAccessAllowed()) "Locked"
                else app.passwordManager.count().let { if (it > 0) "$it" else null }
                libRows.add(flatMenuRow("lock", "Passwords", pwBadge, null, isEditMode, {
                    app.prefs.setMenuItemHidden("lib_passwords", true); renderBody()
                }) { closeThen { onOpenLibrary("passwords") } })
            }
            if (libRows.isNotEmpty()) {
                body.addView(sectionLabel("LIBRARY"))
                addFlatGroup(body, libRows)
                body.addView(UiKit.spacer(context, 10))
            }

            // Flat Grouped Page Controls & Shields
            val pageRows = mutableListOf<View>()
            if (!app.prefs.isMenuItemHidden("tog_shield")) {
                val active = app.prefs.adBlockEnabled
                pageRows.add(flatMenuRow("shield", "Ad & tracker shield", if (active) "On" else "Off", if (active) accent else null, isEditMode, {
                    app.prefs.setMenuItemHidden("tog_shield", true); renderBody()
                }) { closeThen(onToggleShield) })
            }
            if (!app.prefs.isMenuItemHidden("tog_desktop")) {
                val active = app.prefs.desktopMode
                pageRows.add(flatMenuRow("desktop", "Desktop site", if (active) "On" else "Off", if (active) accent else null, isEditMode, {
                    app.prefs.setMenuItemHidden("tog_desktop", true); renderBody()
                }) { closeThen(onToggleDesktop) })
            }
            if (!app.prefs.isMenuItemHidden("tog_dark")) {
                val active = app.prefs.forcedDark
                pageRows.add(flatMenuRow("moon", "Force dark pages", if (active) "On" else "Off", if (active) accent else null, isEditMode, {
                    app.prefs.setMenuItemHidden("tog_dark", true); renderBody()
                }) { closeThen(onToggleForceDark) })
            }
            if (!app.prefs.isMenuItemHidden("tog_nsfw")) {
                val active = app.prefs.nsfwFilterEnabled
                pageRows.add(flatMenuRow("filter", "NSFW filter", if (active) "On" else "Off", if (active) accent else null, isEditMode, {
                    app.prefs.setMenuItemHidden("tog_nsfw", true); renderBody()
                }) { closeThen(onToggleNsfw) })
            }
            if (pageRows.isNotEmpty()) {
                body.addView(sectionLabel("PAGE & PRIVACY"))
                addFlatGroup(body, pageRows)
                body.addView(UiKit.spacer(context, 10))
            }

            // Tools
            val toolRows = mutableListOf<View>()
            if (!app.prefs.isMenuItemHidden("tool_devtools")) {
                toolRows.add(flatMenuRow("code", "Developer tools", null, null, isEditMode, {
                    app.prefs.setMenuItemHidden("tool_devtools", true); renderBody()
                }) { closeThen(onOpenDevTools) })
            }
            if (!app.prefs.isMenuItemHidden("tool_extensions")) {
                toolRows.add(flatMenuRow("extensions", "Firefox add-ons", null, null, isEditMode, {
                    app.prefs.setMenuItemHidden("tool_extensions", true); renderBody()
                }) { closeThen(onOpenExtensions) })
            }
            if (!app.prefs.isMenuItemHidden("tool_edit_home")) {
                toolRows.add(flatMenuRow("edit", "Customize home screen", null, null, isEditMode, {
                    app.prefs.setMenuItemHidden("tool_edit_home", true); renderBody()
                }) { closeThen(onEditHomeLayout) })
            }
            if (toolRows.isNotEmpty()) {
                body.addView(sectionLabel("TOOLS"))
                addFlatGroup(body, toolRows)
            }

            // ---- ABOUT BOTOVA (End of menu: GitHub repo + Update + Auto-update tick) ----
            body.addView(UiKit.spacer(context, 10))
            body.addView(sectionLabel("ABOUT BOTOVA"))
            val currentVer = GitHubUpdateManager.currentVersionName(context)
            val aboutRows = mutableListOf<View>()

            // Row 1: Botova version + short GitHub icon chip
            val brandRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 9), UiKit.dp(context, 10), UiKit.dp(context, 9))
            }
            val verCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            verCol.addView(UiKit.label(context, "Botova v$currentVer", 13f, UiKit.TEXT_PRIMARY, bold = true))
            val updateStatusTv = UiKit.label(context, "Checks every 3 days", 10.5f, UiKit.TEXT_MUTED)
            verCol.addView(updateStatusTv)
            brandRow.addView(verCol)

            val githubChip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 10, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 9), UiKit.dp(context, 6), UiKit.dp(context, 10), UiKit.dp(context, 6))
                contentDescription = "Open Botova GitHub repository"
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        closeThen { onOpenUrl(UpdateVersionPolicy.REPO_URL) }
                    }
                }
                addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("github", UiKit.TEXT_PRIMARY))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 15), UiKit.dp(context, 15)).apply {
                        marginEnd = UiKit.dp(context, 5)
                    }
                })
                addView(UiKit.label(context, "GitHub", 11.5f, UiKit.TEXT_PRIMARY, bold = true))
            }
            brandRow.addView(githubChip)
            aboutRows.add(brandRow)

            // Row 2: Update button + Auto-update tick right beneath it
            val updateWrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 9), UiKit.dp(context, 12), UiKit.dp(context, 10))
            }
            lateinit var updateBtnText: TextView
            val updateBtn = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = UiKit.roundedBg(context, soft, 10, accent, 1)
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 9), UiKit.dp(context, 12), UiKit.dp(context, 9))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("download", accent))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 15), UiKit.dp(context, 15)).apply {
                        marginEnd = UiKit.dp(context, 7)
                    }
                })
                updateBtnText = UiKit.label(context, "Update", 12.5f, accent, bold = true)
                addView(updateBtnText)
            }
            updateBtn.setOnClickListener {
                if (!updateBtn.isEnabled) return@setOnClickListener
                AnimKit.animateTap(updateBtn) {
                    updateBtn.isEnabled = false
                    updateBtnText.text = "Checking..."
                    updateStatusTv.text = "Checking GitHub Releases..."
                    GitHubUpdateManager.checkForUpdates(context, app.prefs) { result ->
                        updateBtn.isEnabled = true
                        updateBtnText.text = "Update"
                        when (result) {
                            is UpdateCheckResult.UpdateAvailable -> {
                                updateStatusTv.text = "Update available: ${result.release.displayVersion}"
                                val act = context as? android.app.Activity
                                if (act != null) {
                                    closeThen {
                                        GitHubUpdateManager.showUpdateDialog(act, app, result.release) { url ->
                                            onOpenUrl(url)
                                        }
                                    }
                                }
                            }
                            is UpdateCheckResult.UpToDate -> {
                                updateStatusTv.text = "Up to date (${result.latestTag})"
                                SlideNotice.show(context, "Botova v${result.currentVersion} is up to date", "check")
                            }
                            is UpdateCheckResult.Error -> {
                                updateStatusTv.text = result.message
                                SlideNotice.show(context, "Update check failed: ${result.message}", "close", UiKit.COLOR_DANGER)
                            }
                        }
                    }
                }
            }
            updateWrap.addView(updateBtn)
            updateWrap.addView(UiKit.spacer(context, 8))

            // Compact tickable Auto-update row JUST beneath the Update button
            var autoTicked = app.prefs.autoInstallUpdates
            val checkBoxIcon = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18)).apply {
                    marginEnd = UiKit.dp(context, 8)
                }
                setPadding(UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3))
            }
            val autoLabel = UiKit.label(context, "Auto-update", 12f, UiKit.TEXT_PRIMARY, bold = true)
            val autoSub = UiKit.label(
                context,
                "Install new releases automatically (checks every 3 days)",
                10f,
                UiKit.TEXT_MUTED
            )
            fun syncAutoCheckUi() {
                if (autoTicked) {
                    checkBoxIcon.background = UiKit.roundedBg(context, accent, 5, accent, 1)
                    checkBoxIcon.setImageDrawable(UiKit.iconDrawable("check", UiKit.ON_ACCENT))
                } else {
                    checkBoxIcon.background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 5, UiKit.BORDER_LIGHT, 1)
                    checkBoxIcon.setImageDrawable(null)
                }
            }
            syncAutoCheckUi()

            val autoRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 2), UiKit.dp(context, 3), UiKit.dp(context, 2), UiKit.dp(context, 2))
                setOnClickListener {
                    autoTicked = !autoTicked
                    app.prefs.autoInstallUpdates = autoTicked
                    syncAutoCheckUi()
                    AnimKit.animateTap(checkBoxIcon) {}
                    SlideNotice.show(
                        context,
                        if (autoTicked) "Auto-update enabled" else "Auto-update off (manual prompt every 3 days)",
                        "check"
                    )
                }
                addView(checkBoxIcon)
                val txtCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                txtCol.addView(autoLabel)
                txtCol.addView(autoSub)
                addView(txtCol)
            }
            updateWrap.addView(autoRow)
            aboutRows.add(updateWrap)
            addFlatGroup(body, aboutRows)

            // Hidden Items Restore Section (visible in Edit Mode)
            val hiddenKeys = app.prefs.getHiddenMenuItems()
            if (isEditMode && hiddenKeys.isNotEmpty()) {
                body.addView(UiKit.spacer(context, 12))
                val hdrRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                hdrRow.addView(sectionLabel("HIDDEN ITEMS (${hiddenKeys.size})").apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                hdrRow.addView(UiKit.pillButton(context, "Restore all", soft, accent) {
                    app.prefs.restoreAllMenuItems()
                    renderBody()
                    SlideNotice.show(context, "All menu items restored", "restore")
                })
                body.addView(hdrRow)
                body.addView(UiKit.spacer(context, 4))

                val hiddenRows = allMenuItems.filter { hiddenKeys.contains(it.key) }.map { meta ->
                    LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(UiKit.dp(context, 12), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
                        addView(UiKit.label(context, meta.label, 12.5f, UiKit.TEXT_SECONDARY).apply {
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        addView(UiKit.pillButton(context, "Restore", soft, accent) {
                            app.prefs.setMenuItemHidden(meta.key, false)
                            renderBody()
                        })
                    }
                }
                addFlatGroup(body, hiddenRows)
            }

            UiKit.applyFontTree(context, body)
        }

        editBtn.setOnClickListener {
            AnimKit.animateTap(editBtn) {
                isEditMode = !isEditMode
                renderBody()
                drawer.post { clampDrawerToSafeBounds() }
            }
        }
        renderBody()

        // ---- 3. PINNED BOTTOM SETTINGS ACTION ----
        drawer.addView(hairline())
        val settingsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 6))
            setOnClickListener {
                AnimKit.animateTap(this) {
                    closeThen { onOpenSettings(0) }
                }
            }
        }
        settingsRow.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("settings", accent))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18)).apply {
                marginEnd = UiKit.dp(context, 10)
            }
        })
        settingsRow.addView(UiKit.label(context, "Settings", 14f, UiKit.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        
        drawer.addView(settingsRow)

        scrim.addView(drawer)
        dialog.window?.let { win ->
            WindowCompat.setDecorFitsSystemWindows(win, false)
            if (isLandscape) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    win.insetsController?.let { ctrl ->
                        ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                        ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    }
                } else {
                    val compat = WindowInsetsControllerCompat(win, win.decorView)
                    compat.hide(WindowInsetsCompat.Type.systemBars())
                    compat.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
        dialog.setContentView(scrim)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.setOnShowListener { SlideNotice.bindDialogWindow(dialog.window) }
        dialog.setOnDismissListener { SlideNotice.unbindDialogWindow(dialog.window) }
        dialog.show()
        ViewCompat.requestApplyInsets(scrim)

        if (savedPos != null) {
            drawer.post {
                val minX = scrim.paddingLeft.toFloat()
                val maxX = (scrim.width - scrim.paddingRight - drawer.width).coerceAtLeast(scrim.paddingLeft).toFloat()
                val minY = scrim.paddingTop.toFloat()
                val maxY = (scrim.height - scrim.paddingBottom - drawer.height).coerceAtLeast(scrim.paddingTop).toFloat()
                drawer.x = savedPos.first.coerceIn(minX, maxX)
                drawer.y = savedPos.second.coerceIn(minY, maxY)
            }
            AnimKit.animateSheetEntry(drawer)
        } else {
            drawer.post { clampDrawerToSafeBounds() }
            AnimKit.animateDrawerEntry(drawer, fromRight)
        }
    }

    private fun hairline(): View {
        return View(context).apply {
            setBackgroundColor(UiKit.BORDER_LIGHT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        }
    }

    private fun sectionLabel(text: String): TextView {
        return UiKit.label(context, text, 10.5f, UiKit.TEXT_MUTED, bold = true).apply {
            letterSpacing = 0.08f
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 2), UiKit.dp(context, 6), UiKit.dp(context, 5))
        }
    }

    private fun addFlatGroup(parent: LinearLayout, rows: List<View>) {
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 14)
        }
        rows.forEachIndexed { idx, row ->
            if (idx > 0) {
                group.addView(View(context).apply {
                    setBackgroundColor(UiKit.BORDER_LIGHT)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                        marginStart = UiKit.dp(context, 42)
                    }
                })
            }
            group.addView(row)
        }
        parent.addView(group)
    }

    private fun navIconBtn(icon: String, enabled: Boolean, tint: Int, onClick: () -> Unit): FrameLayout {
        val btn = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(context, 38), 1f)
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.35f
            setOnClickListener {
                if (enabled) AnimKit.animateTap(this) { onClick() }
            }
        }
        btn.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable(icon, if (enabled) tint else UiKit.TEXT_MUTED))
            layoutParams = FrameLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18), Gravity.CENTER)
        })
        return btn
    }

    private fun quickActionTile(
        icon: String,
        label: String,
        enabled: Boolean = true,
        onClick: () -> Unit,
        onRemove: (() -> Unit)?
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 12)
            setPadding(UiKit.dp(context, 12), 0, UiKit.dp(context, 10), 0)
            alpha = if (enabled || onRemove != null) 1f else 0.36f
            isEnabled = enabled || onRemove != null
            setOnClickListener {
                if (onRemove == null && enabled) AnimKit.animateTap(this) { onClick() }
            }
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable(icon, UiKit.TEXT_PRIMARY))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 17), UiKit.dp(context, 17)).apply {
                    marginEnd = UiKit.dp(context, 9)
                }
            })
            addView(UiKit.label(context, label, 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (onRemove != null) {
                addView(removeChip(onRemove))
            }
        }
    }

    private fun flatMenuRow(
        icon: String,
        label: String,
        badgeText: String?,
        activeColor: Int?,
        editing: Boolean,
        onRemove: () -> Unit,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = UiKit.dp(context, 44)
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 8), UiKit.dp(context, 12), UiKit.dp(context, 8))
            setOnClickListener {
                if (!editing) AnimKit.animateTap(this) { onClick() }
            }
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable(icon, activeColor ?: UiKit.TEXT_SECONDARY))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18)).apply {
                    marginEnd = UiKit.dp(context, 12)
                }
            })
            addView(UiKit.label(context, label, 13.5f, UiKit.TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (editing) {
                addView(removeChip(onRemove))
            } else if (badgeText != null) {
                addView(UiKit.label(
                    context,
                    badgeText,
                    11f,
                    activeColor ?: UiKit.TEXT_MUTED,
                    bold = activeColor != null
                ))
            }
        }
    }

    private fun removeChip(onRemove: () -> Unit): ImageView {
        return ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.COLOR_DANGER))
            background = UiKit.roundedBg(context, Color.parseColor("#1FE11D48"), 10)
            setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 22), UiKit.dp(context, 22)).apply {
                marginStart = UiKit.dp(context, 6)
            }
            setOnClickListener { AnimKit.animateTap(this) { onRemove() } }
        }
    }

    private fun getStatusBarHeight(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else UiKit.dp(context, 24)
    }

    private fun getNavBarHeight(): Int {
        val id = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else UiKit.dp(context, 16)
    }
}
