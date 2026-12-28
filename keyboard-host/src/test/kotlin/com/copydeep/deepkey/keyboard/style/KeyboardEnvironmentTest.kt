package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardEnvironmentTest {

    @Test
    fun syntheticEnvironmentCarriesOrientationAndDisplayWidth() {
        val phone = KeyboardEnvironment.synthetic(
            windowWidthPx = 2659,
            density = 3.5f,
            displayWidthPx = 2800,
            windowLeftPx = 141f,
            landscape = true,
        )
        assertTrue(phone.isLandscape)
        assertEquals(KeyboardOrientation.LANDSCAPE, phone.orientation)
        assertEquals(2800, phone.displayWidthPx)
        assertEquals(141f, phone.windowLeftPx, 0f)
    }

    @Test
    fun landscapeVerticalMetricsScaleWithTheContentBlock() {
        val referencePhone = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )
        val widePhone = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 3200,
                density = 3.5f,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )

        assertTrue(referencePhone.isLandscape)
        assertTrue(widePhone.isLandscape)
        assertTrue(
            "wider content blocks should scale the landscape key height",
            widePhone.keyHeightPx / widePhone.density >
                referencePhone.keyHeightPx / referencePhone.density,
        )
    }

    @Test
    fun landscapeGeometryStaysInvariantAcrossSystemDisplaySizeChanges() {
        val small = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.0f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )
        val standard = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 3.5f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )
        val large = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(
                windowWidthPx = 2800,
                density = 4.0f,
                displayWidthPx = 2800,
                displayHeightPx = 1272,
                landscape = true,
            ),
            suggestionBarVisible = true,
        )

        assertEquals(standard.contentWidthPx, small.contentWidthPx, 0.01f)
        assertEquals(standard.contentWidthPx, large.contentWidthPx, 0.01f)
        assertEquals(standard.keyHeightPx, small.keyHeightPx, 0.01f)
        assertEquals(standard.keyHeightPx, large.keyHeightPx, 0.01f)
        assertEquals(standard.totalHeightPx, small.totalHeightPx)
        assertEquals(standard.totalHeightPx, large.totalHeightPx)
        assertEquals(standard.appearance.visualPtPx, large.appearance.visualPtPx, 0.001f)
    }

    @Test
    fun landscapeFitsTypicalSlabPhoneWindowsAndEnforcesHeightCap() {
        val scenarios = listOf(
            // Reference OnePlus Ace 6 (560dpi)
            Triple(2800, 1272, 3.5f),
            // Mainstream FHD+ (480dpi)
            Triple(2400, 1080, 3.0f),
            // Pixel FHD+ (420dpi)
            Triple(2400, 1080, 2.625f),
            // Enlarged Display Size on FHD+ (triggers 50% height cap)
            Triple(2400, 1080, 3.5f),
            // 2K flagship (640dpi)
            Triple(3200, 1440, 4.0f),
            // Compact 16:9 (480dpi, triggers 50% height cap)
            Triple(1920, 1080, 3.0f),
        )
        for ((widthPx, heightPx, density) in scenarios) {
            val environment = KeyboardEnvironment.synthetic(
                windowWidthPx = widthPx,
                density = density,
                displayWidthPx = widthPx,
                displayHeightPx = heightPx,
                landscape = true,
            )
            val metrics = KeyboardMetrics.compute(environment, suggestionBarVisible = true)

            assertTrue("content left is outside the window", metrics.contentLeftPx >= 0f)
            assertTrue(
                "content block exceeds the window",
                metrics.contentLeftPx + metrics.contentWidthPx <= widthPx + 0.5f,
            )
            assertTrue(
                "landscape keyboard must not exceed 50% of display height for ${widthPx}x$heightPx@$density",
                metrics.totalHeightPx <= heightPx * AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO + 1f,
            )
            assertEquals(
                "emoji/clipboard page height must match regular bar-on landscape height",
                metrics.totalHeightPx,
                metrics.fullPage.totalHeightPx,
            )
            assertTrue("key height should stay usable", metrics.keyHeightPx >= 40f)
            assertTrue(
                "Chinese candidate font should fit inside landscape bar",
                metrics.chineseCandidateFontSizePx < metrics.suggestionBarHeightPx,
            )
        }
    }

    @Test
    fun portraitKeyGeometryStaysInsideEverySlabPhoneMatrix() {
        val scenarios = listOf(
            // Compact phone (360dp wide)
            Triple(1080, 2340, 3.0f),
            // Pixel 420dpi (411dp wide)
            Triple(1080, 2400, 2.625f),
            // Mainstream FHD+ 480dpi
            Triple(1080, 2400, 3.0f),
            // Reference OnePlus Ace 6 560dpi
            Triple(1272, 2800, 3.5f),
            // 2K flagship 640dpi
            Triple(1440, 3200, 4.0f),
            // 16:9 legacy phone
            Triple(1080, 1920, 3.0f),
        )
        for ((widthPx, heightPx, density) in scenarios) {
            val environment = KeyboardEnvironment.synthetic(
                windowWidthPx = widthPx,
                density = density,
                displayWidthPx = widthPx,
                displayHeightPx = heightPx,
                landscape = false,
            )
            val metrics = KeyboardMetrics.compute(environment, suggestionBarVisible = true)
            val maxKeyHeightPx = AdaptivePolicy.maxPortraitKeyHeightPx(heightPx.toFloat())

            assertEquals(0f, metrics.contentLeftPx, 0.001f)
            assertEquals(widthPx.toFloat(), metrics.contentWidthPx, 0.001f)
            assertTrue(metrics.keyHeightPx > 0f)
            assertTrue(
                "portrait key height should honor display height cap",
                metrics.keyHeightPx <= maxKeyHeightPx + 0.01f,
            )
            assertTrue(
                "portrait keyboard must stay within the 38% display height cap",
                metrics.totalHeightPx <= heightPx * AdaptivePolicy.MAX_PORTRAIT_KEYBOARD_HEIGHT_RATIO + 1f,
            )
            assertEquals(
                "emoji/clipboard page height must match regular bar-on portrait height",
                metrics.totalHeightPx,
                metrics.fullPage.totalHeightPx,
            )
        }
    }

    @Test
    fun portraitGeometryStaysDpiImmuneAcrossDisplaySizeChanges() {
        val densities = listOf(2.625f, 3.0f, 3.5f, 4.0f)
        val results = densities.map { d ->
            KeyboardMetrics.compute(
                KeyboardEnvironment.synthetic(
                    windowWidthPx = 1080,
                    density = d,
                    displayWidthPx = 1080,
                    displayHeightPx = 2400,
                    landscape = false,
                ),
                suggestionBarVisible = true,
            )
        }
        val baseline = results.first()
        for (m in results) {
            assertEquals(baseline.keyHeightPx, m.keyHeightPx, 0.01f)
            assertEquals(baseline.totalHeightPx, m.totalHeightPx)
            assertEquals(m.scaleX, m.scaleY, 0.0001f)
            assertTrue(m.totalHeightPx <= 2400f * AdaptivePolicy.MAX_PORTRAIT_KEYBOARD_HEIGHT_RATIO + 1f)
        }
    }

    @Test
    fun api28DefaultsToButtonNavigationWhileApi29RespectsModes() {
        // Android 9 (API 28): no gesture navigation -> defaults to button nav when unknown.
        assertEquals(true, KeyboardEnvironment.resolveButtonNavigation(sdkInt = 28, secureMode = -1, resourceMode = -1))
        // Android 10+ (API 29): explicit modes override; unknown falls back to false.
        assertEquals(true, KeyboardEnvironment.resolveButtonNavigation(sdkInt = 29, secureMode = 0, resourceMode = -1))
        assertEquals(true, KeyboardEnvironment.resolveButtonNavigation(sdkInt = 29, secureMode = 1, resourceMode = -1))
        assertEquals(false, KeyboardEnvironment.resolveButtonNavigation(sdkInt = 29, secureMode = 2, resourceMode = 0))
        assertEquals(true, KeyboardEnvironment.resolveButtonNavigation(sdkInt = 29, secureMode = -1, resourceMode = 0))
        assertEquals(false, KeyboardEnvironment.resolveButtonNavigation(sdkInt = 29, secureMode = -1, resourceMode = -1))
        // OEM gesture fallback wins over a stale static resourceMode=0 when
        // navigation_mode is absent (-1) or proprietary (e.g. Huawei/Honor 105),
        // without overriding explicit standard AOSP navigation_mode=0/1.
        assertEquals(
            false,
            KeyboardEnvironment.resolveButtonNavigation(
                sdkInt = 30,
                secureMode = 105,
                resourceMode = 0,
                oemGestureEnabled = true,
            ),
        )
        assertEquals(
            false,
            KeyboardEnvironment.resolveButtonNavigation(
                sdkInt = 30,
                secureMode = -1,
                resourceMode = 0,
                oemGestureEnabled = true,
            ),
        )
        assertEquals(
            true,
            KeyboardEnvironment.resolveButtonNavigation(
                sdkInt = 35,
                secureMode = 0,
                resourceMode = 0,
                oemGestureEnabled = true,
            ),
        )
    }

    @Test
    fun buttonNavigationCompactsPortraitBottomAreaAutomatically() {
        val gestureEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1080,
            density = 3.0f,
            displayWidthPx = 1080,
            displayHeightPx = 2400,
            landscape = false,
            isButtonNavigation = false,
        )
        val buttonEnv = gestureEnv.copy(isButtonNavigation = true)

        val gesture = KeyboardMetrics.compute(gestureEnv, suggestionBarVisible = true)
        val button = KeyboardMetrics.compute(buttonEnv, suggestionBarVisible = true)

        assertEquals(
            AdaptivePolicy.BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT * button.appearance.visualPtPx,
            button.bottomAreaHeightPx,
            0.01f,
        )
        assertTrue(button.bottomAreaHeightPx < gesture.bottomAreaHeightPx)
        assertEquals(button.totalHeightPx, button.fullPage.totalHeightPx)
        assertEquals(
            AdaptivePolicy.BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT,
            PortraitStyle.autoBottomAreaPt(isButtonNavigation = true),
            0.01f,
        )
    }

    @Test
    fun portraitBottomAreaOverrideAppliesToRegularAndFullPagesAndStaysDpiImmune() {
        val baseEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayWidthPx = 1272,
            displayHeightPx = 2800,
            landscape = false,
        )
        val baseline = KeyboardMetrics.compute(baseEnv, suggestionBarVisible = true)
        for ((inputPt, expectedPt) in listOf(0f to 0f, 24f to 24f, 96f to 96f, -10f to 0f, 120f to 96f)) {
            val metrics = KeyboardMetrics.compute(
                baseEnv.copy(settings = KeyboardSettings(portraitBottomAreaPt = inputPt)),
                suggestionBarVisible = true,
            )
            assertEquals(expectedPt * metrics.appearance.visualPtPx, metrics.bottomAreaHeightPx, 0.01f)
            assertEquals(baseline.keyHeightPx, metrics.keyHeightPx, 0.01f)
            assertEquals(metrics.totalHeightPx, metrics.fullPage.totalHeightPx)
            assertTrue(
                "emojiPage bottomAreaTopPx must not exceed totalHeightPx when bottom=0",
                metrics.fullPage.bottomAreaTopPx <= metrics.fullPage.totalHeightPx.toFloat(),
            )
        }
        // Same physical portrait screen at different Display Size stays identical in px.
        val at30 = KeyboardMetrics.compute(
            baseEnv.copy(density = 3.0f, settings = KeyboardSettings(portraitBottomAreaPt = 40f)),
            suggestionBarVisible = true,
        )
        val at35 = KeyboardMetrics.compute(
            baseEnv.copy(density = 3.5f, settings = KeyboardSettings(portraitBottomAreaPt = 40f)),
            suggestionBarVisible = true,
        )
        assertEquals(at35.bottomAreaHeightPx, at30.bottomAreaHeightPx, 0.01f)
    }

    @Test
    fun landscapeBottomAreaOverrideLiftsWithoutSquishingKeysOrEmojiGrid() {
        val baseEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val baseline = KeyboardMetrics.compute(baseEnv, suggestionBarVisible = true)

        for ((inputPt, expectedPt) in listOf(0f to 0f, 14f to 14f, 28f to 28f, 44f to 44f, -8f to 0f, 80f to 44f)) {
            val metrics = KeyboardMetrics.compute(
                baseEnv.copy(settings = KeyboardSettings(landscapeBottomAreaPt = inputPt)),
                suggestionBarVisible = true,
            )
            assertEquals(expectedPt * metrics.appearance.visualPtPx, metrics.bottomAreaHeightPx, 0.01f)
            assertEquals(baseline.keyHeightPx, metrics.keyHeightPx, 0.01f)
            assertEquals(baseline.rowPitchPx, metrics.rowPitchPx, 0.01f)
            assertEquals(baseline.appearance.visualPtPx, metrics.appearance.visualPtPx, 0.001f)
            assertEquals(metrics.totalHeightPx, metrics.fullPage.totalHeightPx)
            assertEquals(
                metrics.fullPage.totalHeightPx.toFloat(),
                metrics.fullPage.gridTopPx +
                    metrics.fullPage.gridHeightPx +
                    metrics.fullPage.controlBarHeightPx +
                    metrics.fullPage.bottomAreaHeightPx,
                0.05f,
            )
            assertEquals(baseline.fullPage.gridHeightPx, metrics.fullPage.gridHeightPx, 1.0f)
            assertEquals(baseline.fullPage.cellHeightPx, metrics.fullPage.cellHeightPx, 0.5f)
            if (expectedPt > AdaptivePolicy.LANDSCAPE_AUTO_BOTTOM_AREA_PT) {
                assertTrue(metrics.fullPage.bottomAreaHeightPx > 0f)
            } else {
                assertEquals(0f, metrics.fullPage.bottomAreaHeightPx, 0.01f)
            }
        }

        // Landscape manual bottom spacing is 100% DPI-immune across Display Size changes.
        val at30 = KeyboardMetrics.compute(
            baseEnv.copy(density = 3.0f, settings = KeyboardSettings(landscapeBottomAreaPt = 28f)),
            suggestionBarVisible = true,
        )
        val at40 = KeyboardMetrics.compute(
            baseEnv.copy(density = 4.0f, settings = KeyboardSettings(landscapeBottomAreaPt = 28f)),
            suggestionBarVisible = true,
        )
        assertEquals(at30.bottomAreaHeightPx, at40.bottomAreaHeightPx, 0.01f)
        assertEquals(at30.totalHeightPx, at40.totalHeightPx)
    }

    @Test
    fun fontScaleSettingsScaleKeyAndCandidateTypographyIndependently() {
        val baseEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayWidthPx = 1272,
            displayHeightPx = 2800,
            landscape = false,
        )
        val baseline = KeyboardMetrics.compute(baseEnv, suggestionBarVisible = true)
        val scaled = KeyboardMetrics.compute(
            baseEnv.copy(
                settings = KeyboardSettings(
                    keyFontScale = 1.15f,
                    englishCandidateFontScale = 0.85f,
                    chineseCandidateFontScale = 1.20f,
                ),
            ),
            suggestionBarVisible = true,
        )

        assertEquals(baseline.fontSizePx * 1.15f, scaled.fontSizePx, 0.01f)
        assertEquals(baseline.specialFontSizePx * 1.15f, scaled.specialFontSizePx, 0.01f)
        assertEquals(baseline.calloutFontSizePx * 1.15f, scaled.calloutFontSizePx, 0.01f)
        assertEquals(baseline.suggestionFontSizePx * 0.85f, scaled.suggestionFontSizePx, 0.01f)
        assertEquals(
            baseline.chineseCandidateFontSizePx * 1.20f,
            scaled.chineseCandidateFontSizePx,
            0.01f,
        )
        // Vector icons remain tied to visualPt rather than text scale.
        assertEquals(
            baseline.appearance.icons.shiftWidthPx,
            scaled.appearance.icons.shiftWidthPx,
            0.01f,
        )
        assertEquals(
            baseline.appearance.icons.globeDiameterPx,
            scaled.appearance.icons.globeDiameterPx,
            0.01f,
        )

        // Out-of-range font scales clamp safely to 80%..120%.
        val clamped = KeyboardMetrics.compute(
            baseEnv.copy(
                settings = KeyboardSettings(
                    keyFontScale = 2.0f,
                    englishCandidateFontScale = 0.1f,
                    chineseCandidateFontScale = 3.0f,
                ),
            ),
            suggestionBarVisible = true,
        )
        assertEquals(baseline.fontSizePx * 1.20f, clamped.fontSizePx, 0.01f)
        assertEquals(baseline.suggestionFontSizePx * 0.80f, clamped.suggestionFontSizePx, 0.01f)
        assertEquals(
            baseline.chineseCandidateFontSizePx * 1.20f,
            clamped.chineseCandidateFontSizePx,
            0.01f,
        )
    }

    @Test
    fun keyboardSettingsSliderConversionsStayWithinRange() {
        assertEquals(0, KeyboardSettings.portraitBottomProgressToPt(0))
        assertEquals(24, KeyboardSettings.portraitBottomProgressToPt(12))
        assertEquals(96, KeyboardSettings.portraitBottomProgressToPt(48))
        assertEquals(96, KeyboardSettings.portraitBottomProgressToPt(99))
        assertEquals(0, KeyboardSettings.portraitBottomPtToProgress(-5f))
        assertEquals(40, KeyboardSettings.portraitBottomPtToProgress(80f))
        assertEquals(48, KeyboardSettings.portraitBottomPtToProgress(120f))

        assertEquals(0, KeyboardSettings.landscapeBottomProgressToPt(0))
        assertEquals(14, KeyboardSettings.landscapeBottomProgressToPt(7))
        assertEquals(44, KeyboardSettings.landscapeBottomProgressToPt(22))
        assertEquals(44, KeyboardSettings.landscapeBottomProgressToPt(99))
        assertEquals(0, KeyboardSettings.landscapeBottomPtToProgress(-5f))
        assertEquals(7, KeyboardSettings.landscapeBottomPtToProgress(14f))
        assertEquals(22, KeyboardSettings.landscapeBottomPtToProgress(80f))

        assertEquals(80, KeyboardSettings.fontProgressToPercent(0))
        assertEquals(100, KeyboardSettings.fontProgressToPercent(4))
        assertEquals(120, KeyboardSettings.fontProgressToPercent(8))
        assertEquals(120, KeyboardSettings.fontProgressToPercent(99))
        assertEquals(0, KeyboardSettings.fontScaleToProgress(0.50f))
        assertEquals(4, KeyboardSettings.fontScaleToProgress(1.00f))
        assertEquals(8, KeyboardSettings.fontScaleToProgress(1.50f))

        val heightSpec = KeyboardSettings.PORTRAIT_KEY_HEIGHT_SCALE_SPEC
        assertEquals(5, heightSpec.progressMax)
        assertEquals(90, heightSpec.progressToPercent(0))
        assertEquals(100, heightSpec.progressToPercent(2))
        assertEquals(115, heightSpec.progressToPercent(5))
        assertEquals(115, heightSpec.progressToPercent(99))
        assertEquals(0, heightSpec.scaleToProgress(0.50f))
        assertEquals(2, heightSpec.scaleToProgress(1.00f))
        assertEquals(4, heightSpec.scaleToProgress(1.10f))
        assertEquals(5, heightSpec.scaleToProgress(1.50f))
    }

    @Test
    fun keyboardSettingsSupportsIndependentMultiSelectChineseLayouts() {
        val defaultSettings = KeyboardSettings.Default
        assertEquals(true, defaultSettings.chineseEnabled)
        assertEquals(setOf(ChineseLayout.QWERTY), defaultSettings.chineseLayouts)
        assertEquals(
            listOf(
                com.copydeep.deepkey.core.model.KeyboardPackId.EN_QWERTY,
                com.copydeep.deepkey.core.model.KeyboardPackId.ZH_QWERTY,
            ),
            defaultSettings.enabledPackIds(),
        )

        val englishOnly = KeyboardSettings(chineseLayouts = emptySet())
        assertEquals(false, englishOnly.chineseEnabled)
        assertEquals(
            listOf(com.copydeep.deepkey.core.model.KeyboardPackId.EN_QWERTY),
            englishOnly.enabledPackIds(),
        )

        val t9Settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.T9))
        assertEquals(true, t9Settings.chineseEnabled)
        assertEquals(setOf(ChineseLayout.T9), t9Settings.chineseLayouts)
        assertEquals(
            com.copydeep.deepkey.core.model.KeyboardPackId.ZH_T9,
            ChineseLayout.T9.packId,
        )

        // Canonical order stays EN -> ZH_QWERTY -> ZH_T9 regardless of set insertion order.
        val allLayouts = KeyboardSettings(chineseLayouts = linkedSetOf(ChineseLayout.T9, ChineseLayout.QWERTY))
        assertEquals(true, allLayouts.chineseEnabled)
        assertEquals(
            listOf(
                com.copydeep.deepkey.core.model.KeyboardPackId.EN_QWERTY,
                com.copydeep.deepkey.core.model.KeyboardPackId.ZH_QWERTY,
                com.copydeep.deepkey.core.model.KeyboardPackId.ZH_T9,
            ),
            allLayouts.enabledPackIds(),
        )
    }

    @Test
    fun keyboardSettingsSanitizesNonFiniteFloatsWithoutCrashing() {
        val corrupted = KeyboardSettings(
            portraitKeyHeightScale = Float.NaN,
            portraitBottomAreaPt = Float.NaN,
            landscapeBottomAreaPt = Float.POSITIVE_INFINITY,
            keyFontScale = Float.POSITIVE_INFINITY,
            englishCandidateFontScale = Float.NEGATIVE_INFINITY,
            chineseCandidateFontScale = Float.NaN,
        ).sanitized()

        assertEquals(null, corrupted.portraitKeyHeightScale)
        assertEquals(null, corrupted.portraitBottomAreaPt)
        assertEquals(null, corrupted.landscapeBottomAreaPt)
        assertEquals(null, corrupted.keyFontScale)
        assertEquals(null, corrupted.englishCandidateFontScale)
        assertEquals(null, corrupted.chineseCandidateFontScale)

        assertEquals(1.0f, KeyboardSettings.clampPortraitKeyHeightScale(Float.NaN), 0.0001f)
        assertEquals(0f, KeyboardSettings.clampPortraitBottomPt(Float.NaN), 0.0001f)
        assertEquals(0f, KeyboardSettings.clampLandscapeBottomPt(Float.NaN), 0.0001f)
        assertEquals(1.0f, KeyboardSettings.clampFontScale(Float.NaN), 0.0001f)
        assertEquals(100, KeyboardSettings.fontScaleToPercent(Float.NaN))
    }

    @Test
    fun hasCustomizedAppearanceTreatsValuesEqualToDefaultsAsDefault() {
        assertEquals(false, KeyboardSettings.Default.hasCustomizedAppearance(isButtonNavigation = false))
        assertEquals(false, KeyboardSettings.Default.hasCustomizedAppearance(isButtonNavigation = true))

        // Explicitly storing default values still counts as default.
        val explicitDefaultsGesture = KeyboardSettings(
            portraitKeyHeightScale = 1.0f,
            portraitBottomAreaPt = 80f,
            landscapeBottomAreaPt = 14f,
            keyFontScale = 1.0f,
            englishCandidateFontScale = 1.0f,
            chineseCandidateFontScale = 1.0f,
        )
        assertEquals(false, explicitDefaultsGesture.hasCustomizedAppearance(isButtonNavigation = false))
        assertEquals(true, explicitDefaultsGesture.hasCustomizedAppearance(isButtonNavigation = true))

        val explicitDefaultsButton = KeyboardSettings(
            portraitKeyHeightScale = 1.0f,
            portraitBottomAreaPt = 12f,
            landscapeBottomAreaPt = 14f,
            keyFontScale = 1.0f,
        )
        assertEquals(false, explicitDefaultsButton.hasCustomizedAppearance(isButtonNavigation = true))
        assertEquals(true, explicitDefaultsButton.hasCustomizedAppearance(isButtonNavigation = false))

        assertEquals(
            true,
            KeyboardSettings(portraitKeyHeightScale = 1.10f).hasCustomizedAppearance(isButtonNavigation = false),
        )
        assertEquals(
            true,
            KeyboardSettings(landscapeBottomAreaPt = 20f).hasCustomizedAppearance(isButtonNavigation = false),
        )
        assertEquals(
            true,
            KeyboardSettings(keyFontScale = 1.05f).hasCustomizedAppearance(isButtonNavigation = false),
        )
    }

    @Test
    fun feedbackSettingsDefaultsAndAppearanceIsolation() {
        val defaults = KeyboardSettings.Default
        assertEquals(false, defaults.keySoundEnabled)
        assertEquals(true, defaults.hapticFeedbackEnabled)
        assertEquals(false, defaults.hasCustomizedFeedback())
        assertEquals(FeedbackSettings.Default, defaults.feedbackSettings)

        val soundOn = defaults.copy(keySoundEnabled = true)
        assertEquals(true, soundOn.hasCustomizedFeedback())
        assertEquals(true, defaults.hasSameAppearance(soundOn))
        assertEquals(false, soundOn.hasCustomizedAppearance(isButtonNavigation = false))

        val hapticOff = defaults.copy(hapticFeedbackEnabled = false)
        assertEquals(true, hapticOff.hasCustomizedFeedback())
        assertEquals(true, defaults.hasSameAppearance(hapticOff))
        assertEquals(false, hapticOff.hasCustomizedAppearance(isButtonNavigation = true))

        val fontChanged = defaults.copy(keyFontScale = 1.10f)
        assertEquals(false, defaults.hasSameAppearance(fontChanged))

        val keyHeightChanged = defaults.copy(portraitKeyHeightScale = 1.10f)
        assertEquals(false, defaults.hasSameAppearance(keyHeightChanged))
    }

    @Test
    fun syntheticEnvironmentCarriesTheNavigationBarInsetAndClampsNegatives() {
        val inset = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            navigationBarBottomInsetPx = 96,
        )
        assertEquals(96, inset.navigationBarBottomInsetPx)
        val negative = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            navigationBarBottomInsetPx = -8,
        )
        assertEquals(0, negative.navigationBarBottomInsetPx)
    }
}
