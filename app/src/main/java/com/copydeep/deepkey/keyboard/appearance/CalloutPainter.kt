package com.copydeep.deepkey.keyboard.appearance

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import com.copydeep.deepkey.keyboard.KeyboardGlyphs
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.SystemTypefaces
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max
import kotlin.math.min

/**
 * Self-contained renderer for the iOS 18 tap callout bubble.
 *
 * Uses a layered shadow architecture that reproduces iOS 18's airy elevation
 * without harsh strokes or soft blur leaking beneath the key bottom:
 *  1. Crisp `1pt` key-bottom shadow strip (squircle shifted down by `shadowOffsetPx`).
 *  2. Wide soft ambient drop shadow cast by a shortened upper path whose
 *     Gaussian blur decays cleanly to zero before reaching `keyBottom`.
 *  3. Tight `1pt` contact shadow around the complete silhouette (bubble + neck
 *     + key cell), giving crisp separation even over pure white backgrounds.
 *  4. Solid/lifted callout fill and optically centered glyph.
 */
internal class CalloutPainter(
    private val tuning: KeyboardTuning,
) {
    private val shadows = FloatingSurfaceShadows()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val glyphBarPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val path = Path()
    private val textBounds = Rect()
    private val typefaceRegular: Typeface = SystemTypefaces.regular
    private val typefaceMedium: Typeface = SystemTypefaces.medium

    private var cachedFillHeight = -1f
    private var cachedTopColor = 0
    private var cachedBottomColor = 0

    fun draw(
        canvas: Canvas,
        width: Float,
        aboveKey: Float,
        keyHeight: Float,
        keyLeft: Float,
        keyRight: Float,
        flatLeft: Boolean,
        flatRight: Boolean,
        label: String,
        theme: KeyboardTheme,
        appearance: KeyAppearanceMetrics,
    ) {
        val cap = appearance.cap
        val elevation = appearance.elevation
        val callout = appearance.callout
        ensureFillShader(aboveKey, theme)
        shadows.ensure(theme, elevation)

        val keyTop = max(0f, aboveKey)
        val keyBottom = keyTop + max(0f, keyHeight)
        val baseLeft = if (flatLeft) 0f else keyLeft.coerceIn(0f, width)
        val baseRight = if (flatRight) width else keyRight.coerceIn(baseLeft, width)

        // 1. Crisp 1pt key-bottom shadow directly beneath the key cell.
        shadows.drawAnchoredKeyShadow(
            canvas = canvas,
            keyLeft = baseLeft,
            keyTop = keyTop,
            keyRight = baseRight,
            keyBottom = keyBottom,
            cap = cap,
            theme = theme,
            path = path,
        )

        // 2. Wide soft ambient shadow cast by the upper silhouette so its blur
        //    fades naturally inside the key cell instead of spilling below it.
        val ambientCutoff = shadows.ambientCutoffY(keyTop, keyBottom, elevation)
        KeyShapePaths.buildCalloutPath(
            path = path,
            width = width,
            aboveKey = aboveKey,
            keyHeight = keyHeight,
            keyLeft = keyLeft,
            keyRight = keyRight,
            flatLeft = flatLeft,
            flatRight = flatRight,
            cap = cap,
            callout = callout,
            bottomOverride = ambientCutoff,
        )
        shadows.drawAmbient(canvas, path)

        // 3. Tight contact shadow around the complete continuous silhouette.
        KeyShapePaths.buildCalloutPath(
            path = path,
            width = width,
            aboveKey = aboveKey,
            keyHeight = keyHeight,
            keyLeft = keyLeft,
            keyRight = keyRight,
            flatLeft = flatLeft,
            flatRight = flatRight,
            cap = cap,
            callout = callout,
        )
        shadows.drawContact(canvas, path)

        // 4. Callout body fill (same path, no extra stroke outline needed).
        canvas.drawPath(path, fillPaint)

        // 5. Optically centered glyph inside the upper callout region.
        val centerX = width / 2f
        val centerY = aboveKey * callout.glyphCenterRatio
        if (KeyboardGlyphs.isPipe(label)) {
            KeyboardGlyphs.drawPipe(
                canvas = canvas,
                centerX = centerX,
                centerY = centerY,
                fontSizePx = callout.fontSizePx,
                paint = glyphBarPaint,
                color = theme.popupText,
                alpha = 255,
                heightRatio = tuning.typography.pipeHeightRatio,
                strokeRatio = tuning.typography.pipeStrokeRatio,
            )
        } else {
            glyphPaint.typeface = typefaceRegular
            glyphPaint.textSize = callout.fontSizePx
            glyphPaint.color = theme.popupText
            drawTextInkCentered(canvas, label, width, centerX, centerY)
        }
    }

    private fun ensureFillShader(height: Float, theme: KeyboardTheme) {
        val safeHeight = max(1f, height)
        if (theme.calloutTop == theme.popupBackground) {
            if (fillPaint.shader != null || cachedBottomColor != theme.popupBackground) {
                fillPaint.shader = null
                fillPaint.color = theme.popupBackground
                cachedFillHeight = safeHeight
                cachedTopColor = theme.calloutTop
                cachedBottomColor = theme.popupBackground
            }
            return
        }
        if (cachedFillHeight == safeHeight &&
            cachedTopColor == theme.calloutTop &&
            cachedBottomColor == theme.popupBackground &&
            fillPaint.shader != null
        ) {
            return
        }
        cachedFillHeight = safeHeight
        cachedTopColor = theme.calloutTop
        cachedBottomColor = theme.popupBackground
        fillPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            safeHeight,
            theme.calloutTop,
            theme.popupBackground,
            Shader.TileMode.CLAMP,
        )
    }

    private fun drawTextInkCentered(
        canvas: Canvas,
        value: String,
        bubbleWidth: Float,
        centerX: Float,
        centerY: Float,
    ) {
        val sizeRatio = KeyboardText.sizeRatio(value, tuning.typography.atSizeRatio)
        val originalSize = glyphPaint.textSize
        val originalTypeface = glyphPaint.typeface
        if (sizeRatio != 1f) {
            glyphPaint.textSize = originalSize * sizeRatio
            if (KeyboardText.useMediumWeight(value)) {
                glyphPaint.typeface = typefaceMedium
            }
        }
        if (value.length > 1 && bubbleWidth > 0f) {
            glyphPaint.textSize = KeyboardText.fitTextSize(
                paint = glyphPaint,
                text = value,
                baseSizePx = glyphPaint.textSize,
                maxWidthPx = bubbleWidth * 0.78f,
            )
        }
        val baseline = KeyboardText.inkCenteredBaseline(glyphPaint, value, centerY, textBounds)
        val x = KeyboardText.inkCenteredX(glyphPaint, value, centerX, textBounds)
        canvas.drawText(value, x, baseline, glyphPaint)
        glyphPaint.textSize = originalSize
        glyphPaint.typeface = originalTypeface
    }
}
