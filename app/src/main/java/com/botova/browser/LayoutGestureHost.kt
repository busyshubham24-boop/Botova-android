package com.botova.browser

import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout
import kotlin.math.abs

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

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                tracking = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> tracking = false
            MotionEvent.ACTION_UP -> {
                if (tracking) {
                    tracking = false
                    val dir = SwipeGesturePolicy.direction(ev.rawX - downX, ev.rawY - downY, resources.displayMetrics.density)
                    if (dir != null) {
                        val handledAsRefresh = dir == SwipeDirection.DOWN && try { onPullToRefresh?.invoke() == true } catch (_: Exception) { false }
                        if (!handledAsRefresh) {
                            try { onSwipe(dir) } catch (_: Exception) {}
                        }
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return super.dispatchTouchEvent(ev)
    }
}
