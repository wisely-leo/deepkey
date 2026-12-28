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

/** Spatial reference unit for popup drag-away cancel thresholds. */
enum class CancelAnchorUnit {
    KEY_WIDTH,
    KEY_HEIGHT,
    VISUAL_PT,
}

/** One directional overflow threshold expressed in [unit]. */
data class CancelThreshold(
    val value: Float,
    val unit: CancelAnchorUnit,
) {
    fun resolvePx(
        keyWidthPx: Float,
        keyHeightPx: Float,
        visualPtPx: Float,
    ): Float {
        val safeValue = if (value.isFinite() && value > 0f) value else 0f
        val unitPx = when (unit) {
            CancelAnchorUnit.KEY_WIDTH -> keyWidthPx
            CancelAnchorUnit.KEY_HEIGHT -> keyHeightPx
            CancelAnchorUnit.VISUAL_PT -> visualPtPx
        }
        val safeUnit = if (unitPx.isFinite() && unitPx > 0f) unitPx else 0f
        return safeValue * safeUnit
    }
}

/** Resolved pixel overflow limits past the active interaction boundary in each direction. */
data class ResolvedCancelThresholds(
    val leftPx: Float? = null,
    val rightPx: Float? = null,
    val upPx: Float? = null,
    val downPx: Float? = null,
) {
    val hasAny: Boolean
        get() = (leftPx != null && leftPx > 0f) ||
            (rightPx != null && rightPx > 0f) ||
            (upPx != null && upPx > 0f) ||
            (downPx != null && downPx > 0f)

    /**
     * Normalized squared elliptical overflow outside the active boundary
     * (`>= 1f` crosses the cancel envelope). Uses a smooth ellipse when both
     * horizontal and vertical axes are configured so diagonal drag-away feels natural.
     */
    fun normalizedOverflowSquared(
        overflowLeft: Float = 0f,
        overflowRight: Float = 0f,
        overflowUp: Float = 0f,
        overflowDown: Float = 0f,
    ): Float {
        val nx = maxOf(
            normalizedRatio(overflowLeft, leftPx),
            normalizedRatio(overflowRight, rightPx),
        )
        val ny = maxOf(
            normalizedRatio(overflowUp, upPx),
            normalizedRatio(overflowDown, downPx),
        )
        return nx * nx + ny * ny
    }

    fun isExceeded(
        overflowLeft: Float = 0f,
        overflowRight: Float = 0f,
        overflowUp: Float = 0f,
        overflowDown: Float = 0f,
    ): Boolean = normalizedOverflowSquared(overflowLeft, overflowRight, overflowUp, overflowDown) >= 1f

    private fun normalizedRatio(overflow: Float, limit: Float?): Float {
        if (limit == null || !limit.isFinite() || limit <= 0f) return 0f
        if (!overflow.isFinite() || overflow <= 0f) return 0f
        return overflow / limit
    }
}

/**
 * Per-orientation directional overflow thresholds past a popup's active
 * interaction boundary; null directions never trigger cancel.
 *
 * An optional [maxContentWidthRatio] caps horizontal thresholds in ultra-narrow
 * split-screen windows.
 */
data class DirectionalCancelThresholds(
    val left: CancelThreshold? = null,
    val right: CancelThreshold? = null,
    val up: CancelThreshold? = null,
    val down: CancelThreshold? = null,
    val maxContentWidthRatio: Float? = null,
) {
    fun resolve(
        keyWidthPx: Float,
        keyHeightPx: Float,
        visualPtPx: Float,
        contentWidthPx: Float,
    ): ResolvedCancelThresholds {
        val horizontalCap = maxContentWidthRatio?.takeIf { it.isFinite() && it > 0f }?.let { ratio ->
            val safeW = if (contentWidthPx.isFinite() && contentWidthPx > 0f) contentWidthPx else 0f
            safeW * ratio
        }
        fun resolveAxis(threshold: CancelThreshold?, cap: Float? = null): Float? {
            if (threshold == null) return null
            val raw = threshold.resolvePx(keyWidthPx, keyHeightPx, visualPtPx)
            return if (cap != null) min(raw, cap) else raw
        }
        return ResolvedCancelThresholds(
            leftPx = resolveAxis(left, horizontalCap),
            rightPx = resolveAxis(right, horizontalCap),
            upPx = resolveAxis(up),
            downPx = resolveAxis(down),
        )
    }
}

