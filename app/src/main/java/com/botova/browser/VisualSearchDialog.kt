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
import android.graphics.Bitmap
import android.graphics.Color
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
import android.widget.ScrollView
import java.io.File

/**
 * Privacy-first Lens-like Visual Search sheet:
 * - Strips all EXIF metadata (GPS, camera model, timestamps) locally before any upload.
 * - Opens reverse image search providers inside an isolated Private Tab to avoid tracking.
 * - Supports camera capture, gallery pick, and direct image URL lookup.
 */
class VisualSearchDialog(
    private val context: Context,
    private val app: BotovaApp,
    private val selectedProvider: SearchProvider,
    private val initialQuery: String = "",
    private val autoPickImage: Boolean = false,
    private val onPickFromGallery: (onReady: (File, Bitmap) -> Unit) -> Unit,
    private val onCaptureFromCamera: (onReady: (File, Bitmap) -> Unit) -> Unit,
    private val onOpenPrivateSearch: (url: String, stagedImageFile: File?, searchQuery: String) -> Unit
) {
    private var stagedFile: File? = null
    private var stagedPreview: Bitmap? = null

    fun show() {
        UiKit.syncTheme(context, app.prefs)
        val dialog = Dialog(context, R.style.BotovaDrawerDialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex

        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val navId = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val statusId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val fallbackNav = if (isLandscape) UiKit.dp(context, 12) else maxOf(if (navId > 0) context.resources.getDimensionPixelSize(navId) else UiKit.dp(context, 28), UiKit.dp(context, 24))
        val fallbackStatus = if (isLandscape) UiKit.dp(context, 12) else maxOf(if (statusId > 0) context.resources.getDimensionPixelSize(statusId) else UiKit.dp(context, 32), UiKit.dp(context, 32))
        val hMargin = UiKit.dp(context, 14)

        val scrim = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(hMargin, fallbackStatus + UiKit.dp(context, 12), hMargin, fallbackNav + UiKit.dp(context, 16))
            clipToPadding = true
            setOnClickListener {
                AnimKit.animateSheetExit(getChildAt(0)) { dialog.dismiss() }
            }
        }

        val panelW = (context.resources.displayMetrics.widthPixels * 0.92f).toInt()
            .coerceAtMost(UiKit.dp(context, 420))
        val root = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val avail = if (scrim.height > 0) {
                    (scrim.height - scrim.paddingTop - scrim.paddingBottom - UiKit.dp(context, 8))
                        .coerceAtLeast(UiKit.dp(context, 200))
                } else (context.resources.displayMetrics.heightPixels * 0.80f).toInt()
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 20, UiKit.BORDER_SUBTLE)
            elevation = UiKit.dp(context, 14).toFloat()
            setPadding(UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 16), UiKit.dp(context, 16))
            layoutParams = FrameLayout.LayoutParams(
                panelW,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        }

        ViewCompat.setOnApplyWindowInsetsListener(scrim) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val safeL = maxOf(bars.left, hMargin)
            val safeR = maxOf(bars.right, hMargin)
            val safeT = if (isLandscape) UiKit.dp(context, 12) else maxOf(bars.top, fallbackStatus) + UiKit.dp(context, 12)
            val safeB = if (isLandscape) maxOf(ime.bottom, UiKit.dp(context, 12)) else maxOf(bars.bottom, fallbackNav, ime.bottom) + UiKit.dp(context, 16)
            v.setPadding(safeL, safeT, safeR, safeB)
            root.requestLayout()
            insets
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("lens", accent))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 22), UiKit.dp(context, 22)).apply {
                marginEnd = UiKit.dp(context, 9)
            }
        })
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(UiKit.label(context, "Visual Search", 16.5f, UiKit.TEXT_PRIMARY, bold = true))
        titleCol.addView(UiKit.label(context, "EXIF metadata stripped locally  •  Private session", 11f, UiKit.COLOR_SUCCESS, bold = true))
        header.addView(titleCol)
        header.addView(ImageView(context).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 9, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7), UiKit.dp(context, 7))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 30), UiKit.dp(context, 30))
            setOnClickListener { AnimKit.animateSheetExit(root) { dialog.dismiss() } }
        })
        root.addView(header)
        root.addView(UiKit.spacer(context, 12))

        val bodyScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        bodyScroll.addView(body)

        val previewCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 14, accent, 1)
            setPadding(UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10), UiKit.dp(context, 10))
            visibility = View.GONE
        }
        val previewIv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = UiKit.roundedBg(context, UiKit.BG_BASE, 10)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 62), UiKit.dp(context, 62)).apply {
                marginEnd = UiKit.dp(context, 12)
            }
        }
        val previewMeta = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val previewTitle = UiKit.label(context, "Image ready", 13f, UiKit.TEXT_PRIMARY, bold = true)
        val previewSub = UiKit.label(context, "GPS & EXIF removed", 11f, UiKit.TEXT_SECONDARY)
        previewMeta.addView(previewTitle)
        previewMeta.addView(previewSub)
        previewCard.addView(previewIv)
        previewCard.addView(previewMeta)

        fun onImagePrepared(file: File, bmp: Bitmap) {
            stagedFile = file
            stagedPreview = bmp
            previewIv.setImageBitmap(bmp)
            previewTitle.text = "Sanitized image ready"
            previewSub.text = "${bmp.width}x${bmp.height}px  •  EXIF stripped  •  Tap a provider below"
            previewCard.visibility = View.VISIBLE
            AnimKit.animateStagger(previewCard, 0, 12f)
        }

        // Source Buttons: Camera & Gallery
        val srcRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        srcRow.addView(UiKit.pillButton(context, "Take photo", soft, accent, accent) {
            onCaptureFromCamera { file, bmp -> onImagePrepared(file, bmp) }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        })
        srcRow.addView(UiKit.pillButton(context, "Choose image", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_SUBTLE) {
            onPickFromGallery { file, bmp -> onImagePrepared(file, bmp) }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        body.addView(srcRow)
        body.addView(UiKit.spacer(context, 10))
        body.addView(previewCard)
        body.addView(UiKit.spacer(context, 10))

        // Direct Image URL lookup
        body.addView(UiKit.sectionHeader(context, "Add text to your image search"))
        val queryInput = UiKit.styledEditText(context, "Describe what to find (optional)").apply {
            setText(initialQuery)
            setSingleLine(false)
            minLines = 1
            maxLines = 3
        }
        body.addView(queryInput)
        body.addView(UiKit.spacer(context, 10))

        body.addView(UiKit.sectionHeader(context, "Or paste image URL"))
        val urlRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val urlInput = UiKit.styledEditText(context, "https://example.com/photo.jpg").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        }
        val goUrlBtn = UiKit.pillButton(context, "Lookup", accent, UiKit.ON_ACCENT) {
            val raw = urlInput.text.toString().trim()
            if (raw.startsWith("http://") || raw.startsWith("https://")) {
                val target = "https://tineye.com/search?url=${Uri.encode(raw)}"
                AnimKit.animateSheetExit(root) {
                    dialog.dismiss()
                    onOpenPrivateSearch(target, null, queryInput.text.toString().trim())
                }
            } else {
                SlideNotice.show(context, "Enter a valid image URL", "lens", UiKit.COLOR_WARN)
            }
        }
        urlRow.addView(urlInput)
        urlRow.addView(goUrlBtn)
        body.addView(urlRow)
        body.addView(UiKit.spacer(context, 10))

        // Privacy-First Reverse Image Search Providers
        body.addView(UiKit.sectionHeader(context, "Private Visual Engines"))
        val providersGroup = UiKit.groupCard(context)

        data class VisualEngine(val name: String, val desc: String, val badge: String, val url: String)
        val selectedVisualEngine = when (selectedProvider.id.lowercase()) {
            "google" -> VisualEngine(selectedProvider.displayName, "Use your selected search engine", "Selected", "https://lens.google.com/upload")
            "bing" -> VisualEngine(selectedProvider.displayName, "Use your selected search engine", "Selected", "https://www.bing.com/visualsearch")
            else -> VisualEngine("TinEye", "Reverse-image upload fallback for ${selectedProvider.displayName}", "Fallback", "https://tineye.com/")
        }
        val engines = listOf(selectedVisualEngine) + listOf(
            VisualEngine("TinEye", "Reverse image matching", "Alternative", "https://tineye.com/"),
            VisualEngine("Bing Visual Search", "Object, landmark & product lookup", "Alternative", "https://www.bing.com/visualsearch"),
            VisualEngine("Yandex Visual", "Visual matching", "Alternative", "https://yandex.com/images/"),
            VisualEngine("Google Lens Web", "Visual & text recognition", "Alternative", "https://lens.google.com/upload")
        ).filterNot { it.url == selectedVisualEngine.url }

        engines.forEachIndexed { idx, eng ->
            if (idx > 0) providersGroup.addView(UiKit.divider(context, 12))
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(context, 13), UiKit.dp(context, 10), UiKit.dp(context, 12), UiKit.dp(context, 10))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        val file = stagedFile
                        AnimKit.animateSheetExit(root) {
                            dialog.dismiss()
                            onOpenPrivateSearch(eng.url, file, queryInput.text.toString().trim())
                        }
                    }
                }
            }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 8)
                }
            }
            col.addView(UiKit.label(context, eng.name, 13.5f, UiKit.TEXT_PRIMARY, bold = true))
            col.addView(UiKit.label(context, eng.desc, 11f, UiKit.TEXT_SECONDARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val pill = UiKit.label(
                context,
                eng.badge,
                10f,
                if (idx == 0) UiKit.COLOR_SUCCESS else accent,
                bold = true
            ).apply {
                background = UiKit.roundedBg(context, if (idx == 0) UiKit.SUCCESS_SOFT else soft, 7)
                setPadding(UiKit.dp(context, 7), UiKit.dp(context, 3), UiKit.dp(context, 7), UiKit.dp(context, 3))
            }
            row.addView(col)
            row.addView(pill)
            providersGroup.addView(row)
        }
        body.addView(providersGroup)
        root.addView(bodyScroll)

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
        scrim.addView(root)
        dialog.setContentView(scrim)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.setOnShowListener { SlideNotice.bindDialogWindow(dialog.window) }
        dialog.setOnDismissListener { SlideNotice.unbindDialogWindow(dialog.window) }
        dialog.show()
        ViewCompat.requestApplyInsets(scrim)
        AnimKit.animateSheetEntry(root)
        if (autoPickImage) {
            onPickFromGallery { file, bmp -> onImagePrepared(file, bmp) }
        }
    }
}
