package com.copydeep.deepkey.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/**
 * Reusable single-slot float settle/bounce animator with identity-guarded
 * callbacks, shared by full-page pickers ([EmojiPageController] overscroll
 * bounce and [ClipboardPageController] page snap).
 */
internal class FloatSettleAnimator {

    private var animator: ValueAnimator? = null

    val isRunning: Boolean get() = animator?.isRunning == true

    fun cancel() {
        val current = animator ?: return
        animator = null
        current.cancel()
    }

    fun animate(
        from: Float,
        to: Float,
        durationMs: Long,
        onUpdate: (Float) -> Unit,
        onEnd: () -> Unit,
    ) {
        cancel()
        if (durationMs <= 0L || abs(from - to) < 0.5f) {
            onUpdate(to)
            onEnd()
            return
        }
        animator = ValueAnimator.ofFloat(from, to).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                if (animator !== it) return@addUpdateListener
                onUpdate(it.animatedValue as Float)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator !== animation) return
                    animator = null
                    onEnd()
                }
            })
            start()
        }
    }
}
