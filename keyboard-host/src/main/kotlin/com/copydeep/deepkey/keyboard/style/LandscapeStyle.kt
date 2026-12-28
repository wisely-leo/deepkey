package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.keyboard.theme.KeyAppearanceSpec
import kotlin.math.max
import kotlin.math.min

/**
 * Landscape rules measured from the same iPhone at 956 x 440 pt @3x. The
 * measured 715 pt content block is centered inside the Android keyboard;
 * vertical values are reference sizes at the phone content width and scale
 * with the content block so larger screens keep proportional controls.
 */
object LandscapeStyle : KeyboardStyle {

    // iOS landscape content block: x=120.3..835.3 (715pt).
    // Two top rows: 10 keys, 66-67.3pt, gaps 5.3pt.
    // Letters row 3: Shift/Delete 88pt, seven letters 66-67.3pt.
    // Chinese numbers/symbols row 3: six middle keys 81pt.
    // English numbers/symbols row 3: five middle keys 95-96pt.
    // Bottom row: 123/emoji 64.7pt, space 427pt, return 137pt.
    // Converted into the shared 440-wide space so scaleX math is unchanged.
    override val layout = LayoutSpec(
        referenceWidth = KeyboardReference.WIDTH_PT,
        outerMargin = 0f,
        keyWidth = 41.04f,
        keyPitch = 44.328f,
        wideModifier = 53.97f,
        row2Side = 22f,
        row3LetterX = 66.46f,
        row3LetterPitch = 44.45f,
        row3DeleteX = 385.66f,
        row3DeleteWidth = 54.58f,
        middleFiveX = 66.46f,
        middleFiveWidth = 58.58f,
        middleFivePitch = 62.21f,
        middleSixX = 61.78f,
        middleSixWidth = 49.91f,
        middleSixPitch = 53.33f,
        bottomLeftWidth = 39.81f,
        bottomLanguageX = 44.55f,
        bottomLanguageWidth = 39.81f,
        bottomSpaceX = 88.25f,
        bottomSpaceWidth = 262.77f,
        bottomReturnX = 355.7f,
        bottomReturnWidth = 84.3f,
    )

    override val appearance: KeyAppearanceSpec = KeyAppearanceSpec.Landscape

    override val strip = StripSpec(
        leftInset = Length.IosPt(1.75f),
        cellPadding = Length.IosPt(7.5833f),
        gap = Length.IosPt(4.9f),
        selectedInset = Length.BarHeight(5.8f / 37.7f),
        expandWidth = Length.IosPt(32.6667f),
        chevronHalfSize = Length.BarHeight(6.6f / 37.7f),
        chevronStroke = Length.BarHeight(1.3f / 37.7f),
        quickTypeTextInset = Length.IosPt(6.5f),
        quickTypeDividerWidth = Length.BarHeight(0.0227f),
        quickTypeDividerHeightRatio = 0.402f,
        // Measured from iOS 18 landscape QuickType bar (44pt): symmetric 6pt top/bottom
        // (height 32pt), expressed as BarHeight ratios to track the 50% height cap.
        quickTypeHighlightTopInset = Length.BarHeight(6f / 44f),
        quickTypeHighlightBottomInset = Length.BarHeight(6f / 44f),
    )

    override val panel = PanelSpec(
        // Every expanded row uses the collapsed candidate row height.
        rowHeight = Length.BarHeight(1f),
        columns = 10,
        kaomojiColumns = 4,
        // IMG_2612: the grid starts at the content block's left edge and ends
        // before the chevron area; the former portrait 1pt inset is not there.
        leftInset = Length.IosPt(0f),
        // Match the collapsed strip's first-candidate background (strip.leftInset).
        contentInset = Length.IosPt(1.75f),
        itemGap = Length.IosPt(3.25f),
        cellPadding = Length.IosPt(13f),
        textInset = Length.IosPt(0.8125f),
        selectionTextMargin = Length.IosPt(1.625f),
        // IMG_2612/2608: a single hairline (1px @3x) between rows.
        dividerWidth = Length.IosPt(0.33f),
        selectedInset = Length.BarHeight(4.7f / 37.7f),
        selectedGapXLimit = Length.IosPt(13f),
        selectedGapXMaxFactor = 0.08f,
        selectedGapY = Length.IosPt(5.8f),
        selectedGapYMaxFactor = 0.11f,
        chevronPressedSize = Length.IosPt(30f),
    )

