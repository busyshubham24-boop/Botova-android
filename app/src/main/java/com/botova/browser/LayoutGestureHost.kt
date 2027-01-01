package com.botova.browser

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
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
    private var indicatorColor = 0xFF4285F4.toInt()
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

    fun setIndicatorColor(color: Int) {
        indicatorColor = color
        invalidate()
    }

    fun setPull(distancePx: Float, thresholdPx: Float) {
        if (refreshing) return
        fadeAnimator?.cancel()
        fadeAnimator = null
        pullProgress = PullRefreshPolicy.progress(distancePx, thresholdPx)
        indicatorAlpha = (0.24f + pullProgress * 0.76f).coerceIn(0f, 1f)
        alpha = indicatorAlpha
        val maxTravel = 40f * density
        translationY = (distancePx * 0.42f).coerceIn(0f, maxTravel)
        val scale = 0.72f + 0.28f * pullProgress
        scaleX = scale
        scaleY = scale
        visibility = if (distancePx > 0f) VISIBLE else INVISIBLE
        invalidate()
    }

    fun cancelPull() {
        if (refreshing || visibility != VISIBLE) return
        fadeAnimator?.cancel()
        val startAlpha = alpha
        val startTranslation = translationY
        val startScale = scaleX
        fadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 150L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val fraction = it.animatedValue as Float
                val remaining = 1f - fraction
                alpha = startAlpha * remaining
                indicatorAlpha = alpha
                translationY = startTranslation * remaining
                scaleX = 1f - (1f - startScale) * remaining
                scaleY = scaleX
                if (fraction >= 1f) {
                    visibility = INVISIBLE
                    translationY = 0f
                    scaleX = 1f
                    scaleY = 1f
                    pullProgress = 0f
                }
                invalidate()
            }
            start()
        }
    }

    fun beginRefresh() {
        fadeAnimator?.cancel()
        fadeAnimator = null
        refreshing = true
        pullProgress = 1f
        indicatorAlpha = 0f
        alpha = 0f
        translationY = 0f
        scaleX = 1f
        scaleY = 1f
        visibility = VISIBLE
        entranceAnimator?.cancel()
        entranceAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val progress = it.animatedValue as Float
                indicatorAlpha = progress
                alpha = progress
                invalidate()
            }
            start()
        }
        spinAnimator?.cancel()
        spinAnimator = ValueAnimator.ofFloat(rotation, rotation + 360f).apply {
            duration = 800L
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
            scaleX = 1f
            scaleY = 1f
            rotation = 0f
            visibility = INVISIBLE
            invalidate()
            return
        }
        val startAlpha = alpha
        fadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val remaining = 1f - (it.animatedValue as Float)
                indicatorAlpha = startAlpha * remaining
                alpha = indicatorAlpha
                if (remaining <= 0.01f) {
                    visibility = INVISIBLE
                    translationY = 0f
                    scaleX = 1f
                    scaleY = 1f
                    rotation = 0f
                }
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
        paint.color = indicatorColor
        paint.alpha = (indicatorAlpha * 255f).toInt().coerceIn(0, 255)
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
 * Observes touches without consuming the WebView/GeckoView scroll stream.
 *
 * Pull-to-refresh is only armed when a gesture starts inside the visible page and the
 * page is already at scrollY=0. It is activated only after a full downward pull, rather
 * than treating an ordinary downward swipe anywhere in the browser shell as a reload.
 */
