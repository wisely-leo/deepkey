package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.SystemTypefaces
import com.copydeep.deepkey.keyboard.appearance.FloatingSurfaceShadows
import kotlin.math.max
import kotlin.math.min

/**
 * Chip above the spacebar that shows the pinyin buffer while the user edits it
 * with the trackpad. The insertion point is painted as an accent bar between
 * letters (`ni'ha|o`) because the editor's marked text only exposes one whole
 * composition and cannot host a cursor of its own.
 *
 * Keeps its own paints: the shared [KeyboardPaints] belong to the key and strip
 * painters, and changing their typeface here would leak into later frames.
 */
internal class ComposingCaretBubblePainter {
    private val shadows = FloatingSurfaceShadows()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = SystemTypefaces.medium
    }
    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fontMetrics = Paint.FontMetrics()
    private val shape = Path()
    private val bubble = RectF()
    private val caret = RectF()

    fun draw(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        anchor: RectF,
        text: String,
        caretIndex: Int,
    ) {
        val pt = metrics.appearance.visualPtPx
        if (pt <= 0f || text.isEmpty()) return
        val padH = 12f * pt
        val padV = 6.5f * pt
        val corner = 11f * pt
        val edge = 5f * pt
        val tailHeight = 6f * pt
        val tailHalf = 7f * pt
        val caretWidth = max(1.6f * pt, 1.6f)
        val maxWidth = max(0f, metrics.contentWidthPx - 2f * edge)
        val maxTextWidth = maxWidth - 2f * padH - caretWidth
        if (maxTextWidth <= 0f) return
        textPaint.textSize = 15f * pt
        var textWidth = textPaint.measureText(text)
        // A long buffer must never push the chip off the keyboard; shrink a
        // little before clipping letters the user is editing.
        while (textWidth > maxTextWidth && textPaint.textSize > 8f * pt) {
            textPaint.textSize *= 0.92f
            textWidth = textPaint.measureText(text)
        }
        textPaint.getFontMetrics(fontMetrics)
        val textHeight = fontMetrics.descent - fontMetrics.ascent
        val width = min(textWidth + 2f * padH + caretWidth, maxWidth)
        val height = textHeight + 2f * padV
        val minCenter = metrics.contentLeftPx + edge + width / 2f
        val maxCenter = metrics.contentLeftPx + metrics.contentWidthPx - edge - width / 2f
        val centerX = if (maxCenter >= minCenter) {
            anchor.centerX().coerceIn(minCenter, maxCenter)
        } else {
            anchor.centerX()
        }
        val bubbleBottom = anchor.top - 4f * pt
        val bubbleTop = max(edge, bubbleBottom - height)
        bubble.set(centerX - width / 2f, bubbleTop, centerX + width / 2f, bubbleBottom)
        val tailX = anchor.centerX().coerceIn(
            bubble.left + tailHalf + corner,
            bubble.right - tailHalf - corner,
        )
        shape.reset()
        shape.addRoundRect(bubble, corner, corner, Path.Direction.CW)
        shape.moveTo(tailX - tailHalf, bubbleBottom - 1f)
        shape.lineTo(tailX, bubbleBottom + tailHeight)
        shape.lineTo(tailX + tailHalf, bubbleBottom - 1f)
        shape.close()

        shadows.ensure(theme, metrics.appearance.elevation)
        shadows.drawCardElevation(canvas, shape)
        fillPaint.color = theme.key
        fillPaint.alpha = 255
        canvas.drawPath(shape, fillPaint)

        val textLeft = bubble.left + padH
        val baseline = bubble.centerY() - (fontMetrics.ascent + fontMetrics.descent) / 2f
        textPaint.color = theme.text
        textPaint.alpha = 255
        // A very long buffer shrinks the font first; clipping guarantees the
        // chip never paints past its rounded edges.
        canvas.save()
        canvas.clipRect(bubble)
        canvas.drawText(text, textLeft, baseline, textPaint)
        val split = caretIndex.coerceIn(0, text.length)
        val caretX = textLeft + textPaint.measureText(text.substring(0, split))
        val caretHeight = textHeight * 0.86f
        caret.set(
            caretX,
            bubble.centerY() - caretHeight / 2f,
            caretX + caretWidth,
            bubble.centerY() + caretHeight / 2f,
        )
        caretPaint.color = theme.accentSelected
        caretPaint.alpha = 255
        canvas.drawRoundRect(caret, caretWidth / 2f, caretWidth / 2f, caretPaint)
        canvas.restore()
    }
}