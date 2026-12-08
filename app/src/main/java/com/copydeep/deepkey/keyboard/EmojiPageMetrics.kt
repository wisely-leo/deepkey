package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.style.EmojiPageSpec
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.VerticalMetrics
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pixel geometry of the full-page emoji and clipboard pickers. Both match the
 * bar-visible regular keyboard height so switching from regular pages never
 * resizes the IME window, and both share a symmetric bottom control bar
 * anchored to the orientation's work area.
 */
data class EmojiPageMetrics(
    val contentWidthPx: Float,
    val scale: Float,
    val columns: Int,
    val rows: Int,
    val cellWidthPx: Float,
    val cellHeightPx: Float,
    val gridLeftPx: Float,
    val gridTopPx: Float,
    val gridWidthPx: Float,
    val gridHeightPx: Float,
    val sectionGapPx: Float,
    val glyphSizePx: Float,
    val controlBarTopPx: Float,
    val controlBarHeightPx: Float,
    val bottomAreaTopPx: Float,
    val bottomAreaHeightPx: Float,
    val totalHeightPx: Int,
    val returnCenterXPx: Float,
    val returnIconWidthPx: Float,
    val returnIconHeightPx: Float,
    val returnIconStrokePx: Float,
    val labelFontSizePx: Float,
    val deleteCenterXPx: Float,
    val deleteWidthPx: Float,
    val deleteHeightPx: Float,
    val deleteStrokePx: Float,
    val trashIconWidthPx: Float,
    val trashIconHeightPx: Float,
    val trashIconStrokePx: Float,
    val sendUpIconWidthPx: Float,
    val sendUpIconHeightPx: Float,
    val sendUpIconStrokePx: Float,
    val categoryBarLeftPx: Float,
    val categoryBarRightPx: Float,
    val categoryIconSizePx: Float,
    val categoryIconStrokePx: Float,
    val categorySelectedRadiusPx: Float,
    val pressedRadiusPx: Float,
    val controlCenterYPx: Float,
    val returnHitRadiusPx: Float = 30f * scale,
    val deleteHitRadiusPx: Float = 30f * scale,
    val clearHitRadiusPx: Float = 34f * scale,
) {
    fun isInControlBar(y: Float): Boolean =
        y >= controlBarTopPx && y <= controlBarTopPx + controlBarHeightPx

    fun hitReturnControl(x: Float, y: Float): Boolean =
        isInControlBar(y) && abs(x - returnCenterXPx) <= returnHitRadiusPx

    fun hitDeleteControl(x: Float, y: Float): Boolean =
        isInControlBar(y) && abs(x - deleteCenterXPx) <= deleteHitRadiusPx

    fun hitClearControl(x: Float, y: Float): Boolean =
        isInControlBar(y) && abs(x - deleteCenterXPx) <= clearHitRadiusPx

    /** Center X of category slot [index] out of [count] evenly spaced icons. */
    fun categoryCenterX(index: Int, count: Int): Float {
        if (count <= 0) return (categoryBarLeftPx + categoryBarRightPx) / 2f
        val barWidth = max(0f, categoryBarRightPx - categoryBarLeftPx)
        val slotWidth = barWidth / count
        return categoryBarLeftPx + (index + 0.5f) * slotWidth
    }

    /** Category index under ([x], [y]) in the bottom bar, or -1 if outside. */
    fun categoryIndexAt(x: Float, y: Float, count: Int): Int {
        if (count <= 0 || !isInControlBar(y)) return -1
        if (x < categoryBarLeftPx || x > categoryBarRightPx) return -1
        return categoryIndexForX(x, count)
    }

    /** Category index corresponding to [x] while scrubbing along the category bar. */
    fun categoryIndexForX(x: Float, count: Int): Int {
        if (count <= 0) return -1
        val barWidth = max(1f, categoryBarRightPx - categoryBarLeftPx)
        val slotWidth = barWidth / count
        return floor((x - categoryBarLeftPx) / slotWidth).toInt().coerceIn(0, count - 1)
    }

    companion object {
        fun compute(
            environment: KeyboardEnvironment,
            spec: EmojiPageSpec,
            /** Regular-page key area, used as the landscape work area. */
            keyboardContentLeftPx: Float = -1f,
            keyboardContentWidthPx: Float = -1f,
            /**
             * Vertical metrics of the bar-visible regular keyboard. When
             * provided, the full-page picker adopts its exact total height so
             * switching from a regular page does not resize the IME window.
             */
            targetVertical: VerticalMetrics? = null,
            keyFontScale: Float = environment.settings.effectiveKeyFontScale,
        ): EmojiPageMetrics {
            val safeKeyFontScale = if (keyFontScale.isFinite() && keyFontScale > 0f) keyFontScale else 1f
            val contentWidth = max(environment.windowWidthPx, 1).toFloat()
            val safeColumns = max(1, spec.columns)
            val safeRows = max(1, spec.rows)
            val safeReferenceWidthPt = if (spec.referenceWidthPt > 0f) {
                spec.referenceWidthPt
            } else {
                1f
            }

            // Anchor both grid and symmetric bottom bar to the orientation's
            // work area: full width in portrait, centered 715pt block (or full
            // window in narrow split-screen) in landscape.
            val anchorLeft: Float
            val anchorWidth: Float
            val gridWidth: Float
            val gridLeft: Float
            val cellWidth: Float
            if (environment.isLandscape &&
                keyboardContentWidthPx > 0f &&
                keyboardContentLeftPx >= 0f
            ) {
                anchorWidth = min(keyboardContentWidthPx, contentWidth)
                anchorLeft = keyboardContentLeftPx.coerceIn(
                    0f,
                    max(0f, contentWidth - anchorWidth),
                )
                gridWidth = anchorWidth
                gridLeft = anchorLeft
                cellWidth = gridWidth / safeColumns
            } else {
                anchorLeft = 0f
                anchorWidth = contentWidth
                val rawScale = anchorWidth / safeReferenceWidthPt
                val rawGridWidth = safeColumns * spec.cellWidthPt * rawScale
                gridWidth = min(rawGridWidth, contentWidth)
                cellWidth = gridWidth / safeColumns
                gridLeft = (contentWidth - gridWidth) / 2f
            }
            val scale = anchorWidth / safeReferenceWidthPt

            val gridTop: Float
            val gridHeight: Float
            val cellHeight: Float
            val controlBarTop: Float
            val controlBarHeight: Float
            val bottomAreaTop: Float
            val bottomAreaHeight: Float
            val totalHeightPx: Int
            val controlCenterY: Float
            val glyphScale: Float
            val iconScale: Float

            if (targetVertical != null) {
                totalHeightPx = targetVertical.totalHeightPx
                if (spec.bottomAreaHeightPt > 0f) {
                    // Portrait: anchor the bottom accessory area and control
                    // row to the regular keyboard's bottom row so they line up
                    // directly, and let the grid absorb the remaining height.
                    val verticalScale = targetVertical.scaleY
                    bottomAreaTop = min(
                        totalHeightPx.toFloat(),
                        targetVertical.keyAreaTopPx + targetVertical.keyAreaHeightPx,
                    )
                    bottomAreaHeight = max(0f, totalHeightPx - bottomAreaTop)
                    controlBarHeight = targetVertical.keyHeightPx
                    controlBarTop = max(0f, bottomAreaTop - controlBarHeight)
                    gridTop = spec.topPaddingPt * verticalScale
                    gridHeight = max(0f, controlBarTop - gridTop)
                    cellHeight = gridHeight / safeRows
                    controlCenterY = controlBarTop + controlBarHeight / 2f
                    glyphScale = min(scale, verticalScale)
                    iconScale = min(scale, verticalScale)
                } else {
                    // Landscape: anchor grid and control scaling to the default
                    // bar-visible height so user bottom-spacing overrides lift
                    // or lower the whole page cleanly without stretching cells.
                    val refTotalPt = spec.topPaddingPt +
                        safeRows * spec.cellHeightPt +
                        spec.controlBarHeightPt
                    val bodyHeightPx = targetVertical.keyAreaTopPx + targetVertical.keyAreaHeightPx
                    val defaultTotalHeightPx =
                        (bodyHeightPx + targetVertical.defaultBottomAreaHeightPx).toInt()
                    val verticalScale = if (refTotalPt > 0f) {
                        defaultTotalHeightPx / refTotalPt
                    } else {
                        scale
                    }
                    gridTop = spec.topPaddingPt * verticalScale
                    val defaultControlBarHeight = spec.controlBarHeightPt * verticalScale
                    val extraBottomPx = max(
                        0f,
                        targetVertical.bottomAreaHeightPx - targetVertical.defaultBottomAreaHeightPx,
                    )
                    bottomAreaTop = max(gridTop, totalHeightPx - extraBottomPx)
                    bottomAreaHeight = max(0f, totalHeightPx - bottomAreaTop)
                    val shrinkPx = max(
                        0f,
                        targetVertical.defaultBottomAreaHeightPx - targetVertical.bottomAreaHeightPx,
                    )
                    controlBarHeight = max(
                        0f,
                        min(bottomAreaTop - gridTop, defaultControlBarHeight - shrinkPx),
                    )
                    controlBarTop = max(gridTop, bottomAreaTop - controlBarHeight)
                    gridHeight = max(0f, controlBarTop - gridTop)
                    cellHeight = gridHeight / safeRows
                    controlCenterY = controlBarTop + min(
                        spec.controlCenterOffsetPt * verticalScale,
                        controlBarHeight / 2f,
                    )
                    glyphScale = min(scale, verticalScale)
                    iconScale = min(scale, verticalScale)
                }
            } else {
                cellHeight = spec.cellHeightPt * scale
                gridTop = spec.topPaddingPt * scale
                gridHeight = safeRows * cellHeight
                controlBarTop = gridTop + gridHeight
                controlBarHeight = spec.controlBarHeightPt * scale
                bottomAreaTop = controlBarTop + controlBarHeight
                bottomAreaHeight = spec.bottomAreaHeightPt * scale
                totalHeightPx = ceil(bottomAreaTop + bottomAreaHeight).toInt()
                controlCenterY = if (spec.bottomAreaHeightPt > 0f) {
                    controlBarTop + controlBarHeight / 2f
                } else {
                    controlBarTop + spec.controlCenterOffsetPt * scale
                }
                glyphScale = scale
                iconScale = scale
            }

            val maxCellDim = min(cellWidth, cellHeight)
            val glyphSizePx = if (maxCellDim > 0f) {
                min(spec.glyphSizePt * glyphScale, maxCellDim * 0.88f)
            } else {
                spec.glyphSizePt * glyphScale
            }

            val anchorRight = anchorLeft + anchorWidth
            val returnCenterX = (anchorLeft + spec.sideControlInsetPt * scale)
                .coerceIn(anchorLeft, anchorRight)
            val deleteCenterX = (anchorRight - spec.sideControlInsetPt * scale)
                .coerceIn(anchorLeft, anchorRight)
            val categoryLeft = (anchorLeft + spec.categoryBarInsetPt * scale)
                .coerceIn(returnCenterX, anchorRight)
            val categoryRight = (anchorRight - spec.categoryBarInsetPt * scale)
                .coerceIn(categoryLeft, deleteCenterX)
            val maxSelectedRadius = min(
                controlBarHeight * 0.46f,
                max(1f, (categoryRight - categoryLeft) / 18f),
            )
            val categorySelectedRadius = min(
                spec.categorySelectedRadiusPt * iconScale,
                maxSelectedRadius,
            )

            return EmojiPageMetrics(
                contentWidthPx = contentWidth,
                scale = scale,
                columns = safeColumns,
                rows = safeRows,
                cellWidthPx = cellWidth,
                cellHeightPx = cellHeight,
                gridLeftPx = gridLeft,
                gridTopPx = gridTop,
                gridWidthPx = gridWidth,
                gridHeightPx = gridHeight,
                sectionGapPx = spec.sectionGapPt * scale,
                glyphSizePx = glyphSizePx,
                controlBarTopPx = controlBarTop,
                controlBarHeightPx = controlBarHeight,
                bottomAreaTopPx = bottomAreaTop,
                bottomAreaHeightPx = bottomAreaHeight,
                totalHeightPx = totalHeightPx,
                returnCenterXPx = returnCenterX,
                returnIconWidthPx = spec.returnIconWidthPt * iconScale,
                returnIconHeightPx = spec.returnIconHeightPt * iconScale,
                returnIconStrokePx = spec.returnIconStrokePt * iconScale,
                labelFontSizePx = spec.labelFontPt * iconScale * safeKeyFontScale,
                deleteCenterXPx = deleteCenterX,
                deleteWidthPx = spec.deleteWidthPt * iconScale,
                deleteHeightPx = spec.deleteHeightPt * iconScale,
                deleteStrokePx = spec.deleteStrokePt * iconScale,
                trashIconWidthPx = spec.trashIconWidthPt * iconScale,
                trashIconHeightPx = spec.trashIconHeightPt * iconScale,
                trashIconStrokePx = spec.trashIconStrokePt * iconScale,
                sendUpIconWidthPx = spec.sendUpIconWidthPt * iconScale,
                sendUpIconHeightPx = spec.sendUpIconHeightPt * iconScale,
                sendUpIconStrokePx = spec.sendUpIconStrokePt * iconScale,
                categoryBarLeftPx = categoryLeft,
                categoryBarRightPx = categoryRight,
                categoryIconSizePx = spec.categoryIconSizePt * iconScale,
                categoryIconStrokePx = spec.categoryIconStrokePt * iconScale,
                categorySelectedRadiusPx = categorySelectedRadius,
                pressedRadiusPx = min(cellWidth, cellHeight) * spec.pressedRadiusRatio,
                controlCenterYPx = controlCenterY,
                returnHitRadiusPx = spec.returnHitRadiusPt * scale,
                deleteHitRadiusPx = spec.deleteHitRadiusPt * scale,
                clearHitRadiusPx = spec.clearHitRadiusPt * scale,
            )
        }
    }
}
