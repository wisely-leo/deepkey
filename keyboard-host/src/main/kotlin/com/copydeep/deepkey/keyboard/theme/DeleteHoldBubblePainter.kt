package com.copydeep.deepkey.keyboard.theme

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.theme.FloatingSurfaceShadows
import com.copydeep.deepkey.keyboard.gesture.DeleteHoldController
import kotlin.math.max
import kotlin.math.min

/**
 * Bubble raised by a held delete key. Two rows promise what the slide will do:
 * "clear text" above and "restore deleted" below. The row the finger has
 * reached is filled with the accent colour, so the release is predictable.
 *
 * Keeps its own paints: the shared [KeyboardPaints] belong to the key and strip
 * painters, and changing their typeface here would leak into later frames.
 */
internal class DeleteHoldBubblePainter {

    private val shadows = FloatingSurfaceShadows()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = SystemTypefaces.medium
    }
    private val textBounds = Rect()
    private val fontMetrics = Paint.FontMetrics()
    private val shape = Path()
    private val pillPath = Path()
    private val bubble = RectF()
    private val row = RectF()

    fun draw(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        anchor: RectF,
        action: DeleteHoldController.Action,
    ) {
        val pt = metrics.appearance.visualPtPx
        if (pt <= 0f) return
        val fontSize = 13.5f * pt
        val rowHeight = 23f * pt
        val gap = 2f * pt
        val padH = 13f * pt
        val padV = 7f * pt
        val tailHeight = 7f * pt
        val tailHalf = 8.5f * pt
        val corner = 12f * pt
        val edge = 5f * pt

        textPaint.textSize = fontSize
        val textWidth = max(
            textPaint.measureText(CLEAR_LABEL),
            textPaint.measureText(UNDO_LABEL),
        )
        val maxWidth = max(0f, metrics.contentWidthPx - 2f * edge)
        val width = min(textWidth + 2f * padH, maxWidth)
        if (width <= 0f) return
        val height = 2f * rowHeight + gap + 2f * padV
        drawBubbleSurface(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            anchor = anchor,
            width = width,
            height = height,
            pt = pt,
            corner = corner,
            tailHalf = tailHalf,
            tailHeight = tailHeight,
        )

        val left = bubble.left + padH * 0.45f
        val right = bubble.right - padH * 0.45f
        row.set(left, bubble.top + padV, right, bubble.top + padV + rowHeight)
        drawRow(canvas, theme, row, CLEAR_LABEL, action == DeleteHoldController.Action.CLEAR_ALL)
        row.set(
            left,
            bubble.top + padV + rowHeight + gap,
            right,
            bubble.top + padV + 2f * rowHeight + gap,
        )
        drawRow(canvas, theme, row, UNDO_LABEL, action == DeleteHoldController.Action.UNDO_DELETE)
        textPaint.alpha = 255
    }

    /**
     * The same bubble with a single centred row. The Shift hold hint uses
     * this so both long-press hints share one look.
     */
    fun drawHint(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        anchor: RectF,
        label: String,
    ) {
        val pt = metrics.appearance.visualPtPx
        if (pt <= 0f) return
        val fontSize = 13.5f * pt
        val rowHeight = 23f * pt
        val padH = 13f * pt
        val padV = 7f * pt
        val tailHeight = 7f * pt
        val tailHalf = 8.5f * pt
        val corner = 12f * pt
        val edge = 5f * pt

        textPaint.textSize = fontSize
        val maxWidth = max(0f, metrics.contentWidthPx - 2f * edge)
        val width = min(textPaint.measureText(label) + 2f * padH, maxWidth)
        if (width <= 0f) return
        val height = rowHeight + 2f * padV
        drawBubbleSurface(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            anchor = anchor,
            width = width,
            height = height,
            pt = pt,
            corner = corner,
            tailHalf = tailHalf,
            tailHeight = tailHeight,
        )
        row.set(
            bubble.left + padH * 0.45f,
            bubble.top + padV,
            bubble.right - padH * 0.45f,
            bubble.top + padV + rowHeight,
        )
        textPaint.color = theme.text
        textPaint.alpha = 255
        textPaint.getFontMetrics(fontMetrics)
        val baseline = row.centerY() - (fontMetrics.ascent + fontMetrics.descent) / 2f
        val x = KeyboardText.inkCenteredX(textPaint, label, row.centerX(), textBounds)
        canvas.drawText(label, x, baseline, textPaint)
    }

    /** Places the bubble above [anchor], then paints its shadow and fill. */
    private fun drawBubbleSurface(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        anchor: RectF,
        width: Float,
        height: Float,
        pt: Float,
        corner: Float,
        tailHalf: Float,
        tailHeight: Float,
    ) {
        val edge = 5f * pt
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
    }

    private fun drawRow(
        canvas: Canvas,
        theme: KeyboardTheme,
        rect: RectF,
        label: String,
        selected: Boolean,
    ) {
        if (selected) {
            pillPath.reset()
            val radius = rect.height() / 2f
            pillPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            fillPaint.color = theme.accentSelected
            fillPaint.alpha = 255
            canvas.drawPath(pillPath, fillPaint)
        }
        textPaint.color = if (selected) theme.onAccent else theme.text
        textPaint.alpha = if (selected) 255 else 0xC0
        textPaint.getFontMetrics(fontMetrics)
        val baseline = rect.centerY() - (fontMetrics.ascent + fontMetrics.descent) / 2f
        val x = KeyboardText.inkCenteredX(textPaint, label, rect.centerX(), textBounds)
        canvas.drawText(label, x, baseline, textPaint)
    }

    private companion object {
        const val CLEAR_LABEL = "\u2191 \u6e05\u7a7a\u6587\u672c"
        const val UNDO_LABEL = "\u2193 \u64a4\u56de\u5220\u9664"
    }
}
