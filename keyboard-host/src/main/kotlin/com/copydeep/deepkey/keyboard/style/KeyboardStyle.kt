package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.keyboard.theme.KeyAppearanceSpec

/**
 * Orientation-specific geometry and type. Implementations own every numeric
 * value that may be tuned independently for portrait and landscape; shared
 * rendering, layout algorithms and touch handling live in `keyboard/render/`,
 * `keyboard/layout/` and the touch/gesture controllers.
 *
 * Reference basis:
 *  - Portrait: iPhone 16 Pro Max, 440 x 956 pt @3x.
 *  - Landscape: same device, 956 x 440 pt @3x; the measured 715 pt content
 *    block is used as the horizontal reference.
 *  - Target Android device: OnePlus Ace 6, 1272 x 2800 px @560dpi
 *    (about 363.4 x 800 dp). iOS points map to Android dp with pt * 3 / 3.5;
 *    do not assume 1 pt == 1 dp.
 */
enum class KeyboardOrientation { PORTRAIT, LANDSCAPE }

/**
 * Horizontal key geometry in the style's reference space. Both styles keep the
 * historical 440-wide space for now, so existing scaleX math stays identical;
 * landscape values are the measured 715 pt block converted into that space.
 */
data class LayoutSpec(
    val referenceWidth: Float,
    val outerMargin: Float,
    val keyWidth: Float,
    val keyPitch: Float,
    val wideModifier: Float,
    val row2Side: Float,
    val row3LetterX: Float,
    val row3LetterPitch: Float,
    val row3DeleteX: Float,
    val row3DeleteWidth: Float,
    val middleFiveX: Float,
    val middleFiveWidth: Float,
    val middleFivePitch: Float,
    val middleSixX: Float,
    val middleSixWidth: Float,
    val middleSixPitch: Float,
    val bottomLeftWidth: Float,
    val bottomLanguageX: Float,
    val bottomLanguageWidth: Float,
    val bottomSpaceX: Float,
    val bottomSpaceWidth: Float,
    val bottomReturnX: Float,
    val bottomReturnWidth: Float,
)

/** Pixel values produced by one orientation's vertical rules. */
data class VerticalMetrics(
    val keyHeightPx: Float,
    val scaleY: Float,
    val topPaddingPx: Float,
    val suggestionBarHeightPx: Float,
    val keyAreaTopPx: Float,
    val keyAreaHeightPx: Float,
    val bottomAreaHeightPx: Float,
    /** Unoverridden automatic bottom area height, used to keep full-page grids stable. */
    val defaultBottomAreaHeightPx: Float = bottomAreaHeightPx,
    val rowPitchPx: Float,
    val totalHeightPx: Int,
    /** Visual reference pt scale kept independent of any future user key-height scaling. */
    val visualPtPx: Float = scaleY,
    /** Ratio in `(0, 1]` applied when the orientation height cap compresses vertical metrics. */
    val heightCapFactor: Float = 1f,
    /**
     * Extra background-only strip below the regular keyboard used to extend
     * the window behind the system navigation bar (pixels, `>= 0`, 3-button
     * navigation only). Excluded from [totalHeightPx]; callers add it when
     * sizing the window.
     */
    val bottomExtensionPx: Int = 0,
)

/** Pixel values produced by one orientation's typography rules. */
data class TypographyMetrics(
    val fontSizePx: Float,
    val specialFontSizePx: Float,
    val suggestionFontSizePx: Float,
    val chineseCandidateFontSizePx: Float,
)

/** Collapsed candidate strip (QuickType and Chinese share the bar). */
data class StripSpec(
    val leftInset: Length,
    val cellPadding: Length,
    val gap: Length,
    val selectedInset: Length,
    val expandWidth: Length,
    val chevronHalfSize: Length,
    val chevronStroke: Length,
    val quickTypeTextInset: Length,
    val quickTypeDividerWidth: Length,
    val quickTypeDividerHeightRatio: Float,
    /** Vertical insets of the pressed English QuickType squircle inside the bar. */
    val quickTypeHighlightTopInset: Length,
    val quickTypeHighlightBottomInset: Length,
    /** Minimum padding around the expand/collapse chevron pressed squircle. */
    val chevronPressedMargin: Length = Length.VisualPt(1.5f),
)

