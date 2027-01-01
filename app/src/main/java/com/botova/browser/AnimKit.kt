package com.botova.browser

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import java.util.WeakHashMap

/**
 * Material 3 Expressive Motion Physics animation engine for Botova:
 * - Separates Spatial curves (position/scale with subtle spring settle) from Effects curves
 *   (opacity/fade with zero overshoot) for silky 120fps fluid UI transitions.
 * - Zero-latency tactile button feedback (no artificial input delay before opening menus/dialogs).
 * - Optional GPU RenderEffect directional motion blur on API 31+ (Android 12+).
 * - Attach-safe stagger animations that never strand views at alpha = 0 on first launch.
 */
object AnimKit {
    @Volatile
    var motionBlurEnabled: Boolean = false

    @Volatile
    var reducedMotionEnabled: Boolean = false

    fun syncReducedMotion(context: android.content.Context) {
        reducedMotionEnabled = try {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    // Material 3 Expressive Motion Physics curves
    val EXPRESSIVE_FAST_SPATIAL = PathInterpolator(0.42f, 1.67f, 0.21f, 0.90f)
    val EXPRESSIVE_DEFAULT_SPATIAL = PathInterpolator(0.38f, 1.21f, 0.22f, 1.00f)
    val STANDARD_FAST_SPATIAL = PathInterpolator(0.27f, 1.06f, 0.18f, 1.00f)
    val FAST_EFFECTS = PathInterpolator(0.31f, 0.94f, 0.34f, 1.00f)
    val DEFAULT_EFFECTS = PathInterpolator(0.34f, 0.80f, 0.34f, 1.00f)

    // Backwards-compatible aliases
    val EMPHASIZED_DECEL = STANDARD_FAST_SPATIAL
    val EMPHASIZED_ACCEL = PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
    val SPRING_OVERSHOOT = OvershootInterpolator(1.08f)

    private val activeTransitions = WeakHashMap<View, Animator>()
    private val blurStates = WeakHashMap<View, MotionBlurState>()
    private data class MotionBlurState(var x: Float, var y: Float, var sx: Float, var sy: Float, var time: Long,
        var vx: Float = 0f, var vy: Float = 0f, var rx: Float = -1f, var ry: Float = -1f,
        var effectTime: Long = 0L)

    private fun shouldSampleMotionBlur(view: View): Boolean =
        motionBlurEnabled && !reducedMotionEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isSurfaceBackedView(view)

    private fun beginMotionBlur(view: View) {
        if (!motionBlurEnabled || reducedMotionEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isSurfaceBackedView(view)) {
            clearMotionBlur(view); return
        }
        // Sample rendered coordinates, not only translationX/Y: x()/y() animations
        // move left/top as well, and must contribute to the same short directional blur.
        blurStates[view] = MotionBlurState(view.x, view.y, view.scaleX, view.scaleY, SystemClock.uptimeMillis())
    }

    private fun updateMotionBlur(view: View) {
        if (!motionBlurEnabled || reducedMotionEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val state = blurStates[view] ?: return
        val now = SystemClock.uptimeMillis()
        if (now <= state.time) return
        val dt = (now - state.time).coerceIn(4L, 48L).toFloat()
        val currentX = view.x
        val currentY = view.y
        val dx = (currentX - state.x) + (view.scaleX - state.sx) * view.width * 0.35f
        val dy = (currentY - state.y) + (view.scaleY - state.sy) * view.height * 0.35f
        state.x = currentX; state.y = currentY; state.sx = view.scaleX; state.sy = view.scaleY; state.time = now
        state.vx = state.vx * 0.58f + kotlin.math.abs(dx / dt) * 0.42f
        state.vy = state.vy * 0.58f + kotlin.math.abs(dy / dt) * 0.42f
        fun quantizedRadius(v: Float): Float = kotlin.math.round((v * 3.2f).coerceIn(0f, 5f) * 2f) / 2f
        val rx = quantizedRadius(state.vx); val ry = quantizedRadius(state.vy)
        if (rx == state.rx && ry == state.ry) return
        // Velocity is sampled every animation frame, but swapping GPU RenderEffects
        // is capped at ~30 Hz. The latest radius is picked up on the next eligible frame.
        if (now - state.effectTime < 32L) return
        state.rx = rx
        state.ry = ry
        state.effectTime = now
        try {
            if (rx < 0.5f && ry < 0.5f) view.setRenderEffect(null)
            else view.setRenderEffect(RenderEffect.createBlurEffect(rx.coerceAtLeast(0.5f), ry.coerceAtLeast(0.5f), Shader.TileMode.CLAMP))
        } catch (_: Exception) { clearMotionBlur(view) }
    }

    /** Attach exactly one spatial sampler per transition to avoid duplicate samples per frame. */
    private fun attachMotionBlur(view: View, animator: Animator): Boolean {
        if (animator is ObjectAnimator) {
            val property = animator.propertyName
            if (property == "translationX" || property == "translationY" ||
                property == "scaleX" || property == "scaleY") {
                animator.addUpdateListener { updateMotionBlur(view) }
                return true
            }
        } else if (animator is ValueAnimator) {
            animator.addUpdateListener { updateMotionBlur(view) }
            return true
        } else if (animator is AnimatorSet) {
            for (child in animator.childAnimations.orEmpty()) {
                if (attachMotionBlur(view, child)) return true
            }
        }
        return false
    }

    private fun startManagedTransition(view: View, animator: Animator, onEnd: () -> Unit = {}) {
        val previous = activeTransitions.put(view, animator)
        previous?.cancel()
        view.animate().cancel()
        val sampleMotionBlur = motionBlurEnabled && !reducedMotionEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isSurfaceBackedView(view)
        clearMotionBlur(view)
        if (sampleMotionBlur) {
            beginMotionBlur(view)
            attachMotionBlur(view, animator)
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (activeTransitions[view] !== animation) return
                activeTransitions.remove(view)
                view.setLayerType(View.LAYER_TYPE_NONE, null)
                clearMotionBlur(view)
                onEnd()
            }
            override fun onAnimationCancel(animation: Animator) {
                if (activeTransitions[view] !== animation) return
                activeTransitions.remove(view)
                view.setLayerType(View.LAYER_TYPE_NONE, null)
                clearMotionBlur(view)
            }
        })
        animator.start()
    }

    fun cancelManagedTransition(view: View) {
        val active = activeTransitions.remove(view); active?.cancel(); view.animate().cancel()
        view.setLayerType(View.LAYER_TYPE_NONE, null); clearMotionBlur(view)
    }

    /** Position a floating UI surface with blur sampled from its actual per-frame velocity. */
    fun animateFloatingPanelTo(view: View, x: Float, y: Float, durationMs: Long, interpolator: android.animation.TimeInterpolator) {
        view.animate().cancel()
        clearMotionBlur(view)
        val sampleMotionBlur = motionBlurEnabled && !reducedMotionEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isSurfaceBackedView(view)
        if (sampleMotionBlur) beginMotionBlur(view)
        val animation = view.animate()
            .x(x).y(y)
            .setDuration(durationMs)
            .setInterpolator(interpolator)
            .withEndAction { clearMotionBlur(view) }
        if (sampleMotionBlur) animation.setUpdateListener { updateMotionBlur(view) }
        animation.start()
    }

    /** Legacy signature retained for source compatibility; managed transitions drive blur per frame. */
    fun applyTransientMotionBlur(view: View, radiusX: Float, radiusY: Float, durationMs: Long = 170L) {
        if (motionBlurEnabled && !reducedMotionEnabled) beginMotionBlur(view)
    }

    fun clearMotionBlur(view: View) {
        val hadMotionBlur = blurStates.remove(view) != null
        if (!hadMotionBlur || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try { view.setRenderEffect(null) } catch (_: Exception) {}
    }

    /** RenderEffect affects the view itself, not pixels behind it; do not fake backdrop blur. */
    fun setBackdropBlur(view: View, blurred: Boolean, radius: Float = 10f) { clearMotionBlur(view) }

    /** Zero-clunk tactile tap: quick 55ms squeeze + expressive spring rebound, firing action promptly */
    fun animateTap(view: View, action: () -> Unit) {
        if (reducedMotionEnabled) {
            action()
            return
        }
        view.animate().cancel()
        view.animate()
            .scaleX(0.94f)
            .scaleY(0.94f)
            .setDuration(55L)
            .setInterpolator(FAST_EFFECTS)
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(EXPRESSIVE_FAST_SPATIAL)
                    .start()
                action()
            }
            .start()
    }

    fun animateShortcutTap(view: View, action: () -> Unit) {
        if (reducedMotionEnabled) {
            action()
            return
        }
        view.animate().cancel()
        view.animate()
            .scaleX(0.91f)
            .scaleY(0.91f)
            .setDuration(60L)
            .setInterpolator(FAST_EFFECTS)
            .withEndAction {
                view.animate()
                    .scaleX(1.03f)
                    .scaleY(1.03f)
                    .setDuration(140L)
                    .setInterpolator(EXPRESSIVE_FAST_SPATIAL)
                    .withEndAction {
                        view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(120L)
                            .setInterpolator(STANDARD_FAST_SPATIAL)
                            .start()
                    }
                    .start()
                action()
            }
            .start()
    }

    fun animateBadgePulse(view: View) = animateBadgePop(view)

    fun animateBadgePop(view: View) {
        if (reducedMotionEnabled) return
        view.animate().cancel()
        view.scaleX = 0.80f
        view.scaleY = 0.80f
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260L)
            .setInterpolator(EXPRESSIVE_FAST_SPATIAL)
            .start()
    }

