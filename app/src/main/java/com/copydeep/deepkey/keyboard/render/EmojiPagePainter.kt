package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.keyboard.EmojiPageMetrics
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.appearance.EmojiCategoryIcons
import com.copydeep.deepkey.keyboard.appearance.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.appearance.KeyIcons
import com.copydeep.deepkey.keyboard.emoji.EmojiHit
import com.copydeep.deepkey.keyboard.emoji.EmojiLayoutSection
import com.copydeep.deepkey.keyboard.emoji.EmojiPageLayout
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Canvas painter for the iOS 18-style full-page emoji picker:
 *  - Column-major continuous horizontal emoji strip with category gaps.
 *  - Subtle empty-state caption inside the History section when no recent emoji exist.
 *  - Symmetric bottom bar: return-back icon on the left, nine category icons
 *    centered in the middle, and delete icon on the right.
 */
class EmojiPagePainter(private val paints: KeyboardPaints) {

    private val clip = RectF()
    private var cachedFitGlyphSizePx = -1f
    private var cachedFitMaxWidthPx = -1f
    private var cachedBaseSizeBoxed: Float = -1f
    private val fittedGlyphSizes = HashMap<String, Float>()

    fun draw(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        theme: KeyboardTheme,
        layout: EmojiPageLayout,
        scrollPx: Float,
        activeCategory: EmojiCategory,
        pressedHit: EmojiHit?,
        emptyHistoryLabel: String,
        returnPressed: Boolean = false,
        deletePressed: Boolean = false,
        backgroundAlpha: Int = 255,
    ) {
        val background = KeyboardBackdrop.withAlpha(theme.emojiBackground, backgroundAlpha)
        canvas.drawColor(background)

        clip.set(
            metrics.gridLeftPx,
            metrics.gridTopPx,
            metrics.gridLeftPx + metrics.gridWidthPx,
            metrics.gridTopPx + metrics.gridHeightPx,
        )
        val save = canvas.save()
        canvas.clipRect(clip)
        drawSections(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            layout = layout,
            scrollPx = scrollPx,
            pressedHit = pressedHit,
            emptyHistoryLabel = emptyHistoryLabel,
        )
        canvas.restoreToCount(save)

        drawBottomBar(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            layout = layout,
            activeCategory = activeCategory,
            returnPressed = returnPressed,
            deletePressed = deletePressed,
            background = background,
        )
    }

    private fun drawSections(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        theme: KeyboardTheme,
        layout: EmojiPageLayout,
        scrollPx: Float,
        pressedHit: EmojiHit?,
        emptyHistoryLabel: String,
    ) {
        val cellW = metrics.cellWidthPx
        if (cellW <= 0f || layout.rows <= 0) return

        val visibleLeftContent = scrollPx - cellW
        val visibleRightContent = scrollPx + metrics.gridWidthPx + cellW

        paints.text.typeface = paints.typefaceRegular
        paints.text.textSize = metrics.glyphSizePx
        paints.text.textAlign = Paint.Align.CENTER
        paints.text.color = theme.text
        paints.text.alpha = 255
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baselineOffset = -(fm.ascent + fm.descent) / 2f
        val maxGlyphWidth = cellW * 0.92f
        ensureFittedGlyphCache(metrics.glyphSizePx, maxGlyphWidth)

        for (sectionIndex in layout.sections.indices) {
            val section = layout.sections[sectionIndex]
            if (section.endXPx < visibleLeftContent) continue
            if (section.startXPx > visibleRightContent) break

            if (section.emoji.isEmpty()) {
                if (section.category == EmojiCategory.HISTORY && emptyHistoryLabel.isNotEmpty()) {
                    val centerX = metrics.gridLeftPx +
                        (section.startXPx + section.endXPx) / 2f - scrollPx
                    FullPageBottomBar.drawControlLabel(
                        canvas = canvas,
                        paints = paints,
                        label = emptyHistoryLabel,
                        centerX = centerX,
                        centerY = metrics.gridTopPx + metrics.gridHeightPx / 2f,
                        textSizePx = metrics.labelFontSizePx,
                        color = theme.returnDisabledText,
                    )
                    // Restore emoji text paint state for subsequent sections.
                    paints.text.typeface = paints.typefaceRegular
                    paints.text.textSize = metrics.glyphSizePx
                    paints.text.textAlign = Paint.Align.CENTER
                    paints.text.color = theme.text
                    paints.text.alpha = 255
                }
                continue
            }

            drawSectionCells(
                canvas = canvas,
                metrics = metrics,
                theme = theme,
                layout = layout,
                sectionIndex = sectionIndex,
                section = section,
                scrollPx = scrollPx,
                pressedHit = pressedHit,
                baselineOffset = baselineOffset,
                maxGlyphWidth = maxGlyphWidth,
            )
        }
    }

