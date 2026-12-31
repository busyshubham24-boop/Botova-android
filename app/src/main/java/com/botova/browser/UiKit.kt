package com.botova.browser

import android.app.Dialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object UiKit {
    @Volatile
    var isLightMode: Boolean = false
        private set

    @Volatile
    var densityScale: Float = 0.84f
        private set

    @Volatile
    var showDescriptions: Boolean = true
        private set

    @Volatile
    var glassModeEnabled: Boolean = false
        private set

    @Volatile
    var currentIconTheme: IconTheme = IconTheme.LINE
        private set

    // Active runtime UI pack. Colors, corners, spacing, text size and layout come from here.
    @Volatile
    var themeSpec: UiThemeSpec = UiThemeSpec.CLASSIC
        private set

    // Lightweight downsampled thumbnail cache (~2 MB max) to keep Settings 60-120fps
    private val thumbCache = object : LruCache<String, Bitmap>(16) {
        override fun entryRemoved(evicted: Boolean, key: String?, oldValue: Bitmap?, newValue: Bitmap?) {
            // Do not recycle while an ImageView might still reference it on screen
        }
    }

    fun syncTheme(context: Context, prefs: PrefsManager) {
        try {
            themeSpec = prefs.activeUiThemeSpec()
            isLightMode = prefs.isEffectiveLightMode(context)
            densityScale = prefs.uiDensity.scale
            showDescriptions = prefs.showDescriptions
            glassModeEnabled = prefs.glassModeEnabled
            currentIconTheme = prefs.iconTheme
            // Glass mode always includes transient motion blur; users can still disable it
            // separately after turning Glass mode off.
            AnimKit.motionBlurEnabled = prefs.motionBlurEnabled || glassModeEnabled
            AnimKit.syncReducedMotion(context)
        } catch (_: Exception) {
            // Hard-coded fallback: never let a bad layout block first paint.
            prefs.enterLayoutSafeMode("Theme sync failed")
            themeSpec = UiThemeSpec.SAFE_MODE
            densityScale = 1f
            showDescriptions = true
        }
    }

    // Design System spacing, radii, and accessibility tokens
    const val SPACE_XS = 4
    const val SPACE_SM = 8
    const val SPACE_MD = 12
    const val SPACE_LG = 16
    const val SPACE_XL = 24
    const val RADIUS_SM = 8
    const val RADIUS_MD = 12
    const val RADIUS_LG = 16
    const val RADIUS_PILL = 20
    const val MIN_TOUCH_TARGET_DP = 48

    fun setA11yLabel(view: View, description: String) {
        view.contentDescription = description
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun getCachedWallpaperThumb(resId: Int): Bitmap? =
        thumbCache.get("res_$resId")?.takeIf { !it.isRecycled }

    fun getCachedFileThumb(file: File): Bitmap? {
        if (!file.exists()) return null
        return thumbCache.get("file_${file.absolutePath}_${file.lastModified()}")?.takeIf { !it.isRecycled }
    }

    fun getWallpaperThumb(context: Context, resId: Int): Bitmap? {
        val key = "res_$resId"
        thumbCache.get(key)?.let { if (!it.isRecycled) return it }
        return try {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 4
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeResource(context.resources, resId, opts)?.also {
                thumbCache.put(key, it)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getFileThumb(file: File): Bitmap? {
        if (!file.exists()) return null
        val key = "file_${file.absolutePath}_${file.lastModified()}"
        thumbCache.get(key)?.let { if (!it.isRecycled) return it }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxDim / sample > 220) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)?.also {
                thumbCache.put(key, it)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun clearThumbnailCache() {
        thumbCache.evictAll()
    }

    // Obsidian Design System palette, resolved from the active runtime UI pack.
    private fun tone(token: String): Int = themeSpec.color(token, isLightMode)
    val BG_BASE: Int get() = tone("base")
    val BG_BAR: Int get() = tone("bar")
    val BG_PILL: Int get() = tone("pill")
    val BG_SURFACE: Int get() = tone("surface")
    val BG_SURFACE_TRANSLUCENT: Int get() = tone("surfaceTranslucent")
    val BG_CARD: Int get() = tone("card")
    val BG_GLASS: Int get() = tone("glass")
    val BORDER_SUBTLE: Int get() = tone("borderSubtle")
    val BORDER_LIGHT: Int get() = tone("borderLight")
    val TEXT_PRIMARY: Int get() = tone("textPrimary")
    val TEXT_SECONDARY: Int get() = tone("textSecondary")
    val TEXT_MUTED: Int get() = tone("textMuted")
    val COLOR_SUCCESS: Int get() = tone("success")
    val COLOR_DANGER: Int get() = tone("danger")
    val COLOR_WARN: Int get() = tone("warn")
    val ON_ACCENT: Int get() = tone("onAccent")
    val SCRIM: Int get() = tone("scrim")
    val SCRIM_STRONG: Int get() = tone("scrimStrong")
    val SCRIM_MODAL: Int get() = tone("scrimModal")
    val DANGER_SOFT: Int get() = tone("dangerSoft")
    val DANGER_FAINT: Int get() = tone("dangerFaint")
    val DANGER_SUBTLE: Int get() = tone("dangerSubtle")
    val SUCCESS_SOFT: Int get() = tone("successSoft")
    val WALLPAPER_LIGHT_SURFACE: Int get() = tone("wallpaperLightSurface")
    val WALLPAPER_OVERLAY_LIGHT: Int get() = tone("wallpaperOverlayLight")
    val WALLPAPER_OVERLAY_DARK: Int get() = tone("wallpaperOverlayDark")
    val WALLPAPER_OVERLAY_CUSTOM: Int get() = tone("wallpaperOverlayCustom")
    val WALLPAPER_TEXT_ON_LIGHT: Int get() = tone("wallpaperTextOnLight")
    val WALLPAPER_TEXT_ON_DARK: Int get() = tone("wallpaperTextOnDark")
    val TAB_BADGE_BACKGROUND: Int get() = tone("tabBadgeBackground")
    val TERMINAL_BACKGROUND: Int get() = tone("terminalBackground")
    val TERMINAL_MUTED: Int get() = tone("terminalMuted")
    val TERMINAL_ERROR: Int get() = tone("terminalError")
    val TERMINAL_WARN: Int get() = tone("terminalWarn")
    val TERMINAL_SUCCESS: Int get() = tone("terminalSuccess")
    val TERMINAL_OUTPUT: Int get() = tone("terminalOutput")
    val SWITCH_OFF_TRACK: Int get() = tone("switchOffTrack")

    private var cachedFont: Typeface? = null
    private var cachedFontBold: Typeface? = null

    fun font(context: Context): Typeface {
        cachedFont?.let { return it }
        return try {
            ResourcesCompat.getFont(context, R.font.dm_sans)?.also { cachedFont = it } ?: Typeface.SANS_SERIF
        } catch (_: Exception) {
            Typeface.SANS_SERIF
        }
    }

    fun fontBold(context: Context): Typeface {
        cachedFontBold?.let { return it }
        return Typeface.create(font(context), Typeface.BOLD).also { cachedFontBold = it }
    }

    fun applyFontTree(context: Context, view: View) {
        val tfNorm = font(context)
        val tfBold = fontBold(context)
        when (view) {
            is TextView -> {
                if (view.typeface === tfNorm || view.typeface === tfBold) return
                val isBold = view.typeface?.isBold == true
                view.typeface = if (isBold) tfBold else tfNorm
            }
            is ViewGroup -> {
                for (i in 0 until view.childCount) {
                    applyFontTree(context, view.getChildAt(i))
                }
            }
        }
    }

    fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).roundToInt()
    }

    /** Density-scaled dp for Compact / Comfortable / Spacious layout, plus UI pack density. */
    fun sdp(context: Context, value: Int): Int {
        val scaled = (value * densityScale * themeSpec.densityScale).coerceAtLeast(1f)
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            scaled,
            context.resources.displayMetrics
        ).roundToInt()
    }

    fun animateTap(view: View, action: () -> Unit) = AnimKit.animateTap(view, action)

    fun animateSheetEntry(root: View) = AnimKit.animateSheetEntry(root)

    fun animateDrawerEntry(root: View, fromRight: Boolean) = AnimKit.animateDrawerEntry(root, fromRight)

    fun animateStagger(view: View, index: Int, fromY: Float = 16f) = AnimKit.animateStagger(view, index, fromY)

    fun roundedBg(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 12,
        strokeColor: Int = Color.TRANSPARENT,
        strokeDp: Int = 1
    ): GradientDrawable {
        if (glassModeEnabled && fillColor != Color.TRANSPARENT) {
            val alpha = if (isLightMode) 194 else 164
            val translucent = Color.argb(
                alpha,
                Color.red(fillColor),
                Color.green(fillColor),
                Color.blue(fillColor)
            )
            val edge = if (strokeColor == Color.TRANSPARENT) BORDER_SUBTLE else strokeColor
            return glassBg(
                context = context,
                baseColor = translucent,
                accentTint = edge,
                radiusDp = radiusDp,
                strokeColor = edge,
                strokeDp = strokeDp
            )
        }
        return GradientDrawable().apply {
            setColor(fillColor)
            val scaledRadius = (radiusDp * themeSpec.radiusScale).roundToInt().coerceAtLeast(0)
            cornerRadius = dp(context, scaledRadius).toFloat()
            if (strokeColor != Color.TRANSPARENT) {
                setStroke(dp(context, strokeDp), strokeColor)
            }
        }
    }

    /**
     * Translucent frosted-glass surface with a subtle directional accent gradient and hairline border.
     * Uses pure GradientDrawable so scale/alpha/translation animations in AnimKit stay 60fps.
     */
    fun glassBg(
        context: Context,
        baseColor: Int = BG_GLASS,
        accentTint: Int = BORDER_SUBTLE,
        radiusDp: Int = 16,
        strokeColor: Int = BORDER_SUBTLE,
        strokeDp: Int = 1
    ): GradientDrawable {
        val topAlpha = ((Color.alpha(baseColor).coerceAtLeast(180)) * 0.94f).roundToInt().coerceIn(140, 238)
        val botAlpha = ((Color.alpha(baseColor).coerceAtLeast(180)) * 0.84f).roundToInt().coerceIn(120, 224)
        val tintR = Color.red(accentTint)
        val tintG = Color.green(accentTint)
        val tintB = Color.blue(accentTint)
        val baseR = Color.red(baseColor)
        val baseG = Color.green(baseColor)
        val baseB = Color.blue(baseColor)
        val startColor = Color.argb(
            topAlpha,
            (baseR * 0.90f + tintR * 0.10f).roundToInt().coerceIn(0, 255),
            (baseG * 0.90f + tintG * 0.10f).roundToInt().coerceIn(0, 255),
            (baseB * 0.90f + tintB * 0.10f).roundToInt().coerceIn(0, 255)
        )
        val endColor = Color.argb(botAlpha, baseR, baseG, baseB)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(startColor, endColor)).apply {
            val scaledRadius = (radiusDp * themeSpec.radiusScale).roundToInt().coerceAtLeast(0)
            cornerRadius = dp(context, scaledRadius).toFloat()
            if (strokeColor != Color.TRANSPARENT) {
                setStroke(dp(context, strokeDp), strokeColor)
            }
        }
    }

    fun label(
        context: Context,
        text: String,
        sizeSp: Float = 13.5f,
        color: Int = TEXT_PRIMARY,
        bold: Boolean = false
    ): TextView {
        return TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (sizeSp * themeSpec.textScale).coerceAtLeast(6f))
            setTextColor(color)
            letterSpacing = 0.005f
            setLineSpacing(0f, 1.10f)
            typeface = if (bold) fontBold(context) else font(context)
        }
    }

    fun sectionHeader(context: Context, title: String): TextView {
        return label(context, title.uppercase(), 10.5f, TEXT_MUTED, bold = true).apply {
            letterSpacing = 0.08f
            setPadding(dp(context, 4), sdp(context, 10), dp(context, 4), sdp(context, 5))
        }
    }

    fun divider(context: Context, insetStartDp: Int = 0): View {
        return View(context).apply {
            setBackgroundColor(BORDER_LIGHT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 1)).apply {
                marginStart = dp(context, insetStartDp)
            }
        }
    }

    fun groupCard(context: Context): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(context, BG_CARD, 13, BORDER_LIGHT)
            clipToOutline = true
        }
    }

    fun pillButton(
        context: Context,
        text: String,
        bgColor: Int,
        textColor: Int = TEXT_PRIMARY,
        strokeColor: Int = Color.TRANSPARENT,
        onClick: () -> Unit
    ): TextView {
        return label(context, text, 12.5f, textColor, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(context, bgColor, 10, strokeColor)
            setPadding(sdp(context, 12), sdp(context, 8), sdp(context, 12), sdp(context, 8))
            setOnClickListener { animateTap(this, onClick) }
        }
    }

    /**
     * Mutually exclusive two-option clock format selector ("12-hour" vs "24-hour").
     * Both options cannot be active at once; tapping either selects it and deselects the other.
     */
    fun clockFormatPickerRow(
        context: Context,
        use24Hour: Boolean,
        accentColor: Int,
        softAccentColor: Int,
        compact: Boolean = false,
        onSelected: (use24Hour: Boolean) -> Unit
    ): LinearLayout {
        var selected24 = use24Hour
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = if (compact) dp(context, 10) else sdp(context, 13)
            val vPad = if (compact) dp(context, 9) else sdp(context, 10)
            setPadding(hPad, vPad, hPad, vPad)
        }
        container.addView(label(context, "Clock format", if (compact) 12.5f else 13.5f, TEXT_PRIMARY, bold = true))
        if (!compact && showDescriptions) {
            container.addView(label(context, "Choose 12-hour (3:00 PM) or 24-hour (15:00) for Home clock", 11.5f, TEXT_SECONDARY).apply {
                setPadding(0, dp(context, 2), 0, 0)
            })
        }
        container.addView(spacer(context, if (compact) 6 else 8))

        val segWrap = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(context, BG_SURFACE, 10, BORDER_LIGHT)
            setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        lateinit var btn12: TextView
        lateinit var btn24: TextView

        fun syncVisuals() {
            val active12 = !selected24
            btn12.background = if (active12) roundedBg(context, softAccentColor, 8, accentColor, 1) else null
            btn12.setTextColor(if (active12) accentColor else TEXT_SECONDARY)
            btn12.typeface = if (active12) fontBold(context) else font(context)

            val active24 = selected24
            btn24.background = if (active24) roundedBg(context, softAccentColor, 8, accentColor, 1) else null
            btn24.setTextColor(if (active24) accentColor else TEXT_SECONDARY)
            btn24.typeface = if (active24) fontBold(context) else font(context)
        }

        val btnPadV = if (compact) dp(context, 7) else dp(context, 8)
        btn12 = label(context, if (compact) "12-hour" else "12-hour (3:00 PM)", if (compact) 11.5f else 12f, TEXT_SECONDARY, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, 6), btnPadV, dp(context, 6), btnPadV)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (selected24) {
                    selected24 = false
                    syncVisuals()
                    animateTap(this) { onSelected(false) }
                }
            }
        }
        btn24 = label(context, if (compact) "24-hour" else "24-hour (15:00)", if (compact) 11.5f else 12f, TEXT_SECONDARY, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, 6), btnPadV, dp(context, 6), btnPadV)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (!selected24) {
                    selected24 = true
                    syncVisuals()
                    animateTap(this) { onSelected(true) }
                }
            }
        }

        segWrap.addView(btn12)
        segWrap.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(context, 4), 1) })
        segWrap.addView(btn24)
        syncVisuals()

        container.addView(segWrap)
        return container
    }

    fun toggleRow(
        context: Context,
        title: String,
        subtitle: String,
        checked: Boolean,
        accentColor: Int,
        grouped: Boolean = false,
        alwaysShowSubtitle: Boolean = false,
        onChanged: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (!grouped) {
                background = roundedBg(context, BG_CARD, 12, BORDER_LIGHT)
            }
            setPadding(sdp(context, 13), sdp(context, 10), sdp(context, 12), sdp(context, 10))
        }
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(context, 10)
            }
        }
        textCol.addView(label(context, title, 13.5f, TEXT_PRIMARY, bold = true))
        if (subtitle.isNotBlank() && (showDescriptions || alwaysShowSubtitle)) {
            textCol.addView(label(context, subtitle, 11.5f, TEXT_SECONDARY).apply {
                setPadding(0, dp(context, 1), 0, 0)
            })
        }

        val offTrack = SWITCH_OFF_TRACK
        val sw = Switch(context).apply {
            isChecked = checked
            thumbDrawable?.setTint(if (checked) accentColor else TEXT_SECONDARY)
            trackDrawable?.setTint(
                if (checked) Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                else offTrack
            )
            setOnCheckedChangeListener { _, isChecked ->
                thumbDrawable?.setTint(if (isChecked) accentColor else TEXT_SECONDARY)
                trackDrawable?.setTint(
                    if (isChecked) Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                    else offTrack
                )
                onChanged(isChecked)
            }
        }

        row.addView(textCol)
        row.addView(sw)
        row.setOnClickListener { AnimKit.animateTap(sw) { sw.toggle() } }
        return row
    }

    fun spacer(context: Context, heightDp: Int): View {
        return View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sdp(context, heightDp))
        }
    }

    fun showModalDialog(
        context: Context,
        title: String,
        content: View,
        positiveText: String = "Done",
        negativeText: String? = null,
        neutralText: String? = null,
        accentColor: Int,
        onPositive: (() -> Unit)? = null,
        onNegative: (() -> Unit)? = null,
        onNeutral: (() -> Unit)? = null
    ): Dialog {
        val dialog = Dialog(context, R.style.BotovaSheetDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(context, BG_SURFACE, 18, BORDER_SUBTLE)
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 14))
        }
        root.addView(label(context, title, 16f, TEXT_PRIMARY, bold = true))
        root.addView(spacer(context, 10))
        root.addView(content)
        root.addView(spacer(context, 14))

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        if (neutralText != null) {
            btnRow.addView(pillButton(context, neutralText, BG_CARD, TEXT_SECONDARY, BORDER_LIGHT) {
                onNeutral?.invoke()
                dialog.dismiss()
            })
            btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        }
        if (negativeText != null) {
            btnRow.addView(pillButton(context, negativeText, BG_CARD, TEXT_SECONDARY, BORDER_LIGHT) {
                onNegative?.invoke()
                dialog.dismiss()
            })
            btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(context, 8), 1) })
        }
        btnRow.addView(pillButton(context, positiveText, accentColor, ON_ACCENT) {
            onPositive?.invoke()
            dialog.dismiss()
        })
        root.addView(btnRow)

        dialog.setContentView(root)
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.88f).toInt().coerceAtMost(dp(context, 380)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.setGravity(Gravity.CENTER)
        dialog.setOnShowListener {
            SlideNotice.bindDialogWindow(dialog.window)
            AnimKit.animateSheetEntry(root)
        }
        dialog.setOnDismissListener { SlideNotice.unbindDialogWindow(dialog.window) }
        dialog.show()
        animateSheetEntry(root)
        return dialog
    }

    /**
     * Themed action sheet for browser-owned context actions. Avoids leaking Android's
     * platform AlertDialog styling into media and link menus.
     */
    fun showActionMenuDialog(
        context: Context,
        title: String,
        actions: List<Pair<String, () -> Unit>>,
        accentColor: Int
    ): Dialog {
        val dialog = Dialog(context, R.style.BotovaSheetDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val screenHeight = context.resources.displayMetrics.heightPixels
        val maxListHeight = minOf(dp(context, 420), (screenHeight * 0.52f).toInt())
            .coerceAtLeast(dp(context, 160))
        val listHeight = minOf(dp(context, 48) * actions.size, maxListHeight)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(context, BG_SURFACE, 18, accentColor, 1)
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 12))
        }
        root.addView(label(context, title, 15.5f, TEXT_PRIMARY, bold = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        root.addView(spacer(context, 12))

        val scroll = android.widget.ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                listHeight
            )
        }
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        actions.forEachIndexed { index, item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                background = roundedBg(context, BG_CARD, 11, BORDER_LIGHT)
                setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(context, 46)
                ).apply {
                    if (index < actions.lastIndex) bottomMargin = dp(context, 6)
                }
                setOnClickListener {
                    dialog.dismiss()
                    item.second.invoke()
                }
            }
            row.addView(View(context).apply {
                background = roundedBg(context, accentColor, 2)
                layoutParams = LinearLayout.LayoutParams(dp(context, 3), dp(context, 22)).apply {
                    marginEnd = dp(context, 12)
                }
            })
            row.addView(label(context, item.first, 13f, TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            rows.addView(row)
        }
        scroll.addView(rows)
        root.addView(scroll)
        root.addView(spacer(context, 12))
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        footer.addView(pillButton(context, "Cancel", BG_CARD, accentColor, BORDER_LIGHT) {
            dialog.dismiss()
        })
        root.addView(footer)

        dialog.setContentView(root)
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.88f).toInt().coerceAtMost(dp(context, 400)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.setGravity(Gravity.CENTER)
        dialog.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )
        dialog.setOnShowListener {
            SlideNotice.bindDialogWindow(dialog.window)
            AnimKit.animateSheetEntry(root)
        }
        dialog.setOnDismissListener { SlideNotice.unbindDialogWindow(dialog.window) }
        dialog.show()
        animateSheetEntry(root)
        return dialog
    }

    /**
     * Makes a dialog panel freely draggable anywhere inside its full-screen FrameLayout host,
     * clamping to screen bounds and persisting the exact (x, y) coordinates.
     */
    fun attachPanelDrag(
        dragHandle: View,
        panel: View,
        host: View,
        onMoved: (x: Float, y: Float) -> Unit
    ) {
        val touchSlop = ViewConfiguration.get(panel.context).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false

        dragHandle.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = panel.x
                    startY = panel.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragging && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val rootInsets = ViewCompat.getRootWindowInsets(host)?.getInsets(
                            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                        )
                        val statusId = panel.resources.getIdentifier("status_bar_height", "dimen", "android")
                        val navId = panel.resources.getIdentifier("navigation_bar_height", "dimen", "android")
                        val resStatus = if (statusId > 0) panel.resources.getDimensionPixelSize(statusId) else dp(panel.context, 32)
                        val resNav = if (navId > 0) panel.resources.getDimensionPixelSize(navId) else dp(panel.context, 18)
                        val topSafe = maxOf(host.paddingTop, maxOf(rootInsets?.top ?: 0, resStatus) + dp(panel.context, 14), dp(panel.context, 48))
                        val bottomSafe = maxOf(host.paddingBottom, maxOf(rootInsets?.bottom ?: 0, resNav) + dp(panel.context, 10))
                        val padX = maxOf(host.paddingLeft, dp(panel.context, 8)).toFloat()
                        val rightSafe = maxOf(host.paddingRight, dp(panel.context, 8)).toFloat()
                        val maxX = (host.width - panel.width - rightSafe).coerceAtLeast(padX)
                        val minY = topSafe.toFloat()
                        val maxY = (host.height - panel.height - bottomSafe).coerceAtLeast(topSafe).toFloat()
                        val nx = (startX + dx).coerceIn(padX, maxX)
                        val ny = (startY + dy).coerceIn(minY, maxY)
                        panel.x = nx
                        panel.y = ny
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        onMoved(panel.x, panel.y)
                    }
                    dragging
                }
                else -> false
            }
        }
    }

    fun styledEditText(context: Context, hintText: String, initial: String = ""): EditText {
        return EditText(context).apply {
            setText(initial)
            hint = hintText
            setHintTextColor(TEXT_MUTED)
            setTextColor(TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = font(context)
            isSingleLine = true
            background = roundedBg(context, BG_CARD, 10, BORDER_LIGHT)
            setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9))
        }
    }

    /**
     * Rebuilt symmetrical vector icon library supporting Minimal Line, Bold Stroke, and Duotone Tint themes.
     */
    fun iconDrawable(kind: String, color: Int, themeOverride: IconTheme? = null): Drawable {
        val theme = themeOverride ?: currentIconTheme
        return object : Drawable() {
            private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }
            private val tintFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(46, Color.red(color), Color.green(color), Color.blue(color))
                style = Paint.Style.FILL
            }

            override fun draw(canvas: Canvas) {
                val b = bounds
                val s = minOf(b.width(), b.height()).toFloat()
                if (s <= 0f) return
                val cx = b.exactCenterX()
                val cy = b.exactCenterY()
                val strokeFactor = when (theme) {
                    IconTheme.BOLD -> 0.112f
                    IconTheme.DUOTONE -> 0.092f
                    IconTheme.LINE -> 0.082f
                }
                strokePaint.strokeWidth = (s * strokeFactor).coerceAtLeast(2.0f)
                val duotone = theme == IconTheme.DUOTONE

                when (kind) {
                    "move" -> {
                        val d = s * 0.30f
                        val a = s * 0.09f
                        canvas.drawLine(cx - d, cy, cx + d, cy, strokePaint)
                        canvas.drawLine(cx, cy - d, cx, cy + d, strokePaint)
                        // arrowheads
                        canvas.drawLine(cx - d + a, cy - a, cx - d, cy, strokePaint)
                        canvas.drawLine(cx - d + a, cy + a, cx - d, cy, strokePaint)
                        canvas.drawLine(cx + d - a, cy - a, cx + d, cy, strokePaint)
                        canvas.drawLine(cx + d - a, cy + a, cx + d, cy, strokePaint)
                        canvas.drawLine(cx - a, cy - d + a, cx, cy - d, strokePaint)
                        canvas.drawLine(cx + a, cy - d + a, cx, cy - d, strokePaint)
                        canvas.drawLine(cx - a, cy + d - a, cx, cy + d, strokePaint)
                        canvas.drawLine(cx + a, cy + d - a, cx, cy + d, strokePaint)
                    }
                    "mic" -> {
                        val cap = RectF(cx - s * 0.14f, cy - s * 0.34f, cx + s * 0.14f, cy + s * 0.06f)
                        if (duotone) canvas.drawRoundRect(cap, s * 0.14f, s * 0.14f, tintFillPaint)
                        canvas.drawRoundRect(cap, s * 0.14f, s * 0.14f, strokePaint)
                        val arc = RectF(cx - s * 0.26f, cy - s * 0.14f, cx + s * 0.26f, cy + s * 0.20f)
                        canvas.drawArc(arc, 0f, 180f, false, strokePaint)
                        canvas.drawLine(cx, cy + s * 0.20f, cx, cy + s * 0.33f, strokePaint)
                        canvas.drawLine(cx - s * 0.14f, cy + s * 0.33f, cx + s * 0.14f, cy + s * 0.33f, strokePaint)
                    }
                    "shield", "shield_off" -> {
                        val p = Path().apply {
                            moveTo(cx, cy - s * 0.37f)
                            lineTo(cx + s * 0.30f, cy - s * 0.24f)
                            lineTo(cx + s * 0.28f, cy + s * 0.05f)
                            quadTo(cx + s * 0.22f, cy + s * 0.29f, cx, cy + s * 0.39f)
                            quadTo(cx - s * 0.22f, cy + s * 0.29f, cx - s * 0.28f, cy + s * 0.05f)
                            lineTo(cx - s * 0.30f, cy - s * 0.24f)
                            close()
                        }
                        if (duotone) canvas.drawPath(p, tintFillPaint)
                        canvas.drawPath(p, strokePaint)
                        if (kind == "shield") {
                            val chk = Path().apply {
                                moveTo(cx - s * 0.12f, cy + s * 0.01f)
                                lineTo(cx - s * 0.02f, cy + s * 0.11f)
                                lineTo(cx + s * 0.14f, cy - s * 0.09f)
                            }
                            canvas.drawPath(chk, strokePaint)
                        } else {
                            canvas.drawLine(cx - s * 0.26f, cy - s * 0.26f, cx + s * 0.26f, cy + s * 0.26f, strokePaint)
                        }
                    }
                    "plus" -> {
                        val d = s * 0.28f
                        canvas.drawLine(cx - d, cy, cx + d, cy, strokePaint)
                        canvas.drawLine(cx, cy - d, cx, cy + d, strokePaint)
                    }
                    "close" -> {
                        val d = s * 0.23f
                        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, strokePaint)
                        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, strokePaint)
                    }
                    "more_vert" -> {
                        val r = s * 0.068f
                        val gap = s * 0.23f
                        canvas.drawCircle(cx, cy - gap, r, fillPaint)
                        canvas.drawCircle(cx, cy, r, fillPaint)
                        canvas.drawCircle(cx, cy + gap, r, fillPaint)
                    }
                    "check" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.26f, cy + s * 0.02f)
                            lineTo(cx - s * 0.06f, cy + s * 0.22f)
                            lineTo(cx + s * 0.28f, cy - s * 0.18f)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "dots" -> {
                        val r = (s * 0.068f).coerceAtLeast(2.2f)
                        canvas.drawCircle(cx, cy - s * 0.24f, r, fillPaint)
                        canvas.drawCircle(cx, cy, r, fillPaint)
                        canvas.drawCircle(cx, cy + s * 0.24f, r, fillPaint)
                    }
                    "menu" -> {
                        val w = s * 0.28f
                        canvas.drawLine(cx - w, cy - s * 0.21f, cx + w, cy - s * 0.21f, strokePaint)
                        canvas.drawLine(cx - w, cy, cx + w * 0.65f, cy, strokePaint)
                        canvas.drawLine(cx - w, cy + s * 0.21f, cx + w, cy + s * 0.21f, strokePaint)
                    }
                    "hide_down" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.24f, cy - s * 0.09f)
                            lineTo(cx, cy + s * 0.14f)
                            lineTo(cx + s * 0.24f, cy - s * 0.09f)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "hide_up" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.24f, cy + s * 0.09f)
                            lineTo(cx, cy - s * 0.14f)
                            lineTo(cx + s * 0.24f, cy + s * 0.09f)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "chevron_right" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.10f, cy - s * 0.22f)
                            lineTo(cx + s * 0.12f, cy)
                            lineTo(cx - s * 0.10f, cy + s * 0.22f)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "code" -> {
                        val p1 = Path().apply {
                            moveTo(cx - s * 0.16f, cy - s * 0.19f)
                            lineTo(cx - s * 0.34f, cy)
                            lineTo(cx - s * 0.16f, cy + s * 0.19f)
                        }
                        val p2 = Path().apply {
                            moveTo(cx + s * 0.16f, cy - s * 0.19f)
                            lineTo(cx + s * 0.34f, cy)
                            lineTo(cx + s * 0.16f, cy + s * 0.19f)
                        }
                        canvas.drawPath(p1, strokePaint)
                        canvas.drawPath(p2, strokePaint)
                        canvas.drawLine(cx + s * 0.06f, cy - s * 0.24f, cx - s * 0.06f, cy + s * 0.24f, strokePaint)
                    }
                    "back" -> {
                        val p = Path().apply {
                            moveTo(cx + s * 0.10f, cy - s * 0.25f)
                            lineTo(cx - s * 0.16f, cy)
                            lineTo(cx + s * 0.10f, cy + s * 0.25f)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "forward" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.10f, cy - s * 0.25f)
                            lineTo(cx + s * 0.16f, cy)
                            lineTo(cx - s * 0.10f, cy + s * 0.25f)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "reload" -> {
                        val r = s * 0.26f
                        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 40f, 285f, false, strokePaint)
                        canvas.drawLine(cx + r * 0.80f, cy - r * 0.62f, cx + r * 0.92f, cy - r * 0.08f, strokePaint)
                        canvas.drawLine(cx + r * 0.38f, cy - r * 0.22f, cx + r * 0.92f, cy - r * 0.08f, strokePaint)
                    }
                    "home" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.31f, cy - s * 0.02f)
                            lineTo(cx, cy - s * 0.31f)
                            lineTo(cx + s * 0.31f, cy - s * 0.02f)
                            moveTo(cx - s * 0.22f, cy - s * 0.09f)
                            lineTo(cx - s * 0.22f, cy + s * 0.29f)
                            lineTo(cx + s * 0.22f, cy + s * 0.29f)
                            lineTo(cx + s * 0.22f, cy - s * 0.09f)
                        }
                        if (duotone) {
                            val fill = Path().apply {
                                moveTo(cx, cy - s * 0.30f)
                                lineTo(cx + s * 0.22f, cy - s * 0.08f)
                                lineTo(cx + s * 0.22f, cy + s * 0.29f)
                                lineTo(cx - s * 0.22f, cy + s * 0.29f)
                                lineTo(cx - s * 0.22f, cy - s * 0.08f)
                                close()
                            }
                            canvas.drawPath(fill, tintFillPaint)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "star", "star_filled" -> {
                        val p = Path()
                        for (i in 0 until 10) {
                            val angle = Math.toRadians(-90.0 + i * 36.0)
                            val rad = if (i % 2 == 0) s * 0.33f else s * 0.145f
                            val px = cx + (rad * cos(angle)).toFloat()
                            val py = cy + (rad * sin(angle)).toFloat()
                            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                        }
                        p.close()
                        if (kind == "star_filled") canvas.drawPath(p, fillPaint)
                        else {
                            if (duotone) canvas.drawPath(p, tintFillPaint)
                            canvas.drawPath(p, strokePaint)
                        }
                    }
                    "bookmark" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.22f, cy - s * 0.32f)
                            lineTo(cx + s * 0.22f, cy - s * 0.32f)
                            lineTo(cx + s * 0.22f, cy + s * 0.32f)
                            lineTo(cx, cy + s * 0.16f)
                            lineTo(cx - s * 0.22f, cy + s * 0.32f)
                            close()
                        }
                        if (duotone) canvas.drawPath(p, tintFillPaint)
                        canvas.drawPath(p, strokePaint)
                    }
                    "history" -> {
                        val r = s * 0.30f
                        if (duotone) canvas.drawCircle(cx, cy, r, tintFillPaint)
                        canvas.drawCircle(cx, cy, r, strokePaint)
                        canvas.drawLine(cx, cy - s * 0.16f, cx, cy, strokePaint)
                        canvas.drawLine(cx, cy, cx + s * 0.13f, cy + s * 0.09f, strokePaint)
                    }
                    "github" -> {
                        val r = s * 0.34f
                        if (duotone) canvas.drawCircle(cx, cy, r, tintFillPaint)
                        canvas.drawCircle(cx, cy, r, strokePaint)
                        // Stylized Octocat ears & shoulders silhouette
                        val head = Path().apply {
                            moveTo(cx - s * 0.14f, cy + s * 0.28f)
                            lineTo(cx - s * 0.14f, cy + s * 0.14f)
                            cubicTo(cx - s * 0.24f, cy + s * 0.08f, cx - s * 0.24f, cy - s * 0.10f, cx - s * 0.16f, cy - s * 0.18f)
                            lineTo(cx - s * 0.18f, cy - s * 0.28f)
                            lineTo(cx - s * 0.06f, cy - s * 0.22f)
                            lineTo(cx + s * 0.06f, cy - s * 0.22f)
                            lineTo(cx + s * 0.18f, cy - s * 0.28f)
                            lineTo(cx + s * 0.16f, cy - s * 0.18f)
                            cubicTo(cx + s * 0.24f, cy - s * 0.10f, cx + s * 0.24f, cy + s * 0.08f, cx + s * 0.14f, cy + s * 0.14f)
                            lineTo(cx + s * 0.14f, cy + s * 0.28f)
                        }
                        canvas.drawPath(head, strokePaint)
                    }
                    "download" -> {
                        canvas.drawLine(cx, cy - s * 0.30f, cx, cy + s * 0.14f, strokePaint)
                        val arr = Path().apply {
                            moveTo(cx - s * 0.16f, cy - s * 0.01f)
                            lineTo(cx, cy + s * 0.15f)
                            lineTo(cx + s * 0.16f, cy - s * 0.01f)
                        }
                        canvas.drawPath(arr, strokePaint)
                        canvas.drawLine(cx - s * 0.26f, cy + s * 0.29f, cx + s * 0.26f, cy + s * 0.29f, strokePaint)
                    }
                    "upload" -> {
                        canvas.drawLine(cx, cy + s * 0.16f, cx, cy - s * 0.28f, strokePaint)
                        val arr = Path().apply {
                            moveTo(cx - s * 0.16f, cy - s * 0.12f)
                            lineTo(cx, cy - s * 0.28f)
                            lineTo(cx + s * 0.16f, cy - s * 0.12f)
                        }
                        canvas.drawPath(arr, strokePaint)
                        canvas.drawLine(cx - s * 0.26f, cy + s * 0.29f, cx + s * 0.26f, cy + s * 0.29f, strokePaint)
                    }
                    "search" -> {
                        val r = s * 0.22f
                        if (duotone) canvas.drawCircle(cx - s * 0.06f, cy - s * 0.06f, r, tintFillPaint)
                        canvas.drawCircle(cx - s * 0.06f, cy - s * 0.06f, r, strokePaint)
                        canvas.drawLine(cx + s * 0.11f, cy + s * 0.11f, cx + s * 0.29f, cy + s * 0.29f, strokePaint)
                    }
                    "share" -> {
                        val r = (s * 0.075f).coerceAtLeast(2.2f)
                        val p1x = cx - s * 0.22f; val p1y = cy
                        val p2x = cx + s * 0.20f; val p2y = cy - s * 0.23f
                        val p3x = cx + s * 0.20f; val p3y = cy + s * 0.23f
                        canvas.drawLine(p1x, p1y, p2x, p2y, strokePaint)
                        canvas.drawLine(p1x, p1y, p3x, p3y, strokePaint)
                        canvas.drawCircle(p1x, p1y, r, fillPaint)
                        canvas.drawCircle(p2x, p2y, r, fillPaint)
                        canvas.drawCircle(p3x, p3y, r, fillPaint)
                    }
                    "desktop" -> {
                        val rect = RectF(cx - s * 0.32f, cy - s * 0.26f, cx + s * 0.32f, cy + s * 0.14f)
                        if (duotone) canvas.drawRoundRect(rect, s * 0.06f, s * 0.06f, tintFillPaint)
                        canvas.drawRoundRect(rect, s * 0.06f, s * 0.06f, strokePaint)
                        canvas.drawLine(cx, cy + s * 0.14f, cx, cy + s * 0.28f, strokePaint)
                        canvas.drawLine(cx - s * 0.16f, cy + s * 0.28f, cx + s * 0.16f, cy + s * 0.28f, strokePaint)
                    }
                    "moon" -> {
                        val p = Path().apply {
                            val r = s * 0.29f
                            addArc(RectF(cx - r, cy - r, cx + r, cy + r), 40f, 255f)
                            quadTo(cx - s * 0.04f, cy + s * 0.04f, cx + (r * cos(Math.toRadians(40.0))).toFloat(), cy + (r * sin(Math.toRadians(40.0))).toFloat())
                            close()
                        }
                        if (duotone) canvas.drawPath(p, tintFillPaint)
                        canvas.drawPath(p, strokePaint)
                    }
                    "sun" -> {
                        val r = s * 0.16f
                        if (duotone) canvas.drawCircle(cx, cy, r, tintFillPaint)
                        canvas.drawCircle(cx, cy, r, strokePaint)
                        for (i in 0 until 8) {
                            val ang = Math.toRadians(i * 45.0)
                            val x1 = cx + (s * 0.24f * cos(ang)).toFloat()
                            val y1 = cy + (s * 0.24f * sin(ang)).toFloat()
                            val x2 = cx + (s * 0.34f * cos(ang)).toFloat()
                            val y2 = cy + (s * 0.34f * sin(ang)).toFloat()
                            canvas.drawLine(x1, y1, x2, y2, strokePaint)
                        }
                    }
                    "incognito" -> {
                        canvas.drawLine(cx - s * 0.33f, cy - s * 0.03f, cx + s * 0.33f, cy - s * 0.03f, strokePaint)
                        val hat = Path().apply {
                            moveTo(cx - s * 0.21f, cy - s * 0.03f)
                            lineTo(cx - s * 0.14f, cy - s * 0.28f)
                            lineTo(cx + s * 0.14f, cy - s * 0.28f)
                            lineTo(cx + s * 0.21f, cy - s * 0.03f)
                        }
                        if (duotone) canvas.drawPath(hat, tintFillPaint)
                        canvas.drawPath(hat, strokePaint)
                        val r = s * 0.11f
                        canvas.drawCircle(cx - s * 0.15f, cy + s * 0.17f, r, strokePaint)
                        canvas.drawCircle(cx + s * 0.15f, cy + s * 0.17f, r, strokePaint)
                        canvas.drawLine(cx - s * 0.04f, cy + s * 0.17f, cx + s * 0.04f, cy + s * 0.17f, strokePaint)
                    }
                    "extensions" -> {
                        val rect = RectF(cx - s * 0.26f, cy - s * 0.26f, cx + s * 0.26f, cy + s * 0.26f)
                        if (duotone) canvas.drawRoundRect(rect, s * 0.09f, s * 0.09f, tintFillPaint)
                        canvas.drawRoundRect(rect, s * 0.09f, s * 0.09f, strokePaint)
                        canvas.drawLine(cx, cy - s * 0.26f, cx, cy + s * 0.26f, strokePaint)
                        canvas.drawLine(cx - s * 0.26f, cy, cx + s * 0.26f, cy, strokePaint)
                    }
                    "settings", "sliders" -> {
                        val ys = listOf(-0.20f, 0f, 0.20f)
                        val xs = listOf(-0.12f, 0.12f, -0.05f)
                        for (i in 0..2) {
                            val y = cy + s * ys[i]
                            canvas.drawLine(cx - s * 0.30f, y, cx + s * 0.30f, y, strokePaint)
                            canvas.drawCircle(cx + s * xs[i], y, s * 0.075f, fillPaint)
                        }
                    }
                    "filter" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.30f, cy - s * 0.24f)
                            lineTo(cx + s * 0.30f, cy - s * 0.24f)
                            lineTo(cx + s * 0.08f, cy + s * 0.03f)
                            lineTo(cx + s * 0.08f, cy + s * 0.28f)
                            lineTo(cx - s * 0.08f, cy + s * 0.20f)
                            lineTo(cx - s * 0.08f, cy + s * 0.03f)
                            close()
                        }
                        if (duotone) canvas.drawPath(p, tintFillPaint)
                        canvas.drawPath(p, strokePaint)
                    }
                    "wallpaper" -> {
                        val rect = RectF(cx - s * 0.30f, cy - s * 0.26f, cx + s * 0.30f, cy + s * 0.26f)
                        if (duotone) canvas.drawRoundRect(rect, s * 0.08f, s * 0.08f, tintFillPaint)
                        canvas.drawRoundRect(rect, s * 0.08f, s * 0.08f, strokePaint)
                        val mtn = Path().apply {
                            moveTo(cx - s * 0.22f, cy + s * 0.18f)
                            lineTo(cx - s * 0.04f, cy - s * 0.02f)
                            lineTo(cx + s * 0.09f, cy + s * 0.10f)
                            lineTo(cx + s * 0.22f, cy - s * 0.04f)
                        }
                        canvas.drawPath(mtn, strokePaint)
                    }
                    "trash" -> {
                        canvas.drawLine(cx - s * 0.26f, cy - s * 0.22f, cx + s * 0.26f, cy - s * 0.22f, strokePaint)
                        canvas.drawLine(cx - s * 0.10f, cy - s * 0.30f, cx + s * 0.10f, cy - s * 0.30f, strokePaint)
                        val bin = RectF(cx - s * 0.20f, cy - s * 0.16f, cx + s * 0.20f, cy + s * 0.29f)
                        if (duotone) canvas.drawRoundRect(bin, s * 0.05f, s * 0.05f, tintFillPaint)
                        canvas.drawRoundRect(bin, s * 0.05f, s * 0.05f, strokePaint)
                    }
                    "lock" -> {
                        val body = RectF(cx - s * 0.24f, cy - s * 0.02f, cx + s * 0.24f, cy + s * 0.30f)
                        if (duotone) canvas.drawRoundRect(body, s * 0.07f, s * 0.07f, tintFillPaint)
                        canvas.drawRoundRect(body, s * 0.07f, s * 0.07f, strokePaint)
                        canvas.drawArc(RectF(cx - s * 0.14f, cy - s * 0.30f, cx + s * 0.14f, cy + s * 0.06f), 180f, 180f, false, strokePaint)
                    }
                    "tabs" -> {
                        val r1 = RectF(cx - s * 0.26f, cy - s * 0.14f, cx + s * 0.14f, cy + s * 0.26f)
                        if (duotone) canvas.drawRoundRect(r1, s * 0.07f, s * 0.07f, tintFillPaint)
                        canvas.drawRoundRect(r1, s * 0.07f, s * 0.07f, strokePaint)
                        val p = Path().apply {
                            moveTo(cx - s * 0.12f, cy - s * 0.26f)
                            lineTo(cx + s * 0.26f, cy - s * 0.26f)
                            lineTo(cx + s * 0.26f, cy + s * 0.12f)
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    "lens", "camera" -> {
                        val b = s * 0.31f
                        val leg = s * 0.14f
                        // Four viewfinder corners (Lens-like)
                        canvas.drawLine(cx - b, cy - b + leg, cx - b, cy - b, strokePaint)
                        canvas.drawLine(cx - b, cy - b, cx - b + leg, cy - b, strokePaint)
                        canvas.drawLine(cx + b - leg, cy - b, cx + b, cy - b, strokePaint)
                        canvas.drawLine(cx + b, cy - b, cx + b, cy - b + leg, strokePaint)
                        canvas.drawLine(cx - b, cy + b - leg, cx - b, cy + b, strokePaint)
                        canvas.drawLine(cx - b, cy + b, cx - b + leg, cy + b, strokePaint)
                        canvas.drawLine(cx + b - leg, cy + b, cx + b, cy + b, strokePaint)
                        canvas.drawLine(cx + b, cy + b, cx + b, cy + b - leg, strokePaint)
                        val r = s * 0.14f
                        if (duotone) canvas.drawCircle(cx, cy, r, tintFillPaint)
                        canvas.drawCircle(cx, cy, r, strokePaint)
                    }
                    "float_window" -> {
                        val outer = RectF(cx - s * 0.30f, cy - s * 0.28f, cx + s * 0.30f, cy + s * 0.28f)
                        canvas.drawRoundRect(outer, s * 0.08f, s * 0.08f, strokePaint)
                        val inner = RectF(cx - s * 0.04f, cy - s * 0.02f, cx + s * 0.22f, cy + s * 0.20f)
                        if (duotone) canvas.drawRoundRect(inner, s * 0.05f, s * 0.05f, tintFillPaint)
                        canvas.drawRoundRect(inner, s * 0.05f, s * 0.05f, strokePaint)
                    }
                    "dock_window" -> {
                        val outer = RectF(cx - s * 0.30f, cy - s * 0.28f, cx + s * 0.30f, cy + s * 0.28f)
                        if (duotone) canvas.drawRoundRect(outer, s * 0.08f, s * 0.08f, tintFillPaint)
                        canvas.drawRoundRect(outer, s * 0.08f, s * 0.08f, strokePaint)
                        canvas.drawLine(cx - s * 0.30f, cy + s * 0.06f, cx + s * 0.30f, cy + s * 0.06f, strokePaint)
                    }
                    "resize" -> {
                        canvas.drawLine(cx - s * 0.16f, cy + s * 0.24f, cx + s * 0.24f, cy - s * 0.16f, strokePaint)
                        canvas.drawLine(cx + s * 0.04f, cy + s * 0.24f, cx + s * 0.24f, cy + s * 0.04f, strokePaint)
                    }
                    "profile", "user" -> {
                        val hr = s * 0.14f
                        if (duotone) canvas.drawCircle(cx, cy - s * 0.14f, hr, tintFillPaint)
                        canvas.drawCircle(cx, cy - s * 0.14f, hr, strokePaint)
                        val arc = RectF(cx - s * 0.28f, cy + s * 0.04f, cx + s * 0.28f, cy + s * 0.42f)
                        canvas.drawArc(arc, 180f, 180f, false, strokePaint)
                    }
                    "restore" -> {
                        val r = s * 0.26f
                        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 140f, 280f, false, strokePaint)
                        canvas.drawLine(cx - r * 0.88f, cy - r * 0.20f, cx - r * 0.88f, cy - r * 0.72f, strokePaint)
                        canvas.drawLine(cx - r * 0.88f, cy - r * 0.20f, cx - r * 0.36f, cy - r * 0.20f, strokePaint)
                    }
                    "clock" -> {
                        val r = s * 0.30f
                        if (duotone) canvas.drawCircle(cx, cy, r, tintFillPaint)
                        canvas.drawCircle(cx, cy, r, strokePaint)
                        canvas.drawLine(cx, cy - s * 0.17f, cx, cy, strokePaint)
                        canvas.drawLine(cx, cy, cx + s * 0.14f, cy, strokePaint)
                    }
                    "edit" -> {
                        val p = Path().apply {
                            moveTo(cx - s * 0.26f, cy + s * 0.26f)
                            lineTo(cx - s * 0.20f, cy + s * 0.06f)
                            lineTo(cx + s * 0.14f, cy - s * 0.28f)
                            lineTo(cx + s * 0.28f, cy - s * 0.14f)
                            lineTo(cx - s * 0.06f, cy + s * 0.20f)
                            close()
                        }
                        if (duotone) canvas.drawPath(p, tintFillPaint)
                        canvas.drawPath(p, strokePaint)
                    }
                    "grid" -> {
                        val g = s * 0.06f
                        val b = s * 0.26f
                        val rects = listOf(
                            RectF(cx - b, cy - b, cx - g, cy - g),
                            RectF(cx + g, cy - b, cx + b, cy - g),
                            RectF(cx - b, cy + g, cx - g, cy + b),
                            RectF(cx + g, cy + g, cx + b, cy + b)
                        )
                        rects.forEach {
                            if (duotone) canvas.drawRoundRect(it, s * 0.04f, s * 0.04f, tintFillPaint)
                            canvas.drawRoundRect(it, s * 0.04f, s * 0.04f, strokePaint)
                        }
                    }
                    "eye_off" -> {
                        val arc = RectF(cx - s * 0.32f, cy - s * 0.18f, cx + s * 0.32f, cy + s * 0.18f)
                        canvas.drawOval(arc, strokePaint)
                        canvas.drawLine(cx - s * 0.28f, cy - s * 0.28f, cx + s * 0.28f, cy + s * 0.28f, strokePaint)
                    }
                    "play" -> {
                        val p = Path().apply {
                            moveTo(s * 0.30f, s * 0.20f)
                            lineTo(s * 0.80f, s * 0.50f)
                            lineTo(s * 0.30f, s * 0.80f)
                            close()
                        }
                        canvas.drawPath(p, fillPaint)
                    }
                    "pause" -> {
                        canvas.drawRoundRect(s * 0.26f, s * 0.22f, s * 0.43f, s * 0.78f, s * 0.05f, s * 0.05f, fillPaint)
                        canvas.drawRoundRect(s * 0.57f, s * 0.22f, s * 0.74f, s * 0.78f, s * 0.05f, s * 0.05f, fillPaint)
                    }
                    "skip_next" -> {
                        val p = Path().apply {
                            moveTo(s * 0.22f, s * 0.24f)
                            lineTo(s * 0.62f, s * 0.50f)
                            lineTo(s * 0.22f, s * 0.76f)
                            close()
                        }
                        canvas.drawPath(p, fillPaint)
                        canvas.drawRoundRect(s * 0.68f, s * 0.24f, s * 0.79f, s * 0.76f, s * 0.04f, s * 0.04f, fillPaint)
                    }
                    "skip_prev" -> {
                        canvas.drawRoundRect(s * 0.21f, s * 0.24f, s * 0.32f, s * 0.76f, s * 0.04f, s * 0.04f, fillPaint)
                        val p = Path().apply {
                            moveTo(s * 0.78f, s * 0.24f)
                            lineTo(s * 0.38f, s * 0.50f)
                            lineTo(s * 0.78f, s * 0.76f)
                            close()
                        }
                        canvas.drawPath(p, fillPaint)
                    }
                    "music" -> {
                        canvas.drawCircle(s * 0.32f, s * 0.72f, s * 0.12f, strokePaint)
                        canvas.drawCircle(s * 0.72f, s * 0.66f, s * 0.12f, strokePaint)
                        canvas.drawLine(s * 0.44f, s * 0.70f, s * 0.44f, s * 0.24f, strokePaint)
                        canvas.drawLine(s * 0.84f, s * 0.64f, s * 0.84f, s * 0.18f, strokePaint)
                        canvas.drawLine(s * 0.44f, s * 0.24f, s * 0.84f, s * 0.18f, strokePaint)
                    }
                    "blur" -> {
                        canvas.drawCircle(cx - s * 0.10f, cy, s * 0.18f, tintFillPaint)
                        canvas.drawCircle(cx + s * 0.10f, cy, s * 0.18f, strokePaint)
                    }
                    else -> {
                        canvas.drawCircle(cx, cy, s * 0.22f, strokePaint)
                    }
                }
            }

            override fun setAlpha(alpha: Int) {
                strokePaint.alpha = alpha
                fillPaint.alpha = alpha
            }

            override fun setColorFilter(cf: ColorFilter?) {
                strokePaint.colorFilter = cf
                fillPaint.colorFilter = cf
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }
}
