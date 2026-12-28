package com.copydeep.deepkey.keyboard.theme

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
/**
 * Optical text placement for key labels and callouts.
 *
 * The system font and the iOS reference (SF Pro) do not share glyph
 * proportions: `@` reads larger, and CJK punctuation ink sits at one side of
 * its full-width advance. Labels are therefore positioned by their ink bounds,
 * and `@` keeps the measured optical correction.
 */
object KeyboardText {

    /** Default minimum shrink ratio shared by key faces, menus, and T9 popups. */
    const val DEFAULT_MIN_FIT_SCALE = 0.65f

    /**
     * Draws [text] centered at ([centerX], [centerY]) using [paint], shrinking
     * from [baseSizePx] down to `baseSizePx * minScale` when wider than
     * [maxWidthPx] and optically centering X via [inkCenteredX]. Restores
     * `paint.textSize` before returning.
     */
    fun drawFittedCentered(
        canvas: Canvas,
        paint: Paint,
        text: String,
        centerX: Float,
        centerY: Float,
        baseSizePx: Float,
        maxWidthPx: Float,
        bounds: Rect,
        fontMetrics: Paint.FontMetrics,
        minScale: Float = DEFAULT_MIN_FIT_SCALE,
    ) {
        if (text.isEmpty() || baseSizePx <= 0f) return
        val previousSize = paint.textSize
        val fittedSize = if (maxWidthPx > 0f) {
            fitTextSize(paint, text, baseSizePx, maxWidthPx, minScale)
        } else {
            baseSizePx
        }
        paint.textSize = fittedSize
        paint.getFontMetrics(fontMetrics)
        val baseline = centerY - (fontMetrics.ascent + fontMetrics.descent) * 0.5f
        val x = inkCenteredX(paint, text, centerX, bounds)
        canvas.drawText(text, x, baseline, paint)
        if (paint.textSize != previousSize) {
            paint.textSize = previousSize
        }
    }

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
        return inkCenteredXFromBounds(bounds, centerX, measuredWidth)
    }

    /** X for Paint.Align.CENTER from pre-populated ink [bounds] and advance [measuredWidth]. */
    fun inkCenteredXFromBounds(
        bounds: Rect,
        centerX: Float,
        measuredWidth: Float,
    ): Float = centerX + measuredWidth / 2f - bounds.exactCenterX()

    /** Baseline from pre-populated ink [bounds] so callers avoid a second [Paint.getTextBounds]. */
    fun inkCenteredBaselineFromBounds(bounds: Rect, centerY: Float): Float =
        centerY - bounds.exactCenterY()

    /**
     * Computes `Paint.Align.CENTER` draw-X coordinates for [count] glyphs so
     * their visual ink boxes sit separated by a uniform [gapPx] and centered as
     * a group around [centerX]. Eliminates uneven gaps caused by wide CJK side
     * bearings (such as `。` U+3002 inside `,。?!`). Writes directly into [outDrawX].
     */
    fun layoutUniformInkDrawX(
        count: Int,
        inkLefts: FloatArray,
        inkWidths: FloatArray,
        advances: FloatArray,
        gapPx: Float,
        centerX: Float,
        outDrawX: FloatArray,
    ): Float {
        if (count <= 0) return 0f
        var totalWidth = 0f
        for (i in 0 until count) {
            totalWidth += inkWidths[i]
            if (i > 0) totalWidth += gapPx
        }
        var cursorX = centerX - totalWidth * 0.5f
        for (i in 0 until count) {
            outDrawX[i] = cursorX - inkLefts[i] + advances[i] * 0.5f
            cursorX += inkWidths[i] + gapPx
        }
        return totalWidth
    }

    /**
     * Truncates [text] to [maxWidth] with a trailing ellipsis. `Paint` (not
     * `TextPaint`) is used across the keyboard painters, so this mirrors
     * `TextUtils.ellipsize` without changing the shared paint type.
     */
    fun ellipsize(paint: Paint, text: String, maxWidth: Float): String {
        if (maxWidth <= 0f || text.isEmpty()) return ""
        return ellipsizeText(
            text = text,
            maxWidth = maxWidth,
            measuredWidth = paint.measureText(text),
            trimEnd = true,
            measure = paint::measureText,
            breakText = { value, width -> paint.breakText(value, true, width, null) },
        )
    }
}
