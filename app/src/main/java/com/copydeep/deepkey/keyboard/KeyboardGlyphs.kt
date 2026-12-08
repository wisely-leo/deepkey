package com.copydeep.deepkey.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.max

/**
 * The platform pipe glyph varies and can nearly fill the key and the callout
 * body. Draw it as a controlled bar instead, using [TypographyTuning] ratios
 * relative to the active font size.
 */
object KeyboardGlyphs {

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
    }
}
