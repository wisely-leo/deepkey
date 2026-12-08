package com.copydeep.deepkey.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator

/**
 * Expand/collapse timing for the Chinese candidate grid.
 *
 * The controller owns only animation progress; the candidate touch controller
 * owns geometry, scroll and panel state. A collapse finishes asynchronously on
 * the main thread when the animator ends, so the caller supplies [onFinished].
 */
class PanelAnimationController(
    private val durationMs: Long,
    private val invalidate: () -> Unit,
) {

    var progress: Float = 1f
        private set

    var closing: Boolean = false
        private set

    private var animator: ValueAnimator? = null

    fun reveal() {
        cancel()
        closing = false
        progress = 0f
        val animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
        }
        animator = animation
        animation.start()
        invalidate()
    }

    fun finishReveal() {
        cancel()
        closing = false
        progress = 1f
        invalidate()
    }

    fun reset() {
        cancel()
        closing = false
        progress = 1f
    }

    fun collapse(fromProgress: Float, onFinished: () -> Unit) {
        cancel()
        closing = true
        val animation = ValueAnimator.ofFloat(fromProgress, 0f).apply {
            duration = durationMs
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator !== animation) return
                    animator = null
                    onFinished()
                }
            })
        }
        animator = animation
        animation.start()
        invalidate()
    }

    fun cancel() {
        val current = animator
        animator = null
        current?.cancel()
    }
}
