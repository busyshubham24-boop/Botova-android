package com.botova.browser

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Live preview renderer for .botova-ui packs. It draws the toolbar slots and style,
 * Home grid widgets, gesture summary and side-tab placement without touching runtime state.
 */
object LayoutStudioPreview {
    fun build(context: Context, spec: UiThemeSpec): View {
        val base = spec.color("base", useLight = false)
        val barColor = spec.color("bar", useLight = false)
        val pillColor = spec.color("pill", useLight = false)
        val surface = spec.color("surface", useLight = false)
        val textPrimary = spec.color("textPrimary", useLight = false)
        val textSecondary = spec.color("textSecondary", useLight = false)
        val border = spec.color("borderSubtle", useLight = false)
        val accent = spec.color("success", useLight = false)

        val outer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                UiKit.dp(context, 196)
            )
            background = UiKit.roundedBg(context, base, 18, border)
            clipToOutline = true
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val toolbar = buildToolbar(context, spec, barColor, pillColor, textPrimary, textSecondary, border, accent)
        val home = buildHome(context, spec, surface, pillColor, textPrimary, textSecondary, accent, border)
        val top = spec.toolbar.position.ifBlank { spec.toolbarPosition } != "bottom"
        if (top) {
            column.addView(toolbar)
            column.addView(home, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            column.addView(home, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            column.addView(toolbar)
        }
        outer.addView(column)

        // Side tab preview overlay
        val side = spec.sideTab
        val style = side.style.ifBlank { "drawer" }
        val pct = side.widthPercent.coerceIn(60, 95) / 100f
        val sidePanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = UiKit.roundedBg(
                context,
                if (style == "full") spec.color("glass", useLight = false) else surface,
                if (style == "full") 0 else 14,
                border
            )
            setPadding(UiKit.dp(context, 4), UiKit.dp(context, 8), UiKit.dp(context, 4), UiKit.dp(context, 8))
            addView(UiKit.label(context, "Side\ntab", 9f, textSecondary, bold = true).apply {
                gravity = Gravity.CENTER
            })
        }
        val sideLp = FrameLayout.LayoutParams(UiKit.dp(context, 54), FrameLayout.LayoutParams.MATCH_PARENT).apply {
            gravity = if (side.side == "right") Gravity.END else Gravity.START
            if (style != "full") {
                topMargin = UiKit.dp(context, 6)
                bottomMargin = UiKit.dp(context, 6)
                if (side.side == "right") marginEnd = UiKit.dp(context, 6) else marginStart = UiKit.dp(context, 6)
            }
        }
        sidePanel.layoutParams = sideLp
        outer.addView(sidePanel)
        outer.addOnLayoutChangeListener { v, left, topPx, right, bottom, _, _, _, _ ->
            val w = (right - left - UiKit.dp(context, if (style == "full") 0 else 12)) * pct
            val target = w.toInt().coerceAtLeast(UiKit.dp(context, 24))
            if (sidePanel.layoutParams.width != target) {
                sidePanel.layoutParams.width = target
                sidePanel.requestLayout()
            }
        }
        return outer
    }

