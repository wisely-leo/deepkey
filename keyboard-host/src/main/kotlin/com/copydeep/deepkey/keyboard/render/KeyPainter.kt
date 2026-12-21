package com.copydeep.deepkey.keyboard.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.theme.KeyIcons
import com.copydeep.deepkey.keyboard.theme.KeyboardGlyphs
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardText
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max
import kotlin.math.roundToInt

/** Dynamic state needed to paint one key frame (mutated in place by the host renderer). */
class KeyRenderState(
    var shiftState: ShiftState = ShiftState.OFF,
    var plane: Plane = Plane.LETTERS,
    var returnLabel: String? = null,
    var returnActive: Boolean = false,
    var trackpadContentFade: Float = 0f,
    var calloutKey: KeyRect? = null,
    var accentKey: KeyRect? = null,
    var accentActive: Boolean = false,
    /** Highlight character key caps on press (used by non-callout grid layouts such as T9). */
    var highlightCharKeysOnPress: Boolean = false,
    /** Secondary sub-page toggle active state (e.g. T9「更多」). */
    var toggledMoreActive: Boolean = false,
    /** Optional per-layout font size overrides (`<= 0f` falls back to [KeyboardMetrics]). */
    var charFontSizeOverridePx: Float = 0f,
    var groupLetterFontSizeOverridePx: Float = 0f,
    var functionFontSizeOverridePx: Float = 0f,
    /** Optional letter spacing for grouped letter keys (`0f` = default). */
    var groupLetterSpacingEm: Float = 0f,
    /** Dim all key labels except [focusedOverlayKeyId] while a cross/grid overlay is open. */
    var dimInactiveKeys: Boolean = false,
    var focusedOverlayKeyId: String? = null,
    /** Key id whose label is temporarily blanked (e.g. while a flick bubble owns its cell). */
    var blankKeyId: String? = null,
    /** Key id whose cycling highlight remains pressed across multi-tap ticks. */
    var activeCycleKeyId: String? = null,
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
        val charBaseSize = if (state.charFontSizeOverridePx > 0f) {
            state.charFontSizeOverridePx
        } else {
            metrics.fontSizePx
        }
        paints.text.typeface = paints.typefaceRegular
        paints.text.textSize = charBaseSize
        paints.text.getFontMetrics(paints.fontMetrics)
        val charBaselineOffset = -(paints.fontMetrics.ascent + paints.fontMetrics.descent) * 0.5f
        for (i in keys.indices) {
            drawKey(canvas, keys[i], metrics, theme, state, charBaselineOffset)
        }
    }

    private fun drawKey(
        canvas: Canvas,
        item: KeyRect,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
        charBaselineOffset: Float,
    ) {
        val key = item.key
        val modifier = key.modifierCap ?: KeyLabels.isModifier(key.type)
        val activeShift = key.type == KeyType.SHIFT && state.shiftState != ShiftState.OFF
        val activeReturn = key.type == KeyType.RETURN && state.returnActive
        val activeT9More = key.type == KeyType.T9_MORE && state.toggledMoreActive
        val activeT9PunctCycle = key.type == KeyType.T9_PUNCT_CYCLE && state.activeCycleKeyId == key.id
        val t9BlankNow = state.blankKeyId == key.id
        // The popup paints the pressed key cell as part of the callout shape.
        val calloutNow = state.calloutKey?.key?.id == key.id
        // iOS leaves the key cell under the accent panel in its normal state.
        val accentNow = state.accentActive && state.accentKey?.key?.id == key.id
        val pressedNow = !calloutNow && !accentNow && (t9BlankNow || activeT9PunctCycle || state.isPressed(item))

        val baseColor = when {
            activeShift -> theme.activeShift
            activeReturn -> theme.returnActive
            activeT9More -> theme.modifierPressed
            modifier -> theme.modifier
            else -> theme.key
        }
        val color = when {
            activeShift -> theme.activeShift
            pressedNow && activeReturn -> theme.returnActivePressed
            pressedNow && activeT9More -> theme.modifier
            pressedNow && modifier -> theme.modifierPressed
            pressedNow && (key.type == KeyType.SPACE || key.type == KeyType.KAOMOJI || state.highlightCharKeysOnPress) -> theme.keyPressed
            else -> baseColor
        }

        val fade = state.trackpadContentFade.coerceIn(0f, 1f)
        // While trackpad mode is active, every key smoothly blends toward
        // theme.background at trackpadKeyAlpha (Space releases its pressed tint
        // back to baseColor in the same transition) and bottom shadows fade out.
        val drawColor = theme.trackpadSurfaceColor(color, baseColor, fade)

        val shadowAlpha = ((1f - fade) * Color.alpha(theme.shadow)).roundToInt().coerceIn(0, 255)
        if (!key.bareIcon) {
            paints.drawSquircleCap(
                canvas = canvas,
                rect = item.rect,
                cap = metrics.appearance.cap,
                fillColor = drawColor,
                shadowColor = theme.shadow,
                shadowAlpha = shadowAlpha,
            )
        }
        drawKeyContent(canvas, item, activeShift, pressedNow, drawColor, metrics, theme, state, charBaselineOffset)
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
        charBaselineOffset: Float,
    ) {
        val key = item.key
        if (state.blankKeyId == key.id) return
        val baseAlpha = ((1f - state.trackpadContentFade) * 255f).toInt().coerceIn(0, 255)
        val contentAlpha = when {
            state.dimInactiveKeys && key.id != state.focusedOverlayKeyId ->
                (baseAlpha * KeyboardTheme.T9_DIMMED_KEY_ALPHA).roundToInt().coerceIn(0, 255)
            key.bareIcon && pressed ->
                (baseAlpha * KeyIcons.PRESSED_ALPHA / 255).coerceIn(0, 255)
            else -> baseAlpha
        }
        if (contentAlpha == 0) return
        val rect = item.rect
        val charFontSize = if (state.charFontSizeOverridePx > 0f) {
            state.charFontSizeOverridePx
        } else {
            metrics.fontSizePx
        }
        val groupLetterFontSize = if (state.groupLetterFontSizeOverridePx > 0f) {
            state.groupLetterFontSizeOverridePx
        } else {
            metrics.fontSizePx
        }
        val functionFontSize = if (state.functionFontSizeOverridePx > 0f) {
            state.functionFontSizeOverridePx
        } else {
            metrics.specialFontSizePx
        }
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
                    baseFontSizePx = charFontSize,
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
                    maxMultiCharWidth = max(0f, rect.width() - metrics.appearance.cap.labelInsetPx * 2f),
                    sharedBaseline = rect.centerY() + charBaselineOffset,
                )
            }

            KeyType.T9_LETTER,
            KeyType.T9_PUNCT_CYCLE,
            -> {
                paints.text.typeface = paints.typefaceRegular
                paints.text.textSize = groupLetterFontSize
                paints.text.color = theme.text
                paints.text.alpha = contentAlpha
                val spaced = key.type == KeyType.T9_LETTER && state.groupLetterSpacingEm != 0f
                if (spaced) paints.text.letterSpacing = state.groupLetterSpacingEm
                try {
                    drawFittedCenteredText(canvas, key.label, rect, metrics.appearance.cap.labelInsetPx)
                } finally {
                    if (spaced) paints.text.letterSpacing = 0f
                    paints.text.alpha = 255
                }
            }

            KeyType.SPACE,
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            KeyType.T9_PINYIN_SELECT,
            KeyType.T9_DELIMITER,
            KeyType.T9_MORE,
            -> {
                // Function-key labels use the dedicated system weight.
                paints.text.typeface = paints.typefaceFunction
                paints.text.textSize = functionFontSize
                paints.text.color = theme.text
                paints.text.alpha = contentAlpha
                drawFittedCenteredText(canvas, key.label, rect, metrics.appearance.cap.labelInsetPx)
                paints.text.alpha = 255
            }

            KeyType.RETURN -> {
                paints.text.typeface = paints.typefaceFunction
                paints.text.textSize = functionFontSize
                paints.text.color = if (state.returnActive) theme.onAccent else theme.text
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
                // Bare fullscreen-strip globe reads slightly larger for visual
                // balance against the denser dismiss-keyboard icon.
                sizeScale = if (key.bareIcon) KeyIcons.FULLSCREEN_GLOBE_SCALE else 1f,
            )
            KeyType.KAOMOJI -> {
                // Kaomoji key face; matches Chinese QWERTY's exact typography across all modes.
                paints.text.typeface = paints.typefaceKaomoji
                paints.text.textSize = metrics.specialFontSizePx * tuning.typography.kaomojiSizeRatio
                paints.text.color = theme.text
                paints.text.alpha = contentAlpha
                drawFittedCenteredText(canvas, key.label, rect, metrics.appearance.cap.labelInsetPx)
                paints.text.alpha = 255
            }
            KeyType.EMOJI -> KeyIcons.drawEmoji(
                canvas = canvas,
                rect = rect,
                alpha = contentAlpha,
                icons = metrics.appearance.icons,
                theme = theme,
                path = paints.iconPath,
                ovalRect = paints.iconRect,
                paint = paints.icon,
                cutoutColor = if (key.bareIcon) theme.background else capColor,
            )
            KeyType.HIDE_KEYBOARD -> KeyIcons.drawHideKeyboard(
                canvas = canvas,
                rect = rect,
                alpha = contentAlpha,
                icons = metrics.appearance.icons,
                theme = theme,
                path = paints.iconPath,
                ovalRect = paints.iconRect,
                paint = paints.icon,
                sizeScale = if (key.bareIcon) KeyIcons.FULLSCREEN_HIDE_KEYBOARD_SCALE else 1f,
            )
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
            val scale = (maxWidth / rawWidth).coerceAtLeast(KeyboardText.DEFAULT_MIN_FIT_SCALE)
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
}
