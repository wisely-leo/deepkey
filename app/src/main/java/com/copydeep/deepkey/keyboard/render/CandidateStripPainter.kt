package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.appearance.KeyShapePaths
import com.copydeep.deepkey.keyboard.layout.ChineseStripLayout
import com.copydeep.deepkey.keyboard.layout.PinyinRowLayout
import com.copydeep.deepkey.keyboard.layout.QuickTypeStripLayout
import com.copydeep.deepkey.keyboard.layout.TextMeasurer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws the collapsed candidate bar: three QuickType cells or the variable
 * width, horizontally scrolling Chinese candidate strip.
 */
class CandidateStripPainter(private val paints: KeyboardPaints) {

    private val selectionRect = RectF()

    fun drawQuickType(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        barHeight: Float,
        suggestions: List<String>,
        pressedIndex: Int,
        previousSuggestions: List<String> = emptyList(),
        fadeSnappedSlot: Int = -1,
        fadeProgress: Float = 1f,
        contentAlpha: Float = 1f,
    ) {
        val contentLeft = metrics.contentLeftPx
        val cellWidth = QuickTypeStripLayout.cellWidth(metrics.contentWidthPx)
        if (cellWidth <= 0f) return
        val alphaScale = contentAlpha.coerceIn(0f, 1f)

        val pillTop = metrics.strip.quickTypeHighlightTopInsetPx
        val pillBottom = max(pillTop, barHeight - metrics.strip.quickTypeHighlightBottomInsetPx)
        val contentCenterY = (pillTop + pillBottom) / 2f
        val activePressed = if (pressedIndex in 0 until min(3, suggestions.size)) {
            pressedIndex
        } else {
            -1
        }

        if (activePressed >= 0) {
            val left = QuickTypeStripLayout.cellLeft(activePressed, contentLeft, cellWidth)
            val cap = metrics.appearance.cap
            paints.fill.style = Paint.Style.FILL
            paints.fill.color = theme.suggestionPressed
            KeyShapePaths.buildSquircleRect(
                path = paints.capPath,
                left = left,
                top = pillTop,
                right = left + cellWidth,
                bottom = pillBottom,
                cornerExtent = cap.cornerExtentPx,
                control = cap.cornerControl,
            )
            canvas.drawPath(paints.capPath, paints.fill)
        }

        paints.fill.style = Paint.Style.FILL
        paints.fill.color = theme.suggestionDivider
        val dividerWidth = max(1f, metrics.strip.quickTypeDividerWidthPx)
        val dividerHeight = barHeight * metrics.strip.quickTypeDividerHeightRatio
        val dividerTop = contentCenterY - dividerHeight / 2f
        val dividerBottom = dividerTop + dividerHeight
        for (column in 1..2) {
            if (!QuickTypeStripLayout.isDividerVisible(column, activePressed)) continue
            val x = QuickTypeStripLayout.cellLeft(column, contentLeft, cellWidth)
            canvas.drawRect(
                x - dividerWidth / 2f,
                dividerTop,
                x + dividerWidth / 2f,
                dividerBottom,
                paints.fill,
            )
        }

        // Keep the two QuickType dividers visible even while trackpad fades
        // suggestion text out; skip all text measurement and drawing once fully faded.
        if (alphaScale <= 0f) return

        val fading = fadeProgress < 1f && previousSuggestions.isNotEmpty()
        val slotCount = if (fading) {
            min(3, max(suggestions.size, previousSuggestions.size))
        } else {
            min(3, suggestions.size)
        }
        if (slotCount <= 0) return
        prepareText(metrics, chinese = false)
        paints.text.color = theme.text
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = contentCenterY - (fm.ascent + fm.descent) / 2f
        val inset = metrics.strip.quickTypeTextInsetPx
        val maxCellTextWidth = max(0f, cellWidth - 2f * inset)
        val steadyAlpha = (alphaScale * 255f).roundToInt().coerceIn(0, 255)
        for (i in 0 until slotCount) {
            val left = QuickTypeStripLayout.cellLeft(i, contentLeft, cellWidth)
            val nextLabel = suggestions.getOrNull(i).orEmpty()
            val prevLabel = if (fading) previousSuggestions.getOrNull(i).orEmpty() else ""
            val animateSlot = fading && i != fadeSnappedSlot && prevLabel != nextLabel
            canvas.save()
            canvas.clipRect(left + inset, 0f, left + cellWidth - inset, barHeight)
            if (animateSlot) {
                val outAlpha = ((1f - fadeProgress) * alphaScale * 255f).roundToInt().coerceIn(0, 255)
                val inAlpha = (fadeProgress * alphaScale * 255f).roundToInt().coerceIn(0, 255)
                if (outAlpha > 0 && prevLabel.isNotEmpty()) {
                    drawQuickTypeLabel(canvas, prevLabel, left, cellWidth, maxCellTextWidth, baseline, outAlpha)
                }
                if (inAlpha > 0 && nextLabel.isNotEmpty()) {
                    drawQuickTypeLabel(canvas, nextLabel, left, cellWidth, maxCellTextWidth, baseline, inAlpha)
                }
            } else if (steadyAlpha > 0 && nextLabel.isNotEmpty()) {
                drawQuickTypeLabel(canvas, nextLabel, left, cellWidth, maxCellTextWidth, baseline, steadyAlpha)
            }
            canvas.restore()
        }
        paints.text.alpha = 255
    }