    /**
     * Landscape emoji page anchored to the centered 715pt keyboard content
     * block (matching the letters/numbers/symbols work area and staying clear
     * of cutouts and edge gestures). Four rows with 13 columns keep cell
     * proportions aligned with portrait (55 x 40pt vs 53 x 42.4pt), while
     * 40 history items fit cleanly inside a single viewport (10 x 4 columns).
     * No space key; left return and right delete icons mirror symmetrically.
     */
    override val fullPage = FullPageSpec(
        referenceWidthPt = KeyboardReference.LANDSCAPE_CONTENT_WIDTH_PT,
        columns = 13,
        rows = 4,
        cellWidthPt = 55f,
        cellHeightPt = 40f,
        topPaddingPt = 4f,
        glyphSizePt = 29f,
        controlBarHeightPt = 56f,
        bottomAreaHeightPt = 0f,
        controlCenterOffsetPt = 21f,
        sideControlInsetPt = 36f,
        categoryBarInsetPt = 160f,
        returnHitRadiusPt = 34f,
        deleteHitRadiusPt = 34f,
        clearHitRadiusPt = 36f,
    )

    /** Automatic landscape bottom blank area in reference pt (before any user override). */
    fun autoBottomAreaPt(): Float = AdaptivePolicy.LANDSCAPE_AUTO_BOTTOM_AREA_PT

    override fun contentWidthPx(environment: KeyboardEnvironment): Float {
        val safeWidth = max(environment.windowWidthPx, 1).toFloat()
        val screenWidth = max(environment.displayWidthPx, environment.windowWidthPx).toFloat()
        val shortEdge = max(environment.displayHeightPx, 1).toFloat()
        val targetWidth = AdaptivePolicy.landscapeTargetContentWidthPx(screenWidth, shortEdge)
        return min(safeWidth, targetWidth)
    }

    override fun contentLeftPx(
        environment: KeyboardEnvironment,
        contentWidthPx: Float,
    ): Float {
        val safeWidth = max(environment.windowWidthPx, 1)
        val screenWidth = max(environment.displayWidthPx, safeWidth)
        return ((screenWidth - contentWidthPx) / 2f - environment.windowLeftPx)
            .coerceIn(0f, max(0f, safeWidth - contentWidthPx))
    }

