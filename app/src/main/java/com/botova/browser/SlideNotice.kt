package com.botova.browser

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * Custom top-right sliding in-app notification with a 3-second countdown bar.
 * - Replaces any active notification instead of stacking on rapid toggles.
 * - Standard notices are fully click-through so they never block taps behind them.
 * - Actionable notices (like Downloads) accept an onClick handler to jump directly to Downloads.
 * - Respects user's notification enable/disable and 10%-100% opacity settings.
 */
object SlideNotice {

    private const val DISPLAY_DURATION_MS = 3000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeContainer: FrameLayout? = null
    private var activeParent: WeakReference<ViewGroup>? = null
    private var activeMessageTv: TextView? = null
    private var activeIconView: ImageView? = null
    private var activeProgressBar: View? = null
    private var activeAccentDot: View? = null
    private var activeActionHint: TextView? = null
    private var progressAnimator: ValueAnimator? = null
    private var dismissRunnable: Runnable? = null
    private var activePosition: NotificationPosition? = null
    private var activeOrigin: NotificationOrigin? = null
    private var topDialogWindow: WeakReference<Window>? = null
    private var activityWindow: WeakReference<Window>? = null

    fun bindActivityWindow(window: Window) {
        activityWindow = WeakReference(window)
    }

    fun bindDialogWindow(window: Window?) {
        topDialogWindow = if (window != null) WeakReference(window) else null
    }

    fun unbindDialogWindow(window: Window?) {
        if (topDialogWindow?.get() === window) {
            topDialogWindow = null
            if (activeParent?.get() === window?.decorView) {
                clearImmediate()
            }
        }
    }

    fun show(
        context: Context,
        message: String,
        iconKind: String = "check",
        accentOverride: Int? = null,
        windowOverride: Window? = null,
        forceShow: Boolean = false,
        onClick: (() -> Unit)? = null
    ) {
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            clearImmediate()
            return
        }
        val prefs = try { BotovaApp.instance.prefs } catch (_: Exception) { null }
        if (prefs != null && !prefs.notificationsEnabled && !forceShow) return
        val targetAlpha = ((prefs?.notificationOpacity ?: 95).coerceIn(10, 100)) / 100f