    private fun drawSectionCells(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        theme: KeyboardTheme,
        layout: EmojiPageLayout,
        sectionIndex: Int,
        section: EmojiLayoutSection,
        scrollPx: Float,
        pressedHit: EmojiHit?,
        baselineOffset: Float,
        maxGlyphWidth: Float,
    ) {
        val cellW = metrics.cellWidthPx
        val rows = layout.rows
        val firstCol = max(0, floor((scrollPx - section.startXPx) / cellW).toInt() - 1)
        val lastCol = min(
            section.columnCount - 1,
            ceil((scrollPx + metrics.gridWidthPx - section.startXPx) / cellW).toInt(),
        )
        if (firstCol > lastCol) return

        if (pressedHit != null && pressedHit.sectionIndex == sectionIndex) {
            val cx = layout.cellCenterX(section, pressedHit.column, scrollPx)
            val cy = layout.cellCenterY(pressedHit.row)
            paints.fill.color = theme.pressOverlay
            paints.fill.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, metrics.pressedRadiusPx, paints.fill)
        }

        val fm = paints.fontMetrics
        val cellHalfW = cellW / 2f
        val cellHalfH = metrics.cellHeightPx / 2f

        for (col in firstCol..lastCol) {
            val centerX = layout.cellCenterX(section, col, scrollPx)
            if (centerX < clip.left - cellW || centerX > clip.right + cellW) continue
            for (row in 0 until rows) {
                val itemIndex = if (section.rowMajor) {
                    row * section.columnCount + col
                } else {
                    col * rows + row
                }
                if (itemIndex >= section.emoji.size) break
                val centerY = layout.cellCenterY(row)
                val glyph = section.emoji[itemIndex]
                val fittedSize = fittedGlyphSize(glyph, metrics.glyphSizePx, maxGlyphWidth)
                if (fittedSize != metrics.glyphSizePx) {
                    paints.text.textSize = fittedSize
                    paints.text.getFontMetrics(fm)
                    val scaledBaseline = -(fm.ascent + fm.descent) / 2f
                    canvas.save()
                    canvas.clipRect(
                        centerX - cellHalfW,
                        centerY - cellHalfH,
                        centerX + cellHalfW,
                        centerY + cellHalfH,
                    )
                    canvas.drawText(glyph, centerX, centerY + scaledBaseline, paints.text)
                    canvas.restore()
                    paints.text.textSize = metrics.glyphSizePx
                } else {
                    canvas.drawText(glyph, centerX, centerY + baselineOffset, paints.text)
                }
            }
        }
    }

    private fun ensureFittedGlyphCache(glyphSizePx: Float, maxGlyphWidth: Float) {
        if (cachedFitGlyphSizePx == glyphSizePx && cachedFitMaxWidthPx == maxGlyphWidth) return
        cachedFitGlyphSizePx = glyphSizePx
        cachedFitMaxWidthPx = maxGlyphWidth
        cachedBaseSizeBoxed = glyphSizePx
        fittedGlyphSizes.clear()
    }

    private fun fittedGlyphSize(glyph: String, glyphSizePx: Float, maxGlyphWidth: Float): Float {
        fittedGlyphSizes[glyph]?.let { return it }
        val fitted = KeyboardText.fitTextSize(
            paint = paints.text,
            text = glyph,
            baseSizePx = glyphSizePx,
            maxWidthPx = maxGlyphWidth,
            minScale = 0.45f,
        )
        fittedGlyphSizes[glyph] = if (fitted == glyphSizePx) cachedBaseSizeBoxed else fitted
        return fitted
    }

    private fun drawBottomBar(
        canvas: Canvas,
        metrics: EmojiPageMetrics,
        theme: KeyboardTheme,
        layout: EmojiPageLayout,
        activeCategory: EmojiCategory,
        returnPressed: Boolean,
        deletePressed: Boolean,
        background: Int,
    ) {
        val cy = metrics.controlCenterYPx

        FullPageBottomBar.drawReturnIcon(
            canvas = canvas,
            paints = paints,
            metrics = metrics,
            theme = theme,
            pressed = returnPressed,
        )

        val categories = layout.categories
        val count = categories.size
        for (index in 0 until count) {
            val category = categories[index]
            val cx = metrics.categoryCenterX(index, count)
            val selected = category == activeCategory
            if (selected) {
                FullPageBottomBar.drawTabSelectionCircle(canvas, paints, metrics, theme, cx)
            }
            EmojiCategoryIcons.draw(
                canvas = canvas,
                category = category,
                centerX = cx,
                centerY = cy,
                sizePx = metrics.categoryIconSizePx,
                strokePx = metrics.categoryIconStrokePx,
                color = if (selected) theme.text else theme.emojiIcon,
                alpha = 255,
                path = paints.iconPath,
                rect = paints.iconRect,
                strokePaint = paints.icon,
                fillPaint = paints.fill,
            )
        }

        KeyIcons.drawDelete(
            canvas = canvas,
            centerX = metrics.deleteCenterXPx,
            centerY = cy,
            widthPx = metrics.deleteWidthPx,
            heightPx = metrics.deleteHeightPx,
            strokePx = metrics.deleteStrokePx,
            pressed = deletePressed,
            color = theme.emojiIcon,
            punchColor = background,
            alpha = 255,
            path = paints.iconPath,
            paint = paints.icon,
        )
    }
}