    override fun verticalMetrics(
        environment: KeyboardEnvironment,
        scaleX: Float,
        barVisible: Boolean,
    ): VerticalMetrics {
        val contentWidthPx = scaleX * layout.referenceWidth
        // Reference values were captured at LANDSCAPE_REFERENCE_CONTENT_DP;
        // scale with the content block and cap total bar-on height so short
        // aspect ratios or enlarged Display Size never bury the input field.
        val pxPerRefDp = contentWidthPx / AdaptivePolicy.LANDSCAPE_REFERENCE_CONTENT_DP
        val fullscreenLayout =
            environment.settings.keyboardLayoutMode == KeyboardLayoutMode.FULLSCREEN
        val autoBottomPt = if (fullscreenLayout) {
            max(
                AdaptivePolicy.LANDSCAPE_AUTO_BOTTOM_AREA_PT,
                KeyboardReference.FULLSCREEN_BOTTOM_STRIP_MIN_PT,
            )
        } else {
            AdaptivePolicy.LANDSCAPE_AUTO_BOTTOM_AREA_PT
        }
        // In the fullscreen layout an explicit bottom-spacing override is added
        // on top of the reserved strip band, so the slider keeps working instead
        // of being pinned to the strip minimum.
        val overrideBottomPt = environment.landscapeBottomAreaPt
            ?.takeIf { it.isFinite() }
            ?.coerceIn(0f, AdaptivePolicy.MAX_LANDSCAPE_BOTTOM_AREA_PT)
        val fullscreenOverridePt = if (fullscreenLayout && overrideBottomPt != null) {
            KeyboardReference.FULLSCREEN_BOTTOM_STRIP_MIN_PT + overrideBottomPt
        } else {
            null
        }
        val rawBottomPx = (fullscreenOverridePt ?: autoBottomPt) * iosPtToPx(contentWidthPx)
        val rawBarOnHeightPx = (
            KeyboardReference.LANDSCAPE_SUGGESTION_BAR_HEIGHT_DP +
                3f * KeyboardReference.LANDSCAPE_ROW_PITCH_DP +
                KeyboardReference.LANDSCAPE_KEY_HEIGHT_DP
            ) * pxPerRefDp + rawBottomPx
        val maxHeightPx = max(environment.displayHeightPx, 1) *
            AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO
        // The 50% budget bounds the whole window, navigation strip included:
        // - 3-button navigation appends the strip below the keyboard, so the
        //   capped body must fit in `maxHeight - bottomExtensionPx`.
        // - Gesture navigation absorbs the inset into its 14pt bottom blank
        //   area (`max(defaultBottom * capFactor, insetPx)`), so the tighter of
        //   the standard ratio and the inset-adjusted body ratio governs
        //   `capFactor` (guaranteeing total height never exceeds 50%).
        val insetPx = environment.navigationBarBottomInsetPx.coerceAtLeast(0)
        val bottomExtensionPx = AdaptivePolicy.navigationBarExtensionPx(
            insetPx = insetPx,
            isButtonNavigation = environment.isButtonNavigation,
        )
        val capFactor = if (bottomExtensionPx > 0) {
            val keyboardBudgetPx = (maxHeightPx - bottomExtensionPx).coerceAtLeast(0f)
            if (rawBarOnHeightPx > keyboardBudgetPx && rawBarOnHeightPx > 0f) {
                keyboardBudgetPx / rawBarOnHeightPx
            } else {
                1f
            }
        } else {
            val standardCap = if (rawBarOnHeightPx > 0f) {
                maxHeightPx / rawBarOnHeightPx
            } else {
                1f
            }
            val bodyPx = (rawBarOnHeightPx - rawBottomPx).coerceAtLeast(0f)
            val insetCap = if (insetPx > 0 && bodyPx > 0f) {
                (maxHeightPx - insetPx).coerceAtLeast(0f) / bodyPx
            } else {
                1f
            }
            min(standardCap, insetCap).coerceIn(0f, 1f)
        }
        val cappedPxPerRefDp = pxPerRefDp * capFactor

        val keyHeightPx = KeyboardReference.LANDSCAPE_KEY_HEIGHT_DP * cappedPxPerRefDp
        val scaleY = keyHeightPx / KeyboardReference.KEY_HEIGHT_PT
        val visualPtPx = iosPtToPx(contentWidthPx) * capFactor

        // The iOS landscape candidate band sits directly on the key rows; the
        // small top gap only applies when the band is hidden.
        val topGap = if (barVisible) 0f else AdaptivePolicy.LANDSCAPE_TOP_ROW_GAP_PT * visualPtPx
        val topPadding =
            KeyboardReference.LANDSCAPE_TOP_PADDING_DP * cappedPxPerRefDp + topGap
        val barHeight = if (barVisible) {
            KeyboardReference.LANDSCAPE_SUGGESTION_BAR_HEIGHT_DP * cappedPxPerRefDp
        } else {
            0f
        }
        val keyAreaTop = if (barVisible) barHeight + topGap else topPadding
        val keyArea = (
            3f * KeyboardReference.LANDSCAPE_ROW_PITCH_DP +
                KeyboardReference.LANDSCAPE_KEY_HEIGHT_DP
            ) * cappedPxPerRefDp
        val defaultBottom = autoBottomPt * visualPtPx
        val resolvedBottom = AdaptivePolicy.resolveBottomAreaPx(
            overridePt = environment.landscapeBottomAreaPt,
            defaultBottomPx = defaultBottom,
            visualPtPx = visualPtPx,
            maxPt = AdaptivePolicy.MAX_LANDSCAPE_BOTTOM_AREA_PT,
        )
        val fullscreenStripMin = KeyboardReference.FULLSCREEN_BOTTOM_STRIP_MIN_PT * visualPtPx
        val bottom = when {
            !fullscreenLayout -> resolvedBottom
            overrideBottomPt != null -> fullscreenStripMin + resolvedBottom
            else -> max(resolvedBottom, fullscreenStripMin)
        }
        val resolvedBottomArea = AdaptivePolicy.resolvedBottomAreaHeightPx(
            bottomAreaHeightPx = bottom,
            insetPx = insetPx,
            isButtonNavigation = environment.isButtonNavigation,
        )
        val rowPitch = KeyboardReference.LANDSCAPE_ROW_PITCH_DP * cappedPxPerRefDp
        return VerticalMetrics(
            keyHeightPx = keyHeightPx,
            scaleY = scaleY,
            topPaddingPx = topPadding,
            suggestionBarHeightPx = barHeight,
            keyAreaTopPx = keyAreaTop,
            keyAreaHeightPx = keyArea,
            bottomAreaHeightPx = resolvedBottomArea,
            defaultBottomAreaHeightPx = defaultBottom,
            rowPitchPx = rowPitch,
            totalHeightPx = (keyAreaTop + keyArea + resolvedBottomArea).toInt(),
            visualPtPx = visualPtPx,
            heightCapFactor = capFactor,
            bottomExtensionPx = bottomExtensionPx,
        )
    }