        mainHandler.post {
            val targetWindow = windowOverride
                ?: topDialogWindow?.get()?.takeIf { it.decorView.isAttachedToWindow }
                ?: activityWindow?.get()?.takeIf { it.decorView.isAttachedToWindow }
                ?: findActivity(context)?.window
                ?: return@post

            val decor = targetWindow.decorView as? ViewGroup ?: return@post
            val accent = accentOverride ?: prefs?.accent?.hex ?: UiKit.COLOR_SUCCESS

            dismissRunnable?.let { mainHandler.removeCallbacks(it) }
            progressAnimator?.cancel()

            val pos = prefs?.notificationPosition ?: NotificationPosition.TOP_RIGHT
            val origin = prefs?.notificationOrigin ?: NotificationOrigin.SLIDE_RIGHT

            val existing = activeContainer
            if (existing != null && existing.parent === decor && activePosition == pos && activeOrigin == origin) {
                existing.animate().cancel()
                existing.translationX = 0f
                existing.alpha = targetAlpha
                activeMessageTv?.text = message
                activeIconView?.setImageDrawable(UiKit.iconDrawable(iconKind, accent))
                activeProgressBar?.setBackgroundColor(accent)
                activeAccentDot?.background = UiKit.roundedBg(context, accent, 3)
                applyInteractivity(existing, activeActionHint, accent, onClick)

                existing.translationX = UiKit.dp(context, 12).toFloat()
                existing.animate()
                    .translationX(0f)
                    .setDuration(140L)
                    .setInterpolator(DecelerateInterpolator(1.8f))
                    .start()

                startCountdown()
                return@post
            }

            clearImmediate()

            val cardWidth = (context.resources.displayMetrics.widthPixels * 0.72f)
                .toInt()
                .coerceAtMost(UiKit.dp(context, 286))
                .coerceAtLeast(UiKit.dp(context, 200))

            val statusBarH = getStatusBarHeight(context)
            val topMargin = statusBarH + UiKit.dp(context, 68)
            val bottomMargin = UiKit.dp(context, 84)
            val sideMargin = UiKit.dp(context, 12)
            activePosition = pos
            activeOrigin = origin

            val resolvedGravity = when (pos) {
                NotificationPosition.TOP_RIGHT -> Gravity.TOP or Gravity.END
                NotificationPosition.TOP_CENTER -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                NotificationPosition.TOP_LEFT -> Gravity.TOP or Gravity.START
                NotificationPosition.BOTTOM_RIGHT -> Gravity.BOTTOM or Gravity.END
                NotificationPosition.BOTTOM_CENTER -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                NotificationPosition.BOTTOM_LEFT -> Gravity.BOTTOM or Gravity.START
            }

            val container = FrameLayout(context).apply {
                background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 14, UiKit.BORDER_SUBTLE, 1)
                elevation = UiKit.dp(context, 12).toFloat()
                clipToOutline = true
                layoutParams = FrameLayout.LayoutParams(
                    cardWidth,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    resolvedGravity
                ).apply {
                    this.topMargin = topMargin
                    this.bottomMargin = bottomMargin
                    this.marginStart = sideMargin
                    this.marginEnd = sideMargin
                }
            }

            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            }

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    UiKit.dp(context, 11),
                    UiKit.dp(context, 10),
                    UiKit.dp(context, 12),
                    UiKit.dp(context, 10)
                )
            }

            val dot = View(context).apply {
                background = UiKit.roundedBg(context, accent, 3)
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 3), UiKit.dp(context, 18)).apply {
                    marginEnd = UiKit.dp(context, 9)
                }
            }

            val iconView = ImageView(context).apply {
                setImageDrawable(UiKit.iconDrawable(iconKind, accent))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 17), UiKit.dp(context, 17)).apply {
                    marginEnd = UiKit.dp(context, 8)
                }
            }

            val msgTv = UiKit.label(context, message, 12.5f, UiKit.TEXT_PRIMARY, bold = true).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val actionHint = UiKit.label(context, "Open", 10.5f, accent, bold = true).apply {
                background = UiKit.roundedBg(context, UiKit.BG_CARD, 7, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 7), UiKit.dp(context, 3), UiKit.dp(context, 7), UiKit.dp(context, 3))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = UiKit.dp(context, 6)
                }
                visibility = View.GONE
            }

            row.addView(dot)
            row.addView(iconView)
            row.addView(msgTv)
            row.addView(actionHint)
            col.addView(row)

            val track = FrameLayout(context).apply {
                setBackgroundColor(UiKit.BORDER_LIGHT)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    UiKit.dp(context, 3)
                )
            }
            val bar = View(context).apply {
                setBackgroundColor(accent)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.START
                )
                pivotX = 0f
            }
            track.addView(bar)
            col.addView(track)
            container.addView(col)

            applyInteractivity(container, actionHint, accent, onClick)
            decor.addView(container)

            activeContainer = container
            activeParent = WeakReference(decor)
            activeMessageTv = msgTv
            activeIconView = iconView
            activeProgressBar = bar
            activeAccentDot = dot
            activeActionHint = actionHint

            val shiftX = (cardWidth + sideMargin + UiKit.dp(context, 28)).toFloat()
            val shiftY = UiKit.dp(context, 56).toFloat()
            container.alpha = 0f
            when (origin) {
                NotificationOrigin.SLIDE_RIGHT -> container.translationX = shiftX
                NotificationOrigin.SLIDE_LEFT -> container.translationX = -shiftX
                NotificationOrigin.SLIDE_TOP -> container.translationY = -shiftY
                NotificationOrigin.SLIDE_BOTTOM -> container.translationY = shiftY
                NotificationOrigin.FADE_SCALE -> {
                    container.scaleX = 0.88f
                    container.scaleY = 0.88f
                }
            }
            container.animate()
                .translationX(0f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .alpha(targetAlpha)
                .setDuration(260L)
                .setInterpolator(AnimKit.EXPRESSIVE_DEFAULT_SPATIAL)
                .start()

            startCountdown()
        }
    }

    private fun applyInteractivity(
        container: FrameLayout,
        actionHint: TextView?,
        accent: Int,
        onClick: (() -> Unit)?
    ) {
        if (onClick != null) {
            actionHint?.visibility = View.VISIBLE
            actionHint?.setTextColor(accent)
            container.isClickable = true
            container.isFocusable = true
            container.setOnTouchListener(null)
            container.setOnClickListener {
                AnimKit.animateTap(container) {
                    dismissAnimated()
                    onClick()
                }
            }
        } else {
            // Completely click-through so touches pass straight to content underneath
            actionHint?.visibility = View.GONE
            container.setOnClickListener(null)
            container.isClickable = false
            container.isFocusable = false
            container.setOnTouchListener { _, _ -> false }
        }
    }

    private fun startCountdown() {
        val bar = activeProgressBar ?: return
        bar.scaleX = 1f
        progressAnimator?.cancel()
        progressAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = DISPLAY_DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                bar.pivotX = 0f
                bar.scaleX = v
            }
            start()
        }

        val runnable = Runnable { dismissAnimated() }
        dismissRunnable = runnable
        mainHandler.postDelayed(runnable, DISPLAY_DURATION_MS)
    }

    private fun dismissAnimated() {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        progressAnimator?.cancel()
        progressAnimator = null

        val view = activeContainer ?: return
        val slideOut = (view.width.takeIf { it > 0 } ?: 420) + 48f
        view.animate().cancel()
        view.animate()
            .translationX(slideOut)
            .alpha(0f)
            .setDuration(190L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .withEndAction {
                if (activeContainer === view) {
                    clearImmediate()
                }
            }
            .start()
    }

    fun clearImmediate() {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        progressAnimator?.cancel()
        progressAnimator = null
        activeContainer?.let { v ->
            v.animate().cancel()
            (v.parent as? ViewGroup)?.removeView(v)
        }
        activeContainer = null
        activeParent = null
        activeMessageTv = null
        activeIconView = null
        activeProgressBar = null
        activeAccentDot = null
        activeActionHint = null
    }

    private fun getStatusBarHeight(context: Context): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else UiKit.dp(context, 28)
    }

    private fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }
}