    fun animateSheetEntry(root: View) {
        if (reducedMotionEnabled) {
            cancelManagedTransition(root)
            root.alpha = 1f
            root.translationY = 0f
            root.scaleX = 1f
            root.scaleY = 1f
            return
        }
        root.alpha = 0f
        root.translationY = 44f
        root.scaleX = 0.96f
        root.scaleY = 0.96f
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(root, View.ALPHA, 0f, 1f).apply { duration = 175L; interpolator = DEFAULT_EFFECTS },
                ObjectAnimator.ofFloat(root, View.TRANSLATION_Y, 44f, 0f).apply { duration = 300L; interpolator = EXPRESSIVE_DEFAULT_SPATIAL },
                ObjectAnimator.ofFloat(root, View.SCALE_X, 0.96f, 1f).apply { duration = 300L; interpolator = EXPRESSIVE_DEFAULT_SPATIAL },
                ObjectAnimator.ofFloat(root, View.SCALE_Y, 0.96f, 1f).apply { duration = 300L; interpolator = EXPRESSIVE_DEFAULT_SPATIAL }
            )
        }
        startManagedTransition(root, set)
    }

    fun animateSheetExit(root: View, onEnd: () -> Unit) {
        if (reducedMotionEnabled) {
            cancelManagedTransition(root)
            root.alpha = 1f
            root.translationY = 0f
            root.scaleX = 1f
            root.scaleY = 1f
            onEnd()
            return
        }
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(root, View.ALPHA, root.alpha, 0f).apply { duration = 155L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.TRANSLATION_Y, root.translationY, 26f).apply { duration = 155L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.SCALE_X, root.scaleX, 0.98f).apply { duration = 155L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.SCALE_Y, root.scaleY, 0.98f).apply { duration = 155L; interpolator = EMPHASIZED_ACCEL }
            )
        }
        startManagedTransition(root, set, onEnd)
    }

    /** Chrome-like omnibox transition: the suggestions surface unfolds from its top edge. */
    fun animateSearchOverlayEntry(root: View) {
        cancelManagedTransition(root)
        if (reducedMotionEnabled) {
            root.alpha = 1f
            root.translationY = 0f
            root.scaleY = 1f
            root.pivotY = root.height / 2f
            return
        }
        root.pivotY = 0f
        root.alpha = 0f
        root.translationY = -8f
        root.scaleY = 0.975f
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(root, View.ALPHA, 0f, 1f).apply { duration = 145L; interpolator = DEFAULT_EFFECTS },
                ObjectAnimator.ofFloat(root, View.TRANSLATION_Y, -8f, 0f).apply { duration = 225L; interpolator = STANDARD_FAST_SPATIAL },
                ObjectAnimator.ofFloat(root, View.SCALE_Y, 0.975f, 1f).apply { duration = 225L; interpolator = STANDARD_FAST_SPATIAL }
            )
        }
        startManagedTransition(root, set) {
            root.pivotY = root.height / 2f
            root.translationY = 0f
            root.scaleY = 1f
        }
    }

    fun animateSearchOverlayExit(root: View, onEnd: () -> Unit) {
        if (reducedMotionEnabled) {
            cancelManagedTransition(root)
            root.alpha = 1f
            root.translationY = 0f
            root.scaleY = 1f
            root.pivotY = root.height / 2f
            onEnd()
            return
        }
        root.pivotY = 0f
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(root, View.ALPHA, root.alpha, 0f).apply { duration = 125L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.TRANSLATION_Y, root.translationY, -5f).apply { duration = 150L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.SCALE_Y, root.scaleY, 0.985f).apply { duration = 150L; interpolator = EMPHASIZED_ACCEL }
            )
        }
        startManagedTransition(root, set) {
            root.pivotY = root.height / 2f
            onEnd()
        }
    }

    fun animateDrawerEntry(root: View, fromRight: Boolean) {
        if (reducedMotionEnabled) {
            cancelManagedTransition(root)
            root.alpha = 1f
            root.translationX = 0f
            root.scaleX = 1f
            root.scaleY = 1f
            return
        }
        val width = root.width.takeIf { it > 0 }?.toFloat()
            ?: root.layoutParams?.width?.takeIf { it > 0 }?.toFloat()
            ?: root.resources.displayMetrics.widthPixels * 0.72f
        val shift = (width + 8f) * (if (fromRight) 1f else -1f)
        root.alpha = 0f
        root.translationX = shift
        root.scaleX = 0.97f
        root.scaleY = 0.97f
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(root, View.ALPHA, 0f, 1f).apply { duration = 160L; interpolator = DEFAULT_EFFECTS },
                ObjectAnimator.ofFloat(root, View.TRANSLATION_X, shift, 0f).apply { duration = 250L; interpolator = STANDARD_FAST_SPATIAL },
                ObjectAnimator.ofFloat(root, View.SCALE_X, 0.97f, 1f).apply { duration = 250L; interpolator = STANDARD_FAST_SPATIAL },
                ObjectAnimator.ofFloat(root, View.SCALE_Y, 0.97f, 1f).apply { duration = 250L; interpolator = STANDARD_FAST_SPATIAL }
            )
        }
        startManagedTransition(root, set) { root.translationX = 0f }
    }

    fun animateDrawerExit(root: View, toRight: Boolean, onEnd: () -> Unit) {
        animateDrawerExit(root, toRight, null, onEnd)
    }

    fun animateDrawerExit(root: View, toRight: Boolean, shiftDistancePx: Float?, onEnd: () -> Unit) {
        if (reducedMotionEnabled) {
            cancelManagedTransition(root)
            root.alpha = 1f
            root.translationX = 0f
            root.scaleX = 1f
            root.scaleY = 1f
            onEnd()
            return
        }
        val width = root.width.takeIf { it > 0 }?.toFloat()
            ?: root.layoutParams?.width?.takeIf { it > 0 }?.toFloat()
            ?: root.resources.displayMetrics.widthPixels * 0.72f
        val shift = (shiftDistancePx ?: (width + 8f)) * (if (toRight) 1f else -1f)
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(root, View.ALPHA, root.alpha, 0f).apply { duration = 155L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.TRANSLATION_X, root.translationX, shift).apply { duration = 175L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.SCALE_X, root.scaleX, 0.98f).apply { duration = 175L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(root, View.SCALE_Y, root.scaleY, 0.98f).apply { duration = 175L; interpolator = EMPHASIZED_ACCEL }
            )
        }
        startManagedTransition(root, set, onEnd)
    }

    fun animatePressFeedback(view: View, pressed: Boolean) {
        if (reducedMotionEnabled) {
            cancelManagedTransition(view)
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        view.animate().cancel()
        view.animate()
            .scaleX(if (pressed) 0.92f else 1f)
            .scaleY(if (pressed) 0.92f else 1f)
            .setDuration(if (pressed) 80L else 140L)
            .setInterpolator(if (pressed) FAST_EFFECTS else EXPRESSIVE_FAST_SPATIAL)
            .start()
    }

    fun animateFadeOut(view: View, durationMs: Long = 180L, onEnd: () -> Unit = {}) {
        if (reducedMotionEnabled) {
            cancelManagedTransition(view)
            view.alpha = 0f
            onEnd()
            return
        }
        val animator = ObjectAnimator.ofFloat(view, View.ALPHA, view.alpha, 0f).apply {
            duration = durationMs
            interpolator = DEFAULT_EFFECTS
        }
        startManagedTransition(view, animator, onEnd)
    }

    fun animateToolbarCompress(
        toolbar: View,
        restoreButton: View,
        shiftPx: Float,
        restoreAlpha: Float,
        onEnd: () -> Unit
    ) {
        cancelManagedTransition(toolbar)
        restoreButton.animate().cancel()
        if (reducedMotionEnabled) {
            toolbar.alpha = 0f
            toolbar.translationY = shiftPx
            toolbar.scaleY = 0.92f
            restoreButton.visibility = View.VISIBLE
            restoreButton.alpha = restoreAlpha
            restoreButton.scaleX = 1f
            restoreButton.scaleY = 1f
            onEnd()
            return
        }
        restoreButton.visibility = View.VISIBLE
        restoreButton.alpha = 0f
        restoreButton.scaleX = 0.75f
        restoreButton.scaleY = 0.75f
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(toolbar, View.TRANSLATION_Y, toolbar.translationY, shiftPx).apply { duration = 200L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(toolbar, View.ALPHA, toolbar.alpha, 0f).apply { duration = 200L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(toolbar, View.SCALE_Y, toolbar.scaleY, 0.92f).apply { duration = 200L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(restoreButton, View.ALPHA, 0f, restoreAlpha).apply { duration = 230L; interpolator = EXPRESSIVE_FAST_SPATIAL },
                ObjectAnimator.ofFloat(restoreButton, View.SCALE_X, 0.75f, 1f).apply { duration = 230L; interpolator = EXPRESSIVE_FAST_SPATIAL },
                ObjectAnimator.ofFloat(restoreButton, View.SCALE_Y, 0.75f, 1f).apply { duration = 230L; interpolator = EXPRESSIVE_FAST_SPATIAL }
            )
        }
        startManagedTransition(toolbar, set, onEnd)
    }

    fun animateToolbarExpand(
        toolbar: View,
        restoreButton: View,
        onEnd: () -> Unit
    ) {
        cancelManagedTransition(toolbar)
        restoreButton.animate().cancel()
        if (reducedMotionEnabled) {
            toolbar.translationY = 0f
            toolbar.alpha = 1f
            toolbar.scaleY = 1f
            restoreButton.visibility = View.GONE
            restoreButton.alpha = 0f
            onEnd()
            return
        }
        toolbar.visibility = View.VISIBLE
        val set = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(toolbar, View.TRANSLATION_Y, toolbar.translationY, 0f).apply { duration = 220L; interpolator = STANDARD_FAST_SPATIAL },
                ObjectAnimator.ofFloat(toolbar, View.ALPHA, toolbar.alpha, 1f).apply { duration = 180L; interpolator = DEFAULT_EFFECTS },
                ObjectAnimator.ofFloat(toolbar, View.SCALE_Y, toolbar.scaleY, 1f).apply { duration = 220L; interpolator = STANDARD_FAST_SPATIAL },
                ObjectAnimator.ofFloat(restoreButton, View.ALPHA, restoreButton.alpha, 0f).apply { duration = 150L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(restoreButton, View.SCALE_X, restoreButton.scaleX, 0.75f).apply { duration = 150L; interpolator = EMPHASIZED_ACCEL },
                ObjectAnimator.ofFloat(restoreButton, View.SCALE_Y, restoreButton.scaleY, 0.75f).apply { duration = 150L; interpolator = EMPHASIZED_ACCEL }
            )
        }
        startManagedTransition(toolbar, set) {
            restoreButton.visibility = View.GONE
            onEnd()
        }
    }

    fun animateSectionSlide(container: View, direction: Int) {
        if (reducedMotionEnabled) return
        container.animate().cancel()
        val w = container.width.takeIf { it > 0 } ?: container.resources.displayMetrics.widthPixels
        val shift = (w * 0.18f).coerceIn(40f, 180f) * (if (direction >= 0) 1f else -1f)
        container.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        container.alpha = 0f
        container.translationX = shift

        val alphaAnim = ObjectAnimator.ofFloat(container, View.ALPHA, 0f, 1f).apply {
            duration = 160L
            interpolator = DEFAULT_EFFECTS
        }
        val txAnim = ObjectAnimator.ofFloat(container, View.TRANSLATION_X, shift, 0f).apply {
            duration = 280L
            interpolator = STANDARD_FAST_SPATIAL
        }
        startManagedTransition(container, AnimatorSet().apply { playTogether(alphaAnim, txAnim) })
    }

    private fun isSurfaceBackedView(view: View): Boolean =
        view.javaClass.name.contains("GeckoView") || view is android.view.SurfaceView

    fun animateTabCreate(view: View) {
        if (reducedMotionEnabled || isSurfaceBackedView(view)) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            view.translationY = 0f
            return
        }
        view.animate().cancel()
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        val shift = 18f * view.resources.displayMetrics.density
        view.alpha = 0f
        view.translationY = shift
        view.scaleX = 1f
        view.scaleY = 1f

        val alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f).apply {
            duration = 135L
            interpolator = DEFAULT_EFFECTS
        }
        val moveAnim = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, shift, 0f).apply {
            duration = 185L
            interpolator = STANDARD_FAST_SPATIAL
        }
        startManagedTransition(view, AnimatorSet().apply { playTogether(alphaAnim, moveAnim) })
    }

    fun animateTabSwitch(view: View, direction: Int = 1) {
        if (reducedMotionEnabled || isSurfaceBackedView(view)) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            view.translationX = 0f
            return
        }
        view.animate().cancel()
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        val shift = 18f * view.resources.displayMetrics.density *
            (if (direction >= 0) 1f else -1f)
        view.alpha = 0.78f
        view.scaleX = 1f
        view.scaleY = 1f
        view.translationX = shift

        val alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 0.78f, 1f).apply {
            duration = 125L
            interpolator = DEFAULT_EFFECTS
        }
        val moveAnim = ObjectAnimator.ofFloat(view, View.TRANSLATION_X, shift, 0f).apply {
            duration = 175L
            interpolator = STANDARD_FAST_SPATIAL
        }
        startManagedTransition(view, AnimatorSet().apply { playTogether(alphaAnim, moveAnim) })
    }

    fun animateHomeVisibility(homeOverlay: View, showHome: Boolean, onHidden: (() -> Unit)? = null) {
        cancelManagedTransition(homeOverlay)
        homeOverlay.translationX = 0f
        val shift = 10f * homeOverlay.resources.displayMetrics.density
        if (reducedMotionEnabled) {
            homeOverlay.alpha = 1f
            homeOverlay.translationY = 0f
            if (showHome) {
                homeOverlay.visibility = View.VISIBLE
            } else {
                if (homeOverlay.visibility == View.VISIBLE) {
                    homeOverlay.visibility = View.GONE
                    onHidden?.invoke()
                }
            }
            return
        }
        if (showHome) {
            if (homeOverlay.visibility == View.VISIBLE && homeOverlay.alpha >= 0.99f &&
                kotlin.math.abs(homeOverlay.translationY) < 0.5f
            ) {
                homeOverlay.alpha = 1f
                homeOverlay.translationY = 0f
                return
            }
            homeOverlay.visibility = View.VISIBLE
            homeOverlay.alpha = 0f
            homeOverlay.translationY = shift
            val alphaAnim = ObjectAnimator.ofFloat(homeOverlay, View.ALPHA, 0f, 1f).apply {
                duration = 125L
                interpolator = DEFAULT_EFFECTS
            }
            val moveAnim = ObjectAnimator.ofFloat(homeOverlay, View.TRANSLATION_Y, shift, 0f).apply {
                duration = 165L
                interpolator = STANDARD_FAST_SPATIAL
            }
            startManagedTransition(homeOverlay, AnimatorSet().apply { playTogether(alphaAnim, moveAnim) }) {
                homeOverlay.alpha = 1f
                homeOverlay.translationY = 0f
            }
        } else {
            if (homeOverlay.visibility != View.VISIBLE) {
                onHidden?.invoke()
                return
            }
            val exitShift = -4f * homeOverlay.resources.displayMetrics.density
            val alphaAnim = ObjectAnimator.ofFloat(homeOverlay, View.ALPHA, homeOverlay.alpha, 0f).apply {
                duration = 115L
                interpolator = FAST_EFFECTS
            }
            val moveAnim = ObjectAnimator.ofFloat(
                homeOverlay, View.TRANSLATION_Y, homeOverlay.translationY, exitShift
            ).apply {
                duration = 135L
                interpolator = EMPHASIZED_ACCEL
            }
            startManagedTransition(homeOverlay, AnimatorSet().apply { playTogether(alphaAnim, moveAnim) }) {
                homeOverlay.visibility = View.GONE
                homeOverlay.alpha = 1f
                homeOverlay.translationY = 0f
                homeOverlay.scaleX = 1f
                homeOverlay.scaleY = 1f
                onHidden?.invoke()
            }
        }
    }

    /** Attach-safe stagger: never leaves views invisible at alpha = 0 when triggered before attach */
    fun animateStagger(view: View, index: Int, fromY: Float = 16f) {
        if (reducedMotionEnabled) return
        view.animate().cancel()
        if (!view.isAttachedToWindow) {
            view.alpha = 1f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            view.post {
                if (view.isAttachedToWindow) {
                    runStagger(view, index, fromY)
                }
            }
            return
        }
        runStagger(view, index, fromY)
    }

    private fun runStagger(view: View, index: Int, fromY: Float) {
        val shift = fromY * view.resources.displayMetrics.density
        view.alpha = 0f
        view.translationY = shift
        view.scaleX = 1f
        view.scaleY = 1f
        val alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f).apply {
            duration = 130L
            interpolator = DEFAULT_EFFECTS
        }
        val moveAnim = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, shift, 0f).apply {
            duration = 175L
            interpolator = STANDARD_FAST_SPATIAL
        }
        startManagedTransition(view, AnimatorSet().apply {
            startDelay = (index * 18L).coerceAtMost(90L)
            playTogether(alphaAnim, moveAnim)
        })
    }

    const val COLD_START_REVEAL_DURATION_MS = 175L
    const val COLD_START_START_ALPHA = 0.88f

    /** Lightweight cold-start reveal: alpha + a small translation, with no scaling or blur work by default. */
    fun animateColdStartReveal(root: View) {
        cancelManagedTransition(root)
        if (reducedMotionEnabled) {
            root.alpha = 1f
            root.scaleX = 1f
            root.scaleY = 1f
            root.translationY = 0f
            return
        }
        val shiftPx = 8f * root.resources.displayMetrics.density
        root.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        root.alpha = COLD_START_START_ALPHA
        root.scaleX = 1f
        root.scaleY = 1f
        root.translationY = shiftPx
        val alphaAnim = ObjectAnimator.ofFloat(root, View.ALPHA, COLD_START_START_ALPHA, 1f).apply {
            duration = 140L
            interpolator = DEFAULT_EFFECTS
        }
        val moveAnim = ObjectAnimator.ofFloat(root, View.TRANSLATION_Y, shiftPx, 0f).apply {
            duration = COLD_START_REVEAL_DURATION_MS
            interpolator = STANDARD_FAST_SPATIAL
        }
        startManagedTransition(root, AnimatorSet().apply { playTogether(alphaAnim, moveAnim) })
    }

    fun animateViewRemove(view: View, onEnd: () -> Unit) {
        if (reducedMotionEnabled) {
            onEnd()
            return
        }
        view.animate().cancel()
        val sampleMotionBlur = shouldSampleMotionBlur(view)
        if (sampleMotionBlur) beginMotionBlur(view)
        val animation = view.animate()
            .alpha(0f)
            .scaleX(0.84f)
            .scaleY(0.84f)
            .setDuration(155L)
            .setInterpolator(EMPHASIZED_ACCEL)
            .withEndAction {
                if (sampleMotionBlur) clearMotionBlur(view)
                onEnd()
            }
        if (sampleMotionBlur) animation.setUpdateListener { updateMotionBlur(view) }
        animation.start()
    }

    /**
     * Pop-out panel reveal: small pop + rise + fade. Used by compact Menu option panels
     * and compact Settings category panels.
     */
    fun animatePanelPop(view: View) {
        if (reducedMotionEnabled) return
        view.animate().cancel()
        view.alpha = 0f
        view.scaleX = 0.96f
        view.scaleY = 0.96f
        view.translationY = 8f * view.resources.displayMetrics.density
        val sampleMotionBlur = shouldSampleMotionBlur(view)
        if (sampleMotionBlur) beginMotionBlur(view)
        val animation = view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(185L)
            .setInterpolator(STANDARD_FAST_SPATIAL)
            .withEndAction { if (sampleMotionBlur) clearMotionBlur(view) }
        if (sampleMotionBlur) animation.setUpdateListener { updateMotionBlur(view) }
        animation.start()
    }

    /**
     * Selection pop for chips, mode buttons and grouped buttons. Scale only, no layout change,
     * so it is safe to call right before a re-render.
     */
    fun animateSelectionPop(view: View) {
        if (reducedMotionEnabled) return
        view.animate().cancel()
        view.scaleX = 0.90f
        view.scaleY = 0.90f
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(240L)
            .setInterpolator(EXPRESSIVE_FAST_SPATIAL)
            .start()
    }

    /** Terminal line entry: short slide from the left with a small per-index stagger. */
    fun animateTerminalLine(view: View, index: Int) {
        if (reducedMotionEnabled) return
        view.alpha = 0f
        view.translationX = -8f * view.resources.displayMetrics.density
        val sampleMotionBlur = shouldSampleMotionBlur(view)
        if (sampleMotionBlur) beginMotionBlur(view)
        val animation = view.animate()
            .alpha(1f)
            .translationX(0f)
            .setStartDelay(index.coerceIn(0, 10) * 12L)
            .setDuration(150L)
            .setInterpolator(FAST_EFFECTS)
            .withEndAction { if (sampleMotionBlur) clearMotionBlur(view) }
        if (sampleMotionBlur) animation.setUpdateListener { updateMotionBlur(view) }
        animation.start()
    }

    /** Window-level panel entry used by compact assets: fade + small scale without moving outside bounds. */
    fun animateChipEnter(view: View, index: Int) {
        if (reducedMotionEnabled) return
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = 8f * view.resources.displayMetrics.density
        val sampleMotionBlur = shouldSampleMotionBlur(view)
        if (sampleMotionBlur) beginMotionBlur(view)
        val animation = view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(index.coerceIn(0, 8) * 18L)
            .setDuration(165L)
            .setInterpolator(STANDARD_FAST_SPATIAL)
            .withEndAction { if (sampleMotionBlur) clearMotionBlur(view) }
        if (sampleMotionBlur) animation.setUpdateListener { updateMotionBlur(view) }
        animation.start()
    }

}
            .alpha(1f)
            .translationY(0f)
            .setStartDelay((index.coerceIn(0, 8) * 18L))
            .setDuration(200L)
            .setInterpolator(STANDARD_FAST_SPATIAL)
            .withEndAction { clearMotionBlur(view) }
            .start()
    }
}
