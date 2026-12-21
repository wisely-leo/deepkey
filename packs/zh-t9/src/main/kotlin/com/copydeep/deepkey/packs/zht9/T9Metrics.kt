package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.AdaptivePolicy
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardReference
import kotlin.math.max
import kotlin.math.min

/**
 * Resolved pixel geometry for the landscape T9 middle-left rounded container:
 * a 4-row scrollable candidate grid on the left and a 4-row vertical pinyin
 * column on the right, separated by a full-height hairline divider.
 */
data class T9LandscapePanelMetrics(
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val candidateWidthPx: Float,
    val dividerWidthPx: Float,
    val pinyinLeftPx: Float,
    val pinyinWidthPx: Float,
    val rowHeightPx: Float,
    val candidateCellPaddingPx: Float,
    val candidateTextInsetPx: Float,
    val candidateFontSizePx: Float,
    val pinyinFontSizePx: Float,
) {
    val rightPx: Float get() = leftPx + widthPx
    val bottomPx: Float get() = topPx + heightPx
    val candidateRightPx: Float get() = leftPx + candidateWidthPx
}

/**
 * Resolved portrait & landscape pixel geometry for the Chinese 9-key (T9) grid
 * pages (`LETTERS`, `NUMBERS`, `NUMBERS_MORE`).
 *
 * - Portrait (iPhone 16 Pro Max `440 × 956 pt @3x`, iOS 18.7.8):
 *   total height `378.0 pt` = `32 pt` persistent pinyin bar + `51 pt` candidate
 *   bar + `217 pt` 4-row grid + `78 pt` bottom gesture area.
 * - Landscape (`715 pt` centered content block):
 *   reuses [com.copydeep.deepkey.keyboard.style.LandscapeStyle]'s bar-off
 *   vertical frame (`181 pt` on iOS 18 / `521 px` on PLQ110, identical across
 *   all 5 landscape T9 pages) and splits the middle into a `309 pt` rounded
 *   candidate+pinyin panel + right-hand 9-key grid.
 *
 * Pure Kotlin (JVM-testable).
 */
