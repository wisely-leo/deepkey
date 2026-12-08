package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.keyboard.appearance.KeyAppearanceSpec
import kotlin.math.max
import kotlin.math.min

/**
 * Portrait rules measured from iPhone 16 Pro Max (440 x 956 pt @3x).
 * The key height follows the keyboard width, clamped to a usable minimum.
 */
object PortraitStyle : KeyboardStyle {

    override val layout = LayoutSpec(
        referenceWidth = KeyboardReference.WIDTH_PT,
        outerMargin = 4f,
        keyWidth = 37.8f,
        keyPitch = 43.8f,
        wideModifier = 48.3f,
        row2Side = 25.9f,
        row3LetterX = 71f,
        row3LetterPitch = 43.7f,
        row3DeleteX = 387.7f,
        row3DeleteWidth = 48.3f,
        middleFiveX = 73.3f,
        middleFiveWidth = 53.3f,
        middleFivePitch = 59.4f,
        // Chinese rows: six keys centered between Shift and Delete, with the
        // regular 6pt gap. Measured from the portrait reference (x=188..1131px
        // at @3x, width 142px, pitch 160px); 62.8pt also centers the block
        // exactly between the 48.3pt Shift/Delete keys.
        middleSixX = 62.8f,
        middleSixWidth = 47.4f,
        middleSixPitch = 53.4f,
        bottomLeftWidth = 50f,
        bottomLanguageX = 59.7f,
        bottomLanguageWidth = 49.7f,
        bottomSpaceX = 114.3f,
        bottomSpaceWidth = 212.7f,
        bottomReturnX = 332.7f,
        bottomReturnWidth = 103.3f,
    )

    override val appearance: KeyAppearanceSpec = KeyAppearanceSpec.Portrait

    override val strip = StripSpec(
        leftInset = Length.RefX(4f),
        cellPadding = Length.RefX(8f),
        gap = Length.RefX(5f),
        selectedInset = Length.RefY(8f),
        // The scroll viewport ends at the reference divider (x=1183px @3x);
        // the chevron sits centered in the remaining 46pt.
        expandWidth = Length.RefX(46f),
        chevronHalfSize = Length.RefY(8f),
        chevronStroke = Length.RefY(1.6f),
        quickTypeTextInset = Length.RefX(4f),
        quickTypeDividerWidth = Length.RefX(1f),
        quickTypeDividerHeightRatio =
            KeyboardReference.SUGGESTION_DIVIDER_HEIGHT_PT /
                KeyboardReference.SUGGESTION_BAR_HEIGHT_PT,
    )

    override val panel = PanelSpec(
        // Every expanded row uses the collapsed candidate row height.
        rowHeight = Length.BarHeight(1f),
        columns = 6,
        // The grid divider starts 1pt from the content edge. The cell content
        // is inset so the expanded first-row selection lines up with the
        // collapsed strip's first candidate background (strip.leftInset).
        leftInset = Length.RefX(1f),
        contentInset = Length.RefX(3f),
        itemGap = Length.RefX(2f),
        cellPadding = Length.RefX(8f),
        textInset = Length.RefX(0.5f),
        selectionTextMargin = Length.RefX(1f),
        dividerWidth = Length.RefX(0.33f),
        selectedInset = Length.RefY(8f),
        selectedGapXLimit = Length.RefX(8f),
        selectedGapXMaxFactor = 0.08f,
        selectedGapY = Length.RefY(8f),
        selectedGapYMaxFactor = 0.11f,
        chevronPressedSize = Length.RefX(44f),
    )

    /**
     * iOS 18-inspired emoji page with the search area omitted: 8 x 5 lush grid
     * (40 emoji per viewport, matching history capacity), continuous horizontal
     * category scrolling, and a symmetric icon bottom bar aligned to the regular
     * keyboard's bottom row.
     */
    override val emojiPage = EmojiPageSpec(
        referenceWidthPt = KeyboardReference.WIDTH_PT,
        columns = 8,
        rows = 5,
        cellWidthPt = 53f,
        cellHeightPt = 42.4f,
        topPaddingPt = 9f,
        sectionGapPt = 14f,
        glyphSizePt = 31f,
        controlBarHeightPt = KeyboardReference.KEY_HEIGHT_PT,
        bottomAreaHeightPt = KeyboardReference.BOTTOM_AREA_HEIGHT_PT,
        controlCenterOffsetPt = 0f,
        sideControlInsetPt = 32f,
        categoryBarInsetPt = 76f,
        categoryIconSizePt = 17.5f,
        categoryIconStrokePt = 1.4f,
        categorySelectedRadiusPt = 14.5f,
        returnIconWidthPt = 19.4f,
        returnIconHeightPt = 16.4f,
        returnIconStrokePt = 1.60f,
        deleteWidthPt = 21.6f,
        deleteHeightPt = 18.0f,
        deleteStrokePt = 1.60f,
        labelFontPt = 17f,
        pressedRadiusRatio = 0.44f,
        returnHitRadiusPt = 30f,
        deleteHitRadiusPt = 30f,
        clearHitRadiusPt = 34f,
    )