class GestureChromeLayout(
    context: Context,
    private val onSwipe: (SwipeDirection) -> Unit,
    private val canStartPullToRefresh: (() -> Boolean)? = null,
    private val onPullToRefresh: (() -> Boolean)? = null
) : FrameLayout(context) {
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private val density = resources.displayMetrics.density
    private val refreshThreshold = PullRefreshPolicy.THRESHOLD_DP * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val refreshIndicator = PullRefreshIndicator(context)
    private var refreshAnchor: View? = null
    private var refreshCandidate = false
    private var pageWasAtTop = false
    private var pullDistance = 0f
    private var refreshInProgress = false
    private var refreshStartedAt = 0L
    private var refreshWatchdog: Runnable? = null
    private var refreshStopRunnable: Runnable? = null

    init {
        clipChildren = false
        addView(refreshIndicator, LayoutParams(
            (44f * density).toInt(),
            (44f * density).toInt(),
            android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
        ).apply {
            topMargin = (16f * density).toInt()
        })
    }

    fun setIndicatorColor(color: Int) {
        refreshIndicator.setIndicatorColor(color)
    }

    fun setRefreshAnchor(anchor: View?) {
        refreshAnchor = anchor
        post { updateRefreshIndicatorPosition() }
    }

    private fun updateRefreshIndicatorPosition() {
        val anchor = refreshAnchor ?: return
        if (!anchor.isAttachedToWindow || anchor.width <= 0 || anchor.height <= 0 || width <= 0) return
        val anchorLocation = IntArray(2)
        val hostLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        getLocationOnScreen(hostLocation)
        val lp = refreshIndicator.layoutParams as? LayoutParams ?: return
        val targetTop = (anchorLocation[1] - hostLocation[1] + (16f * density).toInt())
            .coerceAtLeast(paddingTop)
        if (lp.topMargin != targetTop) {
            lp.topMargin = targetTop
            refreshIndicator.layoutParams = lp
        }
    }

    private fun isInsidePage(rawX: Float, rawY: Float): Boolean {
        val anchor = refreshAnchor ?: return false
        if (!anchor.isShown || anchor.width <= 0 || anchor.height <= 0) return false
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        return rawX >= location[0] && rawX < location[0] + anchor.width &&
            rawY >= location[1] && rawY < location[1] + anchor.height
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateRefreshIndicatorPosition()
    }

    fun bringIndicatorToFront() {
        refreshIndicator.bringToFront()
    }

    /**
     * Chrome keeps the refresh cue visible briefly after a fast page response. Match
     * that minimum presentation time and retain a bounded watchdog for failed loads.
     */
    fun setPullRefreshing(refreshing: Boolean) {
        refreshStopRunnable?.let { removeCallbacks(it) }
        refreshStopRunnable = null
        if (refreshing) {
            refreshWatchdog?.let { removeCallbacks(it) }
            refreshInProgress = true
            refreshStartedAt = SystemClock.uptimeMillis()
            refreshIndicator.beginRefresh()
            val watchdog = Runnable {
                refreshWatchdog = null
                refreshInProgress = false
                refreshStopRunnable?.let { removeCallbacks(it) }
                refreshStopRunnable = null
                refreshIndicator.finishRefresh()
            }
            refreshWatchdog = watchdog
            postDelayed(watchdog, 7_500L)
            return
        }
        if (!refreshInProgress) return
        refreshInProgress = false
        refreshWatchdog?.let { removeCallbacks(it) }
        refreshWatchdog = null
        val elapsed = SystemClock.uptimeMillis() - refreshStartedAt
        val remaining = (500L - elapsed).coerceAtLeast(0L)
        val stop = Runnable {
            refreshStopRunnable = null
            if (!refreshInProgress) refreshIndicator.finishRefresh()
        }
        refreshStopRunnable = stop
        if (remaining == 0L) stop.run() else postDelayed(stop, remaining)
    }

    private fun resetPullTracking() {
        refreshCandidate = false
        pageWasAtTop = false
        pullDistance = 0f
        refreshIndicator.cancelPull()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                tracking = true
                pullDistance = 0f
                pageWasAtTop = try { canStartPullToRefresh?.invoke() == true } catch (_: Exception) { false }
                refreshCandidate = pageWasAtTop && isInsidePage(ev.rawX, ev.rawY)
                refreshIndicator.cancelPull()
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking && refreshCandidate) {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (PullRefreshPolicy.isVerticalPull(dx, dy, touchSlop)) {
                        pullDistance = PullRefreshPolicy.distanceAfterTouchSlop(dy, touchSlop)
                        refreshIndicator.setPull(pullDistance, refreshThreshold)
                    } else if (dy < -touchSlop ||
                        (kotlin.math.abs(dx) > touchSlop && kotlin.math.abs(dx) >= dy)
                    ) {
                        resetPullTracking()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tracking = false
                resetPullTracking()
            }
            MotionEvent.ACTION_UP -> {
                if (tracking) {
                    tracking = false
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    val dir = SwipeGesturePolicy.direction(dx, dy, density)
                    val wasRefreshCandidate = refreshCandidate
                    val releasePull = PullRefreshPolicy.distanceAfterTouchSlop(dy, touchSlop)
                    val shouldRefresh = PullRefreshPolicy.shouldTrigger(
                        startedInsidePage = wasRefreshCandidate,
                        pageWasAtTop = pageWasAtTop,
                        pullDistancePx = maxOf(pullDistance, releasePull),
                        horizontalDistancePx = dx,
                        thresholdPx = refreshThreshold
                    )
                    refreshCandidate = false
                    pageWasAtTop = false
                    pullDistance = 0f
                    if (shouldRefresh) {
                        val canStillRefresh = try { canStartPullToRefresh?.invoke() == true } catch (_: Exception) { false }
                        if (canStillRefresh) {
                            // Enter the refreshing state before calling Gecko. A cached or
                            // immediately-failing load may report page-stop synchronously.
                            setPullRefreshing(true)
                            val handled = try { onPullToRefresh?.invoke() == true } catch (_: Exception) { false }
                            if (handled) {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                                    performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                }
                            } else {
                                setPullRefreshing(false)
                            }
                        } else {
                            refreshIndicator.cancelPull()
                        }
                    } else {
                        refreshIndicator.cancelPull()
                        // A downward page-edge pull is reserved for refresh. Do not also
                        // dispatch it as a custom shell swipe when it failed the threshold.
                        if (dir != null && !(wasRefreshCandidate && dir == SwipeDirection.DOWN)) {
                            try { onSwipe(dir) } catch (_: Exception) {}
                        }
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                tracking = false
                resetPullTracking()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onDetachedFromWindow() {
        refreshWatchdog?.let { removeCallbacks(it) }
        refreshStopRunnable?.let { removeCallbacks(it) }
        refreshWatchdog = null
        refreshStopRunnable = null
        refreshInProgress = false
        refreshIndicator.finishRefresh(immediate = true)
        super.onDetachedFromWindow()
    }
}
