package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.KeyboardGlyphs
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.KeyboardText
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.Plane
import com.copydeep.deepkey.keyboard.appearance.KeyIcons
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

        val shadowAlpha = ((1f - fade) * Color.alpha(theme.shadow)).roundToInt().coerceIn(0, 255)
        paints.drawSquircleCap(
            canvas = canvas,
            rect = item.rect,
            cap = metrics.appearance.cap,
            fillColor = drawColor,
            shadowColor = theme.shadow,
            shadowAlpha = shadowAlpha,
        )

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
                KeyboardGlyphs.drawOpticalGlyph(
                    canvas = canvas,
                    label = label,
                    centerX = rect.centerX(),
                    centerY = rect.centerY(),
                    baseFontSizePx = metrics.fontSizePx,
                    color = theme.text,
                    alpha = contentAlpha,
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

            // Pinyin nine-key face: the letter group alone, centred like a letter key.
            // A label with an explicit digit prefix (`2 ABC`) still renders as
            // two lines so the numeric keypad variant keeps working.
            KeyType.NINE_KEY -> {
                val label = KeyLabels.displayLabelOf(key, state.plane, state.shiftState)
                val text = paints.text
                text.color = theme.text
                text.typeface = paints.typefaceRegular
                text.alpha = contentAlpha
                if (' ' !in label) {
                    text.textSize = metrics.fontSizePx * 0.62f
                    drawFittedCenteredText(canvas, label, rect, metrics.appearance.cap.labelInsetPx)
                } else {
                    val digit = label.substringBefore(' ')
                    val letters = label.substringAfter(' ')
                    val centerX = rect.centerX()
                    val digitSize = metrics.fontSizePx * 0.92f
                    val lettersSize = metrics.fontSizePx * 0.40f
                    text.textSize = digitSize
                    val digitWidth = text.measureText(digit)
                    canvas.drawText(
                        digit,
                        centerX - digitWidth / 2f,
                        rect.centerY() + digitSize * 0.34f - lettersSize * 0.45f,
                        text,
                    )
                    text.textSize = lettersSize
                    text.alpha = (contentAlpha * 0.72f).toInt().coerceIn(0, 255)
                    val lettersWidth = text.measureText(letters)
                    canvas.drawText(
                        letters,
                        centerX - lettersWidth / 2f,
                        rect.bottom - metrics.appearance.cap.labelInsetPx,
                        text,
                    )
                    text.alpha = contentAlpha
                }
            }

            KeyType.SPACE,
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            KeyType.T9_PINYIN,
            KeyType.EMOJI_PAGE,
            KeyType.KEYBOARD_STYLE,
            -> {
                // Function-key labels use the dedicated system weight.
                paints.text.typeface = paints.typefaceFunction
                paints.text.textSize = metrics.specialFontSizePx
                paints.text.color = theme.text
                paints.text.alpha = contentAlpha
                drawFittedCenteredText(canvas, key.label, rect, metrics.appearance.cap.labelInsetPx)
                paints.text.alpha = 255
            }

            KeyType.RETURN -> {
                paints.text.typeface = paints.typefaceFunction
                paints.text.textSize = metrics.specialFontSizePx
                paints.text.color = when {
                    state.returnActive -> theme.onAccent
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
                paints.text.alpha = 255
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
                paints.text.alpha = 255
            }
        }
    }

    /**
     * Safeguard for OEM custom system fonts or narrow screens: if a function
     * key label exceeds the cap width, shrink it cleanly to fit instead of
     * overflowing onto adjacent keys. Measures once in the common non-shrinking path.
     */
    private fun drawFittedCenteredText(
        canvas: Canvas,
        text: String,
        rect: RectF,
        horizontalPaddingPx: Float,
    ) {
        if (text.isEmpty()) return
        val maxWidth = max(0f, rect.width() - horizontalPaddingPx * 2f)
        val originalSize = paints.text.textSize
        val rawWidth = paints.text.measureText(text)
        var drawn = text
        var measuredWidth = rawWidth
        if (maxWidth > 0f && rawWidth > maxWidth) {
            val scale = (maxWidth / rawWidth).coerceAtLeast(MIN_FIT_TEXT_SCALE)
            paints.text.textSize = originalSize * scale
            val scaledWidth = paints.text.measureText(text)
            if (scaledWidth > maxWidth) {
                drawn = KeyboardText.ellipsize(paints.text, text, maxWidth)
                measuredWidth = paints.text.measureText(drawn)
            } else {
                measuredWidth = scaledWidth
            }
        }
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        val x = KeyboardText.inkCenteredX(
            paints.text,
            drawn,
            rect.centerX(),
            paints.textBounds,
            measuredWidth,
        )
        canvas.drawText(drawn, x, baseline, paints.text)
        if (paints.text.textSize != originalSize) {
            paints.text.textSize = originalSize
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
