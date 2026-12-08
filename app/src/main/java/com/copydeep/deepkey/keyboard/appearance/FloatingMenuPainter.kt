package com.copydeep.deepkey.keyboard.appearance

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.SystemTypefaces
import kotlin.math.max

/**
 * Unified iOS 18 floating card menu renderer shared by the vertical globe menu
 * (`LanguageMenuPopup`) and the horizontal clipboard context menu
 * (`ClipboardMenuPopup`). Draws the continuous-corner card, layered elevation
 * via [FloatingSurfaceShadows], concentric selection pill, hairline dividers,
 * and ink-centered fitted labels with zero per-frame allocations.
 */
internal class FloatingMenuPainter {

    enum class Axis { VERTICAL, HORIZONTAL }

    private val shadows = FloatingSurfaceShadows()
    private val cardFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val divider = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = SystemTypefaces.regular
    }
    private val cardPath = Path()
    private val selectionPath = Path()
    private val textBounds = Rect()
    private val fontMetrics = Paint.FontMetrics()

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        axis: Axis,
        count: Int,
        selected: Int,
        theme: KeyboardTheme,
        appearance: KeyAppearanceMetrics,
        fontSizePx: Float,
        dividerInsetPx: Float,
        labelAt: (Int) -> String,
        enabledAt: (Int) -> Boolean = ALWAYS_ENABLED,
        destructiveAt: (Int) -> Boolean = NEVER_DESTRUCTIVE,
    ) {
        if (width <= 0f || height <= 0f || count <= 0) return
        val menu = appearance.languageMenu
        shadows.ensure(theme, appearance.elevation)

        KeyShapePaths.buildSquircleRect(
            path = cardPath,
            left = 0f,
            top = 0f,
            right = width,
            bottom = height,
            cornerExtent = menu.cardCornerExtentPx,
            control = menu.cardCornerControl,
        )
        shadows.drawCardElevation(canvas, cardPath)

        cardFill.color = theme.popupBackground
        canvas.drawPath(cardPath, cardFill)

        val cellSpan = (if (axis == Axis.VERTICAL) height else width) / count
        val inset = menu.selectionInsetPx
        if (selected in 0 until count && enabledAt(selected)) {
            if (axis == Axis.VERTICAL) {
                val cellTop = selected * cellSpan
                KeyShapePaths.buildSquircleRect(
                    path = selectionPath,
                    left = inset,
                    top = cellTop + inset,
                    right = width - inset,
                    bottom = cellTop + cellSpan - inset,
                    cornerExtent = menu.selectionCornerExtentPx,
                    control = menu.selectionCornerControl,
                )
            } else {
                val cellLeft = selected * cellSpan
                KeyShapePaths.buildSquircleRect(
                    path = selectionPath,
                    left = cellLeft + inset,
                    top = inset,
                    right = cellLeft + cellSpan - inset,
                    bottom = height - inset,
                    cornerExtent = menu.selectionCornerExtentPx,
                    control = menu.selectionCornerControl,
                )
            }
            cardFill.color = theme.suggestionPressed
            canvas.drawPath(selectionPath, cardFill)
        }

        divider.color = theme.suggestionDivider
        val halfDivider = max(1f, menu.dividerWidthPx) / 2f
        for (i in 1 until count) {
            val pos = i * cellSpan
            if (axis == Axis.VERTICAL) {
                canvas.drawRect(
                    dividerInsetPx,
                    pos - halfDivider,
                    width - dividerInsetPx,
                    pos + halfDivider,
                    divider,
                )
            } else {
                canvas.drawRect(
                    pos - halfDivider,
                    dividerInsetPx,
                    pos + halfDivider,
                    height - dividerInsetPx,
                    divider,
                )
            }
        }

        val maxTextWidth = max(0f, (if (axis == Axis.VERTICAL) width else cellSpan) - 2f * inset)
        for (i in 0 until count) {
            val label = labelAt(i)
            text.color = when {
                !enabledAt(i) -> theme.returnDisabledText
                destructiveAt(i) -> theme.destructive
                else -> theme.popupText
            }
            text.textSize = fontSizePx
            val fitted = KeyboardText.fitTextSize(
                paint = text,
                text = label,
                baseSizePx = fontSizePx,
                maxWidthPx = maxTextWidth,
                minScale = MIN_LABEL_FIT_SCALE,
            )
            text.textSize = fitted
            text.getFontMetrics(fontMetrics)
            val baselineOffset = -(fontMetrics.ascent + fontMetrics.descent) / 2f
            val centerX = if (axis == Axis.VERTICAL) width / 2f else (i + 0.5f) * cellSpan
            val centerY = if (axis == Axis.VERTICAL) (i + 0.5f) * cellSpan else height / 2f
            val drawX = KeyboardText.inkCenteredX(text, label, centerX, textBounds)
            canvas.drawText(label, drawX, centerY + baselineOffset, text)
        }
    }

    private companion object {
        const val MIN_LABEL_FIT_SCALE = 0.65f
        val ALWAYS_ENABLED: (Int) -> Boolean = { true }
        val NEVER_DESTRUCTIVE: (Int) -> Boolean = { false }
    }
}