    private fun buildToolbar(
        context: Context,
        spec: UiThemeSpec,
        barColor: Int,
        pillColor: Int,
        textPrimary: Int,
        textSecondary: Int,
        border: Int,
        accent: Int
    ): View {
        val floating = spec.toolbar.style == "floating"
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                UiKit.dp(context, if (floating) 8 else 0),
                UiKit.dp(context, if (floating) 5 else 0),
                UiKit.dp(context, if (floating) 8 else 0),
                UiKit.dp(context, if (floating) 5 else 0)
            )
        }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 4), UiKit.dp(context, 6), UiKit.dp(context, 4))
            background = if (floating) UiKit.roundedBg(context, barColor, 16, border, 1) else ColorDrawable(barColor)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(context, 30))
        }
        val slots = spec.toolbar.slots.ifEmpty { UiThemeSpec.DEFAULT_TOOLBAR_SLOTS }
        slots.forEach { id ->
            when (id) {
                "address" -> bar.addView(FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(context, 22), 1f).apply {
                        marginStart = UiKit.dp(context, 2)
                        marginEnd = UiKit.dp(context, 2)
                    }
                    background = UiKit.roundedBg(context, pillColor, 11)
                    addView(UiKit.label(context, "Search or address", 8.5f, textSecondary).apply {
                        gravity = Gravity.CENTER_VERTICAL or Gravity.START
                        setPadding(UiKit.dp(context, 7), 0, 0, 0)
                    })
                })
                else -> bar.addView(slotPreview(context, id, textPrimary, accent, 20))
            }
        }
        wrapper.addView(bar)
        val secondary = spec.toolbar.secondarySlots
        if (secondary.isNotEmpty()) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, UiKit.dp(context, 3), 0, 0)
            }
            secondary.forEach { id -> row.addView(slotPreview(context, id, textPrimary, accent, 18)) }
            wrapper.addView(row)
        }
        return wrapper
    }

    private fun slotPreview(context: Context, id: String, textPrimary: Int, accent: Int, sizeDp: Int): View {
        val size = UiKit.dp(context, sizeDp)
        val iconName = when (id) {
            "back" -> "back"
            "reload" -> "reload"
            "home" -> "home"
            "bookmark" -> "star"
            "devtools" -> "code"
            "new_tab" -> "plus"
            "menu" -> "menu"
            else -> ""
        }
        if (id == "tab_count") {
            return UiKit.label(context, "2", 8.5f, textPrimary, bold = true).apply {
                gravity = Gravity.CENTER
                background = UiKit.roundedBg(context, Color.TRANSPARENT, 6, textPrimary, 1)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = UiKit.dp(context, 2)
                    marginEnd = UiKit.dp(context, 2)
                }
            }
        }
        return ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable(iconName.ifEmpty { "menu" }, if (id == "new_tab") accent else textPrimary))
            setPadding(UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3), UiKit.dp(context, 3))
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginStart = UiKit.dp(context, 2)
                marginEnd = UiKit.dp(context, 2)
            }
        }
    }

    private fun buildHome(
        context: Context,
        spec: UiThemeSpec,
        surface: Int,
        pillColor: Int,
        textPrimary: Int,
        textSecondary: Int,
        accent: Int,
        border: Int
    ): View {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12))
        }
        val widgets = spec.home.widgets.ifEmpty { UiThemeSpec.DEFAULT_HOME_WIDGETS }
        val cols = spec.home.columns.coerceIn(3, 5)
        widgets.forEach { widgetId ->
            when (widgetId) {
                "clock" -> content.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(UiKit.label(context, "12:30", 22f, textPrimary, bold = true))
                    addView(UiKit.label(context, "Mon, Jan 1", 8.5f, textSecondary))
                })
                "library" -> content.addView(UiKit.label(context, "Library", 9f, textPrimary, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = UiKit.roundedBg(context, pillColor, 10, border, 1)
                    setPadding(UiKit.dp(context, 12), UiKit.dp(context, 4), UiKit.dp(context, 12), UiKit.dp(context, 4))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = UiKit.dp(context, 6)
                        bottomMargin = UiKit.dp(context, 6)
                    }
                })
                "shortcuts" -> {
                    val grid = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = UiKit.dp(context, 6) }
                    }
                    for (rowIndex in 0 until 2) {
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = UiKit.dp(context, 5) }
                        }
                        for (c in 0 until cols) {
                            row.addView(FrameLayout(context).apply {
                                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 22), UiKit.dp(context, 22)).apply {
                                    marginStart = UiKit.dp(context, 4)
                                    marginEnd = UiKit.dp(context, 4)
                                }
                                background = UiKit.roundedBg(context, if ((rowIndex + c) % 2 == 0) pillColor else surface, 8, border, 1)
                            })
                        }
                        grid.addView(row)
                    }
                    content.addView(grid)
                }
            }
        }
        content.addView(UiKit.label(
            context,
            "Gestures: ${gestureSummary(spec)}",
            7.5f,
            textSecondary
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(context, 2) }
        })
        return content
    }

    fun gestureSummary(spec: UiThemeSpec): String {
        val active = UiThemeSpec.GESTURE_KEYS.mapNotNull { key ->
            val action = spec.gestures.actionFor(key)
            if (action == "none") null else "${key.removePrefix("swipe")} $action"
        }
        return if (active.isEmpty()) "none" else active.joinToString(", ")
    }
}