/** Unified portrait / landscape drag-away cancel spec shared by all long-press popups. */
data class OrientationCancelSpec(
    val portrait: DirectionalCancelThresholds,
    val landscape: DirectionalCancelThresholds,
) {
    fun forOrientation(landscape: Boolean): DirectionalCancelThresholds =
        if (landscape) this.landscape else this.portrait

    fun resolve(
        landscape: Boolean,
        keyWidthPx: Float,
        keyHeightPx: Float,
        visualPtPx: Float,
        contentWidthPx: Float,
    ): ResolvedCancelThresholds = forOrientation(landscape).resolve(
        keyWidthPx = keyWidthPx,
        keyHeightPx = keyHeightPx,
        visualPtPx = visualPtPx,
        contentWidthPx = contentWidthPx,
    )
}

/** Long-press, slide and trackpad policy values. */
data class GestureTuning(
    /** Common movement slop in iOS reference pt (DPI-immune via visualPtPx). */
    val moveSlopPt: Float = 9.5f,
    /**
     * Downward overflow past the anchor key's bottom edge (`key.bottom`) to
     * cancel an open long-press accent bar.
     * Portrait `1.12 × keyHeight` (`50.4pt`, ~`72.9pt` from center, leaving
     * `5.6pt` margin inside the `56pt` row pitch below Row 2 even at `0pt`
     * bottom spacing); landscape `0.95 × keyHeight` (`31.0pt` / `26.6dp`,
     * ~`47.4pt` from center, leaving `9.0pt` margin inside the `40pt` row
     * pitch below Row 2 even at `0pt` bottom spacing).
     */
    val accentCancel: OrientationCancelSpec = OrientationCancelSpec(
        portrait = DirectionalCancelThresholds(
            down = CancelThreshold(1.12f, CancelAnchorUnit.KEY_HEIGHT),
        ),
        landscape = DirectionalCancelThresholds(
            down = CancelThreshold(0.95f, CancelAnchorUnit.KEY_HEIGHT),
        ),
    ),
    /**
     * Rightward overflow past the globe menu card's right edge (`menu.right`)
     * to cancel an open globe long-press menu. Keeps identical feel across
     * QWERTY and T9 globe key widths, capped at 25% of content width in
     * ultra-narrow split-screen windows.
     */
    val languageMenuCancel: OrientationCancelSpec = OrientationCancelSpec(
        portrait = DirectionalCancelThresholds(
            right = CancelThreshold(50f, CancelAnchorUnit.VISUAL_PT),
            maxContentWidthRatio = 0.25f,
        ),
        landscape = DirectionalCancelThresholds(
            right = CancelThreshold(70f, CancelAnchorUnit.VISUAL_PT),
            maxContentWidthRatio = 0.25f,
        ),
    ),
    /**
     * 4-way elliptical overflow past the nearest valid cell of an open T9
     * cross / inverted-T long-press popup: horizontal anchored to key width,
     * vertical anchored to key height (independently tunable per orientation
     * and direction; releasing in NONE cancels input cleanly).
     */
    val t9CrossPopupCancel: OrientationCancelSpec = OrientationCancelSpec(
        portrait = DirectionalCancelThresholds(
            left = CancelThreshold(0.45f, CancelAnchorUnit.KEY_WIDTH),
            right = CancelThreshold(0.45f, CancelAnchorUnit.KEY_WIDTH),
            up = CancelThreshold(0.65f, CancelAnchorUnit.KEY_HEIGHT),
            down = CancelThreshold(0.65f, CancelAnchorUnit.KEY_HEIGHT),
        ),
        landscape = DirectionalCancelThresholds(
            left = CancelThreshold(0.45f, CancelAnchorUnit.KEY_WIDTH),
            right = CancelThreshold(0.45f, CancelAnchorUnit.KEY_WIDTH),
            up = CancelThreshold(0.80f, CancelAnchorUnit.KEY_HEIGHT),
            down = CancelThreshold(0.80f, CancelAnchorUnit.KEY_HEIGHT),
        ),
    ),
    /** Double-tapping Shift within this window locks Caps Lock. */
    val shiftDoubleTapMs: Long = 320L,
    /** Long-press delay for accents, globe menu, clipboard menu, and space trackpad. */
    val longPressMs: Long = 400L,
    /** Auto-confirm timeout for T9 punctuation tap cycling (`,。?!` and `.,:`). */
    val t9PunctCycleTimeoutMs: Long = 850L,
    /** Built-in cursor step in iOS reference pt used by the portrait space trackpad. */
    val portraitTrackpadStepPt: Float = 7.8f,
    /** Built-in cursor step in iOS reference pt used by the landscape space trackpad. */
    val landscapeTrackpadStepPt: Float = 8.6f,
    /**
     * Full-page (emoji tile / clipboard card) press haptic delay. It lets a
     * quick swipe cancel the haptic before it fires, so the gesture does not
     * feel like a tap.
     */
    val fullPagePressFeedbackDelayMs: Long = 100L,
    /** Resistance factor when overscrolling past the outer edges of the clipboard pager. */
    val clipboardOverscrollResistance: Float = 0.35f,
    /** Horizontal travel fraction past which releasing a clipboard page drag snaps to the next tab. */
    val clipboardPageSnapThreshold: Float = 0.35f,
    /** Initial rubber-band slope (iOS UIScrollView standard) for continuous scroll bounce. */
    val scrollOverscrollResistance: Float = 0.55f,
    /** Asymptotic drag rubber-band limit as a fraction of the scrollable viewport span. */
    val scrollDragOverscrollFraction: Float = 0.25f,
    /** Native OverScroller edge overshoot limit as a fraction of the scrollable viewport span. */
    val scrollFlingOverscrollFraction: Float = 0.14f,
)

