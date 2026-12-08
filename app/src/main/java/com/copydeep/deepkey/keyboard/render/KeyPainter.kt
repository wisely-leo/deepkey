package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.KeyboardGlyphs
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.Plane
import com.copydeep.deepkey.keyboard.appearance.KeyIcons
import com.copydeep.deepkey.keyboard.appearance.KeyShapePaths
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max
import kotlin.math.roundToInt

/** Dynamic state needed to paint one key frame (mutated in place by KeyboardView). */
class KeyRenderState(
    var shiftState: ShiftState = ShiftState.OFF,
    var plane: Plane = Plane.LETTERS,
    var returnLabel: String? = null,
    var returnActive: Boolean = false,
    var returnAction: Boolean = false,
    var trackpadContentFade: Float = 0f,
    var calloutKey: KeyRect? = null,
    var accentKey: KeyRect? = null,
    var accentActive: Boolean = false,
    val isPressed: (KeyRect) -> Boolean,
)

/** Draws key caps, labels and modifier icons onto the keyboard canvas. */
class KeyPainter(
    private val paints: KeyboardPaints,
    private val tuning: KeyboardTuning,
) {

    fun drawKeys(
        canvas: Canvas,
        keys: List<KeyRect>,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
    ) {
        for (item in keys) {
            drawKey(canvas, item, metrics, theme, state)
        }
    }

    private fun drawKey(
        canvas: Canvas,
        item: KeyRect,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
    ) {
        val key = item.key
        val modifier = KeyLabels.isModifier(key.type)
        val activeShift = key.type == KeyType.SHIFT && state.shiftState != ShiftState.OFF
        val activeReturn = key.type == KeyType.RETURN && state.returnActive
        // The popup paints the pressed key cell as part of the callout shape.
        val calloutNow = state.calloutKey?.key?.id == key.id
        // iOS leaves the key cell under the accent panel in its normal state.
        val accentNow = state.accentActive && state.accentKey?.key?.id == key.id
        val pressedNow = !calloutNow && !accentNow && state.isPressed(item)

        val baseColor = when {
            activeShift -> theme.activeShift
            activeReturn -> theme.returnActive
            modifier -> theme.modifier
            else -> theme.key
        }
        val color = when {
            activeShift -> theme.activeShift
            pressedNow && activeReturn -> theme.returnActivePressed
            pressedNow && modifier -> theme.modifierPressed
            pressedNow && key.type == KeyType.SPACE -> theme.keyPressed
            else -> baseColor
        }

        val fade = state.trackpadContentFade.coerceIn(0f, 1f)
        // While trackpad mode is active, every key smoothly blends toward
        // theme.background at trackpadKeyAlpha (Space releases its pressed tint
        // back to baseColor in the same transition) and bottom shadows fade out.
        val drawColor = if (fade > 0f) {
            val trackpadTarget = blendRgb(theme.background, baseColor, theme.trackpadKeyAlpha)
            blendRgb(color, trackpadTarget, fade)
        } else {
            color
        }

        val cap = metrics.appearance.cap
        val shadowAlpha = ((1f - fade) * Color.alpha(theme.shadow)).roundToInt().coerceIn(0, 255)
        if (shadowAlpha > 0) {
            // Keep the 1pt continuous-corner key shadow beneath every key cap.
            paints.shadowRect.set(item.rect)
            paints.shadowRect.offset(0f, cap.shadowOffsetPx)
            KeyShapePaths.buildSquircleRect(
                paints.capPath,
                paints.shadowRect,
                cap.cornerExtentPx,
                cap.cornerControl,
            )
            paints.shadow.color = theme.shadow
            paints.shadow.alpha = shadowAlpha
            canvas.drawPath(paints.capPath, paints.shadow)
        }

        KeyShapePaths.buildSquircleRect(
            paints.capPath,
            item.rect,
            cap.cornerExtentPx,
            cap.cornerControl,
        )
        paints.fill.color = drawColor
        canvas.drawPath(paints.capPath, paints.fill)

        drawKeyContent(canvas, item, activeShift, pressedNow, drawColor, metrics, theme, state)
    }

    private fun drawKeyContent(
        canvas: Canvas,
        item: KeyRect,
        activeShift: Boolean,
        pressed: Boolean,
        capColor: Int,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
    ) {
        val contentAlpha = ((1f - state.trackpadContentFade) * 255f).toInt().coerceIn(0, 255)
        if (contentAlpha == 0) return
        val key = item.key
        val rect = item.rect
        when (key.type) {
            KeyType.CHAR -> {
                if (key.id == state.calloutKey?.key?.id ||
                    (state.accentActive && key.id == state.accentKey?.key?.id)
                ) {
                    return
                }
                val label = KeyLabels.displayLabelOf(key, state.plane, state.shiftState)
                if (KeyboardGlyphs.isPipe(label)) {
                    KeyboardGlyphs.drawPipe(
                        canvas,
                        rect.centerX(),
                        rect.centerY(),
                        metrics.fontSizePx,
                        paints.icon,
                        theme.text,
                        contentAlpha,
                        heightRatio = tuning.typography.pipeHeightRatio,
                        strokeRatio = tuning.typography.pipeStrokeRatio,
                    )
                } else {
                    paints.text.typeface = paints.typefaceRegular
                    paints.text.textSize = metrics.fontSizePx
                    paints.text.color = theme.text
                    paints.text.alpha = contentAlpha
                    drawCenteredText(canvas, label, rect)
                }
            }

            KeyType.SPACE,
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            -> {
                // Function-key labels use the dedicated system weight.
                paints.text.typeface = paints.typefaceFunction
                paints.text.textSize = metrics.specialFontSizePx
                paints.text.color = theme.text
                paints.text.alpha = contentAlpha
                drawFittedCenteredText(canvas, key.label, rect, metrics.appearance.cap.labelInsetPx)
            }

            KeyType.RETURN -> {
                paints.text.typeface = paints.typefaceFunction
                paints.text.textSize = metrics.specialFontSizePx
                paints.text.color = when {
                    state.returnActive -> theme.returnActiveText
                    state.returnAction -> theme.returnDisabledText
                    else -> theme.text
                }
                paints.text.alpha = contentAlpha
                drawFittedCenteredText(
                    canvas,
                    state.returnLabel ?: key.label,
                    rect,
                    metrics.appearance.cap.labelInsetPx,
                )
            }

            KeyType.SHIFT -> KeyIcons.drawShift(
                canvas = canvas,
                rect = rect,
                active = activeShift,
                caps = state.shiftState == ShiftState.CAPS,
                alpha = contentAlpha,
                icons = metrics.appearance.icons,
                theme = theme,
                path = paints.iconPath,
                paint = paints.icon,
            )
            KeyType.DELETE -> KeyIcons.drawDelete(
                canvas = canvas,
                rect = rect,
                pressed = pressed,
                capColor = capColor,
                alpha = contentAlpha,
                icons = metrics.appearance.icons,
                theme = theme,
                path = paints.iconPath,
                paint = paints.icon,
            )
            KeyType.LANGUAGE -> KeyIcons.drawGlobe(
                canvas = canvas,
                rect = rect,
                alpha = contentAlpha,
                icons = metrics.appearance.icons,
                theme = theme,
                path = paints.iconPath,
                ovalRect = paints.iconRect,
                paint = paints.icon,
            )
            KeyType.KAOMOJI -> {
                if (key.id == state.calloutKey?.key?.id) return
                // Kaomoji key face; the picker uses the candidate strip.
                paints.text.typeface = paints.typefaceKaomoji
                paints.text.textSize = metrics.specialFontSizePx * tuning.typography.kaomojiSizeRatio
                paints.text.color = theme.text
                paints.text.alpha = contentAlpha
                drawFittedCenteredText(canvas, key.label, rect, metrics.appearance.cap.labelInsetPx)
            }
        }
    }

    /**
     * Safeguard for OEM custom system fonts or narrow screens: if a function
     * key label exceeds the cap width, shrink it cleanly to fit instead of
     * overflowing onto adjacent keys. No-op when the label already fits.
     */
    private fun drawFittedCenteredText(
        canvas: Canvas,
        text: String,
        rect: RectF,
        horizontalPaddingPx: Float,
    ) {
        val maxWidth = max(0f, rect.width() - horizontalPaddingPx * 2f)
        val originalSize = paints.text.textSize
        val fittedSize = KeyboardText.fitTextSize(
            paint = paints.text,
            text = text,
            baseSizePx = originalSize,
            maxWidthPx = maxWidth,
            minScale = MIN_FIT_TEXT_SCALE,
        )
        paints.text.textSize = fittedSize
        val drawn = if (fittedSize < originalSize && maxWidth > 0f && paints.text.measureText(text) > maxWidth) {
            KeyboardText.ellipsize(paints.text, text, maxWidth)
        } else {
            text
        }
        drawCenteredText(canvas, drawn, rect)
        paints.text.textSize = originalSize
    }

    private fun drawCenteredText(canvas: Canvas, text: String, rect: RectF) {
        val sizeRatio = KeyboardText.sizeRatio(text, tuning.typography.atSizeRatio)
        val originalSize = paints.text.textSize
        val originalTypeface = paints.text.typeface
        if (sizeRatio != 1f) {
            paints.text.textSize = originalSize * sizeRatio
            if (KeyboardText.useMediumWeight(text)) {
                paints.text.typeface = paints.typefaceMedium
            }
        }
        // Center on ink, not advance width. CJK punctuation comes from the
        // system fallback font and sits at one side of its full-width advance,
        // so advance centering looks several pixels off on `：（）` etc.
        val baseline = if (sizeRatio != 1f) {
            // `@` also sits low when centered by font metrics because of its
            // descender-like tail; center its ink box on both axes instead.
            KeyboardText.inkCenteredBaseline(
                paints.text,
                text,
                rect.centerY(),
                paints.textBounds,
            )
        } else {
            val fm = paints.fontMetrics
            paints.text.getFontMetrics(fm)
            rect.centerY() - (fm.ascent + fm.descent) / 2f
        }
        val x = KeyboardText.inkCenteredX(
            paints.text,
            text,
            rect.centerX(),
            paints.textBounds,
        )
        canvas.drawText(text, x, baseline, paints.text)
        if (sizeRatio != 1f) {
            paints.text.textSize = originalSize
            paints.text.typeface = originalTypeface
        }
    }

    private fun blendRgb(from: Int, to: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val inv = 1f - f
        val r = (Color.red(from) * inv + Color.red(to) * f).roundToInt().coerceIn(0, 255)
        val g = (Color.green(from) * inv + Color.green(to) * f).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(from) * inv + Color.blue(to) * f).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private companion object {
        const val MIN_FIT_TEXT_SCALE = 0.65f
    }
}
