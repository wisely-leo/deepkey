package com.copydeep.deepkey.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageMenuGeometryTest {

    private val density = 3.5f
    private val keyCenterX = 300f
    private val keyTop = 2438f

    @Test
    fun menuSitsAboveTheKeyAndCentersOnIt() {
        val placement = LanguageMenuGeometry.compute(
            keyCenterX = keyCenterX,
            keyTop = keyTop,
            contentLeftPx = 0f,
            contentWidthPx = 1272f,
            landscape = false,
        )
        assertEquals(140f * density, placement.width, 0.1f)
        assertEquals(44f * density, placement.rowHeight, 0.1f)
        assertEquals(
            keyCenterX,
            placement.left + placement.width / 2f,
            0.6f,
        )
        assertTrue(placement.top + placement.totalHeight < keyTop)
    }

    @Test
    fun rowsMapToClipboardEmojiAndHide() {
        val placement = LanguageMenuGeometry.compute(
            keyCenterX = keyCenterX,
            keyTop = keyTop,
            contentLeftPx = 0f,
            contentWidthPx = 1272f,
            landscape = false,
        )
        assertEquals(3, placement.rowCount)
        assertEquals(0, placement.indexAt(placement.top + 1f))
        assertEquals(
            1,
            placement.indexAt(placement.top + placement.rowHeight + 1f),
        )
        assertEquals(
            2,
            placement.indexAt(placement.top + placement.rowHeight * 2f + 1f),
        )
        assertEquals(-1, placement.indexAt(placement.top - 1f))
        assertEquals(
            -1,
            placement.indexAt(placement.top + placement.totalHeight + 1f),
        )
    }

    @Test
    fun landscapeBarOffExtendsAboveWindowTopInsteadOfOverlappingGlobeKey() {
        val landscapeBarOff = KeyboardMetrics.compute(
            widthPx = 2800,
            density = density,
            suggestionBarVisible = false,
            landscape = true,
        )
        val bottomRowTop = landscapeBarOff.keyAreaTopPx + 3f * landscapeBarOff.rowPitchPx
        val placement = LanguageMenuGeometry.compute(
            keyCenterX = landscapeBarOff.contentLeftPx + 200f,
            keyTop = bottomRowTop,
            contentLeftPx = landscapeBarOff.contentLeftPx,
            contentWidthPx = landscapeBarOff.contentWidthPx,
            menu = landscapeBarOff.appearance.languageMenu,
        )
        assertTrue("three-row landscape bar-off menu should extend above y=0", placement.top < 0f)
        assertTrue(
            "menu must stay above the globe key without overlapping it",
            placement.top + placement.totalHeight < bottomRowTop,
        )
    }

    @Test
    fun landscapeMenuIsNarrowerAndShorter() {
        val portraitMetrics = KeyboardMetrics.compute(1272, density, suggestionBarVisible = true, landscape = false)
        val landscapeMetrics = KeyboardMetrics.compute(2800, density, suggestionBarVisible = true, landscape = true)
        val portrait = LanguageMenuGeometry.compute(
            keyCenterX = keyCenterX,
            keyTop = keyTop,
            contentLeftPx = portraitMetrics.contentLeftPx,
            contentWidthPx = portraitMetrics.contentWidthPx,
            menu = portraitMetrics.appearance.languageMenu,
        )
        val landscape = LanguageMenuGeometry.compute(
            keyCenterX = landscapeMetrics.contentLeftPx + 200f,
            keyTop = 500f,
            contentLeftPx = landscapeMetrics.contentLeftPx,
            contentWidthPx = landscapeMetrics.contentWidthPx,
            menu = landscapeMetrics.appearance.languageMenu,
        )
        assertTrue(landscape.width < portrait.width)
        assertTrue(landscape.rowHeight < portrait.rowHeight)
    }

    @Test
    fun languageMenuScalesProportionallyAcrossDpis() {
        val pixel420 = KeyboardMetrics.compute(1080, 2.625f, suggestionBarVisible = true, landscape = false)
        val onePlus560 = KeyboardMetrics.compute(1272, 3.5f, suggestionBarVisible = true, landscape = false)
        assertEquals(
            pixel420.appearance.languageMenu.widthPx / pixel420.contentWidthPx,
            onePlus560.appearance.languageMenu.widthPx / onePlus560.contentWidthPx,
            0.001f,
        )
    }
}