data class T9Metrics(
    val isLandscape: Boolean = false,
    val contentLeftPx: Float,
    val contentWidthPx: Float,
    val scaleX: Float,
    /** Vertical key scale factor (`keyHeightPx / KEY_HEIGHT_PT`), including portrait key-height scaling. */
    val scaleY: Float,
    /** Base visual reference pt scale kept independent of user portrait key-height scaling. */
    val visualPtPx: Float = scaleY,
    val totalHeightPx: Int,
    /**
     * Background-only strip below the regular keyboard behind the system
     * navigation bar (3-button navigation only). [totalHeightPx] includes this
     * strip; key geometry does not, and overlays should stop above it.
     */
    val bottomExtensionPx: Int = 0,
    /** Persistent top pinyin bar height (`32pt * scaleY` in portrait when visible, `0` in landscape). */
    val pinyinBarHeightPx: Float,
    val pinyinBarDividerPx: Float,
    val pinyinBarFontSizePx: Float,
    val pinyinBarPillInsetYPx: Float,
    val pinyinBarLeftInsetPx: Float,
    val pinyinBarCellPaddingPx: Float,
    val pinyinBarMinCellWidthPx: Float,
    val pinyinBarGapPx: Float,
    /** Top Y of the candidate strip (directly below the pinyin bar in portrait; `0` in landscape). */
    val candidateBarTopPx: Float,
    val candidateBarHeightPx: Float,
    val keyAreaTopPx: Float,
    val keyAreaHeightPx: Float,
    val bottomAreaTopPx: Float,
    val bottomAreaHeightPx: Float,
    /** Grid row height inside the portrait expanded candidate panel (`keyAreaHeightPx / 5`). */
    val expandedPanelRowHeightPx: Float,
    val keyHeightPx: Float,
    val rowPitchPx: Float,
    /** Center-to-center horizontal pitch between adjacent T9 grid columns. */
    val colPitchPx: Float,
    /** Left/right horizontal bounds of the keyboard key area (used to clamp flick/cross overlays). */
    val keyContentLeftPx: Float,
    val keyContentRightPx: Float,
    /** Font size for T9 letter groups (`ABC`, `PQRS`, `,。?!`, `.,:`). */
    val letterFontSizePx: Float,
    /** Font size for T9 digits and "More" symbols (`1`–`9`, `0`, `¥`, `+`, etc.). */
    val digitFontSizePx: Float,
    /** Font size for T9 function labels (`123`, `拼音`, `#@¥`, `选拼音`, `空格`, `分隔`, `更多`, `换行`). */
    val functionFontSizePx: Float,
    /** Non-null only in landscape T9: the middle-left candidate grid + vertical pinyin column. */
    val landscapePanel: T9LandscapePanelMetrics? = null,
) {
    /** Reference-pt to pixel scale along X (`440pt` in portrait, `715pt` in landscape). */
    fun xPx(xRef: Float): Float = contentLeftPx + xRef * scaleX

    fun widthPx(widthRef: Float): Float = widthRef * scaleX

    fun rowTopPx(row: Int): Float = keyAreaTopPx + row * rowPitchPx

    fun rowBottomPx(row: Int, rowSpan: Int = 1): Float =
        rowTopPx(row) + (rowSpan - 1) * rowPitchPx + keyHeightPx

    /**
     * Expands a visual key rectangle [bounds] into its seamless touch hit-box
     * by adding half of the inter-key gap on each interior side while clamping
     * to the key-area work edges (`[contentLeftPx, contentRightPx]` and
     * `[keyAreaTopPx, bottomAreaTopPx]`). In landscape T9, keys directly to
     * the right of [landscapePanel] also absorb the narrow gap up to
     * `panel.rightPx` so every point snapped by `findKey()` stays inside
     * `hitBounds`.
     */
    fun hitBoundsFor(bounds: T9Rect): T9Rect {
        val gapX = (colPitchPx - bounds.width).coerceAtLeast(0f)
        val gapY = (rowPitchPx - bounds.height).coerceAtLeast(0f)
        val halfGapX = gapX * 0.5f
        val halfGapY = gapY * 0.5f
        val panel = landscapePanel
        val rawLeft = if (panel != null &&
            bounds.left >= panel.rightPx &&
            bounds.left - panel.rightPx <= gapX + 1f
        ) {
            panel.rightPx
        } else {
            bounds.left - halfGapX
        }
        val contentRight = contentLeftPx + contentWidthPx
        return T9Rect(
            left = min(bounds.left, max(contentLeftPx, rawLeft)),
            top = min(bounds.top, max(keyAreaTopPx, bounds.top - halfGapY)),
            right = max(bounds.right, min(contentRight, bounds.right + halfGapX)),
            bottom = max(bounds.bottom, min(bottomAreaTopPx, bounds.bottom + halfGapY)),
        )
    }

    companion object {
        // Portrait reference: iPhone 16 Pro Max (440 × 956 pt @3x, total 1134px = 378.0pt).
        const val REFERENCE_WIDTH_PT = KeyboardReference.WIDTH_PT
        const val PINYIN_BAR_HEIGHT_PT = 32f
        const val PINYIN_BAR_DIVIDER_PT = 0.33f
        const val PINYIN_BAR_FONT_SIZE_PT = 16.5f
        const val PINYIN_BAR_PILL_INSET_Y_PT = 4f
        const val PINYIN_BAR_LEFT_INSET_PT = 4f
        const val PINYIN_BAR_CELL_PADDING_PT = 10f
        const val PINYIN_BAR_MIN_CELL_WIDTH_PT = 32f
        const val PINYIN_BAR_GAP_PT = 4f

        const val CANDIDATE_BAR_HEIGHT_PT = 51f
        const val TOP_PADDING_PT = 8f
        const val KEY_HEIGHT_PT = 50f
        const val ROW_PITCH_PT = 55.67f
        /** 3 * 55.67 + 50 = 217.01pt (measured 651px = 217.0pt). */
        const val KEY_AREA_HEIGHT_PT = 217f
        const val BOTTOM_AREA_HEIGHT_PT = 78f

        // Portrait 5 equal columns across 440pt: 3 + 5*82 + 4*6 + 3 = 440pt.
        const val OUTER_MARGIN_PT = 3f
        const val COL_GAP_PT = 6f
        const val COL_WIDTH_PT = 82f
        const val COL_PITCH_PT = COL_WIDTH_PT + COL_GAP_PT
        const val DOUBLE_COL_WIDTH_PT = COL_WIDTH_PT * 2f + COL_GAP_PT

        // Landscape reference: 715pt centered content block (iOS 18 measured 716pt normalized by 0.14%).
        // Left col (75.2) + gap (6) + Panel (309.0 = 241.0 cand + 68.0 pinyin) + gap (6)
        // + 3 T9 cols (3*75.2 + 2*6) + gap (6) + Right col (75.2) = 715.0pt.
        const val LANDSCAPE_REFERENCE_WIDTH_PT = KeyboardReference.LANDSCAPE_CONTENT_WIDTH_PT
        const val LANDSCAPE_COL_GAP_PT = 6f
        const val LANDSCAPE_COL_WIDTH_PT = 75.2f
        const val LANDSCAPE_COL_PITCH_PT = LANDSCAPE_COL_WIDTH_PT + LANDSCAPE_COL_GAP_PT
        const val LANDSCAPE_DOUBLE_COL_WIDTH_PT = LANDSCAPE_COL_WIDTH_PT * 2f + LANDSCAPE_COL_GAP_PT
        const val LANDSCAPE_PANEL_X_PT = LANDSCAPE_COL_WIDTH_PT + LANDSCAPE_COL_GAP_PT
        const val LANDSCAPE_PANEL_WIDTH_PT = 309f
        const val LANDSCAPE_PANEL_CAND_WIDTH_PT = 241f
        const val LANDSCAPE_RIGHT_GRID_X_PT =
            LANDSCAPE_PANEL_X_PT + LANDSCAPE_PANEL_WIDTH_PT + LANDSCAPE_COL_GAP_PT
        const val LANDSCAPE_PANEL_VISIBLE_ROWS = 4
        const val LANDSCAPE_PANEL_CANDIDATE_COLUMNS = 5
        const val LANDSCAPE_PANEL_KAOMOJI_COLUMNS = 2
        const val LANDSCAPE_PANEL_CANDIDATE_CELL_PADDING_PT = 18.5f
        const val LANDSCAPE_PANEL_CANDIDATE_TEXT_INSET_PT = 2f

        /** Number of full candidate grid rows below the header in portrait T9 (iOS 18: 5 rows in 217pt). */
        const val EXPANDED_PANEL_ROWS = 5

        const val LETTER_FONT_SIZE_PT = 17f
        const val LANDSCAPE_LETTER_FONT_SIZE_PT = 15f
        /** Extra tracking (in em) for T9 letter groups (`ABC`..`WXYZ`) matching iOS 18's airy spacing. */
        const val LETTER_SPACING_EM = 0.08f
        const val DIGIT_FONT_SIZE_PT = 24.5f
        const val FUNCTION_FONT_SIZE_PT = 17f

        /**
         * Portrait T9 height share cap (~2% headroom above iPhone 16 Pro Max's
         * 378/956 = 39.54%, matching QWERTY's 0.38 cap over 36.19%). Keeps 1:1
         * proportions on tall 20:9 phones while scaling down cleanly on 16:9.
         */
        const val MAX_PORTRAIT_T9_HEIGHT_RATIO = 0.42f

        /** Largest portrait T9 key height (in physical px) allowed for [displayHeightPx]. */
        fun maxPortraitKeyHeightPx(displayHeightPx: Float): Float {
            val units = (
                PINYIN_BAR_HEIGHT_PT +
                    CANDIDATE_BAR_HEIGHT_PT +
                    KEY_AREA_HEIGHT_PT +
                    BOTTOM_AREA_HEIGHT_PT
                ) / KEY_HEIGHT_PT
            return displayHeightPx * MAX_PORTRAIT_T9_HEIGHT_RATIO / units
        }

        fun computePortrait(
            environment: KeyboardEnvironment,
            suggestionBarVisible: Boolean = true,
        ): T9Metrics {
            val contentWidth = max(environment.windowWidthPx, 1).toFloat()
            val scaleX = contentWidth / REFERENCE_WIDTH_PT

            // Mirror PortraitStyle in physical pixels so T9 stays DPI-immune,
            // honors the 42% cap, and keeps its 217pt key area taller than
            // QWERTY's 213pt symbol block at every narrow window width.
            val widthBasedKeyHeightPx = KEY_HEIGHT_PT * contentWidth / REFERENCE_WIDTH_PT
            val maxKeyHeightPx = maxPortraitKeyHeightPx(environment.displayHeightPx.toFloat())
            val baseKeyHeightPx = max(1f, min(widthBasedKeyHeightPx, maxKeyHeightPx))
            val visualPt = baseKeyHeightPx / KEY_HEIGHT_PT
            val keyHeightMultiplier =
                AdaptivePolicy.resolvePortraitKeyHeightScale(environment.portraitKeyHeightScale)
            val keyHeightPx = baseKeyHeightPx * keyHeightMultiplier
            val scaleY = visualPt * keyHeightMultiplier

            val pinyinBarHeight = if (suggestionBarVisible) PINYIN_BAR_HEIGHT_PT * visualPt else 0f
            val candidateBarHeight = if (suggestionBarVisible) CANDIDATE_BAR_HEIGHT_PT * visualPt else 0f
            val keyAreaTop = if (suggestionBarVisible) {
                pinyinBarHeight + candidateBarHeight
            } else {
                TOP_PADDING_PT * visualPt
            }
            val keyAreaHeight = KEY_AREA_HEIGHT_PT * scaleY
            val rowPitchPx = ROW_PITCH_PT * scaleY

            val autoBottomPt = if (environment.isButtonNavigation) {
                AdaptivePolicy.BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT
            } else {
                BOTTOM_AREA_HEIGHT_PT
            }
            val bottomAreaHeight = AdaptivePolicy.resolveBottomAreaPx(
                overridePt = environment.portraitBottomAreaPt,
                defaultBottomPx = autoBottomPt * visualPt,
                visualPtPx = visualPt,
                maxPt = AdaptivePolicy.MAX_PORTRAIT_BOTTOM_AREA_PT,
            )
            // Mirror PortraitStyle: gesture navigation absorbs the edge-to-edge
            // navigation bar inset into its bottom blank area, while 3-button
            // navigation appends the bar as a background-only strip.
            val insetPx = environment.navigationBarBottomInsetPx
            val resolvedBottomArea = AdaptivePolicy.resolvedBottomAreaHeightPx(
                bottomAreaHeightPx = bottomAreaHeight,
                insetPx = insetPx,
                isButtonNavigation = environment.isButtonNavigation,
            )
            val bottomExtensionPx = AdaptivePolicy.navigationBarExtensionPx(
                insetPx = insetPx,
                isButtonNavigation = environment.isButtonNavigation,
            )

            val keyScale = environment.settings.effectiveKeyFontScale
            val candidateScale = environment.settings.effectiveChineseCandidateFontScale
            val outerMarginPx = OUTER_MARGIN_PT * scaleX
            return T9Metrics(
                isLandscape = false,
                contentLeftPx = 0f,
                contentWidthPx = contentWidth,
                scaleX = scaleX,
                scaleY = scaleY,
                visualPtPx = visualPt,
                totalHeightPx = (keyAreaTop + keyAreaHeight + resolvedBottomArea).toInt() + bottomExtensionPx,
                bottomExtensionPx = bottomExtensionPx,
                pinyinBarHeightPx = pinyinBarHeight,
                pinyinBarDividerPx = max(1f, PINYIN_BAR_DIVIDER_PT * visualPt),
                pinyinBarFontSizePx = PINYIN_BAR_FONT_SIZE_PT * visualPt * candidateScale,
                pinyinBarPillInsetYPx = PINYIN_BAR_PILL_INSET_Y_PT * visualPt,
                pinyinBarLeftInsetPx = PINYIN_BAR_LEFT_INSET_PT * scaleX,
                pinyinBarCellPaddingPx = PINYIN_BAR_CELL_PADDING_PT * scaleX,
                pinyinBarMinCellWidthPx = PINYIN_BAR_MIN_CELL_WIDTH_PT * scaleX,
                pinyinBarGapPx = PINYIN_BAR_GAP_PT * scaleX,
                candidateBarTopPx = pinyinBarHeight,
                candidateBarHeightPx = candidateBarHeight,
                keyAreaTopPx = keyAreaTop,
                keyAreaHeightPx = keyAreaHeight,
                bottomAreaTopPx = keyAreaTop + keyAreaHeight,
                bottomAreaHeightPx = resolvedBottomArea,
                expandedPanelRowHeightPx = keyAreaHeight / EXPANDED_PANEL_ROWS,
                keyHeightPx = keyHeightPx,
                rowPitchPx = rowPitchPx,
                colPitchPx = COL_PITCH_PT * scaleX,
                keyContentLeftPx = outerMarginPx,
                keyContentRightPx = contentWidth - outerMarginPx,
                letterFontSizePx = LETTER_FONT_SIZE_PT * visualPt * keyScale,
                digitFontSizePx = DIGIT_FONT_SIZE_PT * visualPt * keyScale,
                functionFontSizePx = FUNCTION_FONT_SIZE_PT * visualPt * keyScale,
                landscapePanel = null,
            )
        }

        /**
         * Computes landscape T9 metrics directly from [landscapeMetrics] (which
         * must be resolved with `suggestionBarVisible = false` so all 5 landscape
         * T9 pages share the exact constant bar-off height and 50% screen cap).
         */
        fun computeLandscape(
            environment: KeyboardEnvironment,
            landscapeMetrics: KeyboardMetrics,
        ): T9Metrics {
            val contentLeft = landscapeMetrics.contentLeftPx
            val contentWidth = landscapeMetrics.contentWidthPx
            val scaleX = contentWidth / LANDSCAPE_REFERENCE_WIDTH_PT
            val visualPt = landscapeMetrics.appearance.visualPtPx
            val keyScale = environment.settings.effectiveKeyFontScale
            val candidateScale = environment.settings.effectiveChineseCandidateFontScale
            val dividerPx = max(1f, PINYIN_BAR_DIVIDER_PT * visualPt)
            val panelLeft = contentLeft + LANDSCAPE_PANEL_X_PT * scaleX
            val panelWidth = LANDSCAPE_PANEL_WIDTH_PT * scaleX
            val candidateWidth = LANDSCAPE_PANEL_CAND_WIDTH_PT * scaleX
            val pinyinLeft = panelLeft + candidateWidth + dividerPx
            val pinyinWidth = max(0f, panelWidth - candidateWidth - dividerPx)
            val panelHeight = landscapeMetrics.keyAreaHeightPx
            val panelRowHeight = panelHeight / LANDSCAPE_PANEL_VISIBLE_ROWS

            val panel = T9LandscapePanelMetrics(
                leftPx = panelLeft,
                topPx = landscapeMetrics.keyAreaTopPx,
                widthPx = panelWidth,
                heightPx = panelHeight,
                candidateWidthPx = candidateWidth,
                dividerWidthPx = dividerPx,
                pinyinLeftPx = pinyinLeft,
                pinyinWidthPx = pinyinWidth,
                rowHeightPx = panelRowHeight,
                candidateCellPaddingPx = LANDSCAPE_PANEL_CANDIDATE_CELL_PADDING_PT * scaleX,
                candidateTextInsetPx = LANDSCAPE_PANEL_CANDIDATE_TEXT_INSET_PT * scaleX,
                candidateFontSizePx = landscapeMetrics.chineseCandidateFontSizePx,
                pinyinFontSizePx = PINYIN_BAR_FONT_SIZE_PT * visualPt * candidateScale,
            )
            return T9Metrics(
                isLandscape = true,
                contentLeftPx = contentLeft,
                contentWidthPx = contentWidth,
                scaleX = scaleX,
                scaleY = visualPt,
                visualPtPx = visualPt,
                totalHeightPx = landscapeMetrics.totalHeightPx,
                bottomExtensionPx = landscapeMetrics.bottomExtensionPx,
                pinyinBarHeightPx = 0f,
                pinyinBarDividerPx = dividerPx,
                pinyinBarFontSizePx = panel.pinyinFontSizePx,
                pinyinBarPillInsetYPx = 0f,
                pinyinBarLeftInsetPx = 0f,
                pinyinBarCellPaddingPx = 0f,
                pinyinBarMinCellWidthPx = 0f,
                pinyinBarGapPx = 0f,
                candidateBarTopPx = 0f,
                candidateBarHeightPx = 0f,
                keyAreaTopPx = landscapeMetrics.keyAreaTopPx,
                keyAreaHeightPx = panelHeight,
                bottomAreaTopPx = landscapeMetrics.bottomAreaTopPx,
                bottomAreaHeightPx = landscapeMetrics.bottomAreaHeightPx,
                expandedPanelRowHeightPx = panelRowHeight,
                keyHeightPx = landscapeMetrics.keyHeightPx,
                rowPitchPx = landscapeMetrics.rowPitchPx,
                colPitchPx = LANDSCAPE_COL_PITCH_PT * scaleX,
                keyContentLeftPx = contentLeft,
                keyContentRightPx = contentLeft + contentWidth,
                letterFontSizePx = LANDSCAPE_LETTER_FONT_SIZE_PT * visualPt * keyScale,
                digitFontSizePx = DIGIT_FONT_SIZE_PT * visualPt * keyScale,
                functionFontSizePx = FUNCTION_FONT_SIZE_PT * visualPt * keyScale,
                landscapePanel = panel,
            )
        }
    }
}
