package com.copydeep.deepkey.keyboard.candidate

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.theme.KeyShapePaths
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the expanded Chinese candidate panel: the fixed header row, the
 * scrollable flexible grid, reveal animation and the chevron.
 */
internal class ChinesePanelPainter(
    private val paints: KeyboardPaints,
    private val stripPainter: CandidateStripPainter,
) {

    private val cellRect = RectF()
    private val selectedRect = RectF()

    fun draw(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        layout: ChinesePanelLayout,
        selectedIndex: Int,
        pressedIndex: Int,
        scrollPx: Float,
        progress: Float,
        closing: Boolean,
        chevronPressed: Boolean,
        panelHeightPx: Float = metrics.bottomAreaTopPx,
        headerHeightPx: Float = metrics.suggestionBarHeightPx,
        rowHeightPx: Float = metrics.panel.rowHeightPx,
        backgroundAlpha: Int = 255,
    ) {
        if (layout.cells.isEmpty()) return
        val panelHeight = panelHeightPx
        val header = headerHeightPx
        val rowHeight = rowHeightPx
        if (header <= 0f || rowHeight <= 0f) return
        val left = metrics.contentLeftPx + metrics.panel.leftInsetPx
        val gridWidth = max(
            0f,
            metrics.contentWidthPx - metrics.strip.expandWidthPx - metrics.panel.leftInsetPx,
        )
        val divider = max(1f, metrics.panel.dividerWidthPx)
        val textInset = metrics.panel.textInsetPx

        // The expanded panel covers the candidate bar and key area inside the
        // content block, using theme.panelBackground; side gutters keep the
        // keyboard background. Skip the redundant fill when both colors match.
        if (theme.panelBackground != theme.background) {
            paints.fill.style = Paint.Style.FILL
            paints.fill.color = KeyboardBackdrop.withAlpha(theme.panelBackground, backgroundAlpha)
            canvas.drawRect(
                metrics.contentLeftPx,
                0f,
                metrics.contentLeftPx + metrics.contentWidthPx,
                panelHeight,
                paints.fill,
            )
            paints.fill.alpha = 255
        }

        prepareText(metrics)
        paints.text.color = theme.text
        paints.text.alpha = 255
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)

        canvas.save()
        canvas.clipRect(
            metrics.contentLeftPx,
            0f,
            metrics.contentLeftPx + metrics.contentWidthPx,
            header,
        )
        for (cell in layout.headerCells) {
            drawPanelCell(
                canvas,
                cell,
                layout,
                selectedIndex,
                pressedIndex,
                scrollPx,
                textInset,
                fm,
                metrics,
                theme,
            )
        }
        canvas.restore()

        if (layout.gridRows > 0 && progress > 0f) {
            val revealHeight = max(0f, panelHeight - header) * progress
            if (revealHeight > 0f) {
                val revealBottom = header + revealHeight
                val alpha = (255f * progress).toInt().coerceIn(0, 255)
                val dividerAlpha = (Color.alpha(theme.panelDivider) * alpha + 127) / 255
                paints.fill.style = Paint.Style.FILL
                paints.fill.color = theme.panelDivider
                paints.fill.alpha = dividerAlpha
                canvas.drawRect(
                    left,
                    header - divider / 2f,
                    left + gridWidth,
                    header + divider / 2f,
                    paints.fill,
                )
                paints.fill.alpha = 255

                val contentRight = metrics.contentLeftPx + metrics.contentWidthPx
                val save = canvas.save()
                canvas.clipRect(
                    metrics.contentLeftPx,
                    header,
                    contentRight,
                    revealBottom,
                )
                paints.text.alpha = alpha
                val firstVisibleRow = (1 + (scrollPx / rowHeight).toInt())
                    .coerceIn(1, layout.gridRows)
                val lastVisibleRow = (1 + ((scrollPx + revealHeight) / rowHeight).toInt())
                    .coerceIn(firstVisibleRow, layout.gridRows)
                for (row in firstVisibleRow..lastVisibleRow) {
                    for (cell in layout.rowCells(row)) {
                        drawPanelCell(
                            canvas,
                            cell,
                            layout,
                            selectedIndex,
                            pressedIndex,
                            scrollPx,
                            textInset,
                            fm,
                            metrics,
                            theme,
                            alpha,
                        )
                    }
                }
                paints.fill.style = Paint.Style.FILL
                paints.fill.color = theme.panelDivider
                paints.fill.alpha = dividerAlpha
                for (row in firstVisibleRow..lastVisibleRow) {
                    if (row == layout.gridRows) continue
                    val y = header + row * rowHeight - scrollPx
                    if (y > header && y < revealBottom) {
                        canvas.drawRect(
                            left,
                            y - divider / 2f,
                            left + gridWidth,
                            y + divider / 2f,
                            paints.fill,
                        )
                    }
                }
                paints.fill.alpha = 255
                paints.text.alpha = 255
                canvas.restoreToCount(save)
            }
        }

        stripPainter.drawChevron(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            centerX = metrics.contentLeftPx + metrics.contentWidthPx -
                metrics.strip.expandWidthPx / 2f,
            centerY = header / 2f,
            up = !closing,
            pressed = chevronPressed,
        )
    }

    private fun drawPanelCell(
        canvas: Canvas,
        cell: PanelCell,
        layout: ChinesePanelLayout,
        selectedIndex: Int,
        pressedIndex: Int,
        scrollPx: Float,
        textInset: Float,
        fm: Paint.FontMetrics,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        cellAlpha: Int = 255,
    ) {
        val rect = panelCellRect(cell, layout, scrollPx)
        val display = layout.displayTexts[cell.index]
        val textWidth = layout.displayTextWidths[cell.index]
        if (cell.row == 0) {
            if (cell.index == selectedIndex || cell.index == pressedIndex) {
                drawHeaderCellHighlight(canvas, rect, rect.height(), metrics, theme.candidateSelected)
            }
        } else if (cell.index == pressedIndex) {
            drawPanelCellBackground(
                canvas,
                rect.left,
                rect.top,
                rect.width(),
                rect.height(),
                textWidth,
                theme.candidateSelected,
                metrics,
                cellAlpha,
            )
        }
        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        val x = rect.centerX() + layout.displayInkOffsets[cell.index]
        canvas.save()
        canvas.clipRect(
            rect.left + textInset,
            rect.top,
            rect.right - textInset,
            rect.bottom,
        )
        canvas.drawText(display, x, baseline, paints.text)
        canvas.restore()
    }

    private fun panelCellRect(
        cell: PanelCell,
        layout: ChinesePanelLayout,
        scrollPx: Float,
    ): RectF {
        val top = layout.cellTop(cell, scrollPx)
        cellRect.set(cell.left, top, cell.left + cell.width, top + layout.cellHeight(cell))
        return cellRect
    }

    private fun drawHeaderCellHighlight(
        canvas: Canvas,
        rect: RectF,
        headerHeightPx: Float,
        metrics: KeyboardMetrics,
        color: Int,
    ) {
        val selected = selectedRect.apply { set(rect) }
        val inset = PanelSelectionGeometry.verticalInsetPx(
            row = 0,
            cellHeightPx = rect.height(),
            barHeightPx = headerHeightPx,
            stripInsetPx = metrics.strip.selectedInsetPx,
            panelInsetPx = metrics.panel.selectedInsetPx,
        )
        selected.top += inset
        selected.bottom -= inset
        paints.fill.style = Paint.Style.FILL
        paints.fill.color = color
        val highlight = metrics.appearance.candidateHighlight
        KeyShapePaths.buildSquircleRect(
            path = paints.capPath,
            rect = selected,
            cornerExtent = highlight.cornerExtentPx,
            control = highlight.cornerControl,
        )
        canvas.drawPath(paints.capPath, paints.fill)
        paints.fill.alpha = 255
    }

    private fun drawPanelCellBackground(
        canvas: Canvas,
        left: Float,
        top: Float,
        cellWidth: Float,
        rowHeight: Float,
        textWidth: Float,
        color: Int,
        metrics: KeyboardMetrics,
        alphaScale: Int = 255,
    ) {
        // Keep the rounded selection around the whole label. A fixed gap made
        // three-character candidates overflow their own highlight.
        val maxGapX = max(
            0f,
            (cellWidth - textWidth) / 2f - metrics.panel.selectionTextMarginPx,
        )
        val gapX = min(
            metrics.panel.selectedGapXLimitPx,
            min(cellWidth * metrics.panel.selectedGapXMaxFactor, maxGapX),
        )
        val gapY = min(
            metrics.panel.selectedGapYPx,
            rowHeight * metrics.panel.selectedGapYMaxFactor,
        )
        paints.fill.style = Paint.Style.FILL
        paints.fill.color = color
        paints.fill.alpha = (Color.alpha(color) * alphaScale + 127) / 255
        val highlight = metrics.appearance.candidateHighlight
        KeyShapePaths.buildSquircleRect(
            path = paints.capPath,
            left = left + gapX,
            top = top + gapY,
            right = left + cellWidth - gapX,
            bottom = top + rowHeight - gapY,
            cornerExtent = highlight.cornerExtentPx,
            control = highlight.cornerControl,
        )
        canvas.drawPath(paints.capPath, paints.fill)
        paints.fill.alpha = 255
    }

    private fun prepareText(metrics: KeyboardMetrics) {
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = metrics.chineseCandidateFontSizePx
    }
}
