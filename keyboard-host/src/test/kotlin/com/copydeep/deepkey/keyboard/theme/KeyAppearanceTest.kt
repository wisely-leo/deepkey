package com.copydeep.deepkey.keyboard.theme

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyAppearanceTest {

    @Test
    fun portraitVisualPtMatchesScaleYAndPreservesIosRatios() {
        val metrics = KeyboardMetrics.compute(1272, 3.5f, suggestionBarVisible = true)
        val appearance = metrics.appearance
        val pt = appearance.visualPtPx

        assertEquals(1272f / 440f, pt, 0.001f)
        assertEquals(6.33f * pt, appearance.cap.cornerExtentPx, 0.01f)
        assertEquals(1.0f * pt, appearance.cap.shadowOffsetPx, 0.01f)
        assertEquals(62.0f * pt, appearance.callout.aboveKeyPx, 0.01f)
        assertEquals(13.0f * pt, appearance.callout.overhangPx, 0.01f)
        assertTrue(appearance.callout.flatEdge)
        // Callout total height (aboveKey + keyHeight) stays 107pt.
        assertEquals(107.0f * pt, appearance.callout.aboveKeyPx + metrics.keyHeightPx, 0.05f)
        // Wide keys expand by the exact same 26pt total overhang as regular keys.
        assertEquals(110f + 26.0f * pt, appearance.callout.bubbleWidthFor(110f), 0.01f)
        assertEquals(160f + 26.0f * pt, appearance.callout.bubbleWidthFor(160f), 0.01f)
        // Portrait accent bar matches tap callout above-key height (56 + 6 = 62pt).
        assertEquals(56.0f * pt, appearance.accentBar.bodyHeightPx, 0.01f)
        assertEquals(6.0f * pt, appearance.accentBar.taperHeightPx, 0.01f)
        assertEquals(appearance.callout.aboveKeyPx, appearance.accentBar.aboveKeyPx, 0.01f)
        assertEquals(13.0f * pt, appearance.accentBar.overhangPx, 0.01f)
        assertEquals(42.0f * pt, appearance.accentBar.highlightHeightPx, 0.01f)
        assertEquals(24.0f * pt, appearance.accentBar.compactPillWidthPx, 0.01f)
        assertEquals(30.0f * pt, appearance.accentBar.compactCellPitchPx, 0.01f)
        assertEquals(5.80f * pt, appearance.candidateHighlight.cornerExtentPx, 0.01f)
        assertEquals(0.40f, appearance.candidateHighlight.cornerControl, 0.001f)
        assertEquals(6.0f * pt, metrics.strip.quickTypeHighlightTopInsetPx, 0.01f)
        assertEquals(8.0f * pt, metrics.strip.quickTypeHighlightBottomInsetPx, 0.01f)
    }

    @Test
    fun landscapeVisualPtAlignsOneToOneWithReferenceOnTargetDevice() {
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
        val appearance = metrics.appearance
        val expectedPt = (1272f * 1.686f) / 715f

        assertEquals(expectedPt, appearance.visualPtPx, 0.001f)
        assertEquals(6.33f * expectedPt, appearance.cap.cornerExtentPx, 0.01f)
        assertEquals(1.0f * expectedPt, appearance.cap.shadowOffsetPx, 0.01f)
        assertEquals(75.0f * expectedPt, appearance.callout.aboveKeyPx, 0.01f)
        assertEquals(13.0f * expectedPt, appearance.callout.overhangPx, 0.01f)
        assertTrue(appearance.callout.flatEdge)
        assertTrue(appearance.callout.constrainToContent)
        assertEquals(44.0f * expectedPt, appearance.callout.fontSizePx, 0.01f)
        // Ambient shadow padding exceeds ambient radius + downward offset.
        assertTrue(
            appearance.elevation.shadowPaddingPx >
                appearance.elevation.ambientShadowRadiusPx + appearance.elevation.ambientShadowDyPx,
        )
        // Landscape accent bar: 52 + 14 = 66pt above key, compact 38.7 / 44.0pt.
        assertEquals(52.0f * expectedPt, appearance.accentBar.bodyHeightPx, 0.01f)
        assertEquals(14.0f * expectedPt, appearance.accentBar.taperHeightPx, 0.01f)
        assertEquals(66.0f * expectedPt, appearance.accentBar.aboveKeyPx, 0.01f)
        assertEquals(38.7f * expectedPt, appearance.accentBar.compactPillWidthPx, 0.01f)
        assertEquals(44.0f * expectedPt, appearance.accentBar.compactCellPitchPx, 0.01f)
        // Globe menu uses concentric squircle corners resolved from visualPtPx.
        assertEquals(10.67f * expectedPt, appearance.languageMenu.cardCornerExtentPx, 0.01f)
        assertEquals(6.33f * expectedPt, appearance.languageMenu.selectionCornerExtentPx, 0.01f)
        // Landscape QuickType highlight uses symmetric 6pt insets inside the 44pt bar.
        assertEquals(
            metrics.suggestionBarHeightPx * (6f / 44f),
            metrics.strip.quickTypeHighlightTopInsetPx,
            0.01f,
        )
        assertEquals(
            metrics.strip.quickTypeHighlightTopInsetPx,
            metrics.strip.quickTypeHighlightBottomInsetPx,
            0.01f,
        )
    }

    @Test
    fun keyFontScaleScalesCalloutAndAccentGlyphsWithoutChangingGeometry() {
        val env = KeyboardEnvironment.synthetic(
            windowWidthPx = 1272,
            density = 3.5f,
            displayWidthPx = 1272,
            displayHeightPx = 2800,
            landscape = false,
        )
        val normal = KeyboardMetrics.compute(env)
        val bigger = KeyboardMetrics.compute(
            env.copy(settings = KeyboardSettings(keyFontScale = 1.20f)),
        )

        assertEquals(normal.appearance.callout.fontSizePx * 1.20f, bigger.appearance.callout.fontSizePx, 0.01f)
        assertEquals(normal.appearance.accentBar.fontSizePx * 1.20f, bigger.appearance.accentBar.fontSizePx, 0.01f)
        assertEquals(
            normal.appearance.languageMenu.fontSizePx * 1.20f,
            bigger.appearance.languageMenu.fontSizePx,
            0.01f,
        )
        assertEquals(
            normal.appearance.clipboardMenu.fontSizePx * 1.20f,
            bigger.appearance.clipboardMenu.fontSizePx,
            0.01f,
        )
        assertEquals(normal.appearance.clipboardMenu.itemWidthPx, bigger.appearance.clipboardMenu.itemWidthPx, 0.01f)
        assertEquals(normal.appearance.clipboardMenu.heightPx, bigger.appearance.clipboardMenu.heightPx, 0.01f)
        assertEquals(normal.appearance.accentBar.bodyHeightPx, bigger.appearance.accentBar.bodyHeightPx, 0.01f)
        assertEquals(normal.appearance.cap, bigger.appearance.cap)
        assertEquals(normal.appearance.icons, bigger.appearance.icons)
    }

    @Test
    fun uniformInkDrawXStripsWideCjkSideBearingsAndCentersSymmetrically() {
        // Simulate ",。?!" where full-width CJK `。` has a 51px advance with ink at [6, 20] (14px wide).
        val inkLefts = floatArrayOf(2f, 6f, 3f, 2f)
        val inkWidths = floatArrayOf(6f, 14f, 21f, 6f)
        val advances = floatArrayOf(12f, 51f, 26f, 12f)
        val gapPx = 11.2f
        val centerX = 200f
        val drawX = FloatArray(4)

        val totalWidth = KeyboardText.layoutUniformInkDrawX(
            count = 4,
            inkLefts = inkLefts,
            inkWidths = inkWidths,
            advances = advances,
            gapPx = gapPx,
            centerX = centerX,
            outDrawX = drawX,
        )

        assertEquals(6f + 14f + 21f + 6f + 3f * gapPx, totalWidth, 0.001f)
        // Reconstruct rendered ink bounds from Align.CENTER drawX: origin = drawX - adv / 2.
        val renderedLefts = FloatArray(4) { i -> drawX[i] - advances[i] * 0.5f + inkLefts[i] }
        val renderedRights = FloatArray(4) { i -> renderedLefts[i] + inkWidths[i] }

        // Group is optically centered at centerX.
        assertEquals(centerX, (renderedLefts[0] + renderedRights[3]) * 0.5f, 0.001f)
        // Every adjacent glyph pair has the exact same ink-to-ink gap despite `。`'s wide advance.
        for (i in 0 until 3) {
            assertEquals(gapPx, renderedLefts[i + 1] - renderedRights[i], 0.001f)
        }
    }
}
