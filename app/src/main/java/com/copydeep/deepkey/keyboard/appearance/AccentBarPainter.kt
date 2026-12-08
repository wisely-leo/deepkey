package com.copydeep.deepkey.keyboard.appearance

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import com.copydeep.deepkey.keyboard.AccentGeometry
import com.copydeep.deepkey.keyboard.KeyboardGlyphs
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.SystemTypefaces
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max
import kotlin.math.min

/**
 * Self-contained renderer for the iOS 18 long-press accent bar.
 *
 * Mirrors [CalloutPainter]'s layered elevation architecture (no hard border
 * outline, zero soft shadow leaking below the key cap):
 *  1. Crisp `1pt` key-bottom shadow strip directly underneath the key cell.
 *  2. Wide soft ambient drop shadow cast by a shortened upper silhouette whose
 *     Gaussian blur decays cleanly before reaching `keyBottom`.
 *  3. Tight `1pt` contact shadow around the complete continuous silhouette.
 *  4. Solid panel fill, continuous-squircle blue selection pill, shared-baseline
 *     candidate glyphs, and optional Chinese width badge (`半`/`全`).
 */
internal class AccentBarPainter(
    private val tuning: KeyboardTuning = KeyboardTuning.Default,
) {

    private val shadows = FloatingSurfaceShadows()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }

    private val path = Path()
    private val pillPath = Path()
    private val textBounds = Rect()
    private val fontMetrics = Paint.FontMetrics()
    private val typefaceRegular: Typeface = SystemTypefaces.regular
    private val typefaceMedium: Typeface = SystemTypefaces.medium

    fun draw(
        canvas: Canvas,
        geometry: AccentGeometry,
        accents: List<String>,
        selected: Int,
        showWidthBadge: Boolean,
        theme: KeyboardTheme,
        appearance: KeyAppearanceMetrics,
    ) {
        val cap = appearance.cap
        val elevation = appearance.elevation
        val accent = appearance.accentBar
        shadows.ensure(theme, elevation)

        val keyTop = geometry.bodyHeight + geometry.taperHeight
        val keyBottom = keyTop + geometry.keyHeight
        val keyLeft = (geometry.keyCenterInBar - geometry.keyWidth / 2f).coerceIn(0f, geometry.barWidth)
        val keyRight = (geometry.keyCenterInBar + geometry.keyWidth / 2f).coerceIn(keyLeft, geometry.barWidth)

        // 1. Crisp 1pt key-bottom shadow directly beneath the key cell.
        shadows.drawAnchoredKeyShadow(
            canvas = canvas,
            keyLeft = keyLeft,
            keyTop = keyTop,
            keyRight = keyRight,
            keyBottom = keyBottom,
            cap = cap,
            theme = theme,
            path = path,
        )

        // 2. Wide soft ambient shadow cast by the upper silhouette so blur
        //    decays inside the key cell without spilling below keyBottom.
        val ambientCutoff = shadows.ambientCutoffY(keyTop, keyBottom, elevation)
        KeyShapePaths.buildAccentBarPath(
            path = path,
            width = geometry.barWidth,
            bodyHeight = geometry.bodyHeight,
            taperHeight = geometry.taperHeight,
            keyHeight = geometry.keyHeight,
            keyLeft = keyLeft,
            keyRight = keyRight,
            flatLeft = geometry.flatLeft,
            flatRight = geometry.flatRight,
            cap = cap,
            accent = accent,
            bottomOverride = ambientCutoff,
        )
        shadows.drawAmbient(canvas, path)

        // 3. Tight contact shadow around the complete continuous silhouette.
        KeyShapePaths.buildAccentBarPath(
            path = path,
            width = geometry.barWidth,
            bodyHeight = geometry.bodyHeight,
            taperHeight = geometry.taperHeight,
            keyHeight = geometry.keyHeight,
            keyLeft = keyLeft,
            keyRight = keyRight,
            flatLeft = geometry.flatLeft,
            flatRight = geometry.flatRight,
            cap = cap,
            accent = accent,
        )
        shadows.drawContact(canvas, path)

        // 4. Solid panel body fill (same path, no border outline).
        fillPaint.color = theme.popupBackground
        fillPaint.alpha = 255
        canvas.drawPath(path, fillPaint)

        // 5. Highlight pill and shared-baseline candidate glyphs.
        val hlTop = accent.highlightTopInsetPx.coerceIn(0f, geometry.bodyHeight)
        val hlHeight = min(accent.highlightHeightPx, max(0f, geometry.bodyHeight - hlTop))
        val hlBottom = hlTop + hlHeight
        val hlCenterY = hlTop + hlHeight / 2f

        val baseFontSize = accent.fontSizePx
        textPaint.typeface = typefaceRegular
        textPaint.textSize = baseFontSize
        textPaint.getFontMetrics(fontMetrics)
        val sharedBaseline = hlCenterY - (fontMetrics.ascent + fontMetrics.descent) / 2f
        val maxMultiCharWidth = max(geometry.pillWidth, geometry.cellPitch * 0.88f) * 0.90f

        for (i in accents.indices) {
            val centerX = geometry.cellCenterInBar(i)
            val label = accents[i]
            val glyphColor = if (i == selected) theme.accentSelectedText else theme.popupText
            if (i == selected) {
                val hlLeft = (centerX - geometry.pillWidth / 2f).coerceAtLeast(0f)
                val hlRight = (centerX + geometry.pillWidth / 2f).coerceAtMost(geometry.barWidth)
                KeyShapePaths.buildSquircleRect(
                    path = pillPath,
                    left = hlLeft,
                    top = hlTop,
                    right = hlRight,
                    bottom = hlBottom,
                    cornerExtent = accent.highlightCornerExtentPx,
                    control = accent.highlightCornerControl,
                )
                fillPaint.color = theme.accentSelected
                fillPaint.alpha = 255
                canvas.drawPath(pillPath, fillPaint)
            }

            if (KeyboardGlyphs.isPipe(label)) {
                KeyboardGlyphs.drawPipe(
                    canvas = canvas,
                    centerX = centerX,
                    centerY = hlCenterY,
                    fontSizePx = baseFontSize,
                    paint = fillPaint,
                    color = glyphColor,
                    alpha = 255,
                    heightRatio = tuning.typography.pipeHeightRatio,
                    strokeRatio = tuning.typography.pipeStrokeRatio,
                )
                continue
            }

            textPaint.color = glyphColor
            textPaint.alpha = 255
            val useMedium = KeyboardText.useMediumWeight(label)
            if (useMedium) textPaint.typeface = typefaceMedium
            val ratio = KeyboardText.sizeRatio(label, tuning.typography.atSizeRatio)
            var targetSize = baseFontSize * ratio
            if (label.length > 1 && maxMultiCharWidth > 0f) {
                targetSize = KeyboardText.fitTextSize(
                    paint = textPaint,
                    text = label,
                    baseSizePx = targetSize,
                    maxWidthPx = maxMultiCharWidth,
                )
            }
            val baseline = if (targetSize != baseFontSize || useMedium) {
                textPaint.textSize = targetSize
                textPaint.getFontMetrics(fontMetrics)
                hlCenterY - (fontMetrics.ascent + fontMetrics.descent) / 2f
            } else {
                sharedBaseline
            }
            val x = KeyboardText.inkCenteredX(textPaint, label, centerX, textBounds)
            canvas.drawText(label, x, baseline, textPaint)
            if (textPaint.textSize != baseFontSize) {
                textPaint.textSize = baseFontSize
            }
            if (useMedium) {
                textPaint.typeface = typefaceRegular
            }
        }

        // 6. Optional DeepKey width hint (`半`/`全`) for Chinese punctuation rows.
        if (showWidthBadge) {
            val selectedText = accents.getOrNull(selected) ?: return
            val badge = if (selectedText.all { it.code < 128 }) "半" else "全"
            badgePaint.typeface = typefaceRegular
            badgePaint.textSize = accent.badgeFontSizePx
            badgePaint.color = theme.popupText
            badgePaint.alpha = (255 * 0.55f).toInt()
            badgePaint.getFontMetrics(fontMetrics)
            val x = keyRight - accent.badgeInsetXPx
            val baseline = keyTop - fontMetrics.ascent + accent.badgeInsetYPx
            canvas.drawText(badge, x, baseline, badgePaint)
        }
    }
}
