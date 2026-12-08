package com.copydeep.deepkey.keyboard

import android.graphics.Paint
import android.graphics.Rect
import com.copydeep.deepkey.ime.GraphemeText

/**
 * Optical text placement for key labels and callouts.
 *
 * The system font and the iOS reference (SF Pro) do not share glyph
 * proportions: `@` reads larger, and CJK punctuation ink sits at one side of
 * its full-width advance. Labels are therefore positioned by their ink bounds,
 * and `@` keeps the measured optical correction.
 */
internal object KeyboardText {

    fun sizeRatio(label: String, atSizeRatio: Float): Float =
        if (label == "@") atSizeRatio else 1f

    /** `@` also reads thinner than neighbouring keys at the reduced size. */
    fun useMediumWeight(label: String): Boolean =
        label == "@"

    /**
     * Returns a scaled text size that fits [text] within [maxWidthPx] using
     * [paint]'s current typeface, clamped at `baseSizePx * minScale`. Leaves
     * [paint.textSize] unchanged.
     */
    fun fitTextSize(
        paint: Paint,
        text: String,
        baseSizePx: Float,
        maxWidthPx: Float,
        minScale: Float = 0f,
    ): Float {
        if (maxWidthPx <= 0f || text.isEmpty() || baseSizePx <= 0f) return baseSizePx
        val previous = paint.textSize
        if (previous != baseSizePx) paint.textSize = baseSizePx
        val measured = paint.measureText(text)
        if (previous != baseSizePx) paint.textSize = previous
        if (measured <= maxWidthPx || measured <= 0f) return baseSizePx
        val scale = (maxWidthPx / measured).coerceAtLeast(minScale)
        return baseSizePx * scale
    }

    /** X for Paint.Align.CENTER that puts the label's ink center on [centerX]. */
    fun inkCenteredX(paint: Paint, label: String, centerX: Float, bounds: Rect): Float =
        inkCenteredX(paint, label, centerX, bounds, paint.measureText(label))

    /** Overload reusing a pre-measured advance width to avoid redundant [Paint.measureText]. */
    fun inkCenteredX(
        paint: Paint,
        label: String,
        centerX: Float,
        bounds: Rect,
        measuredWidth: Float,
    ): Float {
        paint.getTextBounds(label, 0, label.length, bounds)
        return centerX + measuredWidth / 2f - bounds.exactCenterX()
    }

    /** Baseline that puts the label's ink box vertically on [centerY]. */
    fun inkCenteredBaseline(
        paint: Paint,
        label: String,
        centerY: Float,
        bounds: Rect,
    ): Float {
        paint.getTextBounds(label, 0, label.length, bounds)
        return centerY - bounds.exactCenterY()
    }

    /**
     * Truncates [text] to [maxWidth] with a trailing ellipsis. `Paint` (not
     * `TextPaint`) is used across the keyboard painters, so this mirrors
     * `TextUtils.ellipsize` without changing the shared paint type.
     */
    fun ellipsize(paint: Paint, text: String, maxWidth: Float): String {
        if (maxWidth <= 0f || text.isEmpty()) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val available = maxWidth - paint.measureText(ellipsis)
        if (available <= 0f) return ellipsis
        var end = paint.breakText(text, true, available, null)
        if (end <= 0) return ellipsis
        // Do not split a grapheme cluster (surrogate pair, ZWJ emoji, flag, etc.).
        end = GraphemeText.floorClusterBoundary(text, end)
        if (end <= 0) return ellipsis
        return text.substring(0, end).trimEnd() + ellipsis
    }
}
