package com.copydeep.deepkey.keyboard.core

import android.os.Handler

/**
 * Coordinates the transient keyboard-name hint displayed on the Space key
 * immediately after an explicit Globe-key keyboard switch:
 *
 * 1. **Hold** ([holdMs]): hint text at `1f`, normal label at `0f` (T9 stays merged).
 * 2. **Fade out** ([fadeOutMs]): hint text fades `1f -> 0f`, normal label stays `0f` (T9 stays merged).
 * 3. **Blank gap** ([gapMs]): both labels at `0f` (blank spacebar; T9 stays merged).
 * 4. **Fade in** ([fadeInMs]): normal label fades `0f -> 1f` while T9 merged cap dissolves `1f -> 0f`.
 *
 * Pure-JVM testable via injected [DelayedTimer] and fade callbacks.
 */
class SpaceHintController(
    private val holdMs: Long,
    private val fadeOutMs: Long,
    private val gapMs: Long,
    private val fadeInMs: Long,
    private val phaseTimer: DelayedTimer,
    private val invalidate: () -> Unit,
    private val runFade: (
        from: Float,
        to: Float,
        durationMs: Long,
        onUpdate: (Float) -> Unit,
        onEnd: () -> Unit,
    ) -> Unit,
    private val cancelFade: () -> Unit,
) {
    internal constructor(
        holdMs: Long,
        fadeOutMs: Long,
        gapMs: Long,
        fadeInMs: Long,
        handler: Handler,
        invalidate: () -> Unit,
        animator: FloatValueAnimator = FloatValueAnimator(
            snapEpsilon = FloatValueAnimator.NORMALIZED_EPSILON,
        ),
    ) : this(
        holdMs = holdMs,
        fadeOutMs = fadeOutMs,
        gapMs = gapMs,
        fadeInMs = fadeInMs,
        phaseTimer = DelayedTimer(handler),
        invalidate = invalidate,
        runFade = { from, to, duration, onUpdate, onEnd ->
            animator.animate(
                from = from,
                to = to,
                durationMs = duration,
                onUpdate = onUpdate,
                onEnd = onEnd,
            )
        },
        cancelFade = animator::cancel,
    )

    var label: String? = null
        private set

    var spanKeyId: String? = null
        private set

    /** Opacity of the keyboard-name hint text in `[0f, 1f]`. */
    var hintTextAlpha: Float = 0f
        private set

    /**
     * Opacity of the underlying normal label(s) (`space` / `空格` / `选定` / `选拼音`)
     * in `[0f, 1f]`; `1f - normalLabelAlpha` drives the T9 merged keycap overlay.
     */
    var normalLabelAlpha: Float = 1f
        private set

    val isActive: Boolean
        get() = label != null

    /** Displays [hintLabel] (optionally visually spanning [mergedSpanKeyId]) and restarts timing. */
    fun show(hintLabel: String?, mergedSpanKeyId: String? = null) {
        val hadActive = isActive
        clearState()
        if (hintLabel.isNullOrEmpty()) {
            if (hadActive) invalidate()
            return
        }
        label = hintLabel
        spanKeyId = mergedSpanKeyId
        hintTextAlpha = 1f
        normalLabelAlpha = 0f
        invalidate()
        if (holdMs > 0L) {
            phaseTimer.schedule(holdMs) { startFadeOut() }
        } else {
            startFadeOut()
        }
    }

    /** Immediately clears any active hint or scheduled timer/fade. Returns true when an active hint was cleared. */
    fun clear(): Boolean {
        val hadActive = isActive
        clearState()
        if (hadActive) invalidate()
        return hadActive
    }

    private fun startFadeOut() {
        if (!isActive) return
        if (fadeOutMs <= 0L) {
            hintTextAlpha = 0f
            invalidate()
            startGap()
            return
        }
        runFade(
            1f,
            0f,
            fadeOutMs,
            { value ->
                hintTextAlpha = value.coerceIn(0f, 1f)
                invalidate()
            },
            {
                if (!isActive) return@runFade
                hintTextAlpha = 0f
                invalidate()
                startGap()
            },
        )
    }

    private fun startGap() {
        if (!isActive) return
        if (gapMs > 0L) {
            phaseTimer.schedule(gapMs) { startFadeIn() }
        } else {
            startFadeIn()
        }
    }

    private fun startFadeIn() {
        if (!isActive) return
        if (fadeInMs <= 0L) {
            clearState()
            invalidate()
            return
        }
        runFade(
            0f,
            1f,
            fadeInMs,
            { value ->
                normalLabelAlpha = value.coerceIn(0f, 1f)
                invalidate()
            },
            {
                clearState()
                invalidate()
            },
        )
    }

    private fun clearState() {
        phaseTimer.cancel()
        cancelFade()
        label = null
        spanKeyId = null
        hintTextAlpha = 0f
        normalLabelAlpha = 1f
    }
}
