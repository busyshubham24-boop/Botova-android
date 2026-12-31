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
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.os.Looper
import android.os.Handler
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
    private val onToggleToolbarPosition: () -> Unit,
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
        MenuItemMeta("tog_desktop", "Desktop user agent"),
        MenuItemMeta("tog_dark", "Force dark pages"),
        MenuItemMeta("tog_nsfw", "NSFW filter"),
        MenuItemMeta("tog_toolbar_pos", "Toolbar position"),
        MenuItemMeta("tool_devtools", "Developer tools"),
        MenuItemMeta("tool_extensions", "Firefox add-ons"),
        MenuItemMeta("tool_edit_home", "Customize home screen")
    )

    private var isEditMode = false

    fun show() {
        UiKit.syncTheme(context, app.prefs)
        if (app.prefs.compactMenu) {
            showCompact()
            return
        }
        val dialog = Dialog(context, R.style.BotovaDrawerDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )

        val fromRight = app.prefs.menuSide == MenuSide.RIGHT
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        val isBrowsingPage = activeTab != null && !activeTab.isHome
        val hasUrl = activeTab != null && activeTab.url.startsWith("http")
        val isBookmarked = hasUrl && app.prefs.isBookmarked(activeTab.url)

        val dm = context.resources.displayMetrics
        val margin16 = UiKit.dp(context, 16)
        val drawerWidth = (dm.widthPixels - margin16 * 2)
            .coerceAtMost(UiKit.dp(context, 420))
            .coerceAtLeast(UiKit.dp(context, 240))

        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val statusH = if (isLandscape) UiKit.dp(context, 12) else maxOf(getStatusBarHeight(), UiKit.dp(context, 36))
        val navH = if (isLandscape) UiKit.dp(context, 12) else maxOf(getNavBarHeight(), UiKit.dp(context, 16))
        val topToolbarReserve = if (!app.prefs.bottomOmnibar && !isLandscape) UiKit.dp(context, 56) else UiKit.dp(context, 16)
        val bottomToolbarReserve = if (app.prefs.bottomOmnibar && !isLandscape) UiKit.dp(context, 56) else UiKit.dp(context, 12)
        val initialSafeTop = statusH + topToolbarReserve
        val initialSafeBottom = navH + bottomToolbarReserve
        var dynamicMaxDrawerH = (dm.heightPixels - initialSafeTop - initialSafeBottom - UiKit.dp(context, 12))
            .coerceAtLeast(UiKit.dp(context, 220))

        val scrim = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(margin16, initialSafeTop, margin16, initialSafeBottom)
            clipToPadding = false
            clipChildren = false
            setBackgroundColor(if (isBrowsingPage) UiKit.SCRIM else UiKit.SCRIM_STRONG)
            setOnClickListener {
                AnimKit.animateDrawerExit(getChildAt(0), fromRight) { dialog.dismiss() }
            }
        }
        val dragOverlay = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            clipChildren = false
            clipToPadding = false
            isClickable = false
            isFocusable = false
            elevation = UiKit.dp(context, 24).toFloat()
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
                    horizGravity or (if (app.prefs.bottomOmnibar) Gravity.BOTTOM else Gravity.TOP)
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
                maxOf(bars.top, statusH) + topToolbarReserve
            }
            val safeB = if (isLandscape) {
                UiKit.dp(context, 12)
            } else {
                maxOf(bars.bottom, navH) + bottomToolbarReserve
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

        data class MenuEntryDef(
            val key: String,
            val icon: String,
            val label: String,
            val badge: String? = null,
            val badgeAccent: Int? = null,
            val enabled: Boolean = true,
            val onClick: () -> Unit
        )

        lateinit var renderBody: () -> Unit

        fun showRenameSectionDialog(sectionId: String) {
            val currentName = app.prefs.getMenuSectionTitle(sectionId)
            val et = UiKit.styledEditText(context, "Section name").apply {
                setText(currentName)
                setSelection(text.length)
            }
            UiKit.showModalDialog(
                context = context,
                title = "Rename section",
                content = et,
                positiveText = "Save",
                negativeText = "Cancel",
                accentColor = accent,
                onPositive = {
                    app.prefs.setMenuSectionTitle(sectionId, et.text.toString())
                    renderBody()
                    SlideNotice.show(context, "Section renamed", "check")
                }
            )
        }

        fun showMoveItemDialog(entry: MenuEntryDef, currentSection: String, currentIndex: Int, sectionSize: Int) {
            val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            box.addView(UiKit.label(context, "Move \"${entry.label}\" within this section or into another section:", 12f, UiKit.TEXT_SECONDARY))
            box.addView(UiKit.spacer(context, 10))

            var moveDialog: Dialog? = null

            val orderRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            orderRow.addView(UiKit.pillButton(
                context,
                "Move up",
                if (currentIndex > 0) soft else UiKit.BG_CARD,
                if (currentIndex > 0) accent else UiKit.TEXT_MUTED,
                if (currentIndex > 0) accent else UiKit.BORDER_LIGHT
            ) {
                if (currentIndex > 0) {
                    app.prefs.moveMenuItem(entry.key, currentSection, currentIndex - 1)
                    moveDialog?.dismiss()
                    renderBody()
                    SlideNotice.show(context, "Moved ${entry.label} up", "check")
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 6)
                }
            })
            orderRow.addView(UiKit.pillButton(
                context,
                "Move down",
                if (currentIndex < sectionSize - 1) soft else UiKit.BG_CARD,
                if (currentIndex < sectionSize - 1) accent else UiKit.TEXT_MUTED,
                if (currentIndex < sectionSize - 1) accent else UiKit.BORDER_LIGHT
            ) {
                if (currentIndex < sectionSize - 1) {
                    app.prefs.moveMenuItem(entry.key, currentSection, currentIndex + 1)
                    moveDialog?.dismiss()
                    renderBody()
                    SlideNotice.show(context, "Moved ${entry.label} down", "check")
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            box.addView(orderRow)
            box.addView(UiKit.spacer(context, 12))
            box.addView(UiKit.label(context, "Move to section (auto-adapts style)", 11.5f, UiKit.TEXT_MUTED, bold = true))
            box.addView(UiKit.spacer(context, 6))

            MenuLayoutPolicy.SECTION_IDS.forEach { secId ->
                val secTitle = app.prefs.getMenuSectionTitle(secId)
                val isCurrent = secId == currentSection
                val styleHint = if (secId == MenuLayoutPolicy.SECTION_QUICK) "Tile grid" else "List row"
                val secRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.roundedBg(
                        context,
                        if (isCurrent) soft else UiKit.BG_CARD,
                        10,
                        if (isCurrent) accent else UiKit.BORDER_LIGHT
                    )
                    setPadding(UiKit.dp(context, 12), UiKit.dp(context, 9), UiKit.dp(context, 12), UiKit.dp(context, 9))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = UiKit.dp(context, 6) }
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            if (!isCurrent) {
                                app.prefs.moveMenuItem(entry.key, secId)
                                moveDialog?.dismiss()
                                renderBody()
                                SlideNotice.show(context, "Moved ${entry.label} to $secTitle", "check")
                            }
                        }
                    }
                    addView(UiKit.label(context, secTitle, 12.5f, if (isCurrent) accent else UiKit.TEXT_PRIMARY, bold = true).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(UiKit.label(context, if (isCurrent) "Current" else styleHint, 10.5f, if (isCurrent) accent else UiKit.TEXT_MUTED, bold = isCurrent))
                }
                box.addView(secRow)
            }

            moveDialog = UiKit.showModalDialog(
                context = context,
                title = "Arrange menu button",
                content = box,
                positiveText = "Done",
                neutralText = "Reset layout",
                accentColor = accent,
                onNeutral = {
                    app.prefs.resetMenuLayout()
                    renderBody()
                    SlideNotice.show(context, "Menu layout reset", "restore")
                }
            )
        }

        fun editableSectionHeader(sectionId: String): LinearLayout {
            val title = app.prefs.getMenuSectionTitle(sectionId)
            return LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 2), UiKit.dp(context, 6), UiKit.dp(context, 5))
                setOnClickListener { AnimKit.animateTap(this) { showRenameSectionDialog(sectionId) } }
                setOnLongClickListener {
                    showRenameSectionDialog(sectionId)
                    true
                }
                addView(UiKit.label(context, title.uppercase(), 10.5f, UiKit.TEXT_MUTED, bold = true).apply {
                    letterSpacing = 0.08f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("edit", UiKit.TEXT_MUTED))
                    alpha = 0.65f
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 12), UiKit.dp(context, 12))
                })
            }
        }

        data class DragItemBinding(
            val key: String,
            val label: String,
            val sectionId: String,
            val index: Int,
            val view: View
        )

        data class SectionContainerBinding(
            val sectionId: String,
            val container: View,
            val itemCount: Int
        )

        val dragHandler = Handler(Looper.getMainLooper())
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val dragBindings = mutableListOf<DragItemBinding>()
        val sectionContainers = mutableListOf<SectionContainerBinding>()

        fun createDragGhost(entry: MenuEntryDef, widthPx: Int, heightPx: Int): LinearLayout {
            return LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, accent, 2)
                elevation = UiKit.dp(context, 16).toFloat()
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 8), UiKit.dp(context, 12), UiKit.dp(context, 8))
                layoutParams = FrameLayout.LayoutParams(widthPx, heightPx)
                addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable(entry.icon, accent))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18)).apply {
                        marginEnd = UiKit.dp(context, 10)
                    }
                })
                addView(UiKit.label(context, entry.label, 13f, UiKit.TEXT_PRIMARY, bold = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
            }
        }

        fun attachHoldToDrag(itemView: View, entry: MenuEntryDef, originSec: String, originIdx: Int) {
            var downRawX = 0f
            var downRawY = 0f
            var lastRawX = 0f
            var lastRawY = 0f
            var isDragging = false
            var holdFired = false
            var slots: List<MenuDragSlot> = emptyList()
            var sectionZones: List<MenuSectionDropZone> = emptyList()
            var lastTarget: Pair<String, Int>? = null
            val loc = IntArray(2)
            val overlayLoc = IntArray(2)
            val scrollLoc = IntArray(2)
            var ghostView: View? = null
            var ghostOriginX = 0f
            var ghostOriginY = 0f
            var ghostHalfW = 0f
            var ghostHalfH = 0f
            var quickColStride = 0f
            var quickRowStride = 0f
            var listRowStride = 0f

            fun captureGeometry() {
                slots = dragBindings.map { b ->
                    b.view.getLocationOnScreen(loc)
                    val left = loc[0].toFloat() - b.view.translationX
                    val top = loc[1].toFloat() - b.view.translationY
                    MenuDragSlot(
                        sectionId = b.sectionId,
                        index = b.index,
                        left = left,
                        top = top,
                        right = left + b.view.width,
                        bottom = top + b.view.height
                    )
                }
                sectionZones = sectionContainers.map { sc ->
                    sc.container.getLocationOnScreen(loc)
                    MenuSectionDropZone(
                        sectionId = sc.sectionId,
                        itemCount = sc.itemCount,
                        left = loc[0].toFloat(),
                        top = loc[1].toFloat(),
                        right = (loc[0] + sc.container.width).toFloat(),
                        bottom = (loc[1] + sc.container.height).toFloat()
                    )
                }
                val qSlots = slots.filter { it.sectionId == MenuLayoutPolicy.SECTION_QUICK }
                quickColStride = if (qSlots.size >= 2) {
                    kotlin.math.abs(qSlots[1].left - qSlots[0].left).coerceAtLeast(UiKit.dp(context, 120).toFloat())
                } else {
                    (body.width * 0.5f).coerceAtLeast(UiKit.dp(context, 120).toFloat())
                }
                quickRowStride = if (qSlots.size >= 3) {
                    kotlin.math.abs(qSlots[2].top - qSlots[0].top).coerceAtLeast(UiKit.dp(context, 52).toFloat())
                } else {
                    UiKit.dp(context, 52).toFloat()
                }
                val lSlots = slots.filter { it.sectionId != MenuLayoutPolicy.SECTION_QUICK }
                listRowStride = if (lSlots.isNotEmpty()) {
                    (lSlots[0].bottom - lSlots[0].top + 1f).coerceAtLeast(UiKit.dp(context, 44).toFloat())
                } else {
                    UiKit.dp(context, 45).toFloat()
                }
            }

            fun gridShift(fromIdx: Int, toIdx: Int): Pair<Float, Float> {
                val fromCol = fromIdx % 2
                val fromRow = fromIdx / 2
                val toCol = toIdx % 2
                val toRow = toIdx / 2
                return ((toCol - fromCol) * quickColStride) to ((toRow - fromRow) * quickRowStride)
            }

            fun animateReflow(target: Pair<String, Int>?) {
                sectionContainers.forEach { sc ->
                    val isTargetSec = target != null && sc.sectionId == target.first && sc.sectionId != originSec
                    sc.container.background = if (sc.sectionId == MenuLayoutPolicy.SECTION_QUICK) {
                        if (isTargetSec) UiKit.roundedBg(context, soft, 14, accent, 1) else null
                    } else {
                        UiKit.roundedBg(
                            context,
                            if (isTargetSec) soft else UiKit.BG_CARD,
                            14,
                            if (isTargetSec) accent else Color.TRANSPARENT,
                            if (isTargetSec) 1 else 0
                        )
                    }
                }

                dragBindings.forEach { b ->
                    if (b.view === itemView) return@forEach
                    var tx = 0f
                    var ty = 0f
                    if (target != null) {
                        val (tSec, tIdx) = target
                        val isQuick = b.sectionId == MenuLayoutPolicy.SECTION_QUICK
                        if (tSec == originSec && b.sectionId == originSec) {
                            if (originIdx < tIdx && b.index in (originIdx + 1)..tIdx) {
                                if (isQuick) {
                                    val shift = gridShift(b.index, b.index - 1)
                                    tx = shift.first
                                    ty = shift.second
                                } else {
                                    ty = -listRowStride
                                }
                            } else if (originIdx > tIdx && b.index in tIdx until originIdx) {
                                if (isQuick) {
                                    val shift = gridShift(b.index, b.index + 1)
                                    tx = shift.first
                                    ty = shift.second
                                } else {
                                    ty = listRowStride
                                }
                            }
                        } else if (tSec != originSec) {
                            if (b.sectionId == originSec && b.index > originIdx) {
                                // Close vacated space in origin section
                                if (isQuick) {
                                    val shift = gridShift(b.index, b.index - 1)
                                    tx = shift.first
                                    ty = shift.second
                                } else {
                                    ty = -listRowStride
                                }
                            } else if (b.sectionId == tSec && b.index >= tIdx) {
                                // Make full space for the incoming button in target section
                                if (isQuick) {
                                    val shift = gridShift(b.index, b.index + 1)
                                    tx = shift.first
                                    ty = shift.second
                                } else {
                                    ty = listRowStride
                                }
                            }
                        }
                    }
                    b.view.animate()
                        .translationX(tx)
                        .translationY(ty)
                        .setDuration(155L)
                        .setInterpolator(AnimKit.STANDARD_FAST_SPATIAL)
                        .start()
                }
            }

            fun updateDragTarget(rawX: Float, rawY: Float) {
                val dx = rawX - downRawX
                val dy = rawY - downRawY
                ghostView?.let { gv ->
                    gv.x = ghostOriginX + dx
                    gv.y = ghostOriginY + dy
                }
                dragOverlay.getLocationOnScreen(overlayLoc)
                val centerX = overlayLoc[0] + ghostOriginX + dx + ghostHalfW
                val centerY = overlayLoc[1] + ghostOriginY + dy + ghostHalfH
                val target = MenuDragLayoutPolicy.resolveTargetSlot(
                    dragCenterX = centerX,
                    dragCenterY = centerY,
                    slots = slots,
                    sectionZones = sectionZones
                )
                if (target != null && target != lastTarget) {
                    lastTarget = target
                    itemView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    animateReflow(target)
                }
            }

            val autoScrollRunnable = object : Runnable {
                override fun run() {
                    if (!isDragging) return
                    scroll.getLocationOnScreen(scrollLoc)
                    val topEdge = scrollLoc[1].toFloat()
                    val bottomEdge = topEdge + scroll.height
                    val edgeZone = UiKit.dp(context, 56).toFloat()
                    val maxStep = UiKit.dp(context, 10)
                    var delta = 0
                    if (lastRawY < topEdge + edgeZone) {
                        val factor = ((topEdge + edgeZone - lastRawY) / edgeZone).coerceIn(0f, 1f)
                        delta = -(maxStep * factor).toInt().coerceAtLeast(2)
                    } else if (lastRawY > bottomEdge - edgeZone) {
                        val factor = ((lastRawY - (bottomEdge - edgeZone)) / edgeZone).coerceIn(0f, 1f)
                        delta = (maxStep * factor).toInt().coerceAtLeast(2)
                    }
                    if (delta != 0) {
                        val before = scroll.scrollY
                        scroll.scrollBy(0, delta)
                        if (scroll.scrollY != before) {
                            captureGeometry()
                            updateDragTarget(lastRawX, lastRawY)
                        }
                    }
                    dragHandler.postDelayed(this, 16L)
                }
            }

            fun clearGhost() {
                dragHandler.removeCallbacks(autoScrollRunnable)
                ghostView?.let { gv -> dragOverlay.removeView(gv) }
                ghostView = null
            }

            val holdRunnable = Runnable {
                holdFired = true
                isDragging = true
                lastTarget = originSec to originIdx
                itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                scroll.requestDisallowInterceptTouchEvent(true)
                captureGeometry()

                itemView.getLocationOnScreen(loc)
                dragOverlay.getLocationOnScreen(overlayLoc)
                val w = itemView.width.coerceAtLeast(UiKit.dp(context, 140))
                val h = itemView.height.coerceAtLeast(UiKit.dp(context, 42))
                ghostOriginX = (loc[0] - overlayLoc[0]).toFloat()
                ghostOriginY = (loc[1] - overlayLoc[1]).toFloat()
                ghostHalfW = w * 0.5f
                ghostHalfH = h * 0.5f

                val ghost = createDragGhost(entry, w, h).apply {
                    x = ghostOriginX
                    y = ghostOriginY
                    scaleX = 1.0f
                    scaleY = 1.0f
                    alpha = 0.96f
                }
                dragOverlay.addView(ghost)
                ghostView = ghost
                ghost.animate()
                    .scaleX(1.04f)
                    .scaleY(1.04f)
                    .setDuration(120L)
                    .setInterpolator(AnimKit.STANDARD_FAST_SPATIAL)
                    .start()

                itemView.animate()
                    .alpha(0.16f)
                    .setDuration(120L)
                    .start()

                dragHandler.postDelayed(autoScrollRunnable, 16L)
            }

            itemView.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = ev.rawX
                        downRawY = ev.rawY
                        lastRawX = ev.rawX
                        lastRawY = ev.rawY
                        isDragging = false
                        holdFired = false
                        dragHandler.removeCallbacks(holdRunnable)
                        dragHandler.postDelayed(holdRunnable, 240L)
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        lastRawX = ev.rawX
                        lastRawY = ev.rawY
                        val dx = ev.rawX - downRawX
                        val dy = ev.rawY - downRawY
                        if (!isDragging) {
                            if (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop) {
                                dragHandler.removeCallbacks(holdRunnable)
                            }
                            false
                        } else {
                            updateDragTarget(ev.rawX, ev.rawY)
                            true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        dragHandler.removeCallbacks(holdRunnable)
                        if (isDragging) {
                            isDragging = false
                            scroll.requestDisallowInterceptTouchEvent(false)
                            clearGhost()
                            val finalTarget = if (ev.actionMasked == MotionEvent.ACTION_UP) lastTarget else null
                            if (finalTarget != null && finalTarget != (originSec to originIdx)) {
                                app.prefs.moveMenuItem(entry.key, finalTarget.first, finalTarget.second)
                                renderBody()
                                SlideNotice.show(context, "Moved ${entry.label}", "check")
                            } else {
                                animateReflow(null)
                                v.animate()
                                    .alpha(if (entry.enabled) 1f else 0.4f)
                                    .setDuration(150L)
                                    .start()
                            }
                            true
                        } else {
                            holdFired
                        }
                    }
                    else -> false
                }
            }
        }

        renderBody = {
            body.removeAllViews()
            dragBindings.clear()
            sectionContainers.clear()

            // Compact Navigation Strip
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
            body.addView(navWrap)
            body.addView(UiKit.spacer(context, 10))

            // Unified registry of movable menu items (auto-adapts between Tile and Row by section)
            val pwBadge = if (!app.passwordManager.isAccessAllowed()) "Locked"
            else app.passwordManager.count().let { if (it > 0) "$it" else null }

            val entriesByKey = mapOf(
                "qa_new_tab" to MenuEntryDef("qa_new_tab", "plus", "New tab") { closeThen { onNewTab(false) } },
                "qa_private" to MenuEntryDef("qa_private", "incognito", "Private") { closeThen { onNewTab(true) } },
                "qa_share" to MenuEntryDef("qa_share", "share", "Share", enabled = hasUrl) { if (hasUrl) closeThen(onShare) },
                "qa_find" to MenuEntryDef("qa_find", "search", "Find in page", enabled = hasUrl) { if (hasUrl) closeThen(onFindInPage) },
                "lib_history" to MenuEntryDef("lib_history", "history", "History") { closeThen { onOpenLibrary("history") } },
                "lib_bookmarks" to MenuEntryDef("lib_bookmarks", "bookmark", "Bookmarks") { closeThen { onOpenLibrary("bookmarks") } },
                "lib_downloads" to MenuEntryDef("lib_downloads", "download", "Downloads") { closeThen { onOpenLibrary("downloads") } },
                "lib_passwords" to MenuEntryDef("lib_passwords", "lock", "Passwords", badge = pwBadge) { closeThen { onOpenLibrary("passwords") } },
                "tog_shield" to MenuEntryDef(
                    "tog_shield", "shield", "Ad & tracker shield",
                    badge = if (app.prefs.adBlockEnabled) "On" else "Off",
                    badgeAccent = if (app.prefs.adBlockEnabled) accent else null
                ) { closeThen(onToggleShield) },
                "tog_desktop" to MenuEntryDef(
                    "tog_desktop", "desktop", "Desktop user agent",
                    badge = if (app.prefs.desktopMode) "On" else "Off",
                    badgeAccent = if (app.prefs.desktopMode) accent else null
                ) { closeThen(onToggleDesktop) },
                "tog_dark" to MenuEntryDef(
                    "tog_dark", "moon", "Force dark pages",
                    badge = if (app.prefs.forcedDark) "On" else "Off",
                    badgeAccent = if (app.prefs.forcedDark) accent else null
                ) { closeThen(onToggleForceDark) },
                "tog_nsfw" to MenuEntryDef(
                    "tog_nsfw", "filter", "NSFW filter",
                    badge = if (app.prefs.nsfwFilterEnabled) "On" else "Off",
                    badgeAccent = if (app.prefs.nsfwFilterEnabled) accent else null
                ) { closeThen(onToggleNsfw) },
                "tog_toolbar_pos" to MenuEntryDef(
                    "tog_toolbar_pos",
                    if (app.prefs.bottomOmnibar) "hide_up" else "hide_down",
                    "Toolbar position",
                    badge = if (app.prefs.bottomOmnibar) "Bottom" else "Top",
                    badgeAccent = if (!app.prefs.bottomOmnibar) accent else null
                ) { closeThen(onToggleToolbarPosition) },
                "tool_devtools" to MenuEntryDef("tool_devtools", "code", "Developer tools") { closeThen(onOpenDevTools) },
                "tool_extensions" to MenuEntryDef("tool_extensions", "extensions", "Firefox add-ons") { closeThen(onOpenExtensions) },
                "tool_edit_home" to MenuEntryDef("tool_edit_home", "edit", "Customize home screen") { closeThen(onEditHomeLayout) }
            )

            val layout = app.prefs.getMenuLayout()
            MenuLayoutPolicy.SECTION_IDS.forEach { secId ->
                val secItems = layout[secId].orEmpty().mapNotNull { entriesByKey[it] }
                body.addView(editableSectionHeader(secId))
                if (secId == MenuLayoutPolicy.SECTION_QUICK) {
                    val quickWrap = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        clipChildren = false
                        clipToPadding = false
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    }
                    if (secItems.isEmpty()) {
                        quickWrap.addView(UiKit.label(context, "Drop items here", 11f, UiKit.TEXT_MUTED).apply {
                            gravity = Gravity.CENTER
                            background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, UiKit.BORDER_LIGHT, 1)
                            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12))
                        })
                    } else {
                        var i = 0
                        while (i < secItems.size) {
                            val row = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                clipChildren = false
                                clipToPadding = false
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                )
                            }
                            for (c in 0 until 2) {
                                val idx = i + c
                                val item = secItems.getOrNull(idx)
                                if (item != null) {
                                    val tile = quickActionTile(
                                        icon = item.icon,
                                        label = if (item.badge != null && (item.badge == "On" || item.badge == "Off")) "${item.label} · ${item.badge}" else item.label,
                                        enabled = item.enabled,
                                        onClick = item.onClick,
                                        onRemove = null
                                    ).also { tileView ->
                                        dragBindings.add(DragItemBinding(item.key, item.label, secId, idx, tileView))
                                        attachHoldToDrag(tileView, item, secId, idx)
                                    }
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
                            quickWrap.addView(row)
                            if (i + 2 < secItems.size) {
                                quickWrap.addView(UiKit.spacer(context, 8))
                            }
                            i += 2
                        }
                    }
                    body.addView(quickWrap)
                    sectionContainers.add(SectionContainerBinding(secId, quickWrap, secItems.size))
                    body.addView(UiKit.spacer(context, 10))
                } else {
                    if (secItems.isEmpty()) {
                        val emptyZone = UiKit.label(context, "Drop items here", 11f, UiKit.TEXT_MUTED).apply {
                            gravity = Gravity.CENTER
                            background = UiKit.roundedBg(context, UiKit.BG_CARD, 14, UiKit.BORDER_LIGHT, 1)
                            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12), UiKit.dp(context, 12))
                        }
                        body.addView(emptyZone)
                        sectionContainers.add(SectionContainerBinding(secId, emptyZone, 0))
                    } else {
                        val rows = secItems.mapIndexed { idx, item ->
                            flatMenuRow(
                                icon = item.icon,
                                label = item.label,
                                badgeText = item.badge,
                                activeColor = item.badgeAccent,
                                editing = false,
                                onRemove = {}
                            ) {
                                if (item.enabled) item.onClick()
                            }.apply {
                                alpha = if (item.enabled) 1f else 0.4f
                                dragBindings.add(DragItemBinding(item.key, item.label, secId, idx, this))
                                attachHoldToDrag(this, item, secId, idx)
                            }
                        }
                        val group = addFlatGroup(body, rows)
                        sectionContainers.add(SectionContainerBinding(secId, group, secItems.size))
                    }
                    body.addView(UiKit.spacer(context, 10))
                }
            }

            // Hold-to-drag hint + one-tap Reset layout action
            val hintRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 6), 0, UiKit.dp(context, 6), UiKit.dp(context, 4))
                addView(UiKit.label(context, "Hold & drag any item to reorder · Tap title to rename", 10f, UiKit.TEXT_MUTED).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(UiKit.label(context, "Reset", 10.5f, accent, bold = true).apply {
                    setPadding(UiKit.dp(context, 8), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            app.prefs.resetMenuLayout()
                            renderBody()
                            SlideNotice.show(context, "Menu layout reset", "restore")
                        }
                    }
                })
            }
            body.addView(hintRow)

            // ---- ABOUT BOTOVA (End of menu: GitHub repo + Update + Auto-update tick) ----
            body.addView(UiKit.spacer(context, 10))
            body.addView(sectionLabel("ABOUT BOTOVA"))
            val aboutRows = mutableListOf<View>()

            // Row 1: Simple Botova label + short GitHub icon chip
            val brandRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 9), UiKit.dp(context, 10), UiKit.dp(context, 9))
            }
            val verCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            verCol.addView(UiKit.label(context, "Botova", 13.5f, UiKit.TEXT_PRIMARY, bold = true))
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

            UiKit.applyFontTree(context, body)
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
        scrim.addView(dragOverlay)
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

    /**
     * Compact 4-button menu (v3): Navigate, Privacy, Library, Tools.
     * Tapping a button pops out its options panel beneath the button row.
     */
    private fun showCompact() {
        val dialog = Dialog(context, R.style.BotovaDrawerDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )

        val fromRight = app.prefs.menuSide == MenuSide.RIGHT
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        val isBrowsingPage = activeTab != null && !activeTab.isHome
        val hasUrl = activeTab != null && activeTab.url.startsWith("http")
        val isBookmarked = hasUrl && app.prefs.isBookmarked(activeTab.url)
        val dm = context.resources.displayMetrics
        val margin16 = UiKit.dp(context, 16)
        val drawerWidth = (dm.widthPixels - margin16 * 2)
            .coerceAtMost(UiKit.dp(context, 420))
            .coerceAtLeast(UiKit.dp(context, 240))

        val bottomBar = app.prefs.bottomOmnibar
        val topPad = getStatusBarHeight() + UiKit.dp(context, if (bottomBar) 16 else 64)
        val bottomPad = getNavBarHeight() + UiKit.dp(context, if (bottomBar) 64 else 16)

        val scrim = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setPadding(margin16, topPad, margin16, bottomPad)
            clipToPadding = false
            clipChildren = false
            setBackgroundColor(if (isBrowsingPage) UiKit.SCRIM else UiKit.SCRIM_STRONG)
        }

        val drawer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassBg(
                context,
                UiKit.BG_SURFACE_TRANSLUCENT,
                accent,
                18,
                UiKit.BORDER_SUBTLE,
                1
            )
            elevation = UiKit.dp(context, 12).toFloat()
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10))
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                drawerWidth,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                (if (bottomBar) Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            )
        }
        scrim.setOnClickListener {
            AnimKit.animateDrawerExit(drawer, fromRight) { dialog.dismiss() }
        }

        fun closeThen(action: () -> Unit) {
            AnimKit.animateDrawerExit(drawer, fromRight) {
                dialog.dismiss()
                action()
            }
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 2), 0, UiKit.dp(context, 2), UiKit.dp(context, 8))
        }
        header.addView(ImageView(context).apply {
            setImageResource(app.prefs.appIcon.mipmapRes)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 22), UiKit.dp(context, 22)).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        })
        header.addView(UiKit.label(context, "Menu", 15f, UiKit.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30))
            contentDescription = "Close menu"
            setOnClickListener {
                AnimKit.animateTap(this) {
                    AnimKit.animateDrawerExit(drawer, fromRight) { dialog.dismiss() }
                }
            }
        })
        drawer.addView(header)
        drawer.addView(hairline())

        // 4-button launcher
        data class CompactGroup(val key: String, val label: String, val icon: String)
        val groups = listOf(
            CompactGroup("nav", "Navigate", "home"),
            CompactGroup("privacy", "Privacy", "shield"),
            CompactGroup("library", "Library", "bookmark"),
            CompactGroup("tools", "Tools", "code")
        )
        val groupRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiKit.dp(context, 9), 0, UiKit.dp(context, 4))
        }
        val groupBtns = HashMap<String, LinearLayout>()
        val panelHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, UiKit.dp(context, 4), 0, UiKit.dp(context, 4))
            visibility = View.GONE
        }
        var activeGroup: String? = null

        fun makeRow(
            icon: String,
            label: String,
            badge: String? = null,
            activeColor: Int? = null,
            enabled: Boolean = true,
            onClick: () -> Unit
        ): LinearLayout {
            return flatMenuRow(icon, label, badge, activeColor, false, {}) {
                if (enabled) onClick()
            }.apply { alpha = if (enabled) 1f else 0.4f }
        }

        fun populatePanel(key: String) {
            panelHost.removeAllViews()
            val accentNow = accent
            val rows = mutableListOf<View>()
            when (key) {
                "nav" -> {
                    val navWrap = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = UiKit.roundedBg(context, UiKit.BG_CARD, 12)
                        setPadding(UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4), UiKit.dp(context, 4))
                    }
                    navWrap.addView(navIconBtn("back", activeTab?.canGoBack == true, accentNow) { closeThen(onBack) })
                    navWrap.addView(navIconBtn("forward", activeTab?.canGoForward == true, accentNow) { closeThen(onForward) })
                    navWrap.addView(navIconBtn("reload", true, accentNow) { closeThen(onReload) })
                    navWrap.addView(navIconBtn(if (isBookmarked) "bookmark_filled" else "bookmark", hasUrl, if (isBookmarked) accentNow else UiKit.TEXT_PRIMARY) {
                        closeThen(onToggleBookmark)
                    })
                    panelHost.addView(navWrap)
                    panelHost.addView(UiKit.spacer(context, 7))
                    rows.add(makeRow("plus", "New tab") { closeThen { onNewTab(false) } })
                    rows.add(makeRow("incognito", "Private tab") { closeThen { onNewTab(true) } })
                    rows.add(makeRow("share", "Share page", enabled = hasUrl) { if (hasUrl) closeThen(onShare) })
                    rows.add(makeRow("search", "Find in page", enabled = hasUrl) { if (hasUrl) closeThen(onFindInPage) })
                    rows.add(makeRow(
                        "desktop", "Desktop user agent",
                        badge = if (app.prefs.desktopMode) "On" else "Off",
                        activeColor = if (app.prefs.desktopMode) accentNow else null
                    ) { closeThen(onToggleDesktop) })
                    rows.add(makeRow(
                        if (app.prefs.bottomOmnibar) "hide_up" else "hide_down", "Toolbar position",
                        badge = if (app.prefs.bottomOmnibar) "Bottom" else "Top",
                        activeColor = if (!app.prefs.bottomOmnibar) accentNow else null
                    ) { closeThen(onToggleToolbarPosition) })
                }
                "privacy" -> {
                    rows.add(makeRow(
                        "shield", "Ad & tracker shield",
                        badge = if (app.prefs.adBlockEnabled) "On" else "Off",
                        activeColor = if (app.prefs.adBlockEnabled) accentNow else null
                    ) { closeThen(onToggleShield) })
                    rows.add(makeRow(
                        "moon", "Force dark pages",
                        badge = if (app.prefs.forcedDark) "On" else "Off",
                        activeColor = if (app.prefs.forcedDark) accentNow else null
                    ) { closeThen(onToggleForceDark) })
                    rows.add(makeRow(
                        "filter", "NSFW filter",
                        badge = if (app.prefs.nsfwFilterEnabled) "On" else "Off",
                        activeColor = if (app.prefs.nsfwFilterEnabled) accentNow else null
                    ) { closeThen(onToggleNsfw) })
                }
                "library" -> {
                    val pwBadge = if (!app.passwordManager.isAccessAllowed()) "Locked"
                    else app.passwordManager.count().let { if (it > 0) "$it" else null }
                    rows.add(makeRow("history", "History") { closeThen { onOpenLibrary("history") } })
                    rows.add(makeRow("bookmark", "Bookmarks") { closeThen { onOpenLibrary("bookmarks") } })
                    rows.add(makeRow("download", "Downloads") { closeThen { onOpenLibrary("downloads") } })
                    rows.add(makeRow("lock", "Passwords", badge = pwBadge) { closeThen { onOpenLibrary("passwords") } })
                }
                else -> {
                    rows.add(makeRow("code", "Developer tools") { closeThen(onOpenDevTools) })
                    rows.add(makeRow("extensions", "Firefox add-ons") { closeThen(onOpenExtensions) })
                    rows.add(makeRow("edit", "Customize home screen") { closeThen(onEditHomeLayout) })
                    rows.add(makeRow("sliders", "Classic menu layout", badge = "Switch") {
                        app.prefs.compactMenu = false
                        closeThen {
                            SlideNotice.show(context, "Classic menu layout on · reopen Menu to change back", "grid")
                        }
                    })
                    rows.add(makeRow("github", "Botova on GitHub") { closeThen { onOpenUrl(UpdateVersionPolicy.REPO_URL) } })
                }
            }
            addFlatGroup(panelHost, rows)
            UiKit.applyFontTree(context, panelHost)
        }

        fun syncGroupButtons() {
            groups.forEach { g ->
                val btn = groupBtns[g.key] ?: return@forEach
                val selected = activeGroup == g.key
                btn.background = if (selected) UiKit.roundedBg(context, soft, 11, accent, 1)
                else UiKit.roundedBg(context, UiKit.BG_CARD, 11, UiKit.BORDER_LIGHT)
                val iconView = btn.getChildAt(0) as? ImageView
                iconView?.setImageDrawable(UiKit.iconDrawable(g.icon, if (selected) accent else UiKit.TEXT_SECONDARY))
                val labelView = btn.getChildAt(1) as? TextView
                labelView?.setTextColor(if (selected) accent else UiKit.TEXT_SECONDARY)
            }
        }

        fun toggleGroup(key: String) {
            if (activeGroup == key) {
                activeGroup = null
                panelHost.removeAllViews()
                panelHost.visibility = View.GONE
            } else {
                activeGroup = key
                panelHost.visibility = View.VISIBLE
                populatePanel(key)
                AnimKit.animatePanelPop(panelHost)
            }
            groupBtns[key]?.let { AnimKit.animateSelectionPop(it) }
            syncGroupButtons()
        }

        groups.forEachIndexed { idx, g ->
            val btn = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = UiKit.dp(context, 6)
                }
                setPadding(UiKit.dp(context, 4), UiKit.dp(context, 9), UiKit.dp(context, 4), UiKit.dp(context, 9))
                setOnClickListener { AnimKit.animateTap(this) { toggleGroup(g.key) } }
            }
            btn.addView(ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable(g.icon, UiKit.TEXT_SECONDARY))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 19), UiKit.dp(context, 19))
            })
            btn.addView(UiKit.label(context, g.label, 11f, UiKit.TEXT_SECONDARY, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, UiKit.dp(context, 4), 0, 0)
            })
            groupBtns[g.key] = btn
            groupRow.addView(btn)
            AnimKit.animateChipEnter(btn, idx)
        }
        syncGroupButtons()
        drawer.addView(groupRow)
        drawer.addView(panelHost)

        // Footer: Quick History (one-tap clear) + Settings shortcut
        drawer.addView(hairline())
        val quickHistoryRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 6))
            setOnClickListener {
                AnimKit.animateTap(this) {
                    closeThen { onOpenLibrary("history") }
                }
            }
        }
        quickHistoryRow.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("history", accent))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 18), UiKit.dp(context, 18)).apply {
                marginEnd = UiKit.dp(context, 10)
            }
        })
        quickHistoryRow.addView(UiKit.label(context, "History & clear data", 13.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        drawer.addView(quickHistoryRow)
        drawer.addView(hairline())
        val settingsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 4))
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
        settingsRow.addView(UiKit.label(context, "Settings", 13.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        drawer.addView(settingsRow)

        scrim.addView(drawer)
        dialog.setContentView(scrim)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.setOnShowListener { SlideNotice.bindDialogWindow(dialog.window) }
        dialog.setOnDismissListener { SlideNotice.unbindDialogWindow(dialog.window) }
        dialog.show()
        if (bottomBar) AnimKit.animateSheetEntry(drawer) else AnimKit.animateDrawerEntry(drawer, fromRight)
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

    private fun addFlatGroup(parent: LinearLayout, rows: List<View>): LinearLayout {
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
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
        return group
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
            background = UiKit.roundedBg(context, UiKit.DANGER_SUBTLE, 10)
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