/** Visual transition durations. */
data class AnimationTuning(
    /** Expand/collapse animation for the Chinese candidate grid. */
    val chinesePanelRevealMs: Long = 200L,
    /** Crossfade duration for non-tapped English QuickType slots after picking a suggestion. */
    val quickTypeFadeMs: Long = 180L,
    /** Crossfade duration for English QuickType updates driven by typing, spacing, or deleting. */
    val quickTypeTypingFadeMs: Long = 120L,
    /** Content fade when the space trackpad activates. */
    val trackpadFadeMs: Long = 140L,
    /** Frame cadence used when a standalone view has no animation callback. */
    val flingFrameMs: Long = 16L,
    /** Clipboard two-page swipe snap/bounce animation duration. */
    val clipboardPageSettleMs: Long = 200L,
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
    /** Floating capsule toast fade-in, replacement fade, visible hold, and fade-out durations. */
    val toastFadeInMs: Long = 140L,
    val toastReplaceFadeMs: Long = 80L,
    val toastHoldMs: Long = 1450L,
    val toastFadeOutMs: Long = 220L,
    /** Floating quick-paste clipboard capsule fade-in and fade-out durations. */
    val clipboardCapsuleFadeInMs: Long = 140L,
    val clipboardCapsuleFadeOutMs: Long = 110L,
    /**
     * Spacebar keyboard-name switch hint phases: hold (`750ms`) + fade-out (`200ms`),
     * blank pause (`50ms`), then normal label fade-in + T9 cap split (`200ms`).
     */
    val spaceHintHoldMs: Long = 750L,
    val spaceHintFadeOutMs: Long = 200L,
    val spaceHintGapMs: Long = 50L,
    val spaceHintFadeInMs: Long = 200L,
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
    /**
     * Scale applied to the transient Space-key keyboard-name switch hint
     * (`English (US)` / `简体拼音`) relative to function-key font size
     * (measured on iOS 18.7.8: `15pt` hint vs `16pt` function labels).
     */
    val spaceHintSizeRatio: Float = 15f / 16f,
    /**
     * Uniform ink-to-ink horizontal gap (as a fraction of font size) between
     * glyphs on multi-punctuation cycle keys (e.g. T9 `,。?!` / `.,:`),
     * matching iOS 18's even spacing despite full-width CJK `。` side bearings.
     */
    val t9PunctInkGapRatio: Float = 0.22f,
)

/** Service-level input context sizes and lifecycle timing. */
data class InputTuning(
    /** Keeps finish/reset suspended through the rotation restart sequence. */
    val configurationSettleMs: Long = 1000L,
    val beforeContextChars: Int = 128,
    val autoCapsContextChars: Int = 64,
)
