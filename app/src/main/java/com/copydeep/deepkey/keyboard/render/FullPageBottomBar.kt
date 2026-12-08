package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Paint
import com.copydeep.deepkey.keyboard.EmojiPageMetrics
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.appearance.KeyIcons

/**
 * Shared chrome renderer for full-page pickers (Emoji and Clipboard):
 *  - Left return-back vector arrow with pressed feedback.
 *  - Circular selected-tab backdrop in the bottom bar.
 *  - Centered labels for empty-state captions and inline confirmation actions.
 */
internal object FullPageBottomBar {

    const val PRESSED_ALPHA = KeyIcons.PRESSED_ALPHA

    fun drawReturnIcon(
        canvas: Canvas,
        paints: KeyboardPaints,
        metrics: EmojiPageMetrics,
        theme: KeyboardTheme,
        pressed: Boolean = false,
    ) {
        KeyIcons.drawReturnBack(
            canvas = canvas,
            centerX = metrics.returnCenterXPx,
            centerY = metrics.controlCenterYPx,
            widthPx = metrics.returnIconWidthPx,
            heightPx = metrics.returnIconHeightPx,
            strokePx = metrics.returnIconStrokePx,
            pressed = pressed,
            color = theme.emojiIcon,
            alpha = 255,
            path = paints.iconPath,
            arcRect = paints.iconRect,
            paint = paints.icon,
        )
    }

    fun drawTabSelectionCircle(
        canvas: Canvas,
        paints: KeyboardPaints,
        metrics: EmojiPageMetrics,
        theme: KeyboardTheme,
        centerX: Float,
    ) {
        paints.fill.color = theme.fullPageTabSelected
        paints.fill.style = Paint.Style.FILL
        canvas.drawCircle(centerX, metrics.controlCenterYPx, metrics.categorySelectedRadiusPx, paints.fill)
    }

    fun drawControlLabel(
        canvas: Canvas,
        paints: KeyboardPaints,
        label: String,
        centerX: Float,
        centerY: Float,
        textSizePx: Float,
        color: Int,
        pressed: Boolean = false,
    ) {
        paints.text.typeface = paints.typefaceFunction
        paints.text.textSize = textSizePx
        paints.text.textAlign = Paint.Align.CENTER
        paints.text.color = color
        paints.text.alpha = if (pressed) PRESSED_ALPHA else 255
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = centerY - (fm.ascent + fm.descent) / 2f
        val x = KeyboardText.inkCenteredX(paints.text, label, centerX, paints.textBounds)
        canvas.drawText(label, x, baseline, paints.text)
        paints.text.alpha = 255
    }

    /**
     * Draws [label] optically aligned to its visual ink edge (`alignRight = false`
     * snaps the left ink edge to [edgeX]; `alignRight = true` snaps the right ink
     * edge to [edgeX]) and returns the drawn ink width in pixels.
     */
    fun drawEdgeAlignedLabel(
        canvas: Canvas,
        paints: KeyboardPaints,
        label: String,
        edgeX: Float,
        centerY: Float,
        textSizePx: Float,
        color: Int,
        alignRight: Boolean,
        pressed: Boolean = false,
    ): Float {
        paints.text.typeface = paints.typefaceFunction
        paints.text.textSize = textSizePx
        paints.text.textAlign = Paint.Align.LEFT
        paints.text.color = color
        paints.text.alpha = if (pressed) PRESSED_ALPHA else 255
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = centerY - (fm.ascent + fm.descent) / 2f
        paints.text.getTextBounds(label, 0, label.length, paints.textBounds)
        val drawX = if (alignRight) edgeX - paints.textBounds.right else edgeX - paints.textBounds.left
        canvas.drawText(label, drawX, baseline, paints.text)
        paints.text.textAlign = Paint.Align.CENTER
        paints.text.alpha = 255
        return paints.textBounds.width().toFloat()
    }
}