data class StripMetrics(
    val leftInsetPx: Float,
    val cellPaddingPx: Float,
    val gapPx: Float,
    val selectedInsetPx: Float,
    val expandWidthPx: Float,
    val chevronHalfSizePx: Float,
    val chevronStrokePx: Float,
    val quickTypeTextInsetPx: Float,
    val quickTypeDividerWidthPx: Float,
    val quickTypeDividerHeightRatio: Float,
    val quickTypeHighlightTopInsetPx: Float,
    val quickTypeHighlightBottomInsetPx: Float,
    val chevronPressedMarginPx: Float,
)

/** Expanded Chinese candidate grid. */
data class PanelSpec(
    val rowHeight: Length,
    val columns: Int,
    /** Reduced column count when the expanded panel renders wider kaomoji items. */
    val kaomojiColumns: Int,
    val leftInset: Length,
    /** Extra horizontal inset for the grid cells; dividers keep leftInset. */
    val contentInset: Length,
    val itemGap: Length,
    val cellPadding: Length,
    val textInset: Length,
    val selectionTextMargin: Length,
    val dividerWidth: Length,
    val selectedInset: Length,
    val selectedGapXLimit: Length,
    val selectedGapXMaxFactor: Float,
    val selectedGapY: Length,
    val selectedGapYMaxFactor: Float,
    val chevronPressedSize: Length,
)

data class PanelMetrics(
    val rowHeightPx: Float,
    val columns: Int,
    val kaomojiColumns: Int = columns,
    val leftInsetPx: Float,
    val contentInsetPx: Float,
    val itemGapPx: Float,
    val cellPaddingPx: Float,
    val textInsetPx: Float,
    val selectionTextMarginPx: Float,
    val dividerWidthPx: Float,
    val selectedInsetPx: Float,
    val selectedGapXLimitPx: Float,
    val selectedGapXMaxFactor: Float,
    val selectedGapYPx: Float,
    val selectedGapYMaxFactor: Float,
    val chevronPressedSizePx: Float,
)

interface KeyboardStyle {
    val layout: LayoutSpec
    val appearance: KeyAppearanceSpec
    val strip: StripSpec
    val panel: PanelSpec
    val fullPage: FullPageSpec

    /** Full width in portrait; the centered content block in landscape. */
    fun contentWidthPx(environment: KeyboardEnvironment): Float

    /**
     * Left edge of the content block. Landscape centers on the physical screen
     * because full-screen apps inset the IME window by the camera cutout.
     */
    fun contentLeftPx(
        environment: KeyboardEnvironment,
        contentWidthPx: Float,
    ): Float

    fun verticalMetrics(
        environment: KeyboardEnvironment,
        scaleX: Float,
        barVisible: Boolean,
    ): VerticalMetrics

    fun typography(
        environment: KeyboardEnvironment,
        scaleX: Float,
        vertical: VerticalMetrics,
        contentWidthPx: Float,
    ): TypographyMetrics

    /**
     * Legacy visual reference scale accessor retained for SPI source
     * compatibility. Prefer [VerticalMetrics.visualPtPx] (which reflects
     * height caps and user key-height decoupling) or [iosPtToPx].
     */
    @Deprecated(
        message = "Use VerticalMetrics.visualPtPx or iosPtToPx(contentWidthPx) instead.",
        replaceWith = ReplaceWith("iosPtToPx(contentWidthPx)"),
    )
    fun visualPtPx(scaleX: Float, scaleY: Float, contentWidthPx: Float): Float =
        iosPtToPx(contentWidthPx)

    /**
     * Converts one iOS reference point to Android pixels across the content
     * block (440pt portrait, 715pt landscape).
     */
    fun iosPtToPx(contentWidthPx: Float): Float
}

object KeyboardStyles {
    fun forOrientation(orientation: KeyboardOrientation): KeyboardStyle =
        when (orientation) {
            KeyboardOrientation.PORTRAIT -> PortraitStyle
            KeyboardOrientation.LANDSCAPE -> LandscapeStyle
        }

    fun forLandscape(landscape: Boolean): KeyboardStyle =
        forOrientation(
            if (landscape) {
                KeyboardOrientation.LANDSCAPE
            } else {
                KeyboardOrientation.PORTRAIT
            },
        )
}
