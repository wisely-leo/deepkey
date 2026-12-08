package com.copydeep.deepkey.keyboard

import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator

/**
 * Smoothly animates key-cap dimming while the spacebar trackpad is active,
 * mirroring [PanelAnimationController].
 */
internal class TrackpadFadeAnimator(
    private val durationMs: Long,
    private val invalidate: () -> Unit,
) {
    var progress: Float = 0f
        private set

    private var animator: ValueAnimator? = null

    fun animateTo(target: Float) {
        animator?.cancel()
        if (progress == target) {
            animator = null
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = durationMs
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun reset() {
        animator?.cancel()
        animator = null
        progress = 0f
    }
}
