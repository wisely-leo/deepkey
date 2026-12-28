package com.copydeep.deepkey.keyboard.core

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullPageMetricsTest {

    @Test
    fun portraitUsesEightByFiveGridWithSymmetricIconControls() {
        val metrics = KeyboardMetrics.compute(
            widthPx = 1272,
            density = 3.5f,
            suggestionBarVisible = true,
            landscape = false,
        )
        val emoji = metrics.fullPage
        assertEquals(1272f, emoji.windowWidthPx, 0.01f)
        assertEquals(8, emoji.columns)
        assertEquals(5, emoji.rows)
        assertEquals(1272f / 440f, emoji.scale, 0.0001f)
        assertEquals(53f * emoji.scale, emoji.cellWidthPx, 0.01f)
        assertEquals(0f, emoji.gridLeftPx - (1272f - emoji.gridWidthPx) / 2f, 0.01f)
        assertEquals(9f * metrics.scaleY, emoji.gridTopPx, 0.01f)
        assertEquals(metrics.totalHeightPx, emoji.totalHeightPx)
        assertEquals(1000, emoji.totalHeightPx)
        assertEquals(metrics.keyHeightPx, emoji.controlBarHeightPx, 0.01f)
        assertEquals(metrics.bottomAreaTopPx, emoji.bottomAreaTopPx, 0.01f)
        assertEquals(
            emoji.totalHeightPx.toFloat(),
            emoji.gridTopPx + emoji.gridHeightPx + emoji.controlBarHeightPx + emoji.bottomAreaHeightPx,
            0.01f,
        )
        assertEquals(emoji.gridHeightPx / emoji.rows, emoji.cellHeightPx, 0.01f)
        assertTrue(emoji.bottomAreaHeightPx > 0f)
        // Return and Delete are strictly mirror-symmetric around the viewport center,
        // with the open return-arrow optically balanced slightly inside Delete's closed box.
        assertEquals(emoji.windowWidthPx, emoji.returnCenterXPx + emoji.deleteCenterXPx, 0.01f)
        assertEquals(emoji.windowWidthPx, emoji.categoryBarLeftPx + emoji.categoryBarRightPx, 0.01f)
        assertEquals(emoji.returnIconStrokePx, emoji.deleteStrokePx, 0.01f)
        assertTrue(emoji.returnIconWidthPx > 0f && emoji.returnIconWidthPx < emoji.deleteWidthPx)
        assertTrue(emoji.returnIconHeightPx > 0f && emoji.returnIconHeightPx < emoji.deleteHeightPx)
        // Generous breathing space separates side controls from the 9-category bar.
        assertTrue(emoji.returnCenterXPx + emoji.returnHitRadiusPx < emoji.categoryBarLeftPx)
        assertTrue(emoji.categoryBarRightPx < emoji.deleteCenterXPx - emoji.deleteHitRadiusPx)
        // The emoji control row lines up with the letters page's bottom row.
        val lettersBottomRowCenter =
            metrics.keyAreaTopPx + 3f * metrics.rowPitchPx + metrics.keyHeightPx / 2f
        assertEquals(lettersBottomRowCenter, emoji.controlCenterYPx, 0.01f)
    }

    @Test
    fun landscapeUsesRegularContentBlockWithSymmetricControlsAndNoSpace() {
        val metrics = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )
        val emoji = metrics.fullPage
        assertEquals(2800f, emoji.windowWidthPx, 0.01f)
        assertEquals(13, emoji.columns)
        assertEquals(4, emoji.rows)
        // The work area matches the letters/numbers/symbols content block.
        assertEquals(metrics.contentLeftPx, emoji.gridLeftPx, 0.01f)
        assertEquals(metrics.contentWidthPx, emoji.gridWidthPx, 0.01f)
        assertEquals(metrics.contentWidthPx / 13f, emoji.cellWidthPx, 0.01f)
        assertEquals(metrics.totalHeightPx, emoji.totalHeightPx)
        assertEquals(632, emoji.totalHeightPx)
        val verticalScale = 632f / (4f + 4f * 40f + 56f)
        assertEquals(4f * verticalScale, emoji.gridTopPx, 0.01f)
        assertEquals(56f * verticalScale, emoji.controlBarHeightPx, 0.01f)
        assertEquals(emoji.gridHeightPx / emoji.rows, emoji.cellHeightPx, 0.01f)
        assertEquals(
            emoji.totalHeightPx.toFloat(),
            emoji.gridTopPx + emoji.gridHeightPx + emoji.controlBarHeightPx + emoji.bottomAreaHeightPx,
            0.01f,
        )
        // Controls are strictly mirror-symmetric around the work-area center.
        val workCenter = emoji.gridLeftPx + emoji.gridWidthPx / 2f
        assertEquals(workCenter * 2f, emoji.returnCenterXPx + emoji.deleteCenterXPx, 0.01f)
        assertEquals(workCenter * 2f, emoji.categoryBarLeftPx + emoji.categoryBarRightPx, 0.01f)
        assertEquals(0f, emoji.bottomAreaHeightPx, 0.01f)
    }

    @Test
    fun barOffFieldsStillAlignFullPagePickersToBarOnHeight() {
        val portraitOn = KeyboardMetrics.compute(1272, 3.5f, suggestionBarVisible = true, landscape = false)
        val portraitOff = KeyboardMetrics.compute(1272, 3.5f, suggestionBarVisible = false, landscape = false)
        assertEquals(portraitOn.totalHeightPx, portraitOff.fullPage.totalHeightPx)

        val landscapeOn = KeyboardMetrics.compute(2800, 3.5f, suggestionBarVisible = true, landscape = true)
        val landscapeOff = KeyboardMetrics.compute(2800, 3.5f, suggestionBarVisible = false, landscape = true)
        assertEquals(landscapeOn.totalHeightPx, landscapeOff.fullPage.totalHeightPx)
    }

    @Test
    fun cutoutInsetKeepsViewWidthHeightAndAlignedControls() {
        val full = KeyboardMetrics.compute(
            widthPx = 2800,
            density = 3.5f,
            suggestionBarVisible = true,
            landscape = true,
        )
        val cutout = KeyboardMetrics.compute(
            widthPx = 2659,
            density = 3.5f,
            suggestionBarVisible = true,
            landscape = true,
            viewLeftPx = 141f,
            screenWidthPx = 2800,
        )
        assertEquals(2659f, cutout.fullPage.windowWidthPx, 0.01f)
        assertEquals(full.totalHeightPx, cutout.fullPage.totalHeightPx)
        assertEquals(cutout.totalHeightPx, cutout.fullPage.totalHeightPx)
        assertEquals(full.fullPage.returnCenterXPx - 141f, cutout.fullPage.returnCenterXPx, 0.01f)
        assertEquals(full.fullPage.deleteCenterXPx - 141f, cutout.fullPage.deleteCenterXPx, 0.01f)
        assertEquals(full.fullPage.categoryBarLeftPx - 141f, cutout.fullPage.categoryBarLeftPx, 0.01f)
        assertEquals(full.fullPage.categoryBarRightPx - 141f, cutout.fullPage.categoryBarRightPx, 0.01f)
    }

    @Test
    fun heightCappedPortraitScreenStillMatchesRegularKeyboardHeight() {
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 1440,
            density = 3.5f,
            displayWidthPx = 1440,
            displayHeightPx = 2000,
            landscape = false,
        )
        val metrics = KeyboardMetrics.compute(env, suggestionBarVisible = true)
        val emoji = metrics.fullPage
        assertEquals(metrics.totalHeightPx, emoji.totalHeightPx)
        assertEquals(
            emoji.totalHeightPx.toFloat(),
            emoji.gridTopPx + emoji.gridHeightPx + emoji.controlBarHeightPx + emoji.bottomAreaHeightPx,
            0.01f,
        )
        assertTrue(emoji.cellHeightPx > 0f)
    }

    @Test
    fun landscapeSplitScreenCapsKeyboardAndScalesEmojiControlsInsideWindow() {
        val leftHalf = KeyboardMetrics.compute(
            widthPx = 1400,
            density = 3.5f,
            suggestionBarVisible = true,
            landscape = true,
            viewLeftPx = 0f,
            screenWidthPx = 2800,
        )
        val rightHalf = KeyboardMetrics.compute(
            widthPx = 1400,
            density = 3.5f,
            suggestionBarVisible = true,
            landscape = true,
            viewLeftPx = 1400f,
            screenWidthPx = 2800,
        )
        for (metrics in listOf(leftHalf, rightHalf)) {
            assertEquals(1400f, metrics.contentWidthPx, 0.01f)
            assertEquals(0f, metrics.contentLeftPx, 0.01f)
            val emoji = metrics.fullPage
            assertEquals(1400f, emoji.windowWidthPx, 0.01f)
            assertTrue(emoji.gridWidthPx <= 1400f + 0.01f)
            assertTrue(emoji.returnCenterXPx > 0f && emoji.returnCenterXPx < emoji.categoryBarLeftPx)
            assertTrue(emoji.categoryBarLeftPx < emoji.categoryBarRightPx)
            assertTrue(emoji.categoryBarRightPx < emoji.deleteCenterXPx && emoji.deleteCenterXPx < 1400f)
            assertTrue(emoji.glyphSizePx <= emoji.cellWidthPx)
        }
        assertEquals(leftHalf.fullPage.returnCenterXPx, rightHalf.fullPage.returnCenterXPx, 0.01f)
        assertEquals(leftHalf.fullPage.deleteCenterXPx, rightHalf.fullPage.deleteCenterXPx, 0.01f)
    }

    @Test
    fun landscapeBarOffKeepsPositiveLanguageMenuSelectionCorner() {
        val metrics = KeyboardMetrics.compute(
            widthPx = 2800,
            density = 3.5f,
            suggestionBarVisible = false,
            landscape = true,
        )
        assertEquals(0f, metrics.suggestionBarHeightPx, 0.01f)
        assertTrue(metrics.appearance.languageMenu.selectionCornerExtentPx > 0f)
    }

    @Test
    fun bottomLabelsFollowKeyFontScaleWhileIconsAndGlyphsStayFixed() {
        val baseEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val normal = KeyboardMetrics.compute(baseEnv, suggestionBarVisible = true)
        val larger = KeyboardMetrics.compute(
            baseEnv.copy(settings = KeyboardSettings(keyFontScale = 1.20f)),
            suggestionBarVisible = true,
        )
        assertEquals(normal.fullPage.labelFontSizePx * 1.20f, larger.fullPage.labelFontSizePx, 0.01f)
        assertEquals(normal.fullPage.returnIconWidthPx, larger.fullPage.returnIconWidthPx, 0.01f)
        assertEquals(normal.fullPage.categoryIconSizePx, larger.fullPage.categoryIconSizePx, 0.01f)
        assertEquals(normal.fullPage.glyphSizePx, larger.fullPage.glyphSizePx, 0.01f)
    }

    @Test
    fun sideControlsFlushToOuterWorkAreaEdgesWhileKeepingInnerIsolation() {
        for (landscape in listOf(false, true)) {
            val env = KeyboardEnvironment.synthetic(
                windowWidthPx = if (landscape) 2800 else 1272,
                density = 3.5f,
                displayWidthPx = if (landscape) 2800 else 1272,
                displayHeightPx = if (landscape) 1272 else 2800,
                landscape = landscape,
            )
            val metrics = KeyboardMetrics.compute(env, suggestionBarVisible = true)
            val emoji = metrics.fullPage
            val y = emoji.controlCenterYPx

            // Outer edges flush to anchorLeftPx / anchorRightPx.
            assertTrue(emoji.hitReturnControl(emoji.anchorLeftPx, y))
            assertTrue(emoji.hitDeleteControl(emoji.anchorRightPx, y))
            assertTrue(emoji.hitClearControl(emoji.anchorRightPx, y))

            // Strictly outside anchor bounds does not hit (protects landscape blank wings).
            assertTrue(!emoji.hitReturnControl(emoji.anchorLeftPx - 1f, y))
            assertTrue(!emoji.hitDeleteControl(emoji.anchorRightPx + 1f, y))
            assertTrue(!emoji.hitClearControl(emoji.anchorRightPx + 1f, y))

            // Inner isolation between side controls and category bar remains preserved.
            val leftGapX = (emoji.returnCenterXPx + emoji.returnHitRadiusPx + emoji.categoryBarLeftPx) * 0.5f
            val rightGapX = (emoji.categoryBarRightPx + emoji.deleteCenterXPx - emoji.deleteHitRadiusPx) * 0.5f
            assertTrue(!emoji.hitReturnControl(leftGapX, y))
            assertTrue(!emoji.hitDeleteControl(rightGapX, y))
        }
    }

    @Test
    fun ultraNarrowWindowNeverThrowsEmptyCoerceRange() {
        for (narrowWidth in listOf(1, 20, 80)) {
            val metrics = KeyboardMetrics.compute(
                KeyboardEnvironment.synthetic(
                    windowWidthPx = narrowWidth,
                    density = 3.5f,
                    displayWidthPx = narrowWidth,
                    displayHeightPx = 1200,
                    landscape = false,
                ),
                suggestionBarVisible = true,
            )
            val emoji = metrics.fullPage
            assertTrue(emoji.returnCenterXPx <= emoji.categoryBarLeftPx)
            assertTrue(emoji.categoryBarLeftPx <= emoji.categoryBarRightPx)
            assertTrue(emoji.categoryBarRightPx <= emoji.deleteCenterXPx)
        }
    }

    @Test
    fun portraitKeyHeightScaleKeepsFullPageHeightLockedWithoutBloatingGlyphsOrIcons() {
        val baseEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1200,
            density = 3.0f,
            displayWidthPx = 1200,
            displayHeightPx = 2670,
            landscape = false,
        )
        val normal = KeyboardMetrics.compute(baseEnv, suggestionBarVisible = true)
        for (scale in listOf(0.90f, 1.15f)) {
            val scaled = KeyboardMetrics.compute(
                baseEnv.copy(settings = KeyboardSettings(portraitKeyHeightScale = scale)),
                suggestionBarVisible = true,
            )
            assertEquals(scaled.totalHeightPx, scaled.fullPage.totalHeightPx)
            assertEquals(scaled.keyHeightPx, scaled.fullPage.controlBarHeightPx, 0.01f)
            assertEquals(normal.bottomAreaHeightPx, scaled.bottomAreaHeightPx, 0.01f)
            assertEquals(normal.fullPage.bottomAreaHeightPx, scaled.fullPage.bottomAreaHeightPx, 1.0f)
            assertEquals(normal.fullPage.gridTopPx, scaled.fullPage.gridTopPx, 0.01f)
            assertEquals(normal.fullPage.glyphSizePx, scaled.fullPage.glyphSizePx, 0.01f)
            assertEquals(normal.fullPage.returnIconWidthPx, scaled.fullPage.returnIconWidthPx, 0.01f)
            assertEquals(normal.fullPage.categoryIconSizePx, scaled.fullPage.categoryIconSizePx, 0.01f)
            assertEquals(normal.fullPage.labelFontSizePx, scaled.fullPage.labelFontSizePx, 0.01f)
        }
    }

    @Test
    fun fullPageCoversTheButtonNavigationBarStripWithoutInflatingBottomArea() {
        val insetPx = 120
        val base = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1272,
                density = 3.5f,
                displayHeightPx = 2800,
                isButtonNavigation = true,
            ),
            suggestionBarVisible = true,
        )
        val extended = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1272,
                density = 3.5f,
                displayHeightPx = 2800,
                isButtonNavigation = true,
                navigationBarBottomInsetPx = insetPx,
            ),
            suggestionBarVisible = true,
        )
        val basePage = base.fullPage
        val page = extended.fullPage
        assertEquals(insetPx, page.bottomExtensionPx)
        assertEquals(base.totalHeightPx + insetPx, extended.totalHeightPx)
        assertEquals(basePage.totalHeightPx + insetPx, page.totalHeightPx)
        assertEquals(extended.totalHeightPx, page.totalHeightPx)
        // Symmetry with KeyboardMetrics/T9Metrics: bottomAreaHeightPx stays the
        // net gap above the bar, while totalHeightPx includes bottomExtensionPx.
        assertEquals(basePage.bottomAreaHeightPx, page.bottomAreaHeightPx, 0.01f)
        assertEquals(
            page.totalHeightPx.toFloat(),
            page.gridTopPx + page.gridHeightPx + page.controlBarHeightPx +
                page.bottomAreaHeightPx + page.bottomExtensionPx,
            1.0f,
        )
        // Grid and control row keep matching the regular keyboard exactly.
        assertEquals(basePage.bottomAreaTopPx, page.bottomAreaTopPx, 0.01f)
        assertEquals(basePage.controlBarTopPx, page.controlBarTopPx, 0.01f)
        assertEquals(basePage.controlCenterYPx, page.controlCenterYPx, 0.01f)
        assertEquals(basePage.gridTopPx, page.gridTopPx, 0.01f)
        assertEquals(basePage.cellHeightPx, page.cellHeightPx, 0.01f)
        assertEquals(basePage.returnCenterXPx, page.returnCenterXPx, 0.01f)
    }

    @Test
    fun fullPageAbsorbsTheGestureNavigationBarInsetWithoutGrowing() {
        val base = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1272,
                density = 3.5f,
                displayHeightPx = 2800,
            ),
            suggestionBarVisible = true,
        )
        val withInset = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1272,
                density = 3.5f,
                displayHeightPx = 2800,
                navigationBarBottomInsetPx = 154,
            ),
            suggestionBarVisible = true,
        )
        assertEquals(0, withInset.fullPage.bottomExtensionPx)
        assertEquals(base.totalHeightPx, withInset.totalHeightPx)
        assertEquals(base.fullPage.totalHeightPx, withInset.fullPage.totalHeightPx)
        assertEquals(base.fullPage.bottomAreaHeightPx, withInset.fullPage.bottomAreaHeightPx, 0.01f)
        assertEquals(base.fullPage.bottomAreaTopPx, withInset.fullPage.bottomAreaTopPx, 0.01f)
    }

    @Test
    fun landscapeFullPageMatchesTheCappedWindowWithTheStrip() {
        val buttonMetrics = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
                isButtonNavigation = true,
                navigationBarBottomInsetPx = 200,
            ),
            suggestionBarVisible = true,
        )
        assertEquals(200, buttonMetrics.fullPage.bottomExtensionPx)
        assertEquals(buttonMetrics.totalHeightPx, buttonMetrics.fullPage.totalHeightPx)

        val gestureMetrics = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
                navigationBarBottomInsetPx = 200,
            ),
            suggestionBarVisible = true,
        )
        assertEquals(0, gestureMetrics.fullPage.bottomExtensionPx)
        assertEquals(gestureMetrics.totalHeightPx, gestureMetrics.fullPage.totalHeightPx)
    }
}
