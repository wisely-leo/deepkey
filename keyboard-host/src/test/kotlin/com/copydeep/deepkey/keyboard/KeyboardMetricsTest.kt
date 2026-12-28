package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.style.AdaptivePolicy
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardMetricsTest {

    private val width = 1272
    private val density = 3.5f

    @Test
    fun predictiveOffUsesTheTopPadding() {
        val metrics = KeyboardMetrics.compute(width, density, suggestionBarVisible = false)

        assertEquals(0f, metrics.suggestionBarHeightPx, 0.001f)
        assertEquals(metrics.topPaddingPx, metrics.keyAreaTopPx, 0.001f)
        assertEquals(
            metrics.keyAreaTopPx + metrics.keyAreaHeightPx + metrics.bottomAreaHeightPx,
            metrics.totalHeightPx.toFloat(),
            1.0f,
        )
    }

    @Test
    fun predictiveOnReplacesTheTopPaddingWithTheBar() {
        val off = KeyboardMetrics.compute(width, density, suggestionBarVisible = false)
        val on = KeyboardMetrics.compute(width, density, suggestionBarVisible = true)

        assertEquals(
            KeyboardReference.SUGGESTION_BAR_HEIGHT_PT * on.scaleY,
            on.suggestionBarHeightPx,
            0.001f,
        )
        assertEquals(
            "the first key row starts directly under the candidate bar",
            on.suggestionBarHeightPx,
            on.keyAreaTopPx,
            0.001f,
        )
        assertEquals(
            on.keyAreaTopPx + on.keyAreaHeightPx + on.bottomAreaHeightPx,
            on.totalHeightPx.toFloat(),
            1.0f,
        )
        // The key area stays anchored at the same y; the keyboard grows by 45pt.
        val growth = (on.totalHeightPx - off.totalHeightPx).toFloat()
        assertEquals(45f * on.scaleY, growth, 1.5f)
        assertTrue(growth > 0f)
    }

    @Test
    fun portraitGeometryPreservesTheIosAspectRatio() {
        val on = KeyboardMetrics.compute(width, density, suggestionBarVisible = true)
        val off = KeyboardMetrics.compute(width, density, suggestionBarVisible = false)
        val scaleX = width / KeyboardReference.WIDTH_PT

        // Portrait vertical follows the horizontal content scale: one iOS
        // point is the same number of pixels on both axes.
        assertEquals(45f * scaleX, on.keyHeightPx, 0.01f)
        assertEquals(56f * scaleX, on.rowPitchPx, 0.01f)
        assertEquals(53f * scaleX, on.suggestionBarHeightPx, 0.01f)
        assertEquals(80f * scaleX, on.bottomAreaHeightPx, 0.01f)
        assertEquals(346f * scaleX, on.totalHeightPx.toFloat(), 0.5f)
        assertEquals(301f * scaleX, off.totalHeightPx.toFloat(), 0.5f)
        // The key height measured in reference points is back to 45pt.
        assertEquals(45f, on.keyHeightPx / on.scaleX, 0.01f)
        // Expanded panel rows match the collapsed candidate row.
        assertEquals(on.suggestionBarHeightPx, on.panel.rowHeightPx, 0.01f)
    }

    @Test
    fun chineseCandidateFontTracksThePortraitRatio() {
        val metrics = KeyboardMetrics.compute(width, density, suggestionBarVisible = true)

        val expected = KeyboardReference.CHINESE_CANDIDATE_FONT_SIZE_PT * metrics.scaleY
        assertEquals(expected, metrics.chineseCandidateFontSizePx, 0.001f)
        assertTrue(
            metrics.chineseCandidateFontSizePx > metrics.suggestionFontSizePx,
        )
        // Portrait Chinese/English candidate font ratio must be density-invariant
        // across conventional slab-phone DPI buckets (420 / 480 / 560 / 640 dpi).
        val referenceRatio = metrics.chineseCandidateFontSizePx / metrics.suggestionFontSizePx
        for ((w, d) in listOf(1080 to 2.625f, 1080 to 3.0f, 1440 to 4.0f)) {
            val other = KeyboardMetrics.compute(w, d, suggestionBarVisible = true)
            assertEquals(
                referenceRatio,
                other.chineseCandidateFontSizePx / other.suggestionFontSizePx,
                0.001f,
            )
        }
    }

    @Test
    fun landscapeContentCentersOnScreenWhenWindowIsCutoutInset() {
        val metrics = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2659,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                windowLeftPx = 141f,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )

        val contentWidth = 1272f * AdaptivePolicy.LANDSCAPE_CONTENT_HEIGHT_RATIO
        assertEquals(contentWidth, metrics.contentWidthPx, 0.001f)
        assertEquals((2800f - contentWidth) / 2f - 141f, metrics.contentLeftPx, 0.001f)
        assertTrue(metrics.contentLeftPx + metrics.contentWidthPx <= metrics.widthPx)
    }

    @Test
    fun landscapeUsesShortEdgeScaledKeyHeight() {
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

        assertTrue(metrics.isLandscape)
        val contentWidth = 1272f * AdaptivePolicy.LANDSCAPE_CONTENT_HEIGHT_RATIO
        val pxPerRefDp = contentWidth / AdaptivePolicy.LANDSCAPE_REFERENCE_CONTENT_DP
        assertEquals(contentWidth, metrics.contentWidthPx, 0.001f)
        assertEquals((2800f - contentWidth) / 2f, metrics.contentLeftPx, 0.001f)
        assertEquals(28f * pxPerRefDp, metrics.keyHeightPx, 0.01f)
        assertEquals(34.3f * pxPerRefDp, metrics.rowPitchPx, 0.01f)
        assertEquals(37.7f * pxPerRefDp, metrics.suggestionBarHeightPx, 0.01f)
        // Fits comfortably into the 1272px-tall landscape window.
        assertTrue(metrics.totalHeightPx in 600..640)
    }

    @Test
    fun landscapeTypographyUsesTheReferencePixelScale() {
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
        val expectedPt = (1272f * AdaptivePolicy.LANDSCAPE_CONTENT_HEIGHT_RATIO) /
            KeyboardReference.LANDSCAPE_CONTENT_WIDTH_PT

        assertEquals(expectedPt, metrics.appearance.visualPtPx, 0.001f)
        assertEquals(22.5f * expectedPt, metrics.fontSizePx, 0.001f)
        assertEquals(15.5f * expectedPt, metrics.specialFontSizePx, 0.001f)
        assertEquals(44f * expectedPt, metrics.calloutFontSizePx, 0.001f)
        assertTrue(metrics.fontSizePx <= 22.5f * 3f * 1.01f)
    }

    @Test
    fun portraitCalloutLabelMatchesIosReferenceScale() {
        val metrics = KeyboardMetrics.compute(width, density)

        assertEquals(37.5f * metrics.appearance.visualPtPx, metrics.calloutFontSizePx, 0.001f)
    }

    @Test
    fun lazyEmojiPagePreservesStructuralEqualityAndExposesHeightCapFactor() {
        val env = KeyboardEnvironment.synthetic(windowWidthPx = width, density = density)
        val first = KeyboardMetrics.compute(env, suggestionBarVisible = false)
        val second = KeyboardMetrics.compute(env, suggestionBarVisible = false)

        assertEquals(first, second)
        assertEquals(1f, first.heightCapFactor, 0.0001f)
        assertEquals(first.fullPage, second.fullPage)
        assertEquals(first, second)

        val shortLandscape = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 900,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )
        assertTrue(shortLandscape.heightCapFactor > 0f && shortLandscape.heightCapFactor <= 1f)
    }

    @Test
    fun extremeDimensionsAndNonFiniteInputsStaySafeAcrossStyleSettingsThemeAndHitTest() {
        // Short portrait viewport triggers the 38% height cap and exposes heightCapFactor < 1f.
        val shortPortrait = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1272,
                density = 3.5f,
                displayWidthPx = 1272,
                displayHeightPx = 1200,
                landscape = false,
            ),
            suggestionBarVisible = true,
        )
        assertTrue(shortPortrait.heightCapFactor > 0f && shortPortrait.heightCapFactor < 1f)

        // Zero displayHeightPx in landscape stays guarded and positive.
        val zeroHeightLandscape = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 0,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )
        assertTrue(zeroHeightLandscape.heightCapFactor > 0f)
        assertTrue(zeroHeightLandscape.keyHeightPx > 0f)

        // Clipboard capsule appearance scales cleanly from visualPtPx.
        val capsule = shortPortrait.appearance.clipboardCapsule
        assertEquals(108f * shortPortrait.appearance.visualPtPx, capsule.minWidthPx, 0.01f)
        assertEquals(34f * shortPortrait.appearance.visualPtPx, capsule.closeWidthPx, 0.01f)

        // Unsanitized NaN/Infinity settings must not throw in hasCustomizedAppearance.
        val corrupted = com.copydeep.deepkey.keyboard.style.KeyboardSettings(
            portraitBottomAreaPt = Float.NaN,
            landscapeBottomAreaPt = Float.POSITIVE_INFINITY,
            keyFontScale = Float.NaN,
        )
        assertEquals(false, corrupted.hasCustomizedAppearance(isButtonNavigation = false))

        // NaN coordinates must never penetrate bounds and hit keyRects[0].
        val sampleKey = KeyRect(
            key = com.copydeep.deepkey.core.model.KeySpec(
                id = "k:a",
                type = com.copydeep.deepkey.core.model.KeyType.CHAR,
                label = "a",
                xRef = 0f,
                widthRef = 10f,
                row = 0,
            ),
            rect = android.graphics.RectF(0f, 0f, 100f, 100f),
        )
        assertEquals(
            null,
            com.copydeep.deepkey.keyboard.kit.QwertyGridKit.findNearestKey(
                x = Float.NaN,
                y = 50f,
                keyRects = listOf(sampleKey),
                contentLeft = 0f,
                contentRight = 100f,
                keyAreaTop = 0f,
                keyAreaBottom = 100f,
            ),
        )
        assertEquals(
            null,
            com.copydeep.deepkey.keyboard.kit.QwertyGridKit.findNearestKey(
                x = 50f,
                y = Float.NaN,
                keyRects = listOf(sampleKey),
                contentLeft = 0f,
                contentRight = 100f,
                keyAreaTop = 0f,
                keyAreaBottom = 100f,
            ),
        )
    }

    @Test
    fun portraitKeyHeightScaleAdjustsOnlyKeyAreaWithoutDistortingChromeTypographyOrLandscape() {
        val mi15Env = KeyboardEnvironment.synthetic(
            windowWidthPx = 1200,
            density = 3.0f,
            displayWidthPx = 1200,
            displayHeightPx = 2670,
            landscape = false,
        )
        for (barVisible in listOf(true, false)) {
            val base = KeyboardMetrics.compute(mi15Env, suggestionBarVisible = barVisible)
            for (scale in listOf(0.90f, 1.10f, 1.15f)) {
                val scaled = KeyboardMetrics.compute(
                    mi15Env.copy(
                        settings = com.copydeep.deepkey.keyboard.style.KeyboardSettings(
                            portraitKeyHeightScale = scale,
                        ),
                    ),
                    suggestionBarVisible = barVisible,
                )
                assertEquals(base.keyHeightPx * scale, scaled.keyHeightPx, 0.01f)
                assertEquals(base.rowPitchPx * scale, scaled.rowPitchPx, 0.01f)
                assertEquals(base.keyAreaHeightPx * scale, scaled.keyAreaHeightPx, 0.01f)
                assertEquals(base.scaleY * scale, scaled.scaleY, 0.0001f)
                assertEquals(
                    (base.keyAreaTopPx + base.keyAreaHeightPx * scale + base.bottomAreaHeightPx).toInt(),
                    scaled.totalHeightPx,
                )

                // Chrome, spacing, visual appearance, strip/panel, and typography stay anchored to visualPtPx.
                assertEquals(base.appearance.visualPtPx, scaled.appearance.visualPtPx, 0.0001f)
                assertEquals(base.topPaddingPx, scaled.topPaddingPx, 0.01f)
                assertEquals(base.suggestionBarHeightPx, scaled.suggestionBarHeightPx, 0.01f)
                assertEquals(base.keyAreaTopPx, scaled.keyAreaTopPx, 0.01f)
                assertEquals(base.bottomAreaHeightPx, scaled.bottomAreaHeightPx, 0.01f)
                assertEquals(base.fontSizePx, scaled.fontSizePx, 0.01f)
                assertEquals(base.specialFontSizePx, scaled.specialFontSizePx, 0.01f)
                assertEquals(base.suggestionFontSizePx, scaled.suggestionFontSizePx, 0.01f)
                assertEquals(base.chineseCandidateFontSizePx, scaled.chineseCandidateFontSizePx, 0.01f)
                assertEquals(base.appearance, scaled.appearance)
                assertEquals(base.strip, scaled.strip)
                assertEquals(base.panel, scaled.panel)
                assertEquals(base.heightCapFactor, scaled.heightCapFactor, 0.0001f)
            }
        }

        // Landscape completely ignores portraitKeyHeightScale.
        val landscapeEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val landscapeBase = KeyboardMetrics.compute(landscapeEnv, suggestionBarVisible = true)
        val landscapeWithPortraitScale = KeyboardMetrics.compute(
            landscapeEnv.copy(
                settings = com.copydeep.deepkey.keyboard.style.KeyboardSettings(
                    portraitKeyHeightScale = 1.15f,
                ),
            ),
            suggestionBarVisible = true,
        )
        assertEquals(landscapeBase.totalHeightPx, landscapeWithPortraitScale.totalHeightPx)
        assertEquals(landscapeBase.keyHeightPx, landscapeWithPortraitScale.keyHeightPx, 0.001f)
        assertEquals(landscapeBase.rowPitchPx, landscapeWithPortraitScale.rowPitchPx, 0.001f)

        // Compact 16:9 screen stays well below half display height even at max 115%.
        val compact16x9 = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 1080,
                density = 3.0f,
                displayWidthPx = 1080,
                displayHeightPx = 1920,
                landscape = false,
                settings = com.copydeep.deepkey.keyboard.style.KeyboardSettings(
                    portraitKeyHeightScale = 1.15f,
                ),
            ),
            suggestionBarVisible = true,
        )
        assertTrue(compact16x9.totalHeightPx < 1920 * 0.43f)
    }

    @Test
    fun gestureNavigationAbsorbsTheNavigationBarInsetIntoTheBottomBlankArea() {
        val base = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = width,
                density = density,
                displayHeightPx = 2800,
            ),
            suggestionBarVisible = true,
        )
        val withInset = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = width,
                density = density,
                displayHeightPx = 2800,
                navigationBarBottomInsetPx = 154,
            ),
            suggestionBarVisible = true,
        )
        // The 80pt gesture bottom area already covers the system strip, so the
        // reported inset must not add a second background strip on top of it.
        assertEquals(0, withInset.bottomExtensionPx)
        assertEquals(base.totalHeightPx, withInset.totalHeightPx)
        assertEquals(base.bottomAreaHeightPx, withInset.bottomAreaHeightPx, 0.001f)
        assertEquals(base.keyAreaTopPx, withInset.keyAreaTopPx, 0.001f)
        assertEquals(base.keyAreaHeightPx, withInset.keyAreaHeightPx, 0.001f)
        assertEquals(base.bottomAreaTopPx, withInset.bottomAreaTopPx, 0.001f)
        assertEquals(base.keyHeightPx, withInset.keyHeightPx, 0.001f)
        assertEquals(base.scaleY, withInset.scaleY, 0.0001f)

        // A user-shrunk bottom area is backstopped by the system strip.
        val shrunkBase = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = width,
                density = density,
                displayHeightPx = 2800,
                settings = com.copydeep.deepkey.keyboard.style.KeyboardSettings(
                    portraitBottomAreaPt = 10f,
                ),
            ),
            suggestionBarVisible = true,
        )
        val shrunk = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = width,
                density = density,
                displayHeightPx = 2800,
                navigationBarBottomInsetPx = 154,
                settings = com.copydeep.deepkey.keyboard.style.KeyboardSettings(
                    portraitBottomAreaPt = 10f,
                ),
            ),
            suggestionBarVisible = true,
        )
        assertEquals(0, shrunk.bottomExtensionPx)
        assertEquals(154f, shrunk.bottomAreaHeightPx, 0.01f)
        assertTrue(shrunk.totalHeightPx > shrunkBase.totalHeightPx)
        assertEquals(
            (shrunkBase.totalHeightPx + 154 - shrunkBase.bottomAreaHeightPx).toInt().toFloat(),
            shrunk.totalHeightPx.toFloat(),
            2f,
        )
    }

    @Test
    fun buttonNavigationAppendsTheNavigationBarStripBelowTheKeys() {
        val base = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = width,
                density = density,
                displayHeightPx = 2800,
                isButtonNavigation = true,
            ),
            suggestionBarVisible = true,
        )
        val extended = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = width,
                density = density,
                displayHeightPx = 2800,
                isButtonNavigation = true,
                navigationBarBottomInsetPx = 154,
            ),
            suggestionBarVisible = true,
        )
        assertEquals(154, extended.bottomExtensionPx)
        assertEquals(base.totalHeightPx + 154, extended.totalHeightPx)
        // Keys keep their regular frame: only the blank strip behind the
        // system navigation bar grows.
        assertEquals(base.keyAreaTopPx, extended.keyAreaTopPx, 0.001f)
        assertEquals(base.keyAreaHeightPx, extended.keyAreaHeightPx, 0.001f)
        assertEquals(base.bottomAreaTopPx, extended.bottomAreaTopPx, 0.001f)
        assertEquals(base.bottomAreaHeightPx, extended.bottomAreaHeightPx, 0.001f)
        assertEquals(base.keyHeightPx, extended.keyHeightPx, 0.001f)
        assertEquals(base.rowPitchPx, extended.rowPitchPx, 0.001f)
        assertEquals(base.scaleY, extended.scaleY, 0.0001f)
    }

    @Test
    fun landscapeHeightCapBudgetCountsTheNavigationBarStripForBothModes() {
        fun landscape(
            insetPx: Int = 0,
            buttonNavigation: Boolean = false,
            displayWidthPx: Int = 2800,
            displayHeightPx: Int = 1272,
        ): KeyboardMetrics = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = displayWidthPx,
                density = 3.5f,
                displayWidthPx = displayWidthPx,
                displayHeightPx = displayHeightPx,
                landscape = true,
                isButtonNavigation = buttonNavigation,
                navigationBarBottomInsetPx = insetPx,
            ),
            suggestionBarVisible = true,
        )

        val base = landscape()
        // Gesture navigation: a strip thinner than the regular 14pt bottom
        // blank area is absorbed by it and leaves the 49.69% baseline exact.
        val small = landscape(insetPx = 20)
        assertEquals(0, small.bottomExtensionPx)
        assertEquals(base.totalHeightPx, small.totalHeightPx)
        assertEquals(base.heightCapFactor, small.heightCapFactor, 0.0001f)
        assertEquals(base.keyHeightPx, small.keyHeightPx, 0.001f)
        assertEquals(base.rowPitchPx, small.rowPitchPx, 0.001f)

        // Gesture navigation: a taller strip is absorbed into the bottom, and
        // the 50% window budget still bounds the whole window.
        val tall = landscape(insetPx = 200)
        assertEquals(0, tall.bottomExtensionPx)
        assertEquals(200f, tall.bottomAreaHeightPx, 0.01f)
        assertTrue(tall.heightCapFactor < base.heightCapFactor)
        assertEquals(
            "the capped window, absorbed strip included, fills the landscape height budget",
            1272f * AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO,
            tall.totalHeightPx.toFloat(),
            1.5f,
        )

        // Gesture navigation boundary: when standard height capping already
        // shrinks defaultBottom below insetPx (even though insetPx <= rawBottomPx),
        // the capped window must still stay within the 50% height budget.
        val compactBase = landscape(displayWidthPx = 1920, displayHeightPx = 1080)
        val compactMax = 1080f * AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO
        val boundaryInset = (compactBase.bottomAreaHeightPx + 4f).toInt()
        val compactGesture = landscape(
            insetPx = boundaryInset,
            displayWidthPx = 1920,
            displayHeightPx = 1080,
        )
        assertEquals(0, compactGesture.bottomExtensionPx)
        assertTrue(
            "gesture window ${compactGesture.totalHeightPx} must not exceed 50% cap $compactMax",
            compactGesture.totalHeightPx <= compactMax + 1f,
        )

        // 3-button navigation: the strip is appended below the keys and taken
        // out of the budget so the capped window still fits half the display.
        val button = landscape(insetPx = 200, buttonNavigation = true)
        assertEquals(200, button.bottomExtensionPx)
        assertTrue(button.heightCapFactor < base.heightCapFactor)
        assertEquals(
            1272f * AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO,
            button.totalHeightPx.toFloat(),
            1.5f,
        )
        assertEquals(
            "the strip sits below the key area",
            (button.totalHeightPx - 200).toFloat(),
            (button.bottomAreaTopPx.toInt() + button.bottomAreaHeightPx.toInt()).toFloat(),
            2f,
        )
    }
}