/**
 * In-App Layout Studio: live preview, strict schema validation, import/export sharing,
 * and a hard-coded safe-mode reset.
 */
class LayoutStudio(
    private val context: Context,
    private val app: BotovaApp,
    private val initialJson: String? = null,
    private val onPickLayoutFile: () -> Unit = {},
    private val onSaveLayoutFile: (json: String, name: String) -> Unit = { _, _ -> },
    private val onApplied: (UiThemeSpec) -> Unit = {},
    private val onSafeReset: () -> Unit = {}
) {
    private val dialog = Dialog(context, R.style.BotovaSheetDialog)
    private var editor: EditText? = null
    private var previewHolder: FrameLayout? = null
    private var statusTv: TextView? = null
    private var lastValidSpec: UiThemeSpec = app.prefs.activeUiThemeSpec()
    private var suppressWatcher = false

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 18, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 14), UiKit.dp(context, 12), UiKit.dp(context, 14), UiKit.dp(context, 12))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(UiKit.label(context, "Layout Studio", 17f, UiKit.TEXT_PRIMARY, bold = true))
        titleCol.addView(UiKit.label(context, ".botova-ui schema v${UiThemeSpec.SCHEMA_VERSION} · live preview", 10.5f, UiKit.TEXT_MUTED))
        header.addView(titleCol)
        header.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 32), UiKit.dp(context, 32))
            contentDescription = "Close Layout Studio"
            setOnClickListener { AnimKit.animateTap(this) { dialog.dismiss() } }
        })
        root.addView(header)
        root.addView(UiKit.spacer(context, 8))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, UiKit.dp(context, 8))
        }

        if (app.prefs.layoutSafeMode) {
            val reason = app.prefs.layoutSafeModeReason
            body.addView(UiKit.label(
                context,
                "Safe Mode is active. The browser uses hard-coded safe defaults." +
                    if (reason.isNotBlank()) " Reason: $reason" else "",
                11f,
                UiKit.COLOR_DANGER,
                bold = true
            ).apply {
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 10, UiKit.COLOR_DANGER, 1)
                setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = UiKit.dp(context, 8) }
            })
        }

        previewHolder = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                UiKit.dp(context, 196)
            )
        }
        body.addView(previewHolder)
        body.addView(UiKit.spacer(context, 6))

        statusTv = UiKit.label(context, "", 11f, UiKit.TEXT_SECONDARY).apply {
            setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 6))
        }
        body.addView(statusTv)

        // Quick controls for the most common fields; every edit rewrites the JSON and preview.
        val quickRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        quickRow.addView(UiKit.pillButton(context, "Bar style", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            val spec = lastValidSpec
            val next = if (spec.toolbar.style == "floating") "full" else "floating"
            rewriteFromSpec(spec.copy(toolbar = spec.toolbar.copy(style = next)))
        })
        quickRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        quickRow.addView(UiKit.pillButton(context, "Toolbar side", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            val spec = lastValidSpec
            val pos = spec.toolbar.position.ifBlank { spec.toolbarPosition }.ifBlank { "bottom" }
            val next = if (pos == "bottom") "top" else "bottom"
            rewriteFromSpec(spec.copy(
                toolbarPosition = next,
                toolbar = spec.toolbar.copy(position = next)
            ))
        })
        quickRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        quickRow.addView(UiKit.pillButton(context, "Home columns", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            val spec = lastValidSpec
            val next = when (spec.home.columns.coerceIn(3, 5)) { 3 -> 4; 4 -> 5; else -> 3 }
            rewriteFromSpec(spec.copy(home = spec.home.copy(columns = next)))
        })
        quickRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        quickRow.addView(UiKit.pillButton(context, "Side tab", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            val spec = lastValidSpec
            val side = if (spec.sideTab.side == "right") "left" else "right"
            rewriteFromSpec(spec.copy(sideTab = spec.sideTab.copy(side = side)))
        })
        body.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(quickRow)
        })
        body.addView(UiKit.spacer(context, 8))

        body.addView(UiKit.label(context, "Layout JSON", 12.5f, UiKit.TEXT_PRIMARY, bold = true))
        body.addView(UiKit.label(
            context,
            "toolbar.slots · toolbar.style · gestures · home.widgets · sideTab",
            10f,
            UiKit.TEXT_MUTED
        ).apply { setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 5)) })

        editor = EditText(context).apply {
            setText(initialJson ?: app.prefs.activeUiThemeSpec().toJsonString(pretty = true))
            setTextColor(UiKit.TEXT_PRIMARY)
            setHintTextColor(UiKit.TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = android.graphics.Typeface.MONOSPACE
            background = UiKit.roundedBg(context, UiKit.BG_BASE, 10, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 8), UiKit.dp(context, 10), UiKit.dp(context, 8))
            gravity = Gravity.TOP or Gravity.START
            minLines = 10
            isVerticalScrollBarEnabled = true
            setHorizontallyScrolling(false)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                UiKit.dp(context, 190)
            )
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!suppressWatcher) updateLive(s?.toString().orEmpty())
                }
            })
        }
        body.addView(editor)
        scroll.addView(body)
        root.addView(scroll)
        root.addView(UiKit.spacer(context, 8))

        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(UiKit.pillButton(context, "Validate", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            val v = LayoutSchema.validate(editor?.text?.toString())
            showStatus(v, applied = false)
        })
        row1.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 5), 1) })
        row1.addView(UiKit.pillButton(context, "Import", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            importFromClipboard()
        })
        row1.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 5), 1) })
        row1.addView(UiKit.pillButton(context, "Open file", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            onPickLayoutFile()
        })
        row1.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 5), 1) })
        row1.addView(UiKit.pillButton(context, "Share", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            shareCurrentJson()
        })
        row1.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 5), 1) })
        row1.addView(UiKit.pillButton(context, "Save file", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) {
            saveCurrentJson()
        })
        root.addView(row1)
        root.addView(UiKit.spacer(context, 7))

        val row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(UiKit.pillButton(context, "Safe Reset", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
            app.prefs.resetUiThemeSpec()
            app.prefs.syncCurrentToActiveProfile()
            UiKit.syncTheme(context, app.prefs)
            onSafeReset()
            rewriteFromSpec(app.prefs.activeUiThemeSpec())
            SlideNotice.show(context, "Layout reset to safe defaults", "restore")
        })
        row2.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        row2.addView(UiKit.pillButton(context, "Apply layout", app.prefs.accent.hex, UiKit.ON_ACCENT) {
            applyCurrentJson()
        })
        root.addView(row2)

        dialog.setContentView(root)
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (context.resources.displayMetrics.heightPixels * 0.88f).toInt()
        )
        dialog.window?.setGravity(Gravity.CENTER)
        dialog.setOnShowListener {
            SlideNotice.bindDialogWindow(dialog.window)
            AnimKit.animateSheetEntry(root)
        }
        dialog.setOnDismissListener { SlideNotice.unbindDialogWindow(dialog.window) }
        dialog.show()
        updateLive(editor?.text?.toString().orEmpty())
    }

    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss()
    }

    fun isShowing(): Boolean = dialog.isShowing

    /** Loads imported JSON into the editor and refreshes the live preview. */
    fun loadJson(raw: String) {
        suppressWatcher = true
        editor?.setText(raw)
        suppressWatcher = false
        updateLive(raw)
        if (dialog.isShowing) dialog.window?.decorView?.bringToFront()
    }

    private fun rewriteFromSpec(spec: UiThemeSpec) {
        suppressWatcher = true
        editor?.setText(spec.toJsonString(pretty = true))
        suppressWatcher = false
        updateLive(editor?.text?.toString().orEmpty())
    }

    private fun updateLive(raw: String) {
        val validation = LayoutSchema.validate(raw)
        val parsed = try { UiThemeSpec.fromJson(raw) } catch (_: Exception) { null }
        if (parsed != null) {
            lastValidSpec = parsed
            previewHolder?.removeAllViews()
            previewHolder?.addView(LayoutStudioPreview.build(context, parsed))
        }
        showStatus(validation, applied = false)
    }

    private fun showStatus(v: LayoutValidationResult, applied: Boolean) {
        val tv = statusTv ?: return
        if (v.ok) {
            val spec = lastValidSpec
            val suffix = " · slots ${spec.toolbar.slots.size} · ${spec.toolbar.style} · Home ${spec.home.columns} cols · side ${spec.sideTab.side}"
            tv.text = (if (applied) "Applied. " else "") + v.summary() + suffix
            tv.setTextColor(if (applied) app.prefs.accent.hex else UiKit.TEXT_SECONDARY)
        } else {
            tv.text = "Fix before apply:\n" + v.errors.take(4).joinToString("\n")
            tv.setTextColor(UiKit.COLOR_DANGER)
        }
    }

    private fun currentRaw(): String = editor?.text?.toString().orEmpty()

    private fun applyCurrentJson() {
        val raw = currentRaw()
        val v = LayoutSchema.validate(raw)
        if (!v.ok) {
            showStatus(v, applied = false)
            SlideNotice.show(context, "Layout not applied: schema validation failed", "close", UiKit.COLOR_DANGER)
            return
        }
        val spec = app.prefs.applyCustomUiThemeSpec(raw)
        if (spec == null) {
            val fallback = LayoutSchema.validate(raw)
            showStatus(fallback, applied = false)
            SlideNotice.show(context, "Layout not applied", "close", UiKit.COLOR_DANGER)
            return
        }
        lastValidSpec = spec
        showStatus(v, applied = true)
        onApplied(spec)
        SlideNotice.show(context, "Layout applied: ${spec.name}", "check")
    }

    private fun importFromClipboard() {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
            if (text.isNullOrBlank()) {
                SlideNotice.show(context, "Clipboard is empty", "close", UiKit.COLOR_DANGER)
                return
            }
            loadJson(text)
            SlideNotice.show(context, "Layout JSON pasted into editor", "check")
        } catch (_: Exception) {
            SlideNotice.show(context, "Could not read clipboard", "close", UiKit.COLOR_DANGER)
        }
    }

    private fun shareCurrentJson() {
        val raw = currentRaw()
        val v = LayoutSchema.validate(raw)
        if (!v.ok) {
            showStatus(v, applied = false)
            SlideNotice.show(context, "Fix schema errors before sharing", "close", UiKit.COLOR_DANGER)
            return
        }
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = LayoutSchema.MIME_TYPE
                putExtra(Intent.EXTRA_SUBJECT, LayoutSchema.shareSubject(lastValidSpec))
                putExtra(Intent.EXTRA_TEXT, raw)
            }
            context.startActivity(Intent.createChooser(send, "Share .botova-ui layout"))
        } catch (_: Exception) {
            SlideNotice.show(context, "No app can share this layout", "close", UiKit.COLOR_DANGER)
        }
    }

    private fun saveCurrentJson() {
        val raw = currentRaw()
        val v = LayoutSchema.validate(raw)
        if (!v.ok) {
            showStatus(v, applied = false)
            SlideNotice.show(context, "Fix schema errors before saving", "close", UiKit.COLOR_DANGER)
            return
        }
        val safeName = lastValidSpec.name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "botova-layout" }
        onSaveLayoutFile(raw, "$safeName${UiThemeSpec.FILE_EXTENSION}")
    }
}
