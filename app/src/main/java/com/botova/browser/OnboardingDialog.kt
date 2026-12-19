package com.botova.browser

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * First-run setup flow: lets the user choose a browsing preset and theme mode.
 * Everything is stored locally with zero data collection.
 */
class OnboardingDialog(
    private val context: Context,
    private val app: BotovaApp,
    private val isFirstRun: Boolean,
    private val onApplied: (presetTitle: String) -> Unit
) {
    private var selectedPresetId: String = app.prefs.selectedPresetId
    private var selectedTheme: ThemeMode = app.prefs.themeMode

    fun show() {
        val dialog = Dialog(context, R.style.BotovaSheetDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setCancelable(!isFirstRun)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 20, UiKit.BORDER_SUBTLE)
            setPadding(UiKit.dp(context, 18), UiKit.dp(context, 18), UiKit.dp(context, 18), UiKit.dp(context, 16))
        }

        val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val themeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        lateinit var render: () -> Unit
        render = {
            UiKit.syncTheme(context, app.prefs)
            val accent = app.prefs.accent.hex
            val soft = app.prefs.accent.softHex

            root.background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 20, UiKit.BORDER_SUBTLE)

            // Theme selector pills
            themeRow.removeAllViews()
            ThemeMode.values().forEachIndexed { idx, mode ->
                val sel = selectedTheme == mode
                val btn = UiKit.pillButton(
                    context,
                    mode.label,
                    if (sel) soft else UiKit.BG_CARD,
                    if (sel) accent else UiKit.TEXT_SECONDARY,
                    if (sel) accent else UiKit.BORDER_LIGHT
                ) {
                    selectedTheme = mode
                    app.prefs.themeMode = mode
                    if (mode == ThemeMode.LIGHT_ONLY && !app.prefs.wallpaper.isLightWallpaper && app.prefs.wallpaper != WallpaperOption.CUSTOM) {
                        app.prefs.wallpaper = WallpaperOption.ALABASTER_PAPER
                    } else if (mode == ThemeMode.DARK_ONLY && app.prefs.wallpaper.isLightWallpaper) {
                        app.prefs.wallpaper = WallpaperOption.OBSIDIAN_DUSK
                    }
                    UiKit.syncTheme(context, app.prefs)
                    render()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < ThemeMode.values().lastIndex) marginEnd = UiKit.dp(context, 6)
                    }
                }
                themeRow.addView(btn)
            }

            // Presets list
            listContainer.removeAllViews()
            PrefsManager.BUILTIN_PRESETS.forEachIndexed { idx, preset ->
                val sel = selectedPresetId == preset.id
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.roundedBg(
                        context,
                        if (sel) soft else UiKit.BG_CARD,
                        13,
                        if (sel) accent else UiKit.BORDER_LIGHT,
                        if (sel) 2 else 1
                    )
                    setPadding(UiKit.dp(context, 12), UiKit.dp(context, 11), UiKit.dp(context, 12), UiKit.dp(context, 11))
                    setOnClickListener {
                        UiKit.animateTap(this) {
                            selectedPresetId = preset.id
                            render()
                        }
                    }
                }

                val iconWrap = LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    background = UiKit.roundedBg(context, if (sel) accent else UiKit.BG_SURFACE, 10)
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 36), UiKit.dp(context, 36)).apply {
                        marginEnd = UiKit.dp(context, 11)
                    }
                }
                iconWrap.addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable(preset.iconKind, if (sel) UiKit.ON_ACCENT else accent))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 19), UiKit.dp(context, 19))
                })
                card.addView(iconWrap)

                val info = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                info.addView(UiKit.label(context, preset.title, 13.5f, UiKit.TEXT_PRIMARY, bold = true))
                info.addView(UiKit.label(context, preset.subtitle, 11.5f, UiKit.TEXT_SECONDARY).apply {
                    setPadding(0, UiKit.dp(context, 2), 0, UiKit.dp(context, 5))
                })

                val tagRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                preset.tags.forEachIndexed { tIdx, tag ->
                    val chip = UiKit.label(
                        context,
                        tag,
                        10f,
                        if (sel) accent else UiKit.TEXT_MUTED,
                        bold = true
                    ).apply {
                        background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 6, UiKit.BORDER_LIGHT)
                        setPadding(UiKit.dp(context, 7), UiKit.dp(context, 2), UiKit.dp(context, 7), UiKit.dp(context, 2))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            if (tIdx < preset.tags.lastIndex) marginEnd = UiKit.dp(context, 5)
                        }
                    }
                    tagRow.addView(chip)
                }
                info.addView(tagRow)
                card.addView(info)

                listContainer.addView(card)
                if (idx < PrefsManager.BUILTIN_PRESETS.lastIndex) {
                    listContainer.addView(UiKit.spacer(context, 8))
                }
            }
            UiKit.applyFontTree(context, root)
        }

        // Top Brand Row
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logoIv = ImageView(context).apply {
            setImageResource(app.prefs.appIcon.mipmapRes)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 34), UiKit.dp(context, 34)).apply {
                marginEnd = UiKit.dp(context, 10)
            }
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(UiKit.label(context, if (isFirstRun) "Welcome to Botova" else "Browser Presets", 17.5f, UiKit.TEXT_PRIMARY, bold = true))
        titleCol.addView(UiKit.label(context, "How will you use this browser?", 12.5f, UiKit.TEXT_SECONDARY))
        topRow.addView(logoIv)
        topRow.addView(titleCol)
        if (!isFirstRun) {
            val closeIv = ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6), UiKit.dp(context, 6))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30))
                setOnClickListener { AnimKit.animateTap(this) { dialog.dismiss() } }
            }
            topRow.addView(closeIv)
        }
        root.addView(topRow)

        root.addView(UiKit.spacer(context, 6))
        root.addView(
            UiKit.label(
                context,
                "Settings are tailored locally on your device. No data is collected or shared.",
                11.5f,
                UiKit.TEXT_MUTED
            )
        )
        root.addView(UiKit.spacer(context, 10))

        // Appearance Mode row
        root.addView(UiKit.label(context, "Appearance", 11.5f, UiKit.TEXT_SECONDARY, bold = true))
        root.addView(UiKit.spacer(context, 6))
        root.addView(themeRow)
        root.addView(UiKit.spacer(context, 12))

        // Scrollable preset cards
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (context.resources.displayMetrics.heightPixels * 0.46f).toInt()
            )
            addView(listContainer)
        }
        root.addView(scroll)
        root.addView(UiKit.spacer(context, 12))

        // Footer buttons
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (isFirstRun) {
            footer.addView(UiKit.pillButton(context, "Skip", UiKit.BG_CARD, UiKit.TEXT_SECONDARY, UiKit.BORDER_LIGHT) {
                app.prefs.onboardingCompleted = true
                dialog.dismiss()
                onApplied("Default")
            })
            footer.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 8), 1) })
        }
        footer.addView(
            UiKit.pillButton(context, if (isFirstRun) "Continue" else "Apply Preset", app.prefs.accent.hex, UiKit.ON_ACCENT) {
                app.prefs.themeMode = selectedTheme
                app.prefs.applyPreset(selectedPresetId)
                app.prefs.onboardingCompleted = true
                val chosenTitle = PrefsManager.BUILTIN_PRESETS.firstOrNull { it.id == selectedPresetId }?.title ?: "Default"
                dialog.dismiss()
                onApplied(chosenTitle)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        root.addView(footer)

        render()
        dialog.setContentView(root)
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.93f).toInt().coerceAtMost(UiKit.dp(context, 430)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.setGravity(Gravity.CENTER)
        dialog.show()
        UiKit.animateSheetEntry(root)
    }
}
