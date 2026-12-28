package com.copydeep.deepkey.keyboard.theme

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import com.copydeep.deepkey.keyboard.tuning.TypographyTuning
import kotlin.math.max

/**
 * Shared optical glyph renderer for character keys, tap callouts, and
 * long-press accent bars:
 *  - Draws `|` as a controlled bar instead of the inconsistent system glyph.
 *  - Applies `@` size/weight correction and optional multi-char width fitting.
 *  - Centers ink bounds with at most a single [Paint.getTextBounds] call.
 */
object KeyboardGlyphs {

    enum class VerticalAlignment {
        /** Center vertically using font metrics (shared baseline across glyphs). */
        FONT_METRICS,
        /** Use ink-box vertical centering when optical size scaling applies (`@`); font metrics otherwise. */
        INK_FOR_SCALED,
        /** Always center vertically by ink bounds (tap callout bubble). */
        INK,
    }

    fun isPipe(label: String): Boolean = label == "|"

    fun drawPipe(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        fontSizePx: Float,
        paint: Paint,
        color: Int,
        alpha: Int,
        heightRatio: Float,
        strokeRatio: Float,
    ) {
        val height = fontSizePx * heightRatio
        val stroke = max(1f, fontSizePx * strokeRatio)
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = alpha
        canvas.drawRect(
            centerX - stroke / 2f,
            centerY - height / 2f,
            centerX + stroke / 2f,
            centerY + height / 2f,
            paint,
        )
        paint.alpha = 255
    }

    fun drawOpticalGlyph(
        canvas: Canvas,
        label: String,
        centerX: Float,
        centerY: Float,
        baseFontSizePx: Float,
        color: Int,
        alpha: Int,
        textPaint: Paint,
        barPaint: Paint,
        typefaceRegular: Typeface,
        typefaceMedium: Typeface,
        typography: TypographyTuning,
        bounds: Rect,
        fontMetrics: Paint.FontMetrics,
        verticalAlignment: VerticalAlignment,
        maxMultiCharWidth: Float = 0f,
        sharedBaseline: Float = Float.NaN,
    ) {
        if (label.isEmpty()) return
        if (isPipe(label)) {
            drawPipe(
                canvas = canvas,
                centerX = centerX,
                centerY = centerY,
                fontSizePx = baseFontSizePx,
                paint = barPaint,
                color = color,
                alpha = alpha,
                heightRatio = typography.pipeHeightRatio,
                strokeRatio = typography.pipeStrokeRatio,
            )
            return
        }

        val useMedium = KeyboardText.useMediumWeight(label)
        val sizeRatio = KeyboardText.sizeRatio(label, typography.atSizeRatio)
        var targetSize = baseFontSizePx * sizeRatio

        textPaint.typeface = if (useMedium) typefaceMedium else typefaceRegular
        textPaint.textSize = targetSize
        textPaint.color = color
        textPaint.alpha = alpha

        var measuredWidth = textPaint.measureText(label)
        if (maxMultiCharWidth > 0f && measuredWidth > maxMultiCharWidth && measuredWidth > 0f) {
            targetSize *= (maxMultiCharWidth / measuredWidth)
            textPaint.textSize = targetSize
            measuredWidth = textPaint.measureText(label)
        }

        textPaint.getTextBounds(label, 0, label.length, bounds)
        val x = KeyboardText.inkCenteredXFromBounds(
            bounds = bounds,
            centerX = centerX,
            measuredWidth = measuredWidth,
        )
        val centerVerticalByInk = verticalAlignment == VerticalAlignment.INK ||
            (verticalAlignment == VerticalAlignment.INK_FOR_SCALED && sizeRatio != 1f)
        val baseline = when {
            centerVerticalByInk -> KeyboardText.inkCenteredBaselineFromBounds(bounds, centerY)
            !sharedBaseline.isNaN() && targetSize == baseFontSizePx && !useMedium -> sharedBaseline
            else -> {
                textPaint.getFontMetrics(fontMetrics)
                centerY - (fontMetrics.ascent + fontMetrics.descent) / 2f
            }
        }
        canvas.drawText(label, x, baseline, textPaint)

        if (textPaint.textSize != baseFontSizePx) textPaint.textSize = baseFontSizePx
        if (useMedium) textPaint.typeface = typefaceRegular
        if (alpha != 255) textPaint.alpha = 255
    }
}
