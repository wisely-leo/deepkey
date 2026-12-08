package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.appearance.KeyShapePaths
import com.copydeep.deepkey.keyboard.layout.ChineseStripLayout
import com.copydeep.deepkey.keyboard.layout.QuickTypeStripLayout
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the collapsed candidate bar: three QuickType cells or the variable
 * width, horizontally scrolling Chinese candidate strip.
 */
class CandidateStripPainter(private val paints: KeyboardPaints) {

    private val selectionRect = RectF()
    private val highlightPath = Path()

    fun drawQuickType(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        barHeight: Float,
        suggestions: List<String>,
        pressedIndex: Int,
    ) {
        val contentLeft = metrics.contentLeftPx
        val cellWidth = QuickTypeStripLayout.cellWidth(metrics.contentWidthPx)
        if (cellWidth <= 0f) return

        if (pressedIndex in suggestions.indices) {
            val left = QuickTypeStripLayout.cellLeft(pressedIndex, contentLeft, cellWidth)
            paints.fill.color = theme.suggestionPressed
            paints.fill.style = Paint.Style.FILL
            canvas.drawRect(left, 0f, left + cellWidth, barHeight, paints.fill)
        }

        paints.fill.color = theme.suggestionDivider
        val dividerWidth = max(1f, metrics.strip.quickTypeDividerWidthPx)
        val dividerHeight = barHeight * metrics.strip.quickTypeDividerHeightRatio
        val dividerTop = (barHeight - dividerHeight) / 2f
        val dividerBottom = dividerTop + dividerHeight
        for (column in 1..2) {
            val x = QuickTypeStripLayout.cellLeft(column, contentLeft, cellWidth)
            canvas.drawRect(
                x - dividerWidth / 2f,
                dividerTop,
                x + dividerWidth / 2f,
                dividerBottom,
                paints.fill,
            )
        }

        if (suggestions.isEmpty()) return
        prepareText(metrics, chinese = false)
        paints.text.color = theme.text
        paints.text.alpha = 255
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = barHeight / 2f - (fm.ascent + fm.descent) / 2f
        val inset = metrics.strip.quickTypeTextInsetPx
        val maxCellTextWidth = max(0f, cellWidth - 2f * inset)
        for (i in 0 until min(3, suggestions.size)) {
            val left = QuickTypeStripLayout.cellLeft(i, contentLeft, cellWidth)
            val shown = KeyboardText.ellipsize(paints.text, suggestions[i], maxCellTextWidth)
            if (shown.isEmpty()) continue
            canvas.save()
            canvas.clipRect(left + inset, 0f, left + cellWidth - inset, barHeight)
            canvas.drawText(shown, left + cellWidth / 2f, baseline, paints.text)
            canvas.restore()
        }
    }

    fun drawChineseStrip(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        barHeight: Float,
        layout: ChineseStripLayout,
        suggestions: List<String>,
        selectedIndex: Int,
        pressedIndex: Int,
        scrollPx: Float,
        chevronPressed: Boolean,
    ) {
        val contentLeft = metrics.contentLeftPx
        val contentRight = contentLeft +
            max(0f, metrics.contentWidthPx - metrics.strip.expandWidthPx)
        prepareText(metrics, chinese = true)
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = barHeight / 2f - (fm.ascent + fm.descent) / 2f
        canvas.save()
        canvas.clipRect(contentLeft, 0f, contentRight, barHeight)

        if (selectedIndex in suggestions.indices) {
            drawChineseCellSquircle(
                canvas = canvas,
                metrics = metrics,
                layout = layout,
                index = selectedIndex,
                scrollPx = scrollPx,
                barHeight = barHeight,
                color = theme.candidateSelected,
            )
        }
        if (pressedIndex in suggestions.indices) {
            drawChineseCellSquircle(
                canvas = canvas,
                metrics = metrics,
                layout = layout,
                index = pressedIndex,
                scrollPx = scrollPx,
                barHeight = barHeight,
                color = theme.suggestionPressed,
            )
        }

        val doubleCellPadding = 2f * metrics.strip.cellPaddingPx
        for (i in suggestions.indices) {
            val left = layout.cellLeft(i, scrollPx)
            if (left >= contentRight) break
            val cellWidth = layout.cellWidth(i)
            val right = left + cellWidth
            if (right <= contentLeft) continue
            val label = suggestions[i]
            canvas.save()
            canvas.clipRect(max(contentLeft, left), 0f, min(contentRight, right), barHeight)
            paints.text.color = theme.text
            paints.text.alpha = 255
            val x = KeyboardText.inkCenteredX(
                paints.text,
                label,
                left + cellWidth / 2f,
                paints.textBounds,
                max(0f, cellWidth - doubleCellPadding),
            )
            canvas.drawText(label, x, baseline, paints.text)
            canvas.restore()
        }
        canvas.restore()

        if (suggestions.isNotEmpty()) {
            drawChevron(
                canvas = canvas,
                metrics = metrics,
                theme = theme,
                centerX = metrics.contentLeftPx + metrics.contentWidthPx -
                    metrics.strip.expandWidthPx / 2f,
                centerY = barHeight / 2f,
                up = false,
                pressed = chevronPressed,
            )
        }
    }

