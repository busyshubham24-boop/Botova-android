package com.botova.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * On-Device Developer Tools sheet with clean, non-overlapping header controls:
 * 0 = Elements, 1 = Console, 2 = Network, 3 = Auth & Cookies, 4 = Storage, 5 = Audit
 */
class DevToolsSheet(
    private val context: Context,
    private val app: BotovaApp,
    private val onClose: () -> Unit,
    private val onSettingChanged: () -> Unit,
    private val getCurrentHost: () -> String
) {
    private var activeTab = 0
    private var previousTab = 0
    private var netFilter = "all"
    private var consoleFilter = "all"
    private var inspectorOn = false
    private var heightMode = 1 // 0=Small, 1=Half, 2=Full
    private var expandedNetUrl: String? = null
    private val terminalLocal = mutableListOf<Pair<String, String>>()
    private val terminalHistory = mutableListOf<String>()
    private var terminalContainer: LinearLayout? = null
    private var terminalScroll: ScrollView? = null

    val root: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 16, UiKit.BORDER_SUBTLE)
        visibility = View.GONE
    }

    private val headerBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(UiKit.dp(context, 8), UiKit.dp(context, 7), UiKit.dp(context, 8), UiKit.dp(context, 7))
    }

    private val tabStrip = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private lateinit var sizeBtn: TextView
    private lateinit var closeBtn: ImageView
    private var headerDivider: View? = null

    private val contentHost = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    }

    private val tabButtons = mutableListOf<TextView>()
    private val logListContainer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 6), UiKit.dp(context, 10), UiKit.dp(context, 10))
    }
    private val logScroll = ScrollView(context).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        addView(logListContainer)
    }

    init {
        buildHeader()
        root.addView(headerBar)
        val div = UiKit.divider(context)
        headerDivider = div
        root.addView(div)
        root.addView(contentHost)
        bindBridgeCallbacks()
        renderActiveTab()
    }

    fun applyTheme() {
        root.background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 16, UiKit.BORDER_SUBTLE)
        headerDivider?.setBackgroundColor(UiKit.BORDER_LIGHT)
        sizeBtn.background = UiKit.roundedBg(context, UiKit.BG_CARD, 8, UiKit.BORDER_LIGHT)
        sizeBtn.setTextColor(UiKit.TEXT_SECONDARY)
        closeBtn.background = UiKit.roundedBg(context, UiKit.BG_CARD, 8, UiKit.BORDER_LIGHT)
        closeBtn.setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
        if (root.visibility == View.VISIBLE) {
            renderActiveTab()
        }
    }

    private fun buildHeader() {
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 8)
            }
            addView(tabStrip)
        }
        val names = listOf("Elements", "Console", "Network", "Sources", "Auth & Cookies", "Storage", "Audit", "Terminal")
        names.forEachIndexed { index, title ->
            val btn = UiKit.label(context, title, 11.5f, UiKit.TEXT_SECONDARY, bold = true).apply {
                maxLines = 1
                setPadding(UiKit.dp(context, 9), UiKit.dp(context, 5), UiKit.dp(context, 9), UiKit.dp(context, 5))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index < names.lastIndex) marginEnd = UiKit.dp(context, 4)
                }
                setOnClickListener {
                    UiKit.animateTap(this) {
                        val prev = activeTab
                        activeTab = index
                        previousTab = prev
                        if (index == 3) app.shieldBridge.requestSource()
                        if (index == 4 || index == 5) app.shieldBridge.requestStorage()
                        if (index == 6) app.shieldBridge.requestAudit()
                        renderActiveTab(animateSlide = prev != index, forward = index >= prev)
                    }
                }
            }
            tabButtons.add(btn)
            tabStrip.addView(btn)
        }
        headerBar.addView(scroll)

        // Dedicated non-overlapping right control cluster separated by vertical hairline
        val vSep = View(context).apply {
            setBackgroundColor(UiKit.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 1), UiKit.dp(context, 18)).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        }
        headerBar.addView(vSep)

        sizeBtn = UiKit.label(context, sizeLabel(), 11f, UiKit.TEXT_SECONDARY, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = UiKit.dp(context, 52)
            maxLines = 1
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 8, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 9), UiKit.dp(context, 5), UiKit.dp(context, 9), UiKit.dp(context, 5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                UiKit.dp(context, 28)
            ).apply {
                marginEnd = UiKit.dp(context, 6)
            }
            setOnClickListener {
                UiKit.animateTap(this) {
                    heightMode = (heightMode + 1) % 3
                    text = sizeLabel()
                    applyHeight()
                }
            }
        }
        headerBar.addView(sizeBtn)

        closeBtn = ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 8, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 28), UiKit.dp(context, 28))
            setOnClickListener { UiKit.animateTap(this) { hide() } }
        }
        headerBar.addView(closeBtn)
    }

    private fun sizeLabel(): String = when (heightMode) {
        0 -> "Small"
        1 -> "Half"
        else -> "Full"
    }

    private fun bindBridgeCallbacks() {
        app.shieldBridge.onConsoleUpdate = {
            if (root.visibility == View.VISIBLE && activeTab == 1) renderConsoleItems()
            if (root.visibility == View.VISIBLE && activeTab == 7) renderTerminalItems()
        }
        app.shieldBridge.onNetworkUpdate = {
            if (root.visibility == View.VISIBLE && activeTab == 2) renderNetworkItems()
        }
        app.shieldBridge.onElementInspected = {
            if (root.visibility == View.VISIBLE && activeTab == 0) renderActiveTab()
        }
        app.shieldBridge.onStorageLoaded = {
            if (root.visibility == View.VISIBLE && (activeTab == 4 || activeTab == 5)) renderActiveTab()
        }
        app.shieldBridge.onSourceLoaded = {
            if (root.visibility == View.VISIBLE && (activeTab == 0 || activeTab == 3)) renderActiveTab()
        }
        app.shieldBridge.onAuditLoaded = {
            if (root.visibility == View.VISIBLE && activeTab == 6) renderActiveTab()
        }
    }

    fun show() {
        app.shieldBridge.setDevToolsOpen(true)
        applyTheme()
        root.visibility = View.VISIBLE
        sizeBtn.text = sizeLabel()
        applyHeight()
        app.shieldBridge.requestStorage()
        app.shieldBridge.requestAudit()
        renderActiveTab()
        UiKit.animateSheetEntry(root)
    }

    fun hide() {
        if (inspectorOn) {
            inspectorOn = false
            app.shieldBridge.setInspector(false)
        }
        app.shieldBridge.setDevToolsOpen(false)
        AnimKit.animateSheetExit(root) {
            root.visibility = View.GONE
            onClose()
        }
    }

    fun toggle() {
        if (root.visibility == View.VISIBLE) hide() else show()
    }

    private fun applyHeight() {
        val host = root.parent as? View
        // devToolsHost wraps this sheet, so its own height is only the current sheet height.
        // Measure the next ancestor (the browser's root layout) to let Small/Half/Full resize
        // in both directions instead of accidentally clamping to the current height.
        val parentHeight = (host?.parent as? View)?.height?.takeIf { it > 0 }
            ?: host?.height?.takeIf { it > 0 }
            ?: context.resources.displayMetrics.heightPixels
        val h = DevToolsLayoutPolicy.resolveHeight(
            parentHeightPx = parentHeight,
            heightMode = heightMode,
            reservedSpacePx = UiKit.dp(context, 130),
            smallMinPx = UiKit.dp(context, 210),
            halfMinPx = UiKit.dp(context, 260),
            fullMinPx = UiKit.dp(context, 320)
        )

        // Keep the LayoutParams type created by the actual parent. This view is hosted
        // in a FrameLayout; assigning LinearLayout.LayoutParams here crashes on measure.
        val params = root.layoutParams ?: when (root.parent) {
            is android.widget.FrameLayout ->
                android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
            is LinearLayout ->
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
            else -> ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
        }
        params.height = h
        if (params is ViewGroup.MarginLayoutParams) {
            params.setMargins(UiKit.dp(context, 6), UiKit.dp(context, 4), UiKit.dp(context, 6), UiKit.dp(context, 4))
        }
        root.layoutParams = params
        root.requestLayout()
    }

    private fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        SlideNotice.show(context, "Copied $label", "check")
    }

    private fun scrollableActionBar(builder: (LinearLayout) -> Unit): HorizontalScrollView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 6), UiKit.dp(context, 10), UiKit.dp(context, 6))
        }
        builder(row)
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    fun renderActiveTab(animateSlide: Boolean = false, forward: Boolean = true) {
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        tabButtons.forEachIndexed { idx, btn ->
            if (idx == activeTab) {
                btn.setTextColor(accent)
                btn.background = UiKit.roundedBg(context, soft, 8)
            } else {
                btn.setTextColor(UiKit.TEXT_SECONDARY)
                btn.background = null
            }
        }

        contentHost.removeAllViews()
        when (activeTab) {
            0 -> buildElementsTab()
            1 -> buildConsoleTab()
            2 -> buildNetworkTab()
            3 -> buildSourcesTab()
            4 -> buildAuthAndCookiesTab()
            5 -> buildStorageTab()
            6 -> buildAuditTab()
            7 -> buildTerminalTab()
        }
        if (animateSlide) {
            AnimKit.animateSectionSlide(contentHost, direction = if (forward) 1 else -1)
        }
    }

    // ==================== 3. SOURCES (KIWI-STYLE LIVE PAGE INSPECTOR) ====================
    private fun buildSourcesTab() {
        val accent = app.prefs.accent.hex
        contentHost.addView(scrollableActionBar { bar ->
            bar.addView(UiKit.pillButton(context, "Refresh HTML", accent, UiKit.ON_ACCENT, accent) {
                app.shieldBridge.requestSource()
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "List scripts", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                app.shieldBridge.evalJs("Array.from(document.scripts).map((s,i)=>i+': '+(s.src||('[inline '+s.textContent.length+'b]'))).join('\n')")
                activeTab = 1
                renderActiveTab(animateSlide = true, forward = false)
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Stylesheets", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                app.shieldBridge.evalJs("Array.from(document.styleSheets).map((s,i)=>i+': '+(s.href||'[inline]')).join('\n')")
                activeTab = 1
                renderActiveTab(animateSlide = true, forward = false)
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Perf timing", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                app.shieldBridge.evalJs("const n=performance.getEntriesByType('navigation')[0]; n ? ('TTFB: '+Math.round(n.responseStart)+'ms | DOM: '+Math.round(n.domContentLoadedEventEnd)+'ms | Load: '+Math.round(n.loadEventEnd)+'ms') : 'No nav timing'")
                activeTab = 1
                renderActiveTab(animateSlide = true, forward = false)
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Copy source", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                val html = app.shieldBridge.lastSourceHtml
                if (html.isNotBlank()) copyText("Page HTML", html)
            })
        })
        contentHost.addView(UiKit.divider(context))
        val html = app.shieldBridge.lastSourceHtml
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 14))
        }
        val meta = UiKit.label(
            context,
            if (html.isBlank()) "Tap Refresh HTML to capture the live DOM document source."
            else "Live document source (${html.length} chars) • ${getCurrentHost().ifBlank { "current page" }}",
            11.5f,
            UiKit.TEXT_SECONDARY
        )
        body.addView(meta)
        if (html.isNotBlank()) {
            val codeBox = TextView(context).apply {
                text = html.take(24000)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.MONOSPACE
                setTextColor(UiKit.TEXT_PRIMARY)
                setTextIsSelectable(true)
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(context, 8) }
            }
            body.addView(codeBox)
        }
        contentHost.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(body)
        })
    }

    // ==================== 0. ELEMENTS ====================
    private fun buildElementsTab() {
        val accent = app.prefs.accent.hex
        contentHost.addView(scrollableActionBar { bar ->
            bar.addView(UiKit.pillButton(
                context,
                if (inspectorOn) "Picking..." else "Pick element",
                if (inspectorOn) accent else UiKit.BG_CARD,
                if (inspectorOn) UiKit.ON_ACCENT else UiKit.TEXT_PRIMARY,
                if (inspectorOn) accent else UiKit.BORDER_LIGHT
            ) {
                inspectorOn = !inspectorOn
                app.shieldBridge.setInspector(inspectorOn)
                renderActiveTab()
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Edit CSS", UiKit.BG_CARD, accent, UiKit.BORDER_LIGHT) {
                showEditElementDialog()
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Delete", UiKit.BG_CARD, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                app.shieldBridge.removeInspectedElement()
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Source", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                app.shieldBridge.requestSource()
            })
        })

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 4), UiKit.dp(context, 12), UiKit.dp(context, 12))
        }
        val el = app.shieldBridge.lastElement
        if (el != null) {
            val selector = buildString {
                append("<${el.tag}>")
                if (el.id.isNotEmpty()) append("#${el.id}")
                if (el.classes.isNotEmpty()) append(".${el.classes.replace(" ", ".")}")
            }
            box.addView(UiKit.label(context, selector, 13f, accent, bold = true))
            box.addView(UiKit.label(context, "Box: ${el.size}  |  ${el.display}", 11.5f, UiKit.TEXT_PRIMARY))
            box.addView(UiKit.label(context, "Color: ${el.color}  |  Bg: ${el.bg}", 11f, UiKit.TEXT_SECONDARY))
            box.addView(UiKit.label(context, "Font: ${el.font}", 11f, UiKit.TEXT_SECONDARY))
            box.addView(UiKit.spacer(context, 6))
            box.addView(TextView(context).apply {
                text = el.html
                setTextColor(UiKit.TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.MONOSPACE
                background = UiKit.roundedBg(context, UiKit.BG_BASE, 10, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
                setOnClickListener { AnimKit.animateTap(this) { copyText("element HTML", el.html) } }
            })
        } else {
            box.addView(UiKit.label(context, "Tap 'Pick element' and select any node on the page to inspect or edit styles.", 12f, UiKit.TEXT_MUTED))
        }

        if (app.shieldBridge.lastSourceHtml.isNotEmpty()) {
            box.addView(UiKit.spacer(context, 10))
            val shdr = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            shdr.addView(UiKit.label(context, "HTML Source", 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            shdr.addView(UiKit.pillButton(context, "Copy", UiKit.BG_CARD, accent, UiKit.BORDER_LIGHT) {
                copyText("HTML source", app.shieldBridge.lastSourceHtml)
            })
            box.addView(shdr)
            box.addView(UiKit.spacer(context, 6))
            box.addView(TextView(context).apply {
                text = app.shieldBridge.lastSourceHtml.take(6000)
                setTextColor(UiKit.TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.MONOSPACE
                background = UiKit.roundedBg(context, UiKit.BG_BASE, 10, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
            })
        }

        scroll.addView(box)
        contentHost.addView(scroll)
    }

    private fun showEditElementDialog() {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val cssEt = UiKit.styledEditText(context, "Inline CSS (e.g. display:none; color:red)")
        val txtEt = UiKit.styledEditText(context, "Replace inner text (optional)")
        box.addView(cssEt)
        box.addView(UiKit.spacer(context, 8))
        box.addView(txtEt)
        UiKit.showModalDialog(
            context = context,
            title = "Edit selected element",
            content = box,
            positiveText = "Apply",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                app.shieldBridge.editInspectedElement(
                    cssEt.text.toString().trim().ifEmpty { null },
                    txtEt.text.toString().trim().ifEmpty { null }
                )
                SlideNotice.show(context, "Element updated", "code")
            }
        )
    }

    // ==================== 1. CONSOLE ====================
    private fun buildConsoleTab() {
        val accent = app.prefs.accent.hex
        contentHost.addView(scrollableActionBar { qRow ->
            listOf("all" to "All", "error" to "Errors", "warn" to "Warnings", "result" to "Results", "input" to "Inputs").forEach { (key, label) ->
                val selected = consoleFilter == key
                qRow.addView(UiKit.pillButton(
                    context, label,
                    if (selected) app.prefs.accent.softHex else UiKit.BG_CARD,
                    if (selected) accent else UiKit.TEXT_SECONDARY,
                    if (selected) accent else UiKit.BORDER_LIGHT
                ) {
                    consoleFilter = key
                    renderActiveTab()
                })
                qRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 5), 1) })
            }
        })
        contentHost.addView(scrollableActionBar { qRow ->
            listOf("document.cookie", "location.href", "Object.keys(localStorage)", "document.forms.length").forEach { snippet ->
                qRow.addView(UiKit.pillButton(context, snippet, UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                    app.shieldBridge.evalJs(snippet)
                })
                qRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            }
        })

        contentHost.addView(logScroll)
        renderConsoleItems()

        val replRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 6), UiKit.dp(context, 10), UiKit.dp(context, 8))
            setBackgroundColor(UiKit.BG_BASE)
        }
        val input = EditText(context).apply {
            hint = "> Run JavaScript..."
            setHintTextColor(UiKit.TEXT_MUTED)
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 7), UiKit.dp(context, 10), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        }
        val runAction = {
            val code = input.text.toString().trim()
            if (code.isNotEmpty()) {
                app.shieldBridge.evalJs(code)
                input.setText("")
            }
        }
        input.setOnEditorActionListener { _, _, _ -> runAction(); true }
        replRow.addView(input)
        replRow.addView(UiKit.pillButton(context, "Run", accent, UiKit.ON_ACCENT) { runAction() })
        replRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        replRow.addView(UiKit.pillButton(context, "Clear", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) { app.shieldBridge.clearLogs() })
        contentHost.addView(replRow)
    }

    private fun renderConsoleItems() {
        logListContainer.removeAllViews()
        val allItems = synchronized(app.shieldBridge.consoleLogs) { app.shieldBridge.consoleLogs.toList() }
        val items = if (consoleFilter == "all") allItems else allItems.filter { it.level == consoleFilter }
        if (items.isEmpty()) {
            val message = when {
                allItems.isEmpty() -> "No console output yet."
                else -> when (consoleFilter) {
                    "error" -> "No errors yet."
                    "warn" -> "No warnings yet."
                    "result" -> "No results yet."
                    "input" -> "No inputs yet."
                    else -> "No console output yet."
                }
            }
            logListContainer.addView(UiKit.label(context, message, 12f, UiKit.TEXT_MUTED))
            return
        }
        items.takeLast(90).forEach { entry ->
            val col = when (entry.level) {
                "error" -> UiKit.COLOR_DANGER
                "warn" -> UiKit.COLOR_WARN
                "result" -> app.prefs.accent.hex
                "input" -> UiKit.TEXT_PRIMARY
                else -> UiKit.TEXT_SECONDARY
            }
            val tv = TextView(context).apply {
                text = "[${entry.level.uppercase()}] ${entry.text}"
                setTextColor(col)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.MONOSPACE
                setPadding(0, UiKit.dp(context, 3), 0, UiKit.dp(context, 3))
                setOnClickListener { AnimKit.animateTap(this) { copyText("console entry", entry.text) } }
            }
            logListContainer.addView(tv)
        }
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ==================== 2. NETWORK ====================
    private fun buildNetworkTab() {
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        contentHost.addView(scrollableActionBar { bar ->
            listOf("all" to "All", "xhr" to "XHR/API", "auth" to "Auth", "blocked" to "Blocked").forEach { (key, label) ->
                val sel = netFilter == key
                bar.addView(UiKit.pillButton(
                    context, label,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    netFilter = key
                    renderActiveTab()
                })
                bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 5), 1) })
            }
            bar.addView(UiKit.pillButton(context, "Clear", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) { app.shieldBridge.clearLogs() })
        })

        contentHost.addView(logScroll)
        renderNetworkItems()
    }

    private fun renderNetworkItems() {
        logListContainer.removeAllViews()
        val all = synchronized(app.shieldBridge.networkLogs) { app.shieldBridge.networkLogs.toList() }
        val filtered = when (netFilter) {
            "xhr" -> all.filter { it.resType == "xmlhttprequest" || it.resType == "fetch" }
            "auth" -> all.filter { it.hasAuth }
            "blocked" -> all.filter { it.blocked }
            else -> all
        }
        if (filtered.isEmpty()) {
            logListContainer.addView(UiKit.label(context, "No matching network requests.", 12f, UiKit.TEXT_MUTED))
            return
        }
        filtered.takeLast(80).reversed().forEach { net ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, if (net.hasAuth) app.prefs.accent.hex else UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 8), UiKit.dp(context, 6), UiKit.dp(context, 8), UiKit.dp(context, 6))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        expandedNetUrl = if (expandedNetUrl == net.url + net.timestamp) null else net.url + net.timestamp
                        renderNetworkItems()
                    }
                }
            }
            val top = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val badgeText = if (net.blocked) "BLK" else if (net.status > 0) "${net.status}" else "ERR"
            val badgeColor = if (net.blocked) UiKit.COLOR_DANGER else if (net.status in 200..399) UiKit.COLOR_SUCCESS else UiKit.COLOR_WARN
            top.addView(UiKit.label(context, badgeText, 10.5f, badgeColor, bold = true).apply {
                background = UiKit.roundedBg(context, UiKit.BG_BASE, 6)
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 2), UiKit.dp(context, 6), UiKit.dp(context, 2))
            })
            val authTag = if (net.hasAuth) " [AUTH]" else ""
            val msTag = if (net.durationMs > 0) " ${net.durationMs}ms" else ""
            top.addView(TextView(context).apply {
                text = "${net.method} ${net.resType}$authTag$msTag  ${net.url}"
                setTextColor(UiKit.TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.MONOSPACE
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = UiKit.dp(context, 6)
                }
            })
            card.addView(top)

            if (expandedNetUrl == net.url + net.timestamp) {
                card.addView(UiKit.spacer(context, 6))
                val detail = buildString {
                    append("URL: ${net.url}\n")
                    if (net.reason.isNotEmpty()) append("Reason: ${net.reason}\n")
                    if (net.reqHeaders.isNotEmpty()) append("\nRequest Headers\n${net.reqHeaders}\n")
                    if (net.resHeaders.isNotEmpty()) append("\nResponse Headers\n${net.resHeaders}")
                }
                card.addView(TextView(context).apply {
                    text = detail
                    setTextColor(UiKit.TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    typeface = Typeface.MONOSPACE
                    background = UiKit.roundedBg(context, UiKit.BG_BASE, 8)
                    setPadding(UiKit.dp(context, 8), UiKit.dp(context, 6), UiKit.dp(context, 8), UiKit.dp(context, 6))
                })
                card.addView(UiKit.spacer(context, 5))
                val actRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                actRow.addView(UiKit.pillButton(context, "Copy URL", UiKit.BG_BASE, app.prefs.accent.hex, UiKit.BORDER_LIGHT) {
                    copyText("URL", net.url)
                })
                actRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
                actRow.addView(UiKit.pillButton(context, "Copy cURL", UiKit.BG_BASE, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                    copyText("cURL", "curl -X ${net.method} '${net.url}'")
                })
                card.addView(actRow)
            }

            logListContainer.addView(card)
            logListContainer.addView(UiKit.spacer(context, 5))
        }
    }

    // ==================== 3. AUTH & COOKIES ====================
    private fun buildAuthAndCookiesTab() {
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        contentHost.addView(scrollableActionBar { bar ->
            bar.addView(UiKit.pillButton(context, "Refresh", soft, accent) { app.shieldBridge.requestStorage() })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Add cookie", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) { showAddCookieDialog() })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Clear all", UiKit.BG_CARD, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                app.shieldBridge.clearPageStorage()
                SlideNotice.show(context, "Site storage cleared", "trash")
            })
        })

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 4), UiKit.dp(context, 12), UiKit.dp(context, 12))
        }
        val snap = app.shieldBridge.lastStorage
        if (snap == null) {
            box.addView(UiKit.label(context, "Tap Refresh on a loaded page to view cookies and tokens.", 12f, UiKit.TEXT_MUTED))
        } else {
            box.addView(UiKit.label(context, "Origin: ${snap.origin}", 12f, accent, bold = true))
            box.addView(UiKit.spacer(context, 8))

            box.addView(UiKit.label(context, "Auth & JWT Tokens (${snap.authTokens.size})", 12.5f, UiKit.TEXT_PRIMARY, bold = true))
            box.addView(UiKit.spacer(context, 6))
            if (snap.authTokens.isEmpty()) {
                box.addView(UiKit.label(context, "No client-accessible auth tokens found.", 11.5f, UiKit.TEXT_MUTED))
            } else {
                snap.authTokens.forEach { tok ->
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, accent)
                        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
                        setOnClickListener { AnimKit.animateTap(this) { copyText(tok.key, tok.value) } }
                    }
                    card.addView(UiKit.label(context, "[${tok.source}] ${tok.key}", 12f, accent, bold = true))
                    card.addView(TextView(context).apply {
                        text = tok.value
                        setTextColor(UiKit.TEXT_PRIMARY)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        typeface = Typeface.MONOSPACE
                    })
                    if (tok.decodedJwt.isNotEmpty()) {
                        card.addView(UiKit.label(context, "Decoded payload:", 11f, UiKit.COLOR_SUCCESS, bold = true).apply {
                            setPadding(0, UiKit.dp(context, 4), 0, 0)
                        })
                        card.addView(TextView(context).apply {
                            text = tok.decodedJwt
                            setTextColor(UiKit.TEXT_SECONDARY)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                            typeface = Typeface.MONOSPACE
                        })
                    }
                    box.addView(card)
                    box.addView(UiKit.spacer(context, 6))
                }
            }

            box.addView(UiKit.spacer(context, 10))
            val chdr = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            chdr.addView(UiKit.label(context, "Cookies (${snap.cookiePairs.size})", 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (snap.cookies.isNotEmpty()) {
                chdr.addView(UiKit.pillButton(context, "Copy raw", UiKit.BG_CARD, accent, UiKit.BORDER_LIGHT) {
                    copyText("cookies", snap.cookies)
                })
            }
            box.addView(chdr)
            box.addView(UiKit.spacer(context, 6))
            if (snap.cookiePairs.isEmpty()) {
                box.addView(UiKit.label(context, "No readable cookies on this origin.", 11.5f, UiKit.TEXT_MUTED))
            } else {
                snap.cookiePairs.forEach { (k, v) ->
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT)
                        setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8))
                        setOnClickListener { AnimKit.animateTap(this) { copyText(k, v) } }
                    }
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(UiKit.label(context, k, 12f, UiKit.TEXT_PRIMARY, bold = true))
                    col.addView(TextView(context).apply {
                        text = v
                        setTextColor(UiKit.TEXT_SECONDARY)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        typeface = Typeface.MONOSPACE
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    row.addView(col)
                    row.addView(UiKit.pillButton(context, "Remove", UiKit.BG_BASE, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                        app.shieldBridge.deleteCookie(k)
                    })
                    box.addView(row)
                    box.addView(UiKit.spacer(context, 5))
                }
            }
        }
        scroll.addView(box)
        contentHost.addView(scroll)
    }

    private fun showAddCookieDialog() {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val nameEt = UiKit.styledEditText(context, "Cookie name")
        val valEt = UiKit.styledEditText(context, "Cookie value")
        box.addView(nameEt)
        box.addView(UiKit.spacer(context, 8))
        box.addView(valEt)
        UiKit.showModalDialog(
            context = context,
            title = "Set cookie",
            content = box,
            positiveText = "Save",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val n = nameEt.text.toString().trim()
                if (n.isNotEmpty()) {
                    app.shieldBridge.setCookie(n, valEt.text.toString().trim())
                    SlideNotice.show(context, "Cookie saved", "check")
                }
            }
        )
    }

    // ==================== 4. STORAGE ====================
    private fun buildStorageTab() {
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        contentHost.addView(scrollableActionBar { bar ->
            bar.addView(UiKit.pillButton(context, "Refresh", soft, accent) { app.shieldBridge.requestStorage() })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Add key", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) { showAddStorageDialog() })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Clear", UiKit.BG_CARD, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                app.shieldBridge.clearPageStorage()
                SlideNotice.show(context, "Storage cleared", "trash")
            })
        })

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 4), UiKit.dp(context, 12), UiKit.dp(context, 12))
        }
        val snap = app.shieldBridge.lastStorage
        if (snap == null) {
            box.addView(UiKit.label(context, "Tap Refresh to inspect localStorage and sessionStorage.", 12f, UiKit.TEXT_MUTED))
        } else {
            fun renderSection(title: String, storeKey: String, pairs: List<Pair<String, String>>) {
                box.addView(UiKit.label(context, "$title (${pairs.size})", 12.5f, accent, bold = true))
                box.addView(UiKit.spacer(context, 5))
                if (pairs.isEmpty()) {
                    box.addView(UiKit.label(context, "Empty", 11.5f, UiKit.TEXT_MUTED))
                } else {
                    pairs.forEach { (k, v) ->
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT)
                            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 8), UiKit.dp(context, 8))
                            setOnClickListener { AnimKit.animateTap(this) { copyText(k, v) } }
                        }
                        val col = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        col.addView(UiKit.label(context, k, 12f, UiKit.TEXT_PRIMARY, bold = true))
                        col.addView(TextView(context).apply {
                            text = v
                            setTextColor(UiKit.TEXT_SECONDARY)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                            typeface = Typeface.MONOSPACE
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                        })
                        row.addView(col)
                        row.addView(UiKit.pillButton(context, "Remove", UiKit.BG_BASE, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                            app.shieldBridge.deleteStorageItem(storeKey, k)
                        })
                        box.addView(row)
                        box.addView(UiKit.spacer(context, 5))
                    }
                }
                box.addView(UiKit.spacer(context, 10))
            }
            renderSection("localStorage", "local", snap.local)
            renderSection("sessionStorage", "session", snap.session)
        }
        scroll.addView(box)
        contentHost.addView(scroll)
    }

    private fun showAddStorageDialog() {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val keyEt = UiKit.styledEditText(context, "Key")
        val valEt = UiKit.styledEditText(context, "Value")
        box.addView(keyEt)
        box.addView(UiKit.spacer(context, 8))
        box.addView(valEt)
        UiKit.showModalDialog(
            context = context,
            title = "Add to localStorage",
            content = box,
            positiveText = "Save",
            negativeText = "Cancel",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val k = keyEt.text.toString().trim()
                if (k.isNotEmpty()) {
                    app.shieldBridge.setStorageItem("local", k, valEt.text.toString())
                    SlideNotice.show(context, "Saved $k", "check")
                }
            }
        )
    }

    // ==================== 6. TERMINAL ====================
    private fun buildTerminalTab() {
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        contentHost.addView(scrollableActionBar { bar ->
            bar.addView(UiKit.pillButton(context, "Clear", soft, accent, accent) {
                terminalLocal.clear()
                app.shieldBridge.clearLogs()
                renderTerminalItems()
            })
            bar.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            bar.addView(UiKit.pillButton(context, "Help", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
                runTerminalCommand("help")
            })
        })

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setBackgroundColor(UiKit.TERMINAL_BACKGROUND)
        }
        val out = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 10))
        }
        scroll.addView(out)
        terminalScroll = scroll
        terminalContainer = out
        contentHost.addView(scroll)
        renderTerminalItems()

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = UiKit.dp(context, 48)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 6), UiKit.dp(context, 10), UiKit.dp(context, 10))
            setBackgroundColor(UiKit.BG_BASE)
        }
        inputRow.addView(UiKit.label(context, "$", 13f, accent, bold = true).apply {
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, UiKit.dp(context, 7), 0)
        })
        val input = EditText(context).apply {
            hint = "JavaScript or command (try help)"
            setHintTextColor(UiKit.TEXT_MUTED)
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 8, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 7), UiKit.dp(context, 10), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 6)
            }
        }
        val runAction = {
            val cmd = input.text.toString().trim()
            if (cmd.isNotEmpty()) {
                terminalHistory.add(cmd)
                input.setText("")
                runTerminalCommand(cmd)
            }
        }
        input.setOnEditorActionListener { _, _, _ -> runAction(); true }
        inputRow.addView(input)
        inputRow.addView(UiKit.pillButton(context, "Run", accent, UiKit.ON_ACCENT) { runAction() })
        contentHost.addView(inputRow)
    }

    private fun runTerminalCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty()) return
        when (cmd.lowercase()) {
            "help", "?" -> {
                terminalLocal.add("output" to "Botova Terminal — JavaScript runs in the current page.\nCommands:\n  help            show this help\n  clear / cls     clear terminal and page console\n  about           terminal info\n  history         recent commands\n  Any other line runs as JavaScript, e.g. document.title, 1+1")
                renderTerminalItems()
                return
            }
            "clear", "cls" -> {
                terminalLocal.clear()
                app.shieldBridge.clearLogs()
                renderTerminalItems()
                return
            }
            "about" -> {
                terminalLocal.add("output" to "Botova Chrome-free Terminal · GeckoView JS bridge · output appears in Console too")
                renderTerminalItems()
                return
            }
            "history" -> {
                val hist = if (terminalHistory.isEmpty()) "(empty)" else terminalHistory.takeLast(20).joinToString("\n")
                terminalLocal.add("output" to hist)
                renderTerminalItems()
                return
            }
            else -> {
                app.shieldBridge.evalJs(cmd)
                renderTerminalItems()
            }
        }
    }

    private fun renderTerminalItems() {
        val out = terminalContainer ?: return
        out.removeAllViews()
        out.addView(TextView(context).apply {
            text = "Botova Terminal · JS in page context · type help"
            setTextColor(UiKit.TERMINAL_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, 0, UiKit.dp(context, 6))
        })
        val items = synchronized(app.shieldBridge.consoleLogs) { app.shieldBridge.consoleLogs.toList() }
        val accent = app.prefs.accent.hex
        var lineIdx = 0
        items.takeLast(120).forEach { entry ->
            val col = when (entry.level) {
                "error" -> UiKit.TERMINAL_ERROR
                "warn" -> UiKit.TERMINAL_WARN
                "result" -> UiKit.TERMINAL_SUCCESS
                "input" -> accent
                else -> UiKit.TERMINAL_OUTPUT
            }
            val text = if (entry.level == "input") entry.text else "[${entry.level}] ${entry.text}"
            val line = TextView(context).apply {
                this.text = text
                setTextColor(col)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.MONOSPACE
                setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 2))
                setOnClickListener { AnimKit.animateTap(this) { copyText("terminal output", entry.text) } }
            }
            out.addView(line)
            AnimKit.animateTerminalLine(line, lineIdx++)
        }
        terminalLocal.forEach { (level, text) ->
            val line = TextView(context).apply {
                this.text = text
                setTextColor(if (level == "error") UiKit.TERMINAL_ERROR else UiKit.TERMINAL_OUTPUT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.MONOSPACE
                setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 2))
            }
            out.addView(line)
            AnimKit.animateTerminalLine(line, lineIdx++)
        }
        terminalScroll?.post { terminalScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    // ==================== 5. AUDIT & TOOLS ====================
    private fun buildAuditTab() {
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 12), UiKit.dp(context, 6), UiKit.dp(context, 12), UiKit.dp(context, 12))
        }
        val accent = app.prefs.accent.hex
        val audit = app.shieldBridge.lastAudit
        if (audit != null) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 12), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10))
            }
            card.addView(UiKit.label(context, "Page summary", 12.5f, accent, bold = true))
            card.addView(UiKit.label(context, "Protocol: ${audit.protocol}  |  Viewport: ${audit.viewport}", 11.5f, UiKit.TEXT_PRIMARY))
            card.addView(UiKit.label(context, "Scripts: ${audit.scripts}  |  Frames: ${audit.iframes}  |  Forms: ${audit.forms}", 11.5f, UiKit.TEXT_SECONDARY))
            card.addView(UiKit.label(context, "Links: ${audit.links}  |  Images: ${audit.images}  |  Cookies: ${audit.cookiesCount}", 11.5f, UiKit.TEXT_SECONDARY))
            box.addView(card)
            box.addView(UiKit.spacer(context, 8))
        }

        val host = getCurrentHost()
        val group = UiKit.groupCard(context)
        group.addView(UiKit.toggleRow(context, "Desktop user agent", "Sends a desktop user agent and layout. Sites can still detect your phone (touch, screen, and other signals).", app.prefs.desktopMode, accent, grouped = true) {
            app.prefs.desktopMode = it
            app.tabManager.applySessionSettingsToActive()
            onSettingChanged()
            SlideNotice.show(context, if (it) "Desktop user agent on" else "Mobile user agent restored", "desktop")
        })
        group.addView(UiKit.divider(context, 12))
        group.addView(UiKit.toggleRow(context, "JavaScript", "Allow scripts to run on web pages", app.prefs.jsEnabled, accent, grouped = true) {
            app.prefs.jsEnabled = it
            app.applyRuntimePrivacySettings()
            app.tabManager.applySessionSettingsToActive()
            onSettingChanged()
            SlideNotice.show(context, if (it) "JavaScript enabled" else "JavaScript disabled", "code")
        })
        group.addView(UiKit.divider(context, 12))
        group.addView(UiKit.toggleRow(context, "Dark web pages", "Request dark theme with CSS fallback", app.prefs.forcedDark, accent, grouped = true) {
            app.prefs.forcedDark = it
            app.applyRuntimePrivacySettings()
            app.shieldBridge.pushConfig()
            onSettingChanged()
            SlideNotice.show(context, if (it) "Dark pages enabled" else "Dark pages disabled", "moon")
        })
        if (host.isNotEmpty()) {
            group.addView(UiKit.divider(context, 12))
            val paused = app.prefs.getPausedHosts().contains(host.lowercase())
            group.addView(UiKit.toggleRow(context, "Pause shield on $host", "Allow blocked requests on this site", paused, accent, grouped = true) {
                app.prefs.setHostPaused(host, it)
                app.shieldBridge.pushConfig()
                onSettingChanged()
                SlideNotice.show(context, if (it) "Shield paused on $host" else "Shield active on $host", "shield")
            })
        }
        box.addView(group)
        box.addView(UiKit.spacer(context, 10))
        box.addView(UiKit.pillButton(context, "Toggle reader view", app.prefs.accent.softHex, accent) {
            app.shieldBridge.toggleReaderMode()
        })

        scroll.addView(box)
        contentHost.addView(scroll)
    }
}
