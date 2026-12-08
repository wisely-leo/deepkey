package com.copydeep.deepkey.keyboard.tuning

import kotlin.math.min

/**
 * Interaction tuning for the keyboard. These are code-level parameters, not
 * user settings: one object is passed down from the view/service so a test or
 * a future device profile can override timing and feedback behaviour without
 * hunting for literals in the UI code.
 */
data class KeyboardTuning(
    val gestures: GestureTuning = GestureTuning(),
    val animation: AnimationTuning = AnimationTuning(),
    val deleteRepeat: DeleteRepeatTuning = DeleteRepeatTuning(),
    val typography: TypographyTuning = TypographyTuning(),
    val input: InputTuning = InputTuning(),
) {
    companion object {
        val Default = KeyboardTuning()
    }
}

/** Direction along which dragging off a 1D long-press popup menu cancels it. */
enum class DragCancelDirection {
    DOWN,
    RIGHT,
}

/**
 * Unified off-axis drag-to-cancel rule for 1D long-press popups:
 *  - Horizontal accent bar -> drag [DragCancelDirection.DOWN].
 *  - Vertical globe menu -> drag [DragCancelDirection.RIGHT].
 *
 * Thresholds live in iOS 18 reference points and resolve against
 * `metrics.appearance.visualPtPx` so physical cancel distance stays immune to
 * system Display Size (DPI) changes. An optional [maxContentWidthRatio] caps
 * horizontal travel in narrow split-screen windows where vertical key height
 * hits its floor.
 */
data class PopupDragCancelSpec(
    val direction: DragCancelDirection,
    val portraitPt: Float,
    val landscapePt: Float,
    val maxContentWidthRatio: Float? = null,
) {
    fun resolvePx(
        visualPtPx: Float,
        contentWidthPx: Float,
        landscape: Boolean,
    ): Float {
        val safePtPx = if (visualPtPx.isFinite() && visualPtPx > 0f) visualPtPx else 0f
        val distancePt = if (landscape) landscapePt else portraitPt
        val safeDistancePt = if (distancePt.isFinite() && distancePt > 0f) distancePt else 0f
        val rawPx = safePtPx * safeDistancePt
        val ratio = maxContentWidthRatio ?: return rawPx
        val safeContentW = if (contentWidthPx.isFinite() && contentWidthPx > 0f) contentWidthPx else 0f
        val safeRatio = if (ratio.isFinite() && ratio > 0f) ratio else 0f
        return min(rawPx, safeContentW * safeRatio)
    }

    fun isTriggered(
        originX: Float,
        originY: Float,
        x: Float,
        y: Float,
        thresholdPx: Float,
    ): Boolean {
        if (!thresholdPx.isFinite() || thresholdPx <= 0f) return false
        val delta = when (direction) {
            DragCancelDirection.DOWN -> y - originY
            DragCancelDirection.RIGHT -> x - originX
        }
        return delta >= thresholdPx
    }
}

/** Long-press, slide and trackpad policy values. */
data class GestureTuning(
    /** Common movement slop in iOS reference pt (DPI-immune via visualPtPx). */
    val moveSlopPt: Float = 9.5f,
    /**
     * Off-axis downward cancel rule for an open long-press accent bar.
     * Portrait 68pt (~1.21 rows / ~56.2dp on the 1272px reference phone),
     * landscape 44pt (~1.10 rows / ~37.7dp).
     */
    val accentCancel: PopupDragCancelSpec = PopupDragCancelSpec(
        direction = DragCancelDirection.DOWN,
        portraitPt = 68f,
        landscapePt = 44f,
    ),
    /**
     * Off-axis rightward cancel rule for an open globe long-press menu.
     * Portrait 145pt (~119.8dp on the 1272px reference phone, ~60pt past the
     * menu's right edge), landscape 150pt (~128.6dp, ~73pt past the menu's
     * right edge); capped at 55% of content width for ultra-narrow split-screen.
     */
    val languageMenuCancel: PopupDragCancelSpec = PopupDragCancelSpec(
        direction = DragCancelDirection.RIGHT,
        portraitPt = 145f,
        landscapePt = 150f,
        maxContentWidthRatio = 0.55f,
    ),
    /** Double-tapping Shift within this window locks Caps Lock. */
    val shiftDoubleTapMs: Long = 320L,
    /** Long-press delay for accents, globe menu, clipboard menu, and space trackpad. */
    val longPressMs: Long = 400L,
    /** Built-in cursor step in iOS reference pt used by the portrait space trackpad. */
    val portraitTrackpadStepPt: Float = 8.4f,
    /** Built-in cursor step in iOS reference pt used by the landscape space trackpad. */
    val landscapeTrackpadStepPt: Float = 9.3f,
    /**
     * Emoji press haptic delay. It lets a quick swipe cancel the haptic before
     * it fires, so the gesture does not feel like a tap.
     */
    val emojiPressFeedbackDelayMs: Long = 100L,
    /** Resistance factor when overscrolling past the start or end of the emoji strip. */
    val emojiOverscrollResistance: Float = 0.35f,
)

/** Visual transition durations. */
data class AnimationTuning(
    /** Expand/collapse animation for the Chinese candidate grid. */
    val chinesePanelRevealMs: Long = 200L,
    /** Content fade when the space trackpad activates. */
    val trackpadFadeMs: Long = 140L,
    /** Frame cadence used when a standalone view has no animation callback. */
    val flingFrameMs: Long = 16L,
    /** Emoji overscroll bounce-back animation duration. */
    val emojiPageSettleMs: Long = 200L,
    /**
     * Minimum visible duration for a tap key callout bubble (matching iOS ~0.1s)
     * so rapid taps still produce a complete, crisp visual pop.
     */
    val calloutMinDisplayMs: Long = 90L,
    /**
     * Minimum dwell time a key callout holds before handing over to a second
     * nearly-simultaneous key press (matching iOS 50-80ms rollover flash).
     */
    val calloutHandoverMinMs: Long = 60L,
    /**
     * Minimum pressed-highlight duration for right-edge action keys (Delete,
     * Return) so edge-buffered or ultra-fast taps never drop a frame.
     */
    val keyPressMinHighlightMs: Long = 60L,
)

/**
 * Press-and-hold delete, matching iOS: the first character is deleted the
 * moment the key goes down, repeats start after [startDelayMs], and the rate
 * has two independently tunable phases.
 */
data class DeleteRepeatTuning(
    val startDelayMs: Long = 500L,
    /** Interval while deleting characters 1..[slowTicks] (press included). */
    val slowIntervalMs: Long = 61L,
    /** Interval once more than [slowTicks] characters have been deleted. */
    val fastIntervalMs: Long = 27L,
    /** Total deletions (including the one on press) in the slow phase. */
    val slowTicks: Int = 19,
)

/** Font-specific optical corrections. */
data class TypographyTuning(
    /** `@` ink reads larger than the iOS reference at the same point size. */
    val atSizeRatio: Float = 0.86f,
    /** The `|` glyph is drawn as a controlled bar instead of the font glyph. */
    val pipeHeightRatio: Float = 0.86f,
    val pipeStrokeRatio: Float = 0.075f,
    /** Scale applied to the kaomoji key face (`^_^`) relative to specialFontSizePx. */
    val kaomojiSizeRatio: Float = 0.85f,
)

/** Service-level input context sizes and lifecycle timing. */
data class InputTuning(
    /** Keeps finish/reset suspended through the rotation restart sequence. */
    val configurationSettleMs: Long = 1000L,
    val beforeContextChars: Int = 128,
    val afterContextChars: Int = 32,
    val autoCapsContextChars: Int = 64,
)
