package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.core.FullPageMetrics
import com.copydeep.deepkey.keyboard.style.FullPageSpec
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardStyle
import com.copydeep.deepkey.keyboard.style.KeyboardStyles
import com.copydeep.deepkey.keyboard.style.LayoutSpec
import com.copydeep.deepkey.keyboard.style.LengthScale
import com.copydeep.deepkey.keyboard.style.PanelMetrics
import com.copydeep.deepkey.keyboard.style.StripMetrics
import com.copydeep.deepkey.keyboard.style.TypographyMetrics
import com.copydeep.deepkey.keyboard.style.VerticalMetrics
import com.copydeep.deepkey.keyboard.style.resolve
import com.copydeep.deepkey.keyboard.theme.KeyAppearanceMetrics

/**
 * Resolution of [KeyboardEnvironment] plus a [KeyboardStyle] into every pixel
 * value the keyboard renders with. All device facts come from the environment;
 * reference measurements come from [KeyboardReference]; device-dependent
 * policy lives in AdaptivePolicy inside the styles.
 */
data class KeyboardMetrics(
    val environment: KeyboardEnvironment,
    val contentLeftPx: Float,
    val contentWidthPx: Float,
    val scaleX: Float,
    val scaleY: Float,
    val totalHeightPx: Int,
    val topPaddingPx: Float,
    val suggestionBarVisible: Boolean,
    val suggestionBarHeightPx: Float,
    val suggestionFontSizePx: Float,
    val chineseCandidateFontSizePx: Float,
    val keyAreaTopPx: Float,
    val keyAreaHeightPx: Float,
    val bottomAreaTopPx: Float,
    val bottomAreaHeightPx: Float,
    /**
     * Background-only strip below the regular keyboard that extends the
     * window behind the system navigation bar (3-button navigation only).
     * [totalHeightPx] includes this strip; key geometry and [bottomAreaHeightPx]
     * do not.
     */
    val bottomExtensionPx: Int = 0,
    val keyHeightPx: Float,
    val rowPitchPx: Float,
    val fontSizePx: Float,
    val specialFontSizePx: Float,
    /** Horizontal geometry of the resolved portrait/landscape style. */
    val layout: LayoutSpec,
    /** Unified iOS 18 visual appearance metrics (key caps, shadows, icons, callout, accent bar, globe menu). */
    val appearance: KeyAppearanceMetrics,
    val strip: StripMetrics,
    val panel: PanelMetrics,
    /** Explicit height-cap compression ratio from the orientation style (`<= 1f`). */
    val heightCapFactor: Float = 1f,
    private val fullPageSpec: FullPageSpec,
    private val fullPageVertical: VerticalMetrics,
) {
    /**
     * Full-page (Emoji / Clipboard) pixel geometry, computed lazily on first
     * access so routine typing avoids allocating or computing full-page metrics.
     */
    val fullPage: FullPageMetrics by lazy(LazyThreadSafetyMode.NONE) {
        FullPageMetrics.compute(
            environment = environment,
            spec = fullPageSpec,
            keyboardContentLeftPx = contentLeftPx,
            keyboardContentWidthPx = contentWidthPx,
            targetVertical = fullPageVertical,
        )
    }

    val calloutFontSizePx: Float get() = appearance.callout.fontSizePx
    /** Convenience views over the environment for existing callers. */
    val widthPx: Int get() = environment.windowWidthPx

    val density: Float get() = environment.density

    val isLandscape: Boolean get() = environment.isLandscape

    val screenWidthPx: Int get() = environment.displayWidthPx

    val viewLeftPx: Float get() = environment.windowLeftPx

    companion object {

        fun compute(
            environment: KeyboardEnvironment,
            suggestionBarVisible: Boolean = false,
            style: KeyboardStyle = KeyboardStyles.forOrientation(environment.orientation),
        ): KeyboardMetrics {
            // The style owns the content block and every orientation-specific
            // formula; this function only orchestrates the shared conversion.
            val contentWidth = style.contentWidthPx(environment)
            val contentLeft = style.contentLeftPx(environment, contentWidth)
            val scaleX = contentWidth / style.layout.referenceWidth
            val vertical = style.verticalMetrics(
                environment = environment,
                scaleX = scaleX,
                barVisible = suggestionBarVisible,
            )
            // Full-page pickers (emoji/clipboard) always match the bar-visible
            // regular keyboard height so switching from regular pages never
            // resizes the IME window, while bar-off fields keep full grid space.
            val fullPageVertical = if (suggestionBarVisible) {
                vertical
            } else {
                style.verticalMetrics(
                    environment = environment,
                    scaleX = scaleX,
                    barVisible = true,
                )
            }
            val rawTypography = style.typography(
                environment = environment,
                scaleX = scaleX,
                vertical = vertical,
                contentWidthPx = contentWidth,
            )
            val keyScale = environment.settings.effectiveKeyFontScale
            val englishCandidateScale = environment.settings.effectiveEnglishCandidateFontScale
            val chineseCandidateScale = environment.settings.effectiveChineseCandidateFontScale
            val typography = TypographyMetrics(
                fontSizePx = rawTypography.fontSizePx * keyScale,
                specialFontSizePx = rawTypography.specialFontSizePx * keyScale,
                suggestionFontSizePx = rawTypography.suggestionFontSizePx * englishCandidateScale,
                chineseCandidateFontSizePx =
                    rawTypography.chineseCandidateFontSizePx * chineseCandidateScale,
            )
            val visualPtPx = vertical.visualPtPx
            val appearance = style.appearance.resolve(
                visualPtPx = visualPtPx,
                keyFontScale = keyScale,
            )
            val scale = LengthScale(
                iosPtToPx = style.iosPtToPx(contentWidth),
                visualPtPx = visualPtPx,
                barHeightPx = fullPageVertical.suggestionBarHeightPx,
            )
            val strip = with(style.strip) {
                StripMetrics(
                    leftInsetPx = leftInset.resolve(scale),
                    cellPaddingPx = cellPadding.resolve(scale),
                    gapPx = gap.resolve(scale),
                    selectedInsetPx = selectedInset.resolve(scale),
                    expandWidthPx = expandWidth.resolve(scale),
                    chevronHalfSizePx = chevronHalfSize.resolve(scale),
                    chevronStrokePx = chevronStroke.resolve(scale),
                    quickTypeTextInsetPx = quickTypeTextInset.resolve(scale),
                    quickTypeDividerWidthPx = quickTypeDividerWidth.resolve(scale),
                    quickTypeDividerHeightRatio = quickTypeDividerHeightRatio,
                    quickTypeHighlightTopInsetPx = quickTypeHighlightTopInset.resolve(scale),
                    quickTypeHighlightBottomInsetPx = quickTypeHighlightBottomInset.resolve(scale),
                    chevronPressedMarginPx = chevronPressedMargin.resolve(scale),
                )
            }
            val panel = with(style.panel) {
                PanelMetrics(
                    rowHeightPx = rowHeight.resolve(scale),
                    columns = columns,
                    kaomojiColumns = kaomojiColumns,
                    leftInsetPx = leftInset.resolve(scale),
                    contentInsetPx = contentInset.resolve(scale),
                    itemGapPx = itemGap.resolve(scale),
                    cellPaddingPx = cellPadding.resolve(scale),
                    textInsetPx = textInset.resolve(scale),
                    selectionTextMarginPx = selectionTextMargin.resolve(scale),
                    dividerWidthPx = dividerWidth.resolve(scale),
                    selectedInsetPx = selectedInset.resolve(scale),
                    selectedGapXLimitPx = selectedGapXLimit.resolve(scale),
                    selectedGapXMaxFactor = selectedGapXMaxFactor,
                    selectedGapYPx = selectedGapY.resolve(scale),
                    selectedGapYMaxFactor = selectedGapYMaxFactor,
                    chevronPressedSizePx = chevronPressedSize.resolve(scale),
                )
            }

            return KeyboardMetrics(
                environment = environment,
                contentLeftPx = contentLeft,
                contentWidthPx = contentWidth,
                scaleX = scaleX,
                scaleY = vertical.scaleY,
                totalHeightPx = vertical.totalHeightPx + vertical.bottomExtensionPx,
                topPaddingPx = vertical.topPaddingPx,
                suggestionBarVisible = suggestionBarVisible,
                suggestionBarHeightPx = vertical.suggestionBarHeightPx,
                suggestionFontSizePx = typography.suggestionFontSizePx,
                chineseCandidateFontSizePx = typography.chineseCandidateFontSizePx,
                keyAreaTopPx = vertical.keyAreaTopPx,
                keyAreaHeightPx = vertical.keyAreaHeightPx,
                bottomAreaTopPx = vertical.keyAreaTopPx + vertical.keyAreaHeightPx,
                bottomAreaHeightPx = vertical.bottomAreaHeightPx,
                bottomExtensionPx = vertical.bottomExtensionPx,
                keyHeightPx = vertical.keyHeightPx,
                rowPitchPx = vertical.rowPitchPx,
                fontSizePx = typography.fontSizePx,
                specialFontSizePx = typography.specialFontSizePx,
                layout = style.layout,
                appearance = appearance,
                strip = strip,
                panel = panel,
                heightCapFactor = vertical.heightCapFactor,
                fullPageSpec = style.fullPage,
                fullPageVertical = fullPageVertical,
            )
        }

        /**
         * Compatibility overload for callers that only know a width and
         * density. New code should build a [KeyboardEnvironment] so orientation
         * and size class come from the device rather than booleans.
         */
        fun compute(
            widthPx: Int,
            density: Float,
            suggestionBarVisible: Boolean = false,
            landscape: Boolean = false,
            viewLeftPx: Float = 0f,
            screenWidthPx: Int = widthPx,
            style: KeyboardStyle = KeyboardStyles.forLandscape(landscape),
        ): KeyboardMetrics = compute(
            environment = KeyboardEnvironment.synthetic(
                windowWidthPx = widthPx,
                density = density,
                displayWidthPx = screenWidthPx,
                windowLeftPx = viewLeftPx,
                landscape = landscape,
            ),
            suggestionBarVisible = suggestionBarVisible,
            style = style,
        )
    }
}
