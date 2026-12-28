package com.copydeep.deepkey.keyboard.popup

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import com.copydeep.deepkey.keyboard.theme.CalloutMetrics
import com.copydeep.deepkey.keyboard.theme.FloatingSurfaceShadows
import com.copydeep.deepkey.keyboard.theme.KeyAppearanceMetrics
import com.copydeep.deepkey.keyboard.theme.KeyCapMetrics
import com.copydeep.deepkey.keyboard.theme.KeyShapePaths
import com.copydeep.deepkey.keyboard.theme.KeyboardGlyphs
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.theme.SystemTypefaces
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max

/**
 * Self-contained renderer for the iOS 18 tap callout bubble.
 *
 * Uses [FloatingSurfaceShadows.drawAnchoredSurface] for the 4-layer borderless
 * elevation pipeline (key-bottom strip, upper ambient shadow, full-silhouette
 * contact shadow, and solid fill) followed by an optically centered glyph.
 */
internal class CalloutPainter(
    private val tuning: KeyboardTuning,
    private val shadows: FloatingSurfaceShadows = FloatingSurfaceShadows(),
) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val keyShadowPath = Path()
    private val ambientPath = Path()
    private val fullPath = Path()
    private val textBounds = Rect()
    private val fontMetrics = Paint.FontMetrics()
    private val typefaceRegular: Typeface = SystemTypefaces.regular
    private val typefaceMedium: Typeface = SystemTypefaces.medium

    private var cachedWidth = Float.NaN
    private var cachedAboveKey = Float.NaN
    private var cachedKeyHeight = Float.NaN
    private var cachedKeyLeft = Float.NaN
    private var cachedKeyRight = Float.NaN
    private var cachedFlatLeft = false
    private var cachedFlatRight = false
    private var cachedAmbientCutoff = Float.NaN
    private var cachedCap: KeyCapMetrics? = null
    private var cachedCallout: CalloutMetrics? = null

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
        val callout = appearance.callout
        val keyTop = max(0f, aboveKey)
        val keyBottom = keyTop + max(0f, keyHeight)
        val baseLeft = if (flatLeft) 0f else keyLeft.coerceIn(0f, width)
        val baseRight = if (flatRight) width else keyRight.coerceIn(baseLeft, width)
        val ambientCutoff = shadows.ambientCutoffY(keyTop, keyBottom, appearance.elevation)

        if (cachedWidth != width ||
            cachedAboveKey != aboveKey ||
            cachedKeyHeight != keyHeight ||
            cachedKeyLeft != keyLeft ||
            cachedKeyRight != keyRight ||
            cachedFlatLeft != flatLeft ||
            cachedFlatRight != flatRight ||
            cachedAmbientCutoff != ambientCutoff ||
            cachedCap != cap ||
            cachedCallout != callout
        ) {
            cachedWidth = width
            cachedAboveKey = aboveKey
            cachedKeyHeight = keyHeight
            cachedKeyLeft = keyLeft
            cachedKeyRight = keyRight
            cachedFlatLeft = flatLeft
            cachedFlatRight = flatRight
            cachedAmbientCutoff = ambientCutoff
            cachedCap = cap
            cachedCallout = callout
            KeyShapePaths.buildSquircleRect(
                path = keyShadowPath,
                left = baseLeft,
                top = keyTop + cap.shadowOffsetPx,
                right = baseRight,
                bottom = keyBottom + cap.shadowOffsetPx,
                cornerExtent = cap.cornerExtentPx,
                control = cap.cornerControl,
            )
            KeyShapePaths.buildCalloutPath(
                path = ambientPath,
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
            KeyShapePaths.buildCalloutPath(
                path = fullPath,
                width = width,
                aboveKey = aboveKey,
                keyHeight = keyHeight,
                keyLeft = keyLeft,
                keyRight = keyRight,
                flatLeft = flatLeft,
                flatRight = flatRight,
                cap = cap,
                callout = callout,
                bottomOverride = null,
            )
        }

        shadows.ensure(theme, appearance.elevation)
        fillPaint.color = theme.popupKeyShadow
        canvas.drawPath(keyShadowPath, fillPaint)
        shadows.drawAmbient(canvas, ambientPath)
        shadows.drawContact(canvas, fullPath)

        KeyboardGlyphs.drawOpticalGlyph(
            canvas = canvas,
            label = label,
            centerX = width / 2f,
            centerY = aboveKey * callout.glyphCenterRatio,
            baseFontSizePx = callout.fontSizePx,
            color = theme.text,
            alpha = 255,
            textPaint = glyphPaint,
            barPaint = fillPaint,
            typefaceRegular = typefaceRegular,
            typefaceMedium = typefaceMedium,
            typography = tuning.typography,
            bounds = textBounds,
            fontMetrics = fontMetrics,
            verticalAlignment = KeyboardGlyphs.VerticalAlignment.INK,
            maxMultiCharWidth = if (width > 0f) width * 0.78f else 0f,
        )
    }
}
