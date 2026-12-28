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
import kotlin.math.min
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
    /** True while the sequential Space-key switch hint (hold -> fade-out -> gap -> fade-in) is running. */
    var spaceHintActive: Boolean = false,
    /** Transient keyboard-name hint displayed on Space after a Globe switch. */
    var spaceHintLabel: String? = null,
    /** Hint text opacity in `[0f, 1f]`. */
    var spaceHintTextAlpha: Float = 0f,
    /** Underlying normal label opacity in `[0f, 1f]` (`1f - spaceHintNormalAlpha` drives merged cap). */
    var spaceHintNormalAlpha: Float = 1f,
    /** Optional adjacent key id visually merged with Space while the hint is active. */
    var spaceHintSpanKeyId: String? = null,
    val isPressed: (KeyRect) -> Boolean,
)

/** Draws key caps, labels and modifier icons onto the keyboard canvas. */
class KeyPainter(
    private val paints: KeyboardPaints,
    private val tuning: KeyboardTuning,
) {

    private class PreparedKeyLabel {
        var isPipe: Boolean = false
        var text: String = ""
        var typefaceKind: Int = TYPEFACE_REGULAR
        var textSizePx: Float = 0f
        var letterSpacingEm: Float = 0f
        var x: Float = 0f
        var baseline: Float = 0f
        /** Per-glyph `Align.CENTER` X offsets when > 0 (e.g. uniform-gap punctuation `,。?!`). */
        var glyphCount: Int = 0
        var glyphX: FloatArray = EMPTY_FLOAT_ARRAY
    }

    private var preparedPool: Array<PreparedKeyLabel> = emptyArray()
    private val scratchInkLefts = FloatArray(MAX_UNIFORM_GLYPHS)
    private val scratchInkWidths = FloatArray(MAX_UNIFORM_GLYPHS)
    private val scratchAdvances = FloatArray(MAX_UNIFORM_GLYPHS)
    private var cachedKeys: List<KeyRect>? = null
    private var cachedPlane: Plane? = null
    private var cachedUppercase: Boolean = false
    private var cachedReturnLabel: String? = null
    private var cachedCharSizePx: Float = -1f
    private var cachedGroupSizePx: Float = -1f
    private var cachedFunctionSizePx: Float = -1f
    private var cachedKaomojiSizePx: Float = -1f
    private var cachedGroupSpacingEm: Float = Float.NaN
    private var cachedLabelInsetPx: Float = -1f

    private val mergedSpaceRect = RectF()
    private val preparedSpaceHint = PreparedKeyLabel()
    private var cachedSpaceHintKeys: List<KeyRect>? = null
    private var cachedSpaceHintLabel: String? = null
    private var cachedSpaceHintSpanKeyId: String? = null
    private var cachedSpaceHintFunctionSizePx: Float = -1f
    private var cachedSpaceHintLabelInsetPx: Float = -1f

    fun drawKeys(
        canvas: Canvas,
        keys: List<KeyRect>,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
    ) {
        ensurePreparedLabels(keys, metrics, state)
        val hintLabel = if (state.spaceHintActive) state.spaceHintLabel?.takeIf { it.isNotEmpty() } else null
        val hintActive = hintLabel != null
        val hintTextAlpha = if (hintActive) state.spaceHintTextAlpha.coerceIn(0f, 1f) else 0f
        val normalLabelAlpha = if (hintActive) state.spaceHintNormalAlpha.coerceIn(0f, 1f) else 1f
        val mergeCapAlpha = (1f - normalLabelAlpha).coerceIn(0f, 1f)
        var spaceIndex = -1
        var spanIndex = -1
        if (hintLabel != null) {
            val spanKeyId = state.spaceHintSpanKeyId
            for (i in keys.indices) {
                val key = keys[i].key
                if (spaceIndex < 0 && key.type == KeyType.SPACE) spaceIndex = i
                if (spanKeyId != null && spanIndex < 0 && key.id == spanKeyId) spanIndex = i
            }
            if (spaceIndex >= 0) {
                ensurePreparedSpaceHint(keys, spaceIndex, spanIndex, hintLabel, metrics, state)
            }
        }
        val mergedActive = hintActive && spaceIndex >= 0 && spanIndex >= 0
        val hideUnderlyingMerged = mergedActive && mergeCapAlpha >= 1f
        val inlineSpaceHint = hintActive && !mergedActive && spaceIndex >= 0

        for (i in keys.indices) {
            if (hideUnderlyingMerged && (i == spaceIndex || i == spanIndex)) continue
            val skipMergedText = mergedActive && (i == spaceIndex || i == spanIndex)
            val isInlineSpace = inlineSpaceHint && i == spaceIndex
            drawKey(
                canvas = canvas,
                item = keys[i],
                prepared = preparedPool[i],
                metrics = metrics,
                theme = theme,
                state = state,
                suppressContent = skipMergedText,
                inlineSpaceHint = isInlineSpace,
                inlineSpaceHintTextAlpha = hintTextAlpha,
                inlineSpaceNormalAlpha = normalLabelAlpha,
            )
        }

        if (mergedActive) {
            drawMergedSpaceHint(
                canvas = canvas,
                spanItem = keys[spanIndex],
                spanPrepared = preparedPool[spanIndex],
                spaceItem = keys[spaceIndex],
                spacePrepared = preparedPool[spaceIndex],
                hintTextAlpha = hintTextAlpha,
                normalLabelAlpha = normalLabelAlpha,
                mergeCapAlpha = mergeCapAlpha,
                metrics = metrics,
                theme = theme,
                state = state,
            )
        }
    }

    private fun ensurePreparedSpaceHint(
        keys: List<KeyRect>,
        spaceIndex: Int,
        spanIndex: Int,
        hintLabel: String,
        metrics: KeyboardMetrics,
        state: KeyRenderState,
    ) {
        val spaceRect = keys[spaceIndex].rect
        if (spanIndex >= 0) {
            val spanRect = keys[spanIndex].rect
            mergedSpaceRect.set(
                min(spanRect.left, spaceRect.left),
                min(spanRect.top, spaceRect.top),
                max(spanRect.right, spaceRect.right),
                max(spanRect.bottom, spaceRect.bottom),
            )
        } else {
            mergedSpaceRect.set(spaceRect)
        }
        val functionFontSize = if (state.functionFontSizeOverridePx > 0f) {
            state.functionFontSizeOverridePx
        } else {
            metrics.specialFontSizePx
        }
        val hintFontSize = functionFontSize * tuning.typography.spaceHintSizeRatio
        val labelInsetPx = metrics.appearance.cap.labelInsetPx
        if (cachedSpaceHintKeys === keys &&
            cachedSpaceHintLabel == hintLabel &&
            cachedSpaceHintSpanKeyId == state.spaceHintSpanKeyId &&
            cachedSpaceHintFunctionSizePx == hintFontSize &&
            cachedSpaceHintLabelInsetPx == labelInsetPx
        ) {
            return
        }
        prepareFittedCentered(
            target = preparedSpaceHint,
            text = hintLabel,
            rect = mergedSpaceRect,
            typefaceKind = TYPEFACE_FUNCTION,
            baseSizePx = hintFontSize,
            letterSpacingEm = 0f,
            horizontalPaddingPx = labelInsetPx,
        )
        paints.text.typeface = paints.typefaceRegular
        cachedSpaceHintKeys = keys
        cachedSpaceHintLabel = hintLabel
        cachedSpaceHintSpanKeyId = state.spaceHintSpanKeyId
        cachedSpaceHintFunctionSizePx = hintFontSize
        cachedSpaceHintLabelInsetPx = labelInsetPx
    }

    private fun drawMergedSpaceHint(
        canvas: Canvas,
        spanItem: KeyRect,
        spanPrepared: PreparedKeyLabel,
        spaceItem: KeyRect,
        spacePrepared: PreparedKeyLabel,
        hintTextAlpha: Float,
        normalLabelAlpha: Float,
        mergeCapAlpha: Float,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
    ) {
        val fade = state.trackpadContentFade.coerceIn(0f, 1f)
        val mergedColor = theme.trackpadSurfaceColor(theme.key, theme.key, fade)
        val baseShadowAlpha = ((1f - fade) * Color.alpha(theme.shadow)).roundToInt().coerceIn(0, 255)
        if (mergeCapAlpha >= 1f) {
            paints.drawSquircleCap(
                canvas = canvas,
                rect = mergedSpaceRect,
                cap = metrics.appearance.cap,
                fillColor = mergedColor,
                shadowColor = theme.shadow,
                shadowAlpha = baseShadowAlpha,
            )
        } else if (mergeCapAlpha > 0f) {
            val leftRect = if (spanItem.rect.left <= spaceItem.rect.left) spanItem.rect else spaceItem.rect
            val rightRect = if (leftRect === spanItem.rect) spaceItem.rect else spanItem.rect
            val gapLeft = leftRect.right
            val gapRight = rightRect.left
            val shadowOffset = metrics.appearance.cap.shadowOffsetPx
            val gapShadowAlpha = (baseShadowAlpha * mergeCapAlpha).roundToInt().coerceIn(0, 255)
            if (gapRight > gapLeft && shadowOffset > 0f && gapShadowAlpha > 0) {
                paints.shadow.color = theme.shadow
                paints.shadow.alpha = gapShadowAlpha
                canvas.drawRect(
                    gapLeft,
                    mergedSpaceRect.bottom,
                    gapRight,
                    mergedSpaceRect.bottom + shadowOffset,
                    paints.shadow,
                )
                paints.shadow.alpha = 255
            }
            paints.drawSquircleCap(
                canvas = canvas,
                rect = mergedSpaceRect,
                cap = metrics.appearance.cap,
                fillColor = withAlphaScale(mergedColor, mergeCapAlpha),
                shadowColor = theme.shadow,
                shadowAlpha = 0,
            )
        }

        val baseTextAlpha = ((1f - fade) * 255f).toInt().coerceIn(0, 255)
        val spaceDimAlpha = if (state.dimInactiveKeys && spaceItem.key.id != state.focusedOverlayKeyId) {
            (baseTextAlpha * KeyboardTheme.DIMMED_KEY_ALPHA).roundToInt().coerceIn(0, 255)
        } else {
            baseTextAlpha
        }
        val drawnHintAlpha = (spaceDimAlpha * hintTextAlpha).roundToInt().coerceIn(0, 255)
        if (drawnHintAlpha > 0) {
            drawPreparedText(canvas, preparedSpaceHint, theme.text, drawnHintAlpha)
        }

        if (normalLabelAlpha > 0f) {
            val spanDimAlpha = if (state.dimInactiveKeys && spanItem.key.id != state.focusedOverlayKeyId) {
                (baseTextAlpha * KeyboardTheme.DIMMED_KEY_ALPHA).roundToInt().coerceIn(0, 255)
            } else {
                baseTextAlpha
            }
            val drawnSpanAlpha = (spanDimAlpha * normalLabelAlpha).roundToInt().coerceIn(0, 255)
            val drawnSpaceAlpha = (spaceDimAlpha * normalLabelAlpha).roundToInt().coerceIn(0, 255)
            if (drawnSpanAlpha > 0 && state.blankKeyId != spanItem.key.id) {
                drawPreparedText(canvas, spanPrepared, theme.text, drawnSpanAlpha)
            }
            if (drawnSpaceAlpha > 0 && state.blankKeyId != spaceItem.key.id) {
                drawPreparedText(canvas, spacePrepared, theme.text, drawnSpaceAlpha)
            }
        }

        // Pressing the merged companion key (e.g. T9 `选拼音`) reveals its pressed
        // keycap and label directly on top without cancelling the running hint timer.
        if (state.isPressed(spanItem)) {
            drawKey(
                canvas = canvas,
                item = spanItem,
                prepared = spanPrepared,
                metrics = metrics,
                theme = theme,
                state = state,
                drawShadow = false,
            )
        }
    }

    private fun ensurePreparedLabels(
        keys: List<KeyRect>,
        metrics: KeyboardMetrics,
        state: KeyRenderState,
    ) {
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
        val kaomojiFontSize = metrics.specialFontSizePx * tuning.typography.kaomojiSizeRatio
        val labelInsetPx = metrics.appearance.cap.labelInsetPx
        val uppercase = state.shiftState != ShiftState.OFF

        if (cachedKeys === keys &&
            cachedPlane == state.plane &&
            cachedUppercase == uppercase &&
            cachedReturnLabel == state.returnLabel &&
            cachedCharSizePx == charFontSize &&
            cachedGroupSizePx == groupLetterFontSize &&
            cachedFunctionSizePx == functionFontSize &&
            cachedKaomojiSizePx == kaomojiFontSize &&
            cachedGroupSpacingEm == state.groupLetterSpacingEm &&
            cachedLabelInsetPx == labelInsetPx
        ) {
            return
        }

        if (preparedPool.size < keys.size) {
            val previous = preparedPool
            preparedPool = Array(keys.size) { i ->
                if (i < previous.size) previous[i] else PreparedKeyLabel()
            }
        }

        paints.text.typeface = paints.typefaceRegular
        paints.text.textSize = charFontSize
        paints.text.letterSpacing = 0f
        paints.text.getFontMetrics(paints.fontMetrics)
        val charBaselineOffset = -(paints.fontMetrics.ascent + paints.fontMetrics.descent) * 0.5f

        for (i in keys.indices) {
            prepareSingleKey(
                target = preparedPool[i],
                item = keys[i],
                state = state,
                charFontSize = charFontSize,
                groupLetterFontSize = groupLetterFontSize,
                functionFontSize = functionFontSize,
                kaomojiFontSize = kaomojiFontSize,
                labelInsetPx = labelInsetPx,
                charBaselineOffset = charBaselineOffset,
            )
        }
        paints.text.letterSpacing = 0f
        paints.text.typeface = paints.typefaceRegular

        cachedKeys = keys
        cachedPlane = state.plane
        cachedUppercase = uppercase
        cachedReturnLabel = state.returnLabel
        cachedCharSizePx = charFontSize
        cachedGroupSizePx = groupLetterFontSize
        cachedFunctionSizePx = functionFontSize
        cachedKaomojiSizePx = kaomojiFontSize
        cachedGroupSpacingEm = state.groupLetterSpacingEm
        cachedLabelInsetPx = labelInsetPx
    }

    private fun prepareSingleKey(
        target: PreparedKeyLabel,
        item: KeyRect,
        state: KeyRenderState,
        charFontSize: Float,
        groupLetterFontSize: Float,
        functionFontSize: Float,
        kaomojiFontSize: Float,
        labelInsetPx: Float,
        charBaselineOffset: Float,
    ) {
        val key = item.key
        val rect = item.rect
        target.isPipe = false
        target.text = ""
        target.typefaceKind = TYPEFACE_REGULAR
        target.textSizePx = 0f
        target.letterSpacingEm = 0f
        target.x = 0f
        target.baseline = 0f
        target.glyphCount = 0

        when (key.type) {
            KeyType.CHAR -> {
                val label = KeyLabels.displayLabelOf(key, state.plane, state.shiftState)
                if (label.isEmpty()) return
                if (KeyboardGlyphs.isPipe(label)) {
                    target.isPipe = true
                    target.textSizePx = charFontSize
                    return
                }
                val useMedium = KeyboardText.useMediumWeight(label)
                val sizeRatio = KeyboardText.sizeRatio(label, tuning.typography.atSizeRatio)
                var targetSize = charFontSize * sizeRatio
                val maxWidth = max(0f, rect.width() - labelInsetPx * 2f)

                paints.text.typeface = if (useMedium) paints.typefaceMedium else paints.typefaceRegular
                paints.text.textSize = targetSize
                paints.text.letterSpacing = 0f
                var measuredWidth = paints.text.measureText(label)
                if (maxWidth > 0f && measuredWidth > maxWidth && measuredWidth > 0f) {
                    targetSize *= (maxWidth / measuredWidth)
                    paints.text.textSize = targetSize
                    measuredWidth = paints.text.measureText(label)
                }
                paints.text.getTextBounds(label, 0, label.length, paints.textBounds)
                target.text = label
                target.typefaceKind = if (useMedium) TYPEFACE_MEDIUM else TYPEFACE_REGULAR
                target.textSizePx = targetSize
                target.x = KeyboardText.inkCenteredXFromBounds(
                    bounds = paints.textBounds,
                    centerX = rect.centerX(),
                    measuredWidth = measuredWidth,
                )
                target.baseline = when {
                    sizeRatio != 1f ->
                        KeyboardText.inkCenteredBaselineFromBounds(paints.textBounds, rect.centerY())
                    targetSize == charFontSize && !useMedium ->
                        rect.centerY() + charBaselineOffset
                    else -> {
                        paints.text.getFontMetrics(paints.fontMetrics)
                        rect.centerY() - (paints.fontMetrics.ascent + paints.fontMetrics.descent) * 0.5f
                    }
                }
            }

            KeyType.T9_LETTER -> prepareFittedCentered(
                target = target,
                text = key.label,
                rect = rect,
                typefaceKind = TYPEFACE_REGULAR,
                baseSizePx = groupLetterFontSize,
                letterSpacingEm = state.groupLetterSpacingEm,
                horizontalPaddingPx = labelInsetPx,
            )

            KeyType.T9_PUNCT_CYCLE -> prepareUniformPunctuation(
                target = target,
                text = key.label,
                rect = rect,
                baseSizePx = groupLetterFontSize,
                horizontalPaddingPx = labelInsetPx,
            )

            KeyType.SPACE,
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            KeyType.T9_PINYIN_SELECT,
            KeyType.T9_DELIMITER,
            KeyType.T9_MORE,
            -> prepareFittedCentered(
                target = target,
                text = key.label,
                rect = rect,
                typefaceKind = TYPEFACE_FUNCTION,
                baseSizePx = functionFontSize,
                letterSpacingEm = 0f,
                horizontalPaddingPx = labelInsetPx,
            )

            KeyType.RETURN -> prepareFittedCentered(
                target = target,
                text = state.returnLabel ?: key.label,
                rect = rect,
                typefaceKind = TYPEFACE_FUNCTION,
                baseSizePx = functionFontSize,
                letterSpacingEm = 0f,
                horizontalPaddingPx = labelInsetPx,
            )

            KeyType.KAOMOJI -> prepareFittedCentered(
                target = target,
                text = key.label,
                rect = rect,
                typefaceKind = TYPEFACE_KAOMOJI,
                baseSizePx = kaomojiFontSize,
                letterSpacingEm = 0f,
                horizontalPaddingPx = labelInsetPx,
            )

            KeyType.SHIFT,
            KeyType.DELETE,
            KeyType.LANGUAGE,
            -> Unit
        }
    }

    private fun prepareFittedCentered(
        target: PreparedKeyLabel,
        text: String,
        rect: RectF,
        typefaceKind: Int,
        baseSizePx: Float,
        letterSpacingEm: Float,
        horizontalPaddingPx: Float,
    ) {
        if (text.isEmpty()) return
        paints.text.typeface = typefaceFor(typefaceKind)
        paints.text.textSize = baseSizePx
        if (letterSpacingEm != 0f) paints.text.letterSpacing = letterSpacingEm
        try {
            val maxWidth = max(0f, rect.width() - horizontalPaddingPx * 2f)
            val rawWidth = paints.text.measureText(text)
            var drawn = text
            var fittedSize = baseSizePx
            var measuredWidth = rawWidth
            if (maxWidth > 0f && rawWidth > maxWidth) {
                val scale = (maxWidth / rawWidth).coerceAtLeast(KeyboardText.DEFAULT_MIN_FIT_SCALE)
                fittedSize = baseSizePx * scale
                paints.text.textSize = fittedSize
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
            target.text = drawn
            target.typefaceKind = typefaceKind
            target.textSizePx = fittedSize
            target.letterSpacingEm = letterSpacingEm
            target.baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            target.x = KeyboardText.inkCenteredX(
                paints.text,
                drawn,
                rect.centerX(),
                paints.textBounds,
                measuredWidth,
            )
        } finally {
            if (letterSpacingEm != 0f) paints.text.letterSpacing = 0f
        }
    }

    private fun prepareUniformPunctuation(
        target: PreparedKeyLabel,
        text: String,
        rect: RectF,
        baseSizePx: Float,
        horizontalPaddingPx: Float,
    ) {
        val count = text.length
        if (count <= 1 || count > MAX_UNIFORM_GLYPHS) {
            prepareFittedCentered(
                target = target,
                text = text,
                rect = rect,
                typefaceKind = TYPEFACE_REGULAR,
                baseSizePx = baseSizePx,
                letterSpacingEm = 0f,
                horizontalPaddingPx = horizontalPaddingPx,
            )
            return
        }
        paints.text.typeface = paints.typefaceRegular
        paints.text.letterSpacing = 0f
        val maxWidth = max(0f, rect.width() - horizontalPaddingPx * 2f)
        val gapRatio = tuning.typography.t9PunctInkGapRatio

        fun measureAt(sizePx: Float): Float {
            paints.text.textSize = sizePx
            val gapPx = sizePx * gapRatio
            var total = 0f
            for (i in 0 until count) {
                val adv = paints.text.measureText(text, i, i + 1)
                paints.text.getTextBounds(text, i, i + 1, paints.textBounds)
                val bw = paints.textBounds.width()
                val inkW = if (bw > 0) bw.toFloat() else adv
                val inkL = if (bw > 0) paints.textBounds.left.toFloat() else 0f
                scratchAdvances[i] = adv
                scratchInkWidths[i] = inkW
                scratchInkLefts[i] = inkL
                total += inkW
                if (i > 0) total += gapPx
            }
            return total
        }

        var fittedSize = baseSizePx
        val rawTotal = measureAt(baseSizePx)
        if (maxWidth > 0f && rawTotal > maxWidth && rawTotal > 0f) {
            val scale = (maxWidth / rawTotal).coerceAtLeast(KeyboardText.DEFAULT_MIN_FIT_SCALE)
            fittedSize = baseSizePx * scale
            measureAt(fittedSize)
        }

        if (target.glyphX.size < count) {
            target.glyphX = FloatArray(count)
        }
        KeyboardText.layoutUniformInkDrawX(
            count = count,
            inkLefts = scratchInkLefts,
            inkWidths = scratchInkWidths,
            advances = scratchAdvances,
            gapPx = fittedSize * gapRatio,
            centerX = rect.centerX(),
            outDrawX = target.glyphX,
        )
        val fm = paints.fontMetrics
        paints.text.getFontMetrics(fm)
        target.text = text
        target.typefaceKind = TYPEFACE_REGULAR
        target.textSizePx = fittedSize
        target.letterSpacingEm = 0f
        target.baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        target.glyphCount = count
    }

    private fun typefaceFor(kind: Int) = when (kind) {
        TYPEFACE_MEDIUM -> paints.typefaceMedium
        TYPEFACE_FUNCTION -> paints.typefaceFunction
        TYPEFACE_KAOMOJI -> paints.typefaceKaomoji
        else -> paints.typefaceRegular
    }

    private fun drawKey(
        canvas: Canvas,
        item: KeyRect,
        prepared: PreparedKeyLabel,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
        suppressContent: Boolean = false,
        inlineSpaceHint: Boolean = false,
        inlineSpaceHintTextAlpha: Float = 0f,
        inlineSpaceNormalAlpha: Float = 1f,
        drawShadow: Boolean = true,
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

        val shadowAlpha = if (drawShadow) {
            ((1f - fade) * Color.alpha(theme.shadow)).roundToInt().coerceIn(0, 255)
        } else {
            0
        }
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

        if (!suppressContent) {
            drawKeyContent(
                canvas = canvas,
                item = item,
                prepared = prepared,
                activeShift = activeShift,
                pressed = pressedNow,
                capColor = drawColor,
                metrics = metrics,
                theme = theme,
                state = state,
                inlineSpaceHint = inlineSpaceHint,
                inlineSpaceHintTextAlpha = inlineSpaceHintTextAlpha,
                inlineSpaceNormalAlpha = inlineSpaceNormalAlpha,
            )
        }
    }

    private fun drawKeyContent(
        canvas: Canvas,
        item: KeyRect,
        prepared: PreparedKeyLabel,
        activeShift: Boolean,
        pressed: Boolean,
        capColor: Int,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        state: KeyRenderState,
        inlineSpaceHint: Boolean,
        inlineSpaceHintTextAlpha: Float,
        inlineSpaceNormalAlpha: Float,
    ) {
        val key = item.key
        if (state.blankKeyId == key.id) return
        val baseAlpha = ((1f - state.trackpadContentFade) * 255f).toInt().coerceIn(0, 255)
        val contentAlpha = when {
            state.dimInactiveKeys && key.id != state.focusedOverlayKeyId ->
                (baseAlpha * KeyboardTheme.DIMMED_KEY_ALPHA).roundToInt().coerceIn(0, 255)
            key.bareIcon && pressed ->
                (baseAlpha * KeyIcons.PRESSED_ALPHA / 255).coerceIn(0, 255)
            else -> baseAlpha
        }
        if (contentAlpha == 0) return
        val rect = item.rect
        when (key.type) {
            KeyType.CHAR -> {
                if (key.id == state.calloutKey?.key?.id ||
                    (state.accentActive && key.id == state.accentKey?.key?.id)
                ) {
                    return
                }
                if (prepared.isPipe) {
                    KeyboardGlyphs.drawPipe(
                        canvas = canvas,
                        centerX = rect.centerX(),
                        centerY = rect.centerY(),
                        fontSizePx = prepared.textSizePx,
                        paint = paints.icon,
                        color = theme.text,
                        alpha = contentAlpha,
                        heightRatio = tuning.typography.pipeHeightRatio,
                        strokeRatio = tuning.typography.pipeStrokeRatio,
                    )
                } else {
                    drawPreparedText(canvas, prepared, theme.text, contentAlpha)
                }
            }

            KeyType.SPACE -> {
                if (inlineSpaceHint) {
                    val hintAlpha = (contentAlpha * inlineSpaceHintTextAlpha).roundToInt().coerceIn(0, 255)
                    val normalAlpha = (contentAlpha * inlineSpaceNormalAlpha).roundToInt().coerceIn(0, 255)
                    if (hintAlpha > 0) drawPreparedText(canvas, preparedSpaceHint, theme.text, hintAlpha)
                    if (normalAlpha > 0) drawPreparedText(canvas, prepared, theme.text, normalAlpha)
                } else {
                    drawPreparedText(canvas, prepared, theme.text, contentAlpha)
                }
            }

            KeyType.T9_LETTER,
            KeyType.T9_PUNCT_CYCLE,
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_SYMBOLS,
            KeyType.SWITCH_ALPHA,
            KeyType.T9_PINYIN_SELECT,
            KeyType.T9_DELIMITER,
            KeyType.T9_MORE,
            KeyType.KAOMOJI,
            -> drawPreparedText(canvas, prepared, theme.text, contentAlpha)

            KeyType.RETURN -> drawPreparedText(
                canvas = canvas,
                prepared = prepared,
                color = if (state.returnActive) theme.onAccent else theme.text,
                alpha = contentAlpha,
            )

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

    private fun drawPreparedText(
        canvas: Canvas,
        prepared: PreparedKeyLabel,
        color: Int,
        alpha: Int,
    ) {
        val text = prepared.text
        if (text.isEmpty()) return
        paints.text.typeface = typefaceFor(prepared.typefaceKind)
        paints.text.textSize = prepared.textSizePx
        paints.text.color = color
        paints.text.alpha = alpha
        val spaced = prepared.letterSpacingEm != 0f
        if (spaced) paints.text.letterSpacing = prepared.letterSpacingEm
        try {
            val glyphCount = prepared.glyphCount
            if (glyphCount > 0) {
                val xs = prepared.glyphX
                for (i in 0 until glyphCount) {
                    canvas.drawText(text, i, i + 1, xs[i], prepared.baseline, paints.text)
                }
            } else {
                canvas.drawText(text, prepared.x, prepared.baseline, paints.text)
            }
        } finally {
            if (spaced) paints.text.letterSpacing = 0f
            if (alpha != 255) paints.text.alpha = 255
        }
    }

    private fun withAlphaScale(color: Int, scale: Float): Int {
        val alpha = (Color.alpha(color) * scale).roundToInt().coerceIn(0, 255)
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private companion object {
        const val TYPEFACE_REGULAR = 0
        const val TYPEFACE_MEDIUM = 1
        const val TYPEFACE_FUNCTION = 2
        const val TYPEFACE_KAOMOJI = 3
        const val MAX_UNIFORM_GLYPHS = 8
        val EMPTY_FLOAT_ARRAY = FloatArray(0)
    }
}