    fun drawChevron(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        centerX: Float,
        centerY: Float,
        up: Boolean,
        pressed: Boolean,
    ) {
        if (pressed) {
            val maxSide = min(
                min(metrics.suggestionBarHeightPx, metrics.panel.rowHeightPx),
                metrics.strip.expandWidthPx,
            ) - 2f * metrics.strip.chevronPressedMarginPx
            val size = min(metrics.panel.chevronPressedSizePx, maxSide)
            if (size > 0f) {
                val half = size / 2f
                paints.fill.color = theme.suggestionPressed
                val highlight = metrics.appearance.candidateHighlight
                KeyShapePaths.buildSquircleRect(
                    path = highlightPath,
                    left = centerX - half,
                    top = centerY - half,
                    right = centerX + half,
                    bottom = centerY + half,
                    cornerExtent = highlight.cornerExtentPx,
                    control = highlight.cornerControl,
                )
                canvas.drawPath(highlightPath, paints.fill)
            }
        }
        val size = metrics.strip.chevronHalfSizePx
        if (size <= 0f) return
        val direction = if (up) -1f else 1f
        paints.iconPath.reset()
        paints.iconPath.moveTo(centerX - size, centerY - direction * size * 0.55f)
        paints.iconPath.lineTo(centerX, centerY + direction * size * 0.55f)
        paints.iconPath.lineTo(centerX + size, centerY - direction * size * 0.55f)
        paints.icon.color = theme.text
        paints.icon.alpha = 255
        paints.icon.style = android.graphics.Paint.Style.STROKE
        paints.icon.strokeWidth = max(1f, metrics.strip.chevronStrokePx)
        canvas.drawPath(paints.iconPath, paints.icon)
    }

    private fun drawChineseCellSquircle(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        layout: ChineseStripLayout,
        index: Int,
        scrollPx: Float,
        barHeight: Float,
        color: Int,
    ) {
        val bounds = layout.cellBounds(index, scrollPx, barHeight)
        val rect = selectionRect.apply {
            set(bounds.left, bounds.top, bounds.right, bounds.bottom)
            top += metrics.strip.selectedInsetPx
            bottom -= metrics.strip.selectedInsetPx
        }
        paints.fill.style = Paint.Style.FILL
        paints.fill.color = color
        val highlight = metrics.appearance.candidateHighlight
        KeyShapePaths.buildSquircleRect(
            path = highlightPath,
            rect = rect,
            cornerExtent = highlight.cornerExtentPx,
            control = highlight.cornerControl,
        )
        canvas.drawPath(highlightPath, paints.fill)
    }

    private fun prepareText(metrics: KeyboardMetrics, chinese: Boolean) {
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = if (chinese) {
            metrics.chineseCandidateFontSizePx
        } else {
            metrics.suggestionFontSizePx
        }
    }
}
