package com.botova.browser

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.min

enum class SwipeDirection(val key: String) {
    LEFT("swipeLeft"),
    RIGHT("swipeRight"),
    UP("swipeUp"),
    DOWN("swipeDown")
}

/**
 * Pure policy for editable swipe gesture bindings.
 * A swipe fires only when the touch travel passes a safe threshold, so normal taps
 * and scrolling remain untouched.
 */
object SwipeGesturePolicy {
    const val MIN_DISTANCE_DP = 72f

    fun direction(dx: Float, dy: Float, density: Float, minDistanceDp: Float = MIN_DISTANCE_DP): SwipeDirection? {
        val min = minDistanceDp * density.coerceAtLeast(0.5f)
        val ax = abs(dx)
        val ay = abs(dy)
        if (ax >= ay) {
            if (ax >= min) return if (dx < 0f) SwipeDirection.LEFT else SwipeDirection.RIGHT
        } else {
            if (ay >= min) return if (dy < 0f) SwipeDirection.UP else SwipeDirection.DOWN
        }
        return null
    }

    fun actionFor(spec: UiThemeSpec, direction: SwipeDirection): String =
        spec.gestures.actionFor(direction.key).ifBlank { "none" }
}

/**
 * A tiny Chrome-inspired pull indicator. It draws only while the user is pulling or
 * while a refresh is in flight; no bitmap, blur, or continuously running background work.
 */
private class PullRefreshIndicator(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val arcBounds = RectF()
    private val arrow = Path()
    private var pullProgress = 0f
    private var rotation = 0f
    private var indicatorAlpha = 0f
    private var refreshing = false
    private var spinAnimator: ValueAnimator? = null
    private var fadeAnimator: ValueAnimator? = null
    private var entranceAnimator: ValueAnimator? = null

    init {
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
        visibility = INVISIBLE
    }

    fun setPull(distancePx: Float, thresholdPx: Float) {
        if (refreshing) return
        fadeAnimator?.cancel()
        pullProgress = (distancePx / thresholdPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        indicatorAlpha = pullProgress
        alpha = indicatorAlpha
        translationY = (24f * density) * pullProgress
        visibility = if (pullProgress > 0.01f) VISIBLE else INVISIBLE
        invalidate()
    }

    fun beginRefresh() {
        fadeAnimator?.cancel()
        refreshing = true
        pullProgress = 1f
        indicatorAlpha = 0f
        alpha = 0f
        translationY = 0f
        visibility = VISIBLE
        entranceAnimator?.cancel()
        entranceAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val progress = it.animatedValue as Float
                indicatorAlpha = progress
                alpha = progress
                translationY = (24f * density) * (1f - progress)
                invalidate()
            }
            start()
        }
        spinAnimator?.cancel()
        spinAnimator = ValueAnimator.ofFloat(rotation, rotation + 360f).apply {
            duration = 850L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                rotation = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
    }

    fun finishRefresh(immediate: Boolean = false) {
        refreshing = false
        spinAnimator?.cancel()
        spinAnimator = null
        entranceAnimator?.cancel()
        entranceAnimator = null
        fadeAnimator?.cancel()
        fadeAnimator = null
        pullProgress = 0f
        if (immediate) {
            indicatorAlpha = 0f
            alpha = 0f
            translationY = 0f
            rotation = 0f
            visibility = INVISIBLE
            invalidate()
            return
        }
        fadeAnimator = ValueAnimator.ofFloat(alpha, 0f).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                alpha = it.animatedValue as Float
                indicatorAlpha = alpha
                if (alpha <= 0.01f) visibility = INVISIBLE
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (indicatorAlpha <= 0.01f) return
        val cx = width / 2f
        val cy = height / 2f
        val radius = 10f * density
        paint.color = 0xFFF1F3F4.toInt()
        paint.alpha = (indicatorAlpha * 210f).toInt().coerceIn(0, 210)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.4f * density
        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius)

        if (refreshing) {
            canvas.save()
            canvas.rotate(rotation, cx, cy)
            canvas.drawArc(arcBounds, -92f, 285f, false, paint)
            arrow.reset()
            arrow.moveTo(cx + radius - 1f * density, cy - 4f * density)
            arrow.lineTo(cx + radius + 1f * density, cy + 3f * density)
            arrow.lineTo(cx + radius - 6f * density, cy + 2f * density)
            canvas.drawPath(arrow, paint)
            canvas.restore()
        } else {
            val sweep = 35f + 285f * pullProgress
            canvas.drawArc(arcBounds, -90f, sweep, false, paint)
            // The small arrow turns into the circular progress cue as the pull grows.
            canvas.save()
            canvas.rotate(pullProgress * 180f, cx, cy)
            arrow.reset()
            arrow.moveTo(cx - 4f * density, cy - radius - 1f * density)
            arrow.lineTo(cx, cy - radius + 4f * density)
            arrow.lineTo(cx + 4f * density, cy - radius - 1f * density)
            canvas.drawPath(arrow, paint)
            canvas.restore()
        }
    }

    override fun onDetachedFromWindow() {
        spinAnimator?.cancel()
        fadeAnimator?.cancel()
        entranceAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}

