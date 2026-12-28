package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.AdaptivePolicy
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T9MetricsTest {

    @Test
    fun portraitGeometryPreservesIos378PtProportionsOnTargetPhone() {
        // Target phone PLQ110: 1272 x 2800 @ 560 dpi (density 3.5).
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayWidthPx = 1272,
            displayHeightPx = 2800,
        )
        val m = T9Metrics.computePortrait(env, suggestionBarVisible = true)
        val expectedScale = 1272f / T9Metrics.REFERENCE_WIDTH_PT

        assertEquals(expectedScale, m.scaleX, 0.001f)
        assertEquals(expectedScale, m.scaleY, 0.001f)
        assertEquals(32f * expectedScale, m.pinyinBarHeightPx, 0.01f)
        assertEquals(51f * expectedScale, m.candidateBarHeightPx, 0.01f)
        assertEquals(217f * expectedScale, m.keyAreaHeightPx, 0.01f)
        assertEquals(78f * expectedScale, m.bottomAreaHeightPx, 0.01f)
        assertEquals(378f * expectedScale, m.totalHeightPx.toFloat(), 1.0f)
        assertEquals(m.pinyinBarHeightPx, m.candidateBarTopPx, 0.001f)
        assertEquals(m.pinyinBarHeightPx + m.candidateBarHeightPx, m.keyAreaTopPx, 0.001f)
        assertEquals(m.keyAreaHeightPx / T9Metrics.EXPANDED_PANEL_ROWS, m.expandedPanelRowHeightPx, 0.01f)

        // Portrait T9 function/space labels match QWERTY specialFontSizePx (16.0pt on iOS 18).
        val qwerty = KeyboardMetrics.compute(env, suggestionBarVisible = true)
        assertEquals(qwerty.specialFontSizePx, m.functionFontSizePx, 0.01f)
    }

    @Test
    fun shortScreenCapsPortraitHeightRatioCleanly() {
        // Compact 16:9 screen: 1080 x 1920 @ 3.0.
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 1080,
            density = 3.0f,
            displayWidthPx = 1080,
            displayHeightPx = 1920,
        )
        val m = T9Metrics.computePortrait(env, suggestionBarVisible = true)
        assertTrue(
            "total height ${m.totalHeightPx} should stay within 42% cap",
            m.totalHeightPx <= (1920f * T9Metrics.MAX_PORTRAIT_T9_HEIGHT_RATIO + 2f),
        )
        assertTrue(m.scaleY < m.scaleX)
    }

    @Test
    fun buttonNavigationAndCustomOverridesApplyUniformly() {
        val buttonEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayWidthPx = 1272,
            displayHeightPx = 2800,
            isButtonNavigation = true,
        )
        val buttonMetrics = T9Metrics.computePortrait(buttonEnv, suggestionBarVisible = true)
        assertEquals(
            AdaptivePolicy.BUTTON_NAV_PORTRAIT_BOTTOM_AREA_PT * buttonMetrics.scaleY,
            buttonMetrics.bottomAreaHeightPx,
            0.01f,
        )

        val customEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayWidthPx = 1272,
            displayHeightPx = 2800,
            settings = KeyboardSettings(
                portraitBottomAreaPt = 40f,
                keyFontScale = 1.15f,
                chineseCandidateFontScale = 0.90f,
            ),
        )
        val defaultMetrics = T9Metrics.computePortrait(
            KeyboardEnvironment.synthetic(1272, 3.5f, 1272, 2800),
            suggestionBarVisible = true,
        )
        val customMetrics = T9Metrics.computePortrait(customEnv, suggestionBarVisible = true)
        assertEquals(40f * customMetrics.scaleY, customMetrics.bottomAreaHeightPx, 0.01f)
        assertEquals(defaultMetrics.letterFontSizePx * 1.15f, customMetrics.letterFontSizePx, 0.01f)
        assertEquals(defaultMetrics.pinyinBarFontSizePx * 0.90f, customMetrics.pinyinBarFontSizePx, 0.01f)
    }

    @Test
    fun barOffCollapsesPinyinAndCandidateBarsToTopPadding() {
        val env = KeyboardEnvironment.synthetic(1272, 3.5f, 1272, 2800)
        val m = T9Metrics.computePortrait(env, suggestionBarVisible = false)
        assertEquals(0f, m.pinyinBarHeightPx, 0.001f)
        assertEquals(0f, m.candidateBarHeightPx, 0.001f)
        assertEquals(T9Metrics.TOP_PADDING_PT * m.scaleY, m.keyAreaTopPx, 0.01f)
        assertNull(m.landscapePanel)
    }

    @Test
    fun landscapeGeometryReusesBarOffVerticalFrameAndSplits715PtContentBlock() {
        // Target phone PLQ110 in landscape: 2800 x 1272 @ 560 dpi (density 3.5).
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val landscapeMetrics = KeyboardMetrics.compute(env, suggestionBarVisible = false)
        val t9 = T9Metrics.computeLandscape(env, landscapeMetrics)

        assertTrue(t9.isLandscape)
        assertEquals(0f, t9.pinyinBarHeightPx, 0.001f)
        assertEquals(0f, t9.candidateBarHeightPx, 0.001f)
        assertEquals(landscapeMetrics.totalHeightPx, t9.totalHeightPx)
        assertEquals(landscapeMetrics.contentLeftPx, t9.contentLeftPx, 0.01f)
        assertEquals(landscapeMetrics.contentWidthPx, t9.contentWidthPx, 0.01f)
        assertEquals(landscapeMetrics.keyAreaTopPx, t9.keyAreaTopPx, 0.01f)
        assertEquals(landscapeMetrics.keyAreaHeightPx, t9.keyAreaHeightPx, 0.01f)
        assertEquals(landscapeMetrics.keyHeightPx, t9.keyHeightPx, 0.01f)
        assertEquals(landscapeMetrics.rowPitchPx, t9.rowPitchPx, 0.01f)
        // Landscape T9 function/space labels match QWERTY specialFontSizePx (15.5pt on iOS 18).
        assertEquals(landscapeMetrics.specialFontSizePx, t9.functionFontSizePx, 0.01f)

        val panel = t9.landscapePanel
        assertNotNull(panel)
        panel!!
        assertEquals(t9.keyAreaTopPx, panel.topPx, 0.01f)
        assertEquals(t9.keyAreaHeightPx, panel.heightPx, 0.01f)
        assertEquals(panel.heightPx / 4f, panel.rowHeightPx, 0.01f)
        assertEquals(T9Metrics.LANDSCAPE_PANEL_WIDTH_PT * t9.scaleX, panel.widthPx, 0.05f)
        assertEquals(T9Metrics.LANDSCAPE_PANEL_CAND_WIDTH_PT * t9.scaleX, panel.candidateWidthPx, 0.05f)
        assertTrue(panel.pinyinWidthPx > 0f)
        assertEquals(panel.rightPx, panel.pinyinLeftPx + panel.pinyinWidthPx, 0.05f)
        assertEquals(landscapeMetrics.chineseCandidateFontSizePx, panel.candidateFontSizePx, 0.01f)

        // Custom landscape bottom spacing and font scales propagate cleanly.
        val customEnv = env.copy(
            settings = KeyboardSettings(
                landscapeBottomAreaPt = 28f,
                keyFontScale = 1.15f,
                chineseCandidateFontScale = 0.90f,
            ),
        )
        val customBase = KeyboardMetrics.compute(customEnv, suggestionBarVisible = false)
        val customT9 = T9Metrics.computeLandscape(customEnv, customBase)
        assertEquals(28f * customBase.appearance.visualPtPx, customT9.bottomAreaHeightPx, 0.05f)
        assertEquals(t9.letterFontSizePx * 1.15f, customT9.letterFontSizePx, 0.05f)
        assertEquals(panel.pinyinFontSizePx * 0.90f, customT9.landscapePanel!!.pinyinFontSizePx, 0.05f)
    }

    @Test
    fun landscapeShortScreenRespectsFiftyPercentHeightCap() {
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 1920,
            density = 3.0f,
            displayWidthPx = 1920,
            displayHeightPx = 1080,
            landscape = true,
        )
        val base = KeyboardMetrics.compute(env, suggestionBarVisible = false)
        val t9 = T9Metrics.computeLandscape(env, base)
        assertTrue(t9.totalHeightPx <= (1080f * AdaptivePolicy.MAX_LANDSCAPE_KEYBOARD_HEIGHT_RATIO).toInt())
        assertNotNull(t9.landscapePanel)
    }

    @Test
    fun hitBoundsExpandByHalfGapClampToGridEdgesAndAbsorbLandscapePanelGap() {
        val portraitEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayWidthPx = 1272,
            displayHeightPx = 2800,
            landscape = false,
        )
        val portrait = T9Metrics.computePortrait(portraitEnv, suggestionBarVisible = true)
        val row0Col2 = T9Rect(
            left = portrait.xPx(T9Metrics.OUTER_MARGIN_PT + 2f * T9Metrics.COL_PITCH_PT),
            top = portrait.rowTopPx(0),
            right = portrait.xPx(T9Metrics.OUTER_MARGIN_PT + 2f * T9Metrics.COL_PITCH_PT) +
                portrait.widthPx(T9Metrics.COL_WIDTH_PT),
            bottom = portrait.rowBottomPx(0),
        )
        val hitRow0 = portrait.hitBoundsFor(row0Col2)
        val halfGapX = (portrait.colPitchPx - row0Col2.width) * 0.5f
        val halfGapY = (portrait.rowPitchPx - row0Col2.height) * 0.5f
        assertEquals(row0Col2.left - halfGapX, hitRow0.left, 0.01f)
        assertEquals(row0Col2.right + halfGapX, hitRow0.right, 0.01f)
        // Row 0 top clamps strictly to keyAreaTopPx (never reaches into candidate bar).
        assertEquals(portrait.keyAreaTopPx, hitRow0.top, 0.01f)
        assertEquals(row0Col2.bottom + halfGapY, hitRow0.bottom, 0.01f)

        // Landscape T9 col 1 sits directly right of landscapePanel: hitBounds.left extends to panel.rightPx.
        val landscapeEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val base = KeyboardMetrics.compute(landscapeEnv, suggestionBarVisible = false)
        val landscape = T9Metrics.computeLandscape(landscapeEnv, base)
        val panel = landscape.landscapePanel!!
        val col1Row1 = T9Rect(
            left = landscape.xPx(T9Metrics.LANDSCAPE_RIGHT_GRID_X_PT),
            top = landscape.rowTopPx(1),
            right = landscape.xPx(T9Metrics.LANDSCAPE_RIGHT_GRID_X_PT) +
                landscape.widthPx(T9Metrics.LANDSCAPE_COL_WIDTH_PT),
            bottom = landscape.rowBottomPx(1),
        )
        val hitCol1 = landscape.hitBoundsFor(col1Row1)
        assertEquals(panel.rightPx, hitCol1.left, 0.01f)
        assertTrue(hitCol1.top < col1Row1.top)
        assertTrue(hitCol1.bottom > col1Row1.bottom)
    }

    @Test
    fun narrowPortraitWindowKeepsT9SymbolBlockInsideT9KeyAreaAndDpiImmune() {
        val narrowEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 600,
            density = 3.0f,
            displayWidthPx = 1080,
            displayHeightPx = 2400,
            landscape = false,
        )
        val qwerty = KeyboardMetrics.compute(narrowEnv, suggestionBarVisible = true)
        val t9 = T9Metrics.computePortrait(narrowEnv, suggestionBarVisible = true)
        assertEquals(t9.scaleX, t9.scaleY, 0.0001f)
        assertTrue(
            "QWERTY symbol block (${qwerty.keyAreaHeightPx}) must fit inside T9 key area (${t9.keyAreaHeightPx})",
            qwerty.keyAreaHeightPx <= t9.keyAreaHeightPx,
        )

        // Changing Display Size density on 1080x2400 keeps T9 key height identical in px.
        val t9At30 = T9Metrics.computePortrait(
            KeyboardEnvironment.synthetic(1080, 3.0f, 1080, 2400),
            suggestionBarVisible = true,
        )
        val t9At40 = T9Metrics.computePortrait(
            KeyboardEnvironment.synthetic(1080, 4.0f, 1080, 2400),
            suggestionBarVisible = true,
        )
        assertEquals(t9At30.keyHeightPx, t9At40.keyHeightPx, 0.01f)
        assertEquals(t9At30.totalHeightPx, t9At40.totalHeightPx)
    }

    @Test
    fun portraitKeyHeightScaleAdjustsOnlyT9GridAndPreservesSymbolBlockContainment() {
        val baseEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 1200,
            density = 3.0f,
            displayWidthPx = 1200,
            displayHeightPx = 2670,
            landscape = false,
        )
        val base = T9Metrics.computePortrait(baseEnv, suggestionBarVisible = true)
        for (scale in listOf(0.90f, 1.10f, 1.15f)) {
            val env = baseEnv.copy(settings = KeyboardSettings(portraitKeyHeightScale = scale))
            val t9 = T9Metrics.computePortrait(env, suggestionBarVisible = true)
            val qwerty = KeyboardMetrics.compute(env, suggestionBarVisible = true)

            assertEquals(base.keyHeightPx * scale, t9.keyHeightPx, 0.01f)
            assertEquals(base.rowPitchPx * scale, t9.rowPitchPx, 0.01f)
            assertEquals(base.keyAreaHeightPx * scale, t9.keyAreaHeightPx, 0.01f)
            assertEquals(base.expandedPanelRowHeightPx * scale, t9.expandedPanelRowHeightPx, 0.01f)
            assertEquals(base.scaleY * scale, t9.scaleY, 0.0001f)

            // Pinyin bar, candidate bar, bottom area, visualPtPx, and all T9 fonts remain fixed.
            assertEquals(base.visualPtPx, t9.visualPtPx, 0.0001f)
            assertEquals(base.pinyinBarHeightPx, t9.pinyinBarHeightPx, 0.01f)
            assertEquals(base.candidateBarHeightPx, t9.candidateBarHeightPx, 0.01f)
            assertEquals(base.keyAreaTopPx, t9.keyAreaTopPx, 0.01f)
            assertEquals(base.bottomAreaHeightPx, t9.bottomAreaHeightPx, 0.01f)
            assertEquals(base.pinyinBarFontSizePx, t9.pinyinBarFontSizePx, 0.01f)
            assertEquals(base.letterFontSizePx, t9.letterFontSizePx, 0.01f)
            assertEquals(base.digitFontSizePx, t9.digitFontSizePx, 0.01f)
            assertEquals(base.functionFontSizePx, t9.functionFontSizePx, 0.01f)

            // QWERTY symbol block embedded inside T9 symbol pages always fits within T9 key area.
            assertTrue(qwerty.keyAreaHeightPx <= t9.keyAreaHeightPx)
        }

        // Narrow split-screen and compact 16:9 keep containment and safe height.
        val narrow16x9 = KeyboardEnvironment.synthetic(
            windowWidthPx = 600,
            density = 3.0f,
            displayWidthPx = 1080,
            displayHeightPx = 1920,
            landscape = false,
            settings = KeyboardSettings(portraitKeyHeightScale = 1.15f),
        )
        assertTrue(
            KeyboardMetrics.compute(narrow16x9, suggestionBarVisible = true).keyAreaHeightPx <=
                T9Metrics.computePortrait(narrow16x9, suggestionBarVisible = true).keyAreaHeightPx,
        )

        // Landscape T9 ignores portraitKeyHeightScale.
        val landscapeEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
        )
        val landscapeBase = T9Metrics.computeLandscape(
            landscapeEnv,
            KeyboardMetrics.compute(landscapeEnv, suggestionBarVisible = false),
        )
        val landscapeScaledEnv = landscapeEnv.copy(
            settings = KeyboardSettings(portraitKeyHeightScale = 1.15f),
        )
        val landscapeScaled = T9Metrics.computeLandscape(
            landscapeScaledEnv,
            KeyboardMetrics.compute(landscapeScaledEnv, suggestionBarVisible = false),
        )
        assertEquals(landscapeBase, landscapeScaled)
    }

    @Test
    fun navigationBarInsetIsAbsorbedByGestureBottomAndAppendedForButtonNavigation() {
        val gestureBase = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayHeightPx = 2800,
        )
        val base = T9Metrics.computePortrait(gestureBase)
        val absorbed = T9Metrics.computePortrait(gestureBase.copy(navigationBarBottomInsetPx = 154))
        assertEquals(0, absorbed.bottomExtensionPx)
        assertEquals(base.totalHeightPx, absorbed.totalHeightPx)
        assertEquals(base.bottomAreaHeightPx, absorbed.bottomAreaHeightPx, 0.01f)
        assertEquals(base.keyAreaTopPx, absorbed.keyAreaTopPx, 0.001f)
        assertEquals(base.keyHeightPx, absorbed.keyHeightPx, 0.001f)

        val shrunkGesture = T9Metrics.computePortrait(
            gestureBase.copy(
                navigationBarBottomInsetPx = 154,
                settings = KeyboardSettings(portraitBottomAreaPt = 10f),
            ),
        )
        assertEquals(0, shrunkGesture.bottomExtensionPx)
        assertEquals(154f, shrunkGesture.bottomAreaHeightPx, 0.01f)

        val buttonBase = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayHeightPx = 2800,
            isButtonNavigation = true,
        )
        val buttonBaseMetrics = T9Metrics.computePortrait(buttonBase)
        val buttonMetrics = T9Metrics.computePortrait(buttonBase.copy(navigationBarBottomInsetPx = 154))
        assertEquals(154, buttonMetrics.bottomExtensionPx)
        assertEquals(buttonBaseMetrics.totalHeightPx + 154, buttonMetrics.totalHeightPx)
        assertEquals(buttonBaseMetrics.bottomAreaHeightPx, buttonMetrics.bottomAreaHeightPx, 0.01f)
        assertEquals(buttonBaseMetrics.keyAreaTopPx, buttonMetrics.keyAreaTopPx, 0.001f)
        assertEquals(buttonBaseMetrics.keyHeightPx, buttonMetrics.keyHeightPx, 0.001f)

        val landscapeEnv = KeyboardEnvironment.synthetic(
            windowWidthPx = 2800,
            density = 3.5f,
            displayWidthPx = 2800,
            displayHeightPx = 1272,
            landscape = true,
            isButtonNavigation = true,
            navigationBarBottomInsetPx = 200,
        )
        val landscapeT9 = T9Metrics.computeLandscape(
            landscapeEnv,
            KeyboardMetrics.compute(landscapeEnv, suggestionBarVisible = false),
        )
        assertEquals(200, landscapeT9.bottomExtensionPx)
        assertEquals(
            (landscapeT9.totalHeightPx - 200).toFloat(),
            (landscapeT9.bottomAreaTopPx.toInt() + landscapeT9.bottomAreaHeightPx.toInt()).toFloat(),
            2f,
        )
    }
}