    private fun drawQuickTypeLabel(
        canvas: Canvas,
        label: String,
        cellLeft: Float,
        cellWidth: Float,
        maxTextWidth: Float,
        baseline: Float,
        alpha: Int,
    ) {
        val shown = KeyboardText.ellipsize(paints.text, label, maxTextWidth)
        if (shown.isEmpty()) return
        paints.text.alpha = alpha
        canvas.drawText(shown, cellLeft + cellWidth / 2f, baseline, paints.text)
    }

    /**
     * Draws the clipboard chip on its own: while a freshly copied text is
     * parked in the strip every normal candidate is hidden. [left]/[width]
     * come from the strip layout, so a short snippet is centered while it
     * fits and a long one scrolls (and stays draggable) once it is wider than
     * the bar. Nothing is ellipsized: the viewport clip trims the overflow,
     * exactly like a normal candidate cell.
     */
    fun drawClipboardPeek(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        barHeight: Float,
        label: String,
        left: Float,
        width: Float,
        chinese: Boolean,
        pressed: Boolean,
        contentAlpha: Float = 1f,
    ) {
        val alphaScale = contentAlpha.coerceIn(0f, 1f)
        val textAlpha = (alphaScale * 255f).roundToInt().coerceIn(0, 255)
        if (textAlpha == 0 || label.isEmpty() || barHeight <= 0f || width <= 0f) return
        prepareText(metrics, chinese = chinese)
        val viewLeft = metrics.contentLeftPx
        val viewRight = viewLeft + max(0f, metrics.contentWidthPx - metrics.strip.expandWidthPx)
        if (viewRight <= viewLeft) return
        val centerX = left + width / 2f
        canvas.save()
        canvas.clipRect(viewLeft, 0f, viewRight, barHeight)
        if (pressed) {
            val inset = metrics.strip.selectedInsetPx
            val highlight = metrics.appearance.candidateHighlight
            paints.fill.style = Paint.Style.FILL
            paints.fill.color = theme.suggestionPressed
            paints.fill.alpha = scaledAlpha(theme.suggestionPressed, alphaScale)
            KeyShapePaths.buildSquircleRect(
                path = paints.capPath,
                left = left,
                top = inset,
                right = left + width,
                bottom = barHeight - inset,
                cornerExtent = highlight.cornerExtentPx,
                control = highlight.cornerControl,
            )
            canvas.drawPath(paints.capPath, paints.fill)
            paints.fill.alpha = 255
        }
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = barHeight / 2f - (fm.ascent + fm.descent) / 2f
        paints.text.color = theme.text
        paints.text.alpha = textAlpha
        val textWidth = paints.text.measureText(label)
        val x = KeyboardText.inkCenteredX(
            paints.text,
            label,
            centerX,
            paints.textBounds,
            textWidth,
        )
        canvas.drawText(label, x, baseline, paints.text)
        canvas.restore()
        paints.text.alpha = 255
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
        contentAlpha: Float = 1f,
    ) {
        val alphaScale = contentAlpha.coerceIn(0f, 1f)
        val textAlpha = (alphaScale * 255f).roundToInt().coerceIn(0, 255)
        if (textAlpha == 0) return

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
                alphaScale = alphaScale,
            )
        }
        // Pressing the already-selected primary candidate keeps its appearance
        // unchanged; pressing any other candidate draws the same highlight.
        if (pressedIndex in suggestions.indices && pressedIndex != selectedIndex) {
            drawChineseCellSquircle(
                canvas = canvas,
                metrics = metrics,
                layout = layout,
                index = pressedIndex,
                scrollPx = scrollPx,
                barHeight = barHeight,
                color = theme.candidateSelected,
                alphaScale = alphaScale,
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
            paints.text.alpha = textAlpha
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
        paints.text.alpha = 255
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
                contentAlpha = alphaScale,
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
        contentAlpha: Float = 1f,
    ) {
        val alphaScale = contentAlpha.coerceIn(0f, 1f)
        if (alphaScale <= 0f) return
        if (pressed) {
            val maxSide = min(
                min(metrics.suggestionBarHeightPx, metrics.panel.rowHeightPx),
                metrics.strip.expandWidthPx,
            ) - 2f * metrics.strip.chevronPressedMarginPx
            val size = min(metrics.panel.chevronPressedSizePx, maxSide)
            val fillAlpha = scaledAlpha(theme.pressOverlay, alphaScale)
            if (size > 0f && fillAlpha > 0) {
                val half = size / 2f
                paints.fill.style = Paint.Style.FILL
                paints.fill.color = theme.pressOverlay
                paints.fill.alpha = fillAlpha
                val highlight = metrics.appearance.candidateHighlight
                KeyShapePaths.buildSquircleRect(
                    path = paints.capPath,
                    left = centerX - half,
                    top = centerY - half,
                    right = centerX + half,
                    bottom = centerY + half,
                    cornerExtent = highlight.cornerExtentPx,
                    control = highlight.cornerControl,
                )
                canvas.drawPath(paints.capPath, paints.fill)
            }
        }
        val size = metrics.strip.chevronHalfSizePx
        val iconAlpha = scaledAlpha(theme.text, alphaScale)
        if (size <= 0f || iconAlpha <= 0) return
        val direction = if (up) -1f else 1f
        paints.iconPath.reset()
        paints.iconPath.moveTo(centerX - size, centerY - direction * size * 0.55f)
        paints.iconPath.lineTo(centerX, centerY + direction * size * 0.55f)
        paints.iconPath.lineTo(centerX + size, centerY - direction * size * 0.55f)
        paints.icon.color = theme.text
        paints.icon.alpha = iconAlpha
        paints.icon.style = Paint.Style.STROKE
        paints.icon.strokeWidth = max(1f, metrics.strip.chevronStrokePx)
        canvas.drawPath(paints.iconPath, paints.icon)
        paints.icon.alpha = 255
    }

    private fun drawChineseCellSquircle(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        layout: ChineseStripLayout,
        index: Int,
        scrollPx: Float,
        barHeight: Float,
        color: Int,
        alphaScale: Float,
    ) {
        val fillAlpha = scaledAlpha(color, alphaScale)
        if (fillAlpha <= 0) return
        val left = layout.cellLeft(index, scrollPx)
        val inset = metrics.strip.selectedInsetPx
        val rect = selectionRect.apply {
            set(left, inset, left + layout.cellWidth(index), barHeight - inset)
        }
        paints.fill.style = Paint.Style.FILL
        paints.fill.color = color
        paints.fill.alpha = fillAlpha
        val highlight = metrics.appearance.candidateHighlight
        KeyShapePaths.buildSquircleRect(
            path = paints.capPath,
            rect = rect,
            cornerExtent = highlight.cornerExtentPx,
            control = highlight.cornerControl,
        )
        canvas.drawPath(paints.capPath, paints.fill)
    }

    private fun scaledAlpha(color: Int, scale: Float): Int =
        (Color.alpha(color) * scale).roundToInt().coerceIn(0, 255)

    /**
     * Builds the nine-key pinyin reading row. The view caches the result and
     * rebuilds it only when the readings or the metrics change.
     */
    fun buildPinyinRow(metrics: KeyboardMetrics, readings: List<String>): PinyinRowLayout {
        preparePinyinText(metrics)
        return PinyinRowLayout(
            labels = readings,
            contentLeftPx = metrics.contentLeftPx,
            viewportWidthPx = metrics.contentWidthPx,
            cellPaddingPx = metrics.strip.cellPaddingPx,
            gapPx = metrics.strip.gapPx,
            measurer = TextMeasurer { label -> paints.text.measureText(label) },
        )
    }

    /**
     * Draws the pinyin readings on their own row above the candidate strip.
     * The selected reading keeps a highlight so it is obvious which spelling
     * produced the candidates below; [pressedIndex] follows the finger.
     */
    fun drawPinyinRow(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        rowHeightPx: Float,
        layout: PinyinRowLayout,
        readings: List<String>,
        selectedIndex: Int,
        pressedIndex: Int,
        contentAlpha: Float = 1f,
        scrollPx: Float = 0f,
    ) {
        if (rowHeightPx <= 0f || readings.isEmpty()) return
        val alphaScale = contentAlpha.coerceIn(0f, 1f)
        val textAlpha = (alphaScale * 255f).roundToInt().coerceIn(0, 255)
        if (textAlpha == 0) return
        preparePinyinText(metrics)
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = rowHeightPx / 2f - (fm.ascent + fm.descent) / 2f
        val contentLeft = metrics.contentLeftPx
        val contentRight = contentLeft + metrics.contentWidthPx
        canvas.save()
        canvas.clipRect(contentLeft, 0f, contentRight, rowHeightPx)
        val verticalInset = max(1f, metrics.strip.cellPaddingPx * 0.35f)
        // Every chip is drawn at its scrolled position; the clip above cuts the
        // sliver that hangs past either edge, exactly like the candidate strip.
        for (i in 0 until layout.count) {
            val left = layout.cellLeft(i) - scrollPx
            val width = layout.cellWidth(i)
            if (left + width <= contentLeft || left >= contentRight) continue
            if (i == selectedIndex || i == pressedIndex) {
                val cap = metrics.appearance.cap
                paints.fill.style = Paint.Style.FILL
                paints.fill.color = if (i == pressedIndex) {
                    theme.suggestionPressed
                } else {
                    theme.candidateSelected
                }
                paints.fill.alpha = textAlpha
                KeyShapePaths.buildSquircleRect(
                    path = paints.capPath,
                    left = left,
                    top = verticalInset,
                    right = left + width,
                    bottom = rowHeightPx - verticalInset,
                    cornerExtent = cap.cornerExtentPx,
                    control = cap.cornerControl,
                )
                canvas.drawPath(paints.capPath, paints.fill)
            }
            val label = readings[i]
            paints.text.color = theme.text
            paints.text.alpha = textAlpha
            val x = KeyboardText.inkCenteredX(
                paints.text,
                label,
                left + width / 2f,
                paints.textBounds,
                max(0f, width - 2f * metrics.strip.cellPaddingPx),
            )
            canvas.drawText(label, x, baseline, paints.text)
        }
        paints.text.alpha = 255
        canvas.restore()
    }

    /**
     * The readings row is a secondary line, so it uses the smaller suggestion
     * size instead of the Chinese candidate size; that keeps the glyphs inside
     * the 40% slice of the bar.
     */
    private fun preparePinyinText(metrics: KeyboardMetrics) {
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = metrics.suggestionFontSizePx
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