    private fun verticalPxPerRefDp(scaleY: Float): Float =
        (scaleY * KeyboardReference.KEY_HEIGHT_PT) / KeyboardReference.LANDSCAPE_KEY_HEIGHT_DP

    fun heightCapFactor(verticalPxPerRefDp: Float, contentWidthPx: Float): Float {
        val unconstrainedPxPerRefDp = contentWidthPx / AdaptivePolicy.LANDSCAPE_REFERENCE_CONTENT_DP
        return if (unconstrainedPxPerRefDp > 0f) {
            min(1f, verticalPxPerRefDp / unconstrainedPxPerRefDp)
        } else {
            1f
        }
    }

    override fun typography(
        environment: KeyboardEnvironment,
        scaleX: Float,
        vertical: VerticalMetrics,
        contentWidthPx: Float,
    ): TypographyMetrics {
        // Match the reference pixel size: 715 pt @3x spans the content block.
        val referenceScale = contentWidthPx /
            (KeyboardReference.LANDSCAPE_CONTENT_WIDTH_PT * 3f)
        // Candidate typography follows the capped landscape vertical scale so
        // it stays proportional to the candidate bar across every DPI. Key
        // labels shrink by the same height-cap ratio when the 50% height cap
        // engages on compact/short screens.
        val capFactor = vertical.heightCapFactor
        val pxPerRefDp = (contentWidthPx / AdaptivePolicy.LANDSCAPE_REFERENCE_CONTENT_DP) * capFactor
        return TypographyMetrics(
            fontSizePx = referenceScale * KeyboardReference.LANDSCAPE_FONT_SIZE_PT * 3f *
                capFactor,
            specialFontSizePx = referenceScale *
                KeyboardReference.LANDSCAPE_SPECIAL_FONT_SIZE_PT * 3f * capFactor,
            suggestionFontSizePx =
                KeyboardReference.LANDSCAPE_SUGGESTION_FONT_SIZE_DP * pxPerRefDp,
            chineseCandidateFontSizePx =
                KeyboardReference.LANDSCAPE_CHINESE_CANDIDATE_FONT_SIZE_DP * pxPerRefDp,
        )
    }

    @Deprecated(
        message = "Use VerticalMetrics.visualPtPx or iosPtToPx(contentWidthPx) instead.",
        replaceWith = ReplaceWith("iosPtToPx(contentWidthPx)"),
    )
    override fun visualPtPx(scaleX: Float, scaleY: Float, contentWidthPx: Float): Float =
        iosPtToPx(contentWidthPx) * heightCapFactor(verticalPxPerRefDp(scaleY), contentWidthPx)

    override fun iosPtToPx(contentWidthPx: Float): Float =
        contentWidthPx / KeyboardReference.LANDSCAPE_CONTENT_WIDTH_PT
}
