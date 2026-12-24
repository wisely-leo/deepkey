package com.copydeep.deepkey.keyboard.core

/**
 * Motion policy for the preview cursor's release glide: how long the bar takes
 * to dock onto the caret slot it lands on, and the alpha fade that hides it at
 * the end of the glide. Kept pure so the feel stays testable without a
 * rendered view.
 *
 * The glide itself runs through [FloatValueAnimator] with an emphasized
 * decelerate curve (cubic-bezier(0.05, 0.7, 0.1, 1)): most of the travel
 * happens right after the finger lifts, then the bar eases into the slot
 * without any overshoot, so the hand-off to the editor's own caret reads as a
 * single soft settle.
 */
object PreviewCursorSettle {
    /** Fully opaque paint alpha. */
    const val FULL_ALPHA = 255

    /** Shortest glide, for a drop that lands right where the bar already is. */
    const val MIN_DURATION_MS = 140L

    /** Extra duration a long glide earns on top of [MIN_DURATION_MS]. */
    const val EXTRA_DURATION_MS = 110f

    /** Glide distance (dp) that earns the full extra duration. */
    const val FULL_DISTANCE_DP = 180f

    /** Eased progress after which the cursor fades out while docking. */
    const val FADE_START = 0.7f

    /** Glide duration in milliseconds for a move covering [distancePx] at [density]. */
    fun durationMs(distancePx: Float, density: Float): Long {
        if (!distancePx.isFinite() || distancePx <= 0f) return MIN_DURATION_MS
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val reach = (distancePx / safeDensity / FULL_DISTANCE_DP).coerceIn(0f, 1f)
        return MIN_DURATION_MS + (EXTRA_DURATION_MS * reach).toLong()
    }

    /** Paint alpha (0..[FULL_ALPHA]) for an eased progress in 0..1. */
    fun alpha(progress: Float): Int {
        if (progress <= FADE_START) return FULL_ALPHA
        val fade = ((progress - FADE_START) / (1f - FADE_START)).coerceIn(0f, 1f)
        return (FULL_ALPHA * (1f - fade)).toInt().coerceIn(0, FULL_ALPHA)
    }

    /** Straight component-wise interpolation of the bar's slot during the glide. */
    fun mix(from: Float, to: Float, progress: Float): Float = from + (to - from) * progress
}