    override fun contentWidthPx(environment: KeyboardEnvironment): Float =
        max(environment.windowWidthPx, 1).toFloat()

    override fun contentLeftPx(
        environment: KeyboardEnvironment,
        contentWidthPx: Float,
    ): Float = 0f

    /** Automatic portrait bottom blank area in reference pt (before any user override). */
    fun autoBottomAreaPt(isButtonNavigation: Boolean): Float =
        if (isButtonNavigation) {
            AdaptivePolicy.BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT
        } else {
            KeyboardReference.BOTTOM_AREA_HEIGHT_PT
        }

    private fun portraitKeyHeightPx(environment: KeyboardEnvironment): Float {
        val density = environment.safeDensity
        val widthBasedKeyHeightDp =
            KeyboardReference.KEY_HEIGHT_PT * environment.widthDp /
                KeyboardReference.WIDTH_PT
        val maxKeyHeightDp = AdaptivePolicy.maxPortraitKeyHeightDp(
            environment.displayHeightPx / density,
        )
        val keyHeightDp = max(
            AdaptivePolicy.MIN_RATIO_KEY_HEIGHT_DP,
            min(widthBasedKeyHeightDp, maxKeyHeightDp),
        )
        return keyHeightDp * density
    }

    override fun verticalMetrics(
        environment: KeyboardEnvironment,
        scaleX: Float,
        barVisible: Boolean,
    ): VerticalMetrics {
        val keyHeightPx = portraitKeyHeightPx(environment)
        val scaleY = keyHeightPx / KeyboardReference.KEY_HEIGHT_PT

        val topPadding = KeyboardReference.TOP_PADDING_PT * scaleY
        val barHeight = if (barVisible) {
            KeyboardReference.SUGGESTION_BAR_HEIGHT_PT * scaleY
        } else {
            0f
        }
        // The iOS reference places the first key row directly under the bar
        // (or under the 8pt top padding when predictions are off); there is no
        // extra background gap.
        val keyAreaTop = if (barVisible) barHeight else topPadding
        val keyArea = KeyboardReference.KEY_AREA_HEIGHT_PT * scaleY
        val autoBottom = autoBottomAreaPt(environment.isButtonNavigation) * scaleY
        val bottom = AdaptivePolicy.resolveBottomAreaPx(
            overridePt = environment.portraitBottomAreaPt,
            defaultBottomPx = autoBottom,
            visualPtPx = scaleY,
            maxPt = AdaptivePolicy.MAX_PORTRAIT_BOTTOM_AREA_PT,
        )
        val rowPitch = KeyboardReference.ROW_PITCH_PT * scaleY
        return VerticalMetrics(
            keyHeightPx = keyHeightPx,
            scaleY = scaleY,
            topPaddingPx = topPadding,
            suggestionBarHeightPx = barHeight,
            keyAreaTopPx = keyAreaTop,
            keyAreaHeightPx = keyArea,
            bottomAreaHeightPx = bottom,
            defaultBottomAreaHeightPx = autoBottom,
            rowPitchPx = rowPitch,
            totalHeightPx = (keyAreaTop + keyArea + bottom).toInt(),
        )
    }

    override fun typography(
        environment: KeyboardEnvironment,
        scaleX: Float,
        scaleY: Float,
        contentWidthPx: Float,
    ): TypographyMetrics {
        val fontSize = KeyboardReference.FONT_SIZE_PT * scaleY
        return TypographyMetrics(
            fontSizePx = fontSize,
            specialFontSizePx = KeyboardReference.SPECIAL_FONT_SIZE_PT * scaleY,
            suggestionFontSizePx = KeyboardReference.SUGGESTION_FONT_SIZE_PT * scaleY,
            chineseCandidateFontSizePx = KeyboardReference.CHINESE_CANDIDATE_FONT_SIZE_PT * scaleY,
        )
    }

    override fun visualPtPx(scaleX: Float, scaleY: Float, contentWidthPx: Float): Float = scaleY

    override fun iosPtToPx(contentWidthPx: Float): Float =
        contentWidthPx / layout.referenceWidth
}