/**
 * Observes all touches that pass through the browser shell without consuming them.
 * This lets schema swipe bindings work over the page, toolbar and Home.
 */
class GestureChromeLayout(
    context: Context,
    private val onSwipe: (SwipeDirection) -> Unit,
    private val onPullToRefresh: (() -> Boolean)? = null
) : FrameLayout(context) {
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private val refreshThreshold = 84f * resources.displayMetrics.density
    private val refreshIndicator = PullRefreshIndicator(context)
    private var refreshAnchor: View? = null
    private var refreshWatchdog: Runnable? = null

    init {
        clipChildren = false
        addView(refreshIndicator, LayoutParams(
            (44f * resources.displayMetrics.density).toInt(),
            (44f * resources.displayMetrics.density).toInt(),
            android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
        ).apply {
            topMargin = (24f * resources.displayMetrics.density).toInt()
        })
    }

    fun setRefreshAnchor(anchor: View?) {
        refreshAnchor = anchor
        post { updateRefreshIndicatorPosition() }
    }

    private fun updateRefreshIndicatorPosition() {
        val anchor = refreshAnchor ?: return
        // The next host/viewport layout pass will call this again once both views
        // have geometry. Do not repost here: a detached or hidden viewport must not
        // create an endless main-thread callback loop.
        if (!anchor.isAttachedToWindow || anchor.width <= 0 || anchor.height <= 0 || width <= 0) return
        val anchorLocation = IntArray(2)
        val hostLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        getLocationOnScreen(hostLocation)
        val lp = refreshIndicator.layoutParams as? LayoutParams ?: return
        // Keep the indicator clearly below the address/search bar, not on its edge.
        val targetTop = (anchorLocation[1] - hostLocation[1] + (24f * resources.displayMetrics.density).toInt())
            .coerceAtLeast(paddingTop)
        if (lp.topMargin != targetTop) {
            lp.topMargin = targetTop
            refreshIndicator.layoutParams = lp
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateRefreshIndicatorPosition()
    }

    fun bringIndicatorToFront() {
        refreshIndicator.bringToFront()
    }

    /** Called by the active tab's page lifecycle when refresh navigation settles. */
    fun setPullRefreshing(refreshing: Boolean) {
        refreshWatchdog?.let { removeCallbacks(it) }
        refreshWatchdog = null
        if (refreshing) {
            refreshIndicator.beginRefresh()
            // Gecko can omit a matching stop callback for cancelled/cached reloads.
            // Never leave the refresh affordance spinning indefinitely.
            val watchdog = Runnable {
                refreshIndicator.finishRefresh(immediate = true)
                refreshWatchdog = null
            }
            refreshWatchdog = watchdog
            postDelayed(watchdog, 20_000L)
        } else {
            refreshIndicator.finishRefresh(immediate = true)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                tracking = true
                refreshIndicator.setPull(0f, refreshThreshold)
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking) {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (dy > 0f && dy > abs(dx) && downY <= height * 0.92f) {
                        refreshIndicator.setPull(dy, refreshThreshold)
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tracking = false
                refreshIndicator.setPull(0f, refreshThreshold)
            }
            MotionEvent.ACTION_UP -> {
                if (tracking) {
                    tracking = false
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    val dir = SwipeGesturePolicy.direction(dx, dy, resources.displayMetrics.density)
                    if (dir != null) {
                        val handledAsRefresh = dir == SwipeDirection.DOWN &&
                            try { onPullToRefresh?.invoke() == true } catch (_: Exception) { false }
                        if (handledAsRefresh) {
                            setPullRefreshing(true)
                        } else {
                            refreshIndicator.setPull(0f, refreshThreshold)
                            try { onSwipe(dir) } catch (_: Exception) {}
                        }
                    } else {
                        refreshIndicator.setPull(0f, refreshThreshold)
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                tracking = false
                refreshIndicator.setPull(0f, refreshThreshold)
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
