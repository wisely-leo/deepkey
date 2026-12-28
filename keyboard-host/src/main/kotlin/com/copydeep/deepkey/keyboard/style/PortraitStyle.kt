package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.keyboard.theme.KeyAppearanceSpec
import kotlin.math.max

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
        leftInset = Length.IosPt(4f),
        cellPadding = Length.IosPt(8f),
        gap = Length.IosPt(5f),
        selectedInset = Length.VisualPt(8f),
        // The scroll viewport ends at the reference divider (x=1183px @3x);
        // the chevron sits centered in the remaining 46pt.
        expandWidth = Length.IosPt(46f),
        chevronHalfSize = Length.VisualPt(8f),
        chevronStroke = Length.VisualPt(1.6f),
        quickTypeTextInset = Length.IosPt(4f),
        quickTypeDividerWidth = Length.IosPt(1f),
        quickTypeDividerHeightRatio =
            KeyboardReference.SUGGESTION_DIVIDER_HEIGHT_PT /
                KeyboardReference.SUGGESTION_BAR_HEIGHT_PT,
        // Measured from iOS 18 portrait QuickType bar (53pt): 6pt top / 8pt bottom
        // (height 39pt), keeping text, dividers and pressed pill aligned to the
        // upper 51pt band with a 2pt gap above the top key row.
        quickTypeHighlightTopInset = Length.VisualPt(6f),
        quickTypeHighlightBottomInset = Length.VisualPt(8f),
    )

    override val panel = PanelSpec(
        // Every expanded row uses the collapsed candidate row height.
        rowHeight = Length.BarHeight(1f),
        columns = 6,
        kaomojiColumns = 2,
        // The grid divider starts 1pt from the content edge. The cell content
        // is inset so the expanded first-row selection lines up with the
        // collapsed strip's first candidate background (strip.leftInset).
        leftInset = Length.IosPt(1f),
        contentInset = Length.IosPt(3f),
        itemGap = Length.IosPt(2f),
        cellPadding = Length.IosPt(8f),
        textInset = Length.IosPt(0.5f),
        selectionTextMargin = Length.IosPt(1f),
        dividerWidth = Length.IosPt(0.33f),
        selectedInset = Length.VisualPt(8f),
        selectedGapXLimit = Length.IosPt(8f),
        selectedGapXMaxFactor = 0.08f,
        selectedGapY = Length.VisualPt(8f),
        selectedGapYMaxFactor = 0.11f,
        chevronPressedSize = Length.IosPt(44f),
    )

    /**
     * iOS 18-inspired emoji page with the search area omitted: 8 x 5 lush grid
     * (40 emoji per viewport, matching history capacity), continuous horizontal
     * category scrolling, and a symmetric icon bottom bar aligned to the regular
     * keyboard's bottom row.
     */
    override val fullPage = FullPageSpec(
        referenceWidthPt = KeyboardReference.WIDTH_PT,
        columns = 8,
        rows = 5,
        cellWidthPt = 53f,
        cellHeightPt = 42.4f,
        topPaddingPt = 9f,
        glyphSizePt = 31f,
        controlBarHeightPt = KeyboardReference.KEY_HEIGHT_PT,
        bottomAreaHeightPt = KeyboardReference.BOTTOM_AREA_HEIGHT_PT,
        controlCenterOffsetPt = 0f,
        sideControlInsetPt = 32f,
        categoryBarInsetPt = 76f,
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

    private fun solvePortrait(environment: KeyboardEnvironment): AdaptivePolicy.PortraitVerticalSolution =
        AdaptivePolicy.solvePortraitVertical(
            environment = environment,
            referenceWidthPt = KeyboardReference.WIDTH_PT,
            keyHeightPt = KeyboardReference.KEY_HEIGHT_PT,
            totalRefHeightPt = KeyboardReference.SUGGESTION_BAR_HEIGHT_PT +
                KeyboardReference.KEY_AREA_HEIGHT_PT +
                KeyboardReference.BOTTOM_AREA_HEIGHT_PT,
            maxHeightRatio = AdaptivePolicy.MAX_PORTRAIT_KEYBOARD_HEIGHT_RATIO,
            defaultGestureBottomPt = KeyboardReference.BOTTOM_AREA_HEIGHT_PT,
        )

    /** Base DPI-immune visual pt scale kept independent of user key-height scaling. */
    fun baseVisualPtPx(environment: KeyboardEnvironment): Float =
        solvePortrait(environment).visualPtPx

    /** Vertical key scale factor (`keyHeightPx / KEY_HEIGHT_PT`), decoupled from [baseVisualPtPx]. */
    fun keyScaleY(environment: KeyboardEnvironment): Float =
        solvePortrait(environment).scaleY

    override fun verticalMetrics(
        environment: KeyboardEnvironment,
        scaleX: Float,
        barVisible: Boolean,
    ): VerticalMetrics {
        val solved = solvePortrait(environment)
        val visualPt = solved.visualPtPx
        val keyScaleY = solved.scaleY

        val topPadding = KeyboardReference.TOP_PADDING_PT * visualPt
        val barHeight = if (barVisible) {
            KeyboardReference.SUGGESTION_BAR_HEIGHT_PT * visualPt
        } else {
            0f
        }
        // The iOS reference places the first key row directly under the bar
        // (or under the 8pt top padding when predictions are off); there is no
        // extra background gap.
        val keyAreaTop = if (barVisible) barHeight else topPadding
        val keyArea = KeyboardReference.KEY_AREA_HEIGHT_PT * keyScaleY
        // The fullscreen 26-key layout puts bare globe / dismiss icons in the
        // bottom area, so keep a minimum band available even with button nav
        // or a zero bottom-spacing override.
        val bottomAreaHeight = if (environment.settings.keyboardLayoutMode == KeyboardLayoutMode.FULLSCREEN) {
            val autoBottom = autoBottomAreaPt(environment.isButtonNavigation) * visualPt
            val resolvedBottom = AdaptivePolicy.resolveBottomAreaPx(
                overridePt = environment.portraitBottomAreaPt,
                defaultBottomPx = autoBottom,
                visualPtPx = visualPt,
                maxPt = AdaptivePolicy.MAX_PORTRAIT_BOTTOM_AREA_PT,
            )
            AdaptivePolicy.resolvedBottomAreaHeightPx(
                bottomAreaHeightPx = max(resolvedBottom, KeyboardReference.FULLSCREEN_BOTTOM_STRIP_MIN_PT * visualPt),
                insetPx = environment.navigationBarBottomInsetPx,
                isButtonNavigation = environment.isButtonNavigation,
            )
        } else {
            solved.bottomAreaHeightPx
        }
        val rowPitch = KeyboardReference.ROW_PITCH_PT * keyScaleY
        return VerticalMetrics(
            keyHeightPx = solved.keyHeightPx,
            scaleY = keyScaleY,
            topPaddingPx = topPadding,
            suggestionBarHeightPx = barHeight,
            keyAreaTopPx = keyAreaTop,
            keyAreaHeightPx = keyArea,
            bottomAreaHeightPx = bottomAreaHeight,
            defaultBottomAreaHeightPx = solved.defaultBottomAreaPx,
            rowPitchPx = rowPitch,
            totalHeightPx = (keyAreaTop + keyArea + bottomAreaHeight).toInt(),
            visualPtPx = visualPt,
            heightCapFactor = solved.capFactor,
            bottomExtensionPx = solved.bottomExtensionPx,
        )
    }

    override fun typography(
        environment: KeyboardEnvironment,
        scaleX: Float,
        vertical: VerticalMetrics,
        contentWidthPx: Float,
    ): TypographyMetrics {
        val visualPt = vertical.visualPtPx
        return TypographyMetrics(
            fontSizePx = KeyboardReference.FONT_SIZE_PT * visualPt,
            specialFontSizePx = KeyboardReference.SPECIAL_FONT_SIZE_PT * visualPt,
            suggestionFontSizePx = KeyboardReference.SUGGESTION_FONT_SIZE_PT * visualPt,
            chineseCandidateFontSizePx = KeyboardReference.CHINESE_CANDIDATE_FONT_SIZE_PT * visualPt,
        )
    }

    @Deprecated(
        message = "Use VerticalMetrics.visualPtPx or iosPtToPx(contentWidthPx) instead.",
        replaceWith = ReplaceWith("iosPtToPx(contentWidthPx)"),
    )
    override fun visualPtPx(scaleX: Float, scaleY: Float, contentWidthPx: Float): Float = scaleY

    override fun iosPtToPx(contentWidthPx: Float): Float =
        contentWidthPx / layout.referenceWidth
}
