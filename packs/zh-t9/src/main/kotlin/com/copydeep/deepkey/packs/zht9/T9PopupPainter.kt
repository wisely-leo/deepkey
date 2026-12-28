package com.copydeep.deepkey.packs.zht9

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.theme.FloatingSurfaceShadows
import com.copydeep.deepkey.keyboard.theme.KeyboardGlyphs
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardText
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the two iOS 18 Chinese T9 floating overlays onto the shared
 * [com.copydeep.deepkey.keyboard.popup.OverlayPopupWindow] canvas (in
 * [com.copydeep.deepkey.keyboard.KeyboardView] local coordinates):
 *  - Cross / inverted-T long-press popup (seamless unified surface with ambient
 *    + contact shadows, system-blue selected cell, and optical glyph centering).
 *  - 4-way flick pointed bubble (rounded pentagon with beak pointing back into
 *    the blank pressed source key).
 *
 * Reuses [FloatingSurfaceShadows], [KeyboardGlyphs], and [KeyboardPaints] with
 * zero per-frame allocations in `onDraw`.
 */
internal class T9PopupPainter(
    private val paints: KeyboardPaints,
    private val tuning: KeyboardTuning,
    private val shadows: FloatingSurfaceShadows = FloatingSurfaceShadows(),
) {

    private val silhouettePath = Path()
    private val crossPath = Path()
    private var cachedCrossCells: T9CrossPopupCells? = null
    private var cachedCrossCornerR = -1f
    private var cachedBubbleKeyBounds: T9Rect? = null
    private var cachedBubbleDirection: T9FlickDirection? = null
    private var cachedBubbleScaleX = Float.NaN
    private var cachedBubbleVisualPt = Float.NaN
    private var cachedBubbleLandscape = false
    private var cachedBubbleMinX = Float.NaN
    private var cachedBubbleMaxX = Float.NaN
    private var cachedBubbleTextCenterX = 0f
    private var cachedBubbleTextCenterY = 0f
    private val polyX = FloatArray(5)
    private val polyY = FloatArray(5)
    private val polyR = FloatArray(5)

    fun drawCrossPopup(
        canvas: Canvas,
        state: T9CrossPopupState,
        t9Metrics: T9Metrics,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        val cells = state.cells
        val cornerR = min(
            CROSS_CORNER_RADIUS_PT * t9Metrics.visualPtPx,
            min(cells.center.width, cells.center.height) * 0.25f,
        )
        if (cachedCrossCells != cells || cachedCrossCornerR != cornerR) {
            cachedCrossCells = cells
            cachedCrossCornerR = cornerR
            buildCrossPath(crossPath, cells, cornerR)
        }

        shadows.ensure(theme, metrics.appearance.elevation)
        shadows.drawCardElevation(canvas, crossPath)

        // Highlight the selected cell (center or active arm) clipped to the
        // unified cross silhouette so outer corners stay seamless. When selection
        // is NONE (dragged past cancel threshold), no cell is highlighted.
        val selectedRect = cells.rectFor(state.selection)
        if (selectedRect != null) {
            canvas.save()
            canvas.clipPath(crossPath)
            paints.fill.style = Paint.Style.FILL
            paints.fill.color = theme.accentSelected
            paints.fill.alpha = 255
            canvas.drawRect(
                selectedRect.left,
                selectedRect.top,
                selectedRect.right,
                selectedRect.bottom,
                paints.fill,
            )
            canvas.restore()
        }

        // Center cell label (original key face, e.g. "ABC", "PQRS", ",。?!")
        // enlarges to match the surrounding arm glyphs (auto-fits when wide).
        val armFontSize = t9Metrics.digitFontSizePx
        val centerColor = if (state.selection == T9CrossPopupSelection.CENTER) theme.onAccent else theme.text
        drawCenteredLabel(
            canvas = canvas,
            label = state.keyLabel,
            rect = cells.center,
            fontSizePx = armFontSize,
            color = centerColor,
            insetPx = metrics.appearance.cap.labelInsetPx,
        )

        // Direction arm labels.
        if (cells.left.width > 0.5f) {
            drawArmGlyph(canvas, state.directions.left.displayLabel, cells.left, armFontSize, state.selection == T9CrossPopupSelection.LEFT, theme)
        }
        drawArmGlyph(canvas, state.directions.up.displayLabel, cells.up, armFontSize, state.selection == T9CrossPopupSelection.UP, theme)
        if (cells.right.width > 0.5f) {
            drawArmGlyph(canvas, state.directions.right.displayLabel, cells.right, armFontSize, state.selection == T9CrossPopupSelection.RIGHT, theme)
        }
        val downOption = state.directions.down
        val downRect = cells.down
        if (downOption != null && downRect != null) {
            drawArmGlyph(canvas, downOption.displayLabel, downRect, armFontSize, state.selection == T9CrossPopupSelection.DOWN, theme)
        }
    }

    fun drawFlickBubble(
        canvas: Canvas,
        state: T9FlickBubbleState,
        t9Metrics: T9Metrics,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        val key = state.keyBounds
        val sx = t9Metrics.scaleX
        val sy = t9Metrics.visualPtPx
        val landscape = t9Metrics.isLandscape
        val minX = t9Metrics.keyContentLeftPx
        val maxX = t9Metrics.keyContentRightPx
        val fontScale = if (landscape) LANDSCAPE_BUBBLE_FONT_SCALE else BUBBLE_FONT_SCALE

        if (cachedBubbleKeyBounds != key ||
            cachedBubbleDirection != state.direction ||
            cachedBubbleScaleX != sx ||
            cachedBubbleVisualPt != sy ||
            cachedBubbleLandscape != landscape ||
            cachedBubbleMinX != minX ||
            cachedBubbleMaxX != maxX
        ) {
            cachedBubbleKeyBounds = key
            cachedBubbleDirection = state.direction
            cachedBubbleScaleX = sx
            cachedBubbleVisualPt = sy
            cachedBubbleLandscape = landscape
            cachedBubbleMinX = minX
            cachedBubbleMaxX = maxX

            val cornerR = BUBBLE_CORNER_RADIUS_PT * sy
            val tipR = BUBBLE_TIP_RADIUS_PT * sy
            val horizBodyW = (if (landscape) LANDSCAPE_HORIZ_BUBBLE_BODY_W_PT else HORIZ_BUBBLE_BODY_W_PT) * sx
            val horizBodyH = (if (landscape) LANDSCAPE_HORIZ_BUBBLE_BODY_H_PT else HORIZ_BUBBLE_BODY_H_PT) * sy
            val horizBeak = (if (landscape) LANDSCAPE_HORIZ_BUBBLE_BEAK_PT else HORIZ_BUBBLE_BEAK_PT) * sx
            val horizTipInset = (if (landscape) LANDSCAPE_HORIZ_TIP_INSET_PT else HORIZ_TIP_INSET_PT) * sx
            val vertBodyW = (if (landscape) LANDSCAPE_VERT_BUBBLE_BODY_W_PT else VERT_BUBBLE_BODY_W_PT) * sx
            val vertBodyH = (if (landscape) LANDSCAPE_VERT_BUBBLE_BODY_H_PT else VERT_BUBBLE_BODY_H_PT) * sy
            val vertBeak = (if (landscape) LANDSCAPE_VERT_BUBBLE_BEAK_PT else VERT_BUBBLE_BEAK_PT) * sy
            val vertTipInset = (if (landscape) LANDSCAPE_VERT_TIP_INSET_PT else VERT_TIP_INSET_PT) * sy

            when (state.direction) {
                T9FlickDirection.LEFT -> {
                    val tipX = key.left + horizTipInset
                    val rawLeft = tipX - horizBeak - horizBodyW
                    val bodyLeft = max(minX, rawLeft)
                    val bodyRight = max(bodyLeft + horizBodyW * 0.5f, tipX - horizBeak)
                    val bodyTop = key.centerY - horizBodyH * 0.5f
                    val bodyBottom = bodyTop + horizBodyH
                    setPentagon(
                        bodyLeft, bodyTop, cornerR,
                        bodyRight, bodyTop, cornerR,
                        tipX, key.centerY, tipR,
                        bodyRight, bodyBottom, cornerR,
                        bodyLeft, bodyBottom, cornerR,
                    )
                    cachedBubbleTextCenterX = (bodyLeft + bodyRight) * 0.5f
                    cachedBubbleTextCenterY = key.centerY
                }

                T9FlickDirection.RIGHT -> {
                    val tipX = key.right - horizTipInset
                    val rawRight = tipX + horizBeak + horizBodyW
                    val bodyRight = min(maxX, rawRight)
                    val bodyLeft = min(bodyRight - horizBodyW * 0.5f, tipX + horizBeak)
                    val bodyTop = key.centerY - horizBodyH * 0.5f
                    val bodyBottom = bodyTop + horizBodyH
                    setPentagon(
                        bodyLeft, bodyTop, cornerR,
                        bodyRight, bodyTop, cornerR,
                        bodyRight, bodyBottom, cornerR,
                        bodyLeft, bodyBottom, cornerR,
                        tipX, key.centerY, tipR,
                    )
                    cachedBubbleTextCenterX = (bodyLeft + bodyRight) * 0.5f
                    cachedBubbleTextCenterY = key.centerY
                }

                T9FlickDirection.UP -> {
                    val bodyLeft = (key.centerX - vertBodyW * 0.5f).coerceIn(minX, max(minX, maxX - vertBodyW))
                    val bodyRight = bodyLeft + vertBodyW
                    val tipY = key.top + vertTipInset
                    val bodyBottom = tipY - vertBeak
                    val bodyTop = bodyBottom - vertBodyH
                    val vertCornerR = min(cornerR, vertBodyW * 0.45f)
                    val tipX = key.centerX.coerceIn(bodyLeft + vertCornerR, bodyRight - vertCornerR)
                    setPentagon(
                        bodyLeft, bodyTop, vertCornerR,
                        bodyRight, bodyTop, vertCornerR,
                        bodyRight, bodyBottom, vertCornerR,
                        tipX, tipY, tipR,
                        bodyLeft, bodyBottom, vertCornerR,
                    )
                    cachedBubbleTextCenterX = (bodyLeft + bodyRight) * 0.5f
                    cachedBubbleTextCenterY = (bodyTop + bodyBottom) * 0.5f
                }

                T9FlickDirection.DOWN -> {
                    val bodyLeft = (key.centerX - vertBodyW * 0.5f).coerceIn(minX, max(minX, maxX - vertBodyW))
                    val bodyRight = bodyLeft + vertBodyW
                    val tipY = key.bottom - vertTipInset
                    val bodyTop = tipY + vertBeak
                    val bodyBottom = bodyTop + vertBodyH
                    val vertCornerR = min(cornerR, vertBodyW * 0.45f)
                    val tipX = key.centerX.coerceIn(bodyLeft + vertCornerR, bodyRight - vertCornerR)
                    setPentagon(
                        bodyLeft, bodyTop, vertCornerR,
                        tipX, tipY, tipR,
                        bodyRight, bodyTop, vertCornerR,
                        bodyRight, bodyBottom, vertCornerR,
                        bodyLeft, bodyBottom, vertCornerR,
                    )
                    cachedBubbleTextCenterX = (bodyLeft + bodyRight) * 0.5f
                    cachedBubbleTextCenterY = (bodyTop + bodyBottom) * 0.5f
                }
            }

            buildRoundedPolygon(silhouettePath, polyX, polyY, polyR, 5)
        }

        shadows.ensure(theme, metrics.appearance.elevation)
        shadows.drawCardElevation(canvas, silhouettePath)

        KeyboardGlyphs.drawOpticalGlyph(
            canvas = canvas,
            label = state.option.displayLabel,
            centerX = cachedBubbleTextCenterX,
            centerY = cachedBubbleTextCenterY,
            baseFontSizePx = t9Metrics.digitFontSizePx * fontScale,
            color = theme.text,
            alpha = 255,
            textPaint = paints.text,
            barPaint = paints.icon,
            typefaceRegular = paints.typefaceRegular,
            typefaceMedium = paints.typefaceMedium,
            typography = tuning.typography,
            bounds = paints.textBounds,
            fontMetrics = paints.fontMetrics,
            verticalAlignment = KeyboardGlyphs.VerticalAlignment.INK_FOR_SCALED,
        )
    }

    private fun drawArmGlyph(
        canvas: Canvas,
        label: String,
        rect: T9Rect,
        fontSizePx: Float,
        selected: Boolean,
        theme: KeyboardTheme,
    ) {
        KeyboardGlyphs.drawOpticalGlyph(
            canvas = canvas,
            label = label,
            centerX = rect.centerX,
            centerY = rect.centerY,
            baseFontSizePx = fontSizePx,
            color = if (selected) theme.onAccent else theme.text,
            alpha = 255,
            textPaint = paints.text,
            barPaint = paints.icon,
            typefaceRegular = paints.typefaceRegular,
            typefaceMedium = paints.typefaceMedium,
            typography = tuning.typography,
            bounds = paints.textBounds,
            fontMetrics = paints.fontMetrics,
            verticalAlignment = KeyboardGlyphs.VerticalAlignment.INK_FOR_SCALED,
        )
    }

    private fun drawCenteredLabel(
        canvas: Canvas,
        label: String,
        rect: T9Rect,
        fontSizePx: Float,
        color: Int,
        insetPx: Float,
    ) {
        if (label.isEmpty()) return
        paints.text.typeface = paints.typefaceRegular
        paints.text.color = color
        paints.text.alpha = 255
        KeyboardText.drawFittedCentered(
            canvas = canvas,
            paint = paints.text,
            text = label,
            centerX = rect.centerX,
            centerY = rect.centerY,
            baseSizePx = fontSizePx,
            maxWidthPx = max(0f, rect.width - insetPx * 2f),
            bounds = paints.textBounds,
            fontMetrics = paints.fontMetrics,
        )
    }

    private fun setPentagon(
        x0: Float, y0: Float, r0: Float,
        x1: Float, y1: Float, r1: Float,
        x2: Float, y2: Float, r2: Float,
        x3: Float, y3: Float, r3: Float,
        x4: Float, y4: Float, r4: Float,
    ) {
        polyX[0] = x0; polyY[0] = y0; polyR[0] = r0
        polyX[1] = x1; polyY[1] = y1; polyR[1] = r1
        polyX[2] = x2; polyY[2] = y2; polyR[2] = r2
        polyX[3] = x3; polyY[3] = y3; polyR[3] = r3
        polyX[4] = x4; polyY[4] = y4; polyR[4] = r4
    }

    private fun buildCrossPath(path: Path, cells: T9CrossPopupCells, r: Float) {
        val c = cells.center
        val l = cells.left
        val u = cells.up
        val rt = cells.right
        val d = cells.down
        val hasLeft = l.width > 0.5f
        val hasRight = rt.width > 0.5f
        val rUp = min(r, min(u.width * 0.5f, max(0f, u.height)))
        val rRight = if (hasRight) min(r, min(rt.width, rt.height * 0.5f)) else 0f
        val rLeft = if (hasLeft) min(r, min(l.width, l.height * 0.5f)) else 0f
        val rDown = if (d != null) min(r, min(d.width * 0.5f, max(0f, d.height))) else 0f
        val rCenterBottom = min(r, min(c.width, c.height) * 0.5f)
        path.reset()
        // Top arm (top-left -> top-right -> down to center top-right)
        path.moveTo(u.left + rUp, u.top)
        path.lineTo(u.right - rUp, u.top)
        path.quadTo(u.right, u.top, u.right, u.top + rUp)
        path.lineTo(c.right, c.top)
        // Right arm (skipped cleanly if collapsed to zero width)
        if (hasRight) {
            path.lineTo(rt.right - rRight, rt.top)
            path.quadTo(rt.right, rt.top, rt.right, rt.top + rRight)
            path.lineTo(rt.right, rt.bottom - rRight)
            path.quadTo(rt.right, rt.bottom, rt.right - rRight, rt.bottom)
        } else if (d == null) {
            path.lineTo(c.right, c.bottom - rCenterBottom)
            path.quadTo(c.right, c.bottom, c.right - rCenterBottom, c.bottom)
        }
        if (d != null) {
            // 4-arm cross: down arm
            path.lineTo(c.right, c.bottom)
            path.lineTo(d.right, d.bottom - rDown)
            path.quadTo(d.right, d.bottom, d.right - rDown, d.bottom)
            path.lineTo(d.left + rDown, d.bottom)
            path.quadTo(d.left, d.bottom, d.left, d.bottom - rDown)
            path.lineTo(c.left, c.bottom)
        }
        // Left arm (skipped cleanly if collapsed to zero width)
        if (hasLeft) {
            path.lineTo(l.left + rLeft, l.bottom)
            path.quadTo(l.left, l.bottom, l.left, l.bottom - rLeft)
            path.lineTo(l.left, l.top + rLeft)
            path.quadTo(l.left, l.top, l.left + rLeft, l.top)
            path.lineTo(c.left, c.top)
        } else if (d == null) {
            path.lineTo(c.left + rCenterBottom, c.bottom)
            path.quadTo(c.left, c.bottom, c.left, c.bottom - rCenterBottom)
            path.lineTo(c.left, c.top)
        } else {
            path.lineTo(c.left, c.top)
        }
        // Up arm left edge back to start
        path.lineTo(u.left, u.top + rUp)
        path.quadTo(u.left, u.top, u.left + rUp, u.top)
        path.close()
    }

    private fun buildRoundedPolygon(
        path: Path,
        xs: FloatArray,
        ys: FloatArray,
        radii: FloatArray,
        count: Int,
    ) {
        path.reset()
        for (i in 0 until count) {
            val prev = (i + count - 1) % count
            val next = (i + 1) % count
            val vx = xs[i]
            val vy = ys[i]
            val dx1 = xs[prev] - vx
            val dy1 = ys[prev] - vy
            val len1 = hypot(dx1, dy1)
            val dx2 = xs[next] - vx
            val dy2 = ys[next] - vy
            val len2 = hypot(dx2, dy2)
            val r = min(radii[i], min(len1, len2) * 0.45f)
            val sx = if (len1 > 0f) vx + dx1 * (r / len1) else vx
            val sy = if (len1 > 0f) vy + dy1 * (r / len1) else vy
            val ex = if (len2 > 0f) vx + dx2 * (r / len2) else vx
            val ey = if (len2 > 0f) vy + dy2 * (r / len2) else vy
            if (i == 0) {
                path.moveTo(sx, sy)
            } else {
                path.lineTo(sx, sy)
            }
            path.quadTo(vx, vy, ex, ey)
        }
        path.close()
    }

    companion object {
        private const val CROSS_CORNER_RADIUS_PT = 8f
        private const val BUBBLE_CORNER_RADIUS_PT = 9f
        private const val BUBBLE_TIP_RADIUS_PT = 6f
        private const val BUBBLE_FONT_SCALE = 1.08f
        private const val LANDSCAPE_BUBBLE_FONT_SCALE = 1.14f

        // Measured from iOS 18 portrait T9 flick screenshots (440pt reference).
        private const val HORIZ_BUBBLE_BODY_W_PT = 86f
        private const val HORIZ_BUBBLE_BODY_H_PT = 58f
        private const val HORIZ_BUBBLE_BEAK_PT = 24f
        private const val HORIZ_TIP_INSET_PT = 26f

        private const val VERT_BUBBLE_BODY_W_PT = 94f
        private const val VERT_BUBBLE_BODY_H_PT = 52f
        private const val VERT_BUBBLE_BEAK_PT = 14f
        private const val VERT_TIP_INSET_PT = 10f

        // Measured from iOS 18 landscape T9 flick screenshots (715pt reference).
        private const val LANDSCAPE_HORIZ_BUBBLE_BODY_W_PT = 91.7f
        private const val LANDSCAPE_HORIZ_BUBBLE_BODY_H_PT = 49.3f
        private const val LANDSCAPE_HORIZ_BUBBLE_BEAK_PT = 18.2f
        private const val LANDSCAPE_HORIZ_TIP_INSET_PT = 19.8f

        private const val LANDSCAPE_VERT_BUBBLE_BODY_W_PT = 98f
        private const val LANDSCAPE_VERT_BUBBLE_BODY_H_PT = 49f
        private const val LANDSCAPE_VERT_BUBBLE_BEAK_PT = 6.3f
        private const val LANDSCAPE_VERT_TIP_INSET_PT = 7.5f

        /** Vertical margin needed above/below the T9 key area to fit row-0/row-3 popups without clipping. */
        fun maxVerticalOverhangPx(t9Metrics: T9Metrics): Float {
            val bubbleExtent = if (t9Metrics.isLandscape) {
                (LANDSCAPE_VERT_BUBBLE_BODY_H_PT + LANDSCAPE_VERT_BUBBLE_BEAK_PT) * t9Metrics.visualPtPx
            } else {
                (VERT_BUBBLE_BODY_H_PT + VERT_BUBBLE_BEAK_PT) * t9Metrics.visualPtPx
            }
            return max(t9Metrics.rowPitchPx * 1.15f, bubbleExtent)
        }
    }
}
