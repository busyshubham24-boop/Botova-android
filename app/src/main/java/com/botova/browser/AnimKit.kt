package com.botova.browser

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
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

    private val blurClearTasks = WeakHashMap<View, Runnable>()
    private val activeTransitions = WeakHashMap<View, Animator>()

    /** One animation owner per view. A cancelled transition cannot run its completion callback. */
    private fun startManagedTransition(view: View, animator: Animator, onEnd: () -> Unit = {}) {
        val previous = activeTransitions.put(view, animator)
        previous?.cancel()
        view.animate().cancel()
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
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
        val active = activeTransitions.remove(view)
        active?.cancel()
        view.animate().cancel()
        view.setLayerType(View.LAYER_TYPE_NONE, null)
        clearMotionBlur(view)
    }

    fun applyTransientMotionBlur(view: View, radiusX: Float, radiusY: Float, durationMs: Long = 170L) {
        if (!motionBlurEnabled || reducedMotionEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val rx = radiusX.coerceIn(0.5f, 22f)
        val ry = radiusY.coerceIn(0.5f, 22f)
        try {
            view.setRenderEffect(RenderEffect.createBlurEffect(rx, ry, Shader.TileMode.CLAMP))
            blurClearTasks.remove(view)?.let { view.removeCallbacks(it) }
            val clearTask = Runnable {
                try {
                    blurClearTasks.remove(view)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        view.setRenderEffect(null)
                    }
                } catch (_: Exception) {}
            }
            blurClearTasks[view] = clearTask
            view.postDelayed(clearTask, (durationMs * 0.65f).toLong().coerceAtLeast(60L))
        } catch (_: Exception) {}
    }

    fun clearMotionBlur(view: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            blurClearTasks.remove(view)?.let { view.removeCallbacks(it) }
            view.setRenderEffect(null)
        } catch (_: Exception) {}
    }

    fun setBackdropBlur(view: View, blurred: Boolean, radius: Float = 10f) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            if (blurred && motionBlurEnabled) {
                view.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
            } else {
                view.setRenderEffect(null)
            }
        } catch (_: Exception) {}
    }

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
        applyTransientMotionBlur(root, 1f, 7f, 220L)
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
        applyTransientMotionBlur(root, 0.5f, 5f, 145L)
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
        applyTransientMotionBlur(root, 5f, 0.5f, 200L)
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
        applyTransientMotionBlur(root, 4f, 0.5f, 145L)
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
        applyTransientMotionBlur(toolbar, 0.5f, 6f, 180L)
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
        applyTransientMotionBlur(toolbar, 0.5f, 6f, 190L)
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
        applyTransientMotionBlur(container, 10f, 0.5f, 200L)

        val alphaAnim = ObjectAnimator.ofFloat(container, View.ALPHA, 0f, 1f).apply {
            duration = 160L
            interpolator = DEFAULT_EFFECTS
        }
        val txAnim = ObjectAnimator.ofFloat(container, View.TRANSLATION_X, shift, 0f).apply {
            duration = 280L
            interpolator = STANDARD_FAST_SPATIAL
        }
        AnimatorSet().apply {
            playTogether(alphaAnim, txAnim)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    container.setLayerType(View.LAYER_TYPE_NONE, null)
                }
                override fun onAnimationCancel(animation: Animator) {
                    container.setLayerType(View.LAYER_TYPE_NONE, null)
                }
            })
            start()
        }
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
        view.alpha = 0f
        view.scaleX = 0.93f
        view.scaleY = 0.93f
        view.translationY = 30f
        applyTransientMotionBlur(view, 5f, 8f, 210L)

        val alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f).apply {
            duration = 170L
            interpolator = DEFAULT_EFFECTS
        }
        val tyAnim = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 30f, 0f).apply {
            duration = 310L
            interpolator = EXPRESSIVE_DEFAULT_SPATIAL
        }
        val sxAnim = ObjectAnimator.ofFloat(view, View.SCALE_X, 0.93f, 1f).apply {
            duration = 310L
            interpolator = EXPRESSIVE_DEFAULT_SPATIAL
        }
        val syAnim = ObjectAnimator.ofFloat(view, View.SCALE_Y, 0.93f, 1f).apply {
            duration = 310L
            interpolator = EXPRESSIVE_DEFAULT_SPATIAL
        }
        AnimatorSet().apply {
            playTogether(alphaAnim, tyAnim, sxAnim, syAnim)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.setLayerType(View.LAYER_TYPE_NONE, null)
                }
                override fun onAnimationCancel(animation: Animator) {
                    view.setLayerType(View.LAYER_TYPE_NONE, null)
                }
            })
            start()
        }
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
        val shift = 46f * (if (direction >= 0) 1f else -1f)
        view.alpha = 0.35f
        view.scaleX = 0.975f
        view.scaleY = 0.975f
        view.translationX = shift
        applyTransientMotionBlur(view, 9f, 1f, 190L)

        val alphaAnim = ObjectAnimator.ofFloat(view, View.ALPHA, 0.35f, 1f).apply {
            duration = 160L
            interpolator = DEFAULT_EFFECTS
        }
        val txAnim = ObjectAnimator.ofFloat(view, View.TRANSLATION_X, shift, 0f).apply {
            duration = 260L
            interpolator = STANDARD_FAST_SPATIAL
        }
        val sxAnim = ObjectAnimator.ofFloat(view, View.SCALE_X, 0.975f, 1f).apply {
            duration = 260L
            interpolator = STANDARD_FAST_SPATIAL
        }
        val syAnim = ObjectAnimator.ofFloat(view, View.SCALE_Y, 0.975f, 1f).apply {
            duration = 260L
            interpolator = STANDARD_FAST_SPATIAL
        }
        AnimatorSet().apply {
            playTogether(alphaAnim, txAnim, sxAnim, syAnim)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.translationX = 0f
                    view.setLayerType(View.LAYER_TYPE_NONE, null)
                }
            })
            start()
        }
    }

    fun animateHomeVisibility(homeOverlay: View, showHome: Boolean, onHidden: (() -> Unit)? = null) {
        if (reducedMotionEnabled) {
            homeOverlay.animate().cancel()
            homeOverlay.alpha = 1f
            homeOverlay.scaleX = 1f
            homeOverlay.scaleY = 1f
            homeOverlay.translationX = 0f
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
        homeOverlay.animate().cancel()
        homeOverlay.translationX = 0f
        homeOverlay.translationY = 0f
        if (showHome) {
            if (homeOverlay.visibility == View.VISIBLE && homeOverlay.alpha >= 0.99f && homeOverlay.scaleX >= 0.99f) {
                homeOverlay.scaleX = 1f
                homeOverlay.scaleY = 1f
                return
            }
            homeOverlay.visibility = View.VISIBLE
            homeOverlay.alpha = 0f
            homeOverlay.scaleX = 0.97f
            homeOverlay.scaleY = 0.97f
            applyTransientMotionBlur(homeOverlay, 5f, 5f, 190L)
            homeOverlay.animate()
                .alpha(1f)
                .translationX(0f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(STANDARD_FAST_SPATIAL)
                .start()
        } else {
            if (homeOverlay.visibility != View.VISIBLE) {
                onHidden?.invoke()
                return
            }
            applyTransientMotionBlur(homeOverlay, 5f, 5f, 140L)
            homeOverlay.animate()
                .alpha(0f)
                .scaleX(1.02f)
                .scaleY(1.02f)
                .setDuration(150L)
                .setInterpolator(EMPHASIZED_ACCEL)
                .withEndAction {
                    homeOverlay.visibility = View.GONE
                    homeOverlay.alpha = 1f
                    homeOverlay.scaleX = 1f
                    homeOverlay.scaleY = 1f
                    clearMotionBlur(homeOverlay)
                    onHidden?.invoke()
                }
                .start()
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
        view.alpha = 0f
        view.translationY = fromY
        view.scaleX = 0.96f
        view.scaleY = 0.96f
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay((index * 24L).coerceAtMost(140L))
            .setDuration(260L)
            .setInterpolator(STANDARD_FAST_SPATIAL)
            .start()
    }

    const val COLD_START_REVEAL_DURATION_MS = 160L
    const val COLD_START_START_ALPHA = 0.88f
    const val COLD_START_START_SCALE = 0.985f

    /** Single lightweight, non-blocking cold-start reveal (never starts at alpha 0). */
    fun animateColdStartReveal(root: View) {
        root.animate().cancel()
        if (reducedMotionEnabled) {
            root.alpha = 1f
            root.scaleX = 1f
            root.scaleY = 1f
            root.translationY = 0f
            return
        }
        val shiftPx = 12f * root.resources.displayMetrics.density
        root.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        root.alpha = COLD_START_START_ALPHA
        root.scaleX = COLD_START_START_SCALE
        root.scaleY = COLD_START_START_SCALE
        root.translationY = shiftPx
        root.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(COLD_START_REVEAL_DURATION_MS)
            .setInterpolator(STANDARD_FAST_SPATIAL)
            .withEndAction {
                root.setLayerType(View.LAYER_TYPE_NONE, null)
            }
            .start()
    }

    fun animateViewRemove(view: View, onEnd: () -> Unit) {
        if (reducedMotionEnabled) {
            onEnd()
            return
        }
        view.animate().cancel()
        view.animate()
            .alpha(0f)
            .scaleX(0.84f)
            .scaleY(0.84f)
            .setDuration(155L)
            .setInterpolator(EMPHASIZED_ACCEL)
            .withEndAction { onEnd() }
            .start()
    }

    /**
     * Pop-out panel reveal: small pop + rise + fade. Used by compact Menu option panels
     * and compact Settings category panels.
     */
    fun animatePanelPop(view: View) {
        if (reducedMotionEnabled) return
        view.animate().cancel()
        view.alpha = 0f
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        view.translationY = 10f
        applyTransientMotionBlur(view, 0.5f, 4f, 160L)
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(260L)
            .setInterpolator(EXPRESSIVE_FAST_SPATIAL)
            .start()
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
        view.translationX = -8f
        view.animate()
            .alpha(1f)
            .translationX(0f)
            .setStartDelay((index.coerceIn(0, 10) * 12L))
            .setDuration(170L)
            .setInterpolator(FAST_EFFECTS)
            .start()
    }

    /** Window-level panel entry used by compact assets: fade + small scale without moving outside bounds. */
    fun animateChipEnter(view: View, index: Int) {
        if (reducedMotionEnabled) return
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = 8f
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay((index.coerceIn(0, 8) * 18L))
            .setDuration(200L)
            .setInterpolator(STANDARD_FAST_SPATIAL)
            .start()
    }
}
