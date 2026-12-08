package com.copydeep.deepkey.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupGeometryTest {

    // Portrait target: key content starts 4pt in from the screen edge.
    private val contentLeft = 11.56f
    private val contentRight = 1260.44f
    private val bubbleWidth = 184.1f

    @Test
    fun leftEdgeCalloutMovesInsideAndFlattensTheLeftSide() {
        val placement = PopupGeometry.placeCallout(
            keyCenterX = 66.2f,
            bubbleWidth = bubbleWidth,
            allowedLeft = contentLeft,
            allowedRight = contentRight,
            flattenEdges = true,
        )

        assertEquals(contentLeft, placement.left, 0.01f)
        assertTrue(placement.flatLeft)
        assertFalse(placement.flatRight)
    }

    @Test
    fun rightEdgeCalloutMovesInsideAndFlattensTheRightSide() {
        val placement = PopupGeometry.placeCallout(
            keyCenterX = 1203f,
            bubbleWidth = bubbleWidth,
            allowedLeft = contentLeft,
            allowedRight = contentRight,
            flattenEdges = true,
        )

        assertEquals(contentRight - bubbleWidth, placement.left, 0.01f)
        assertFalse(placement.flatLeft)
        assertTrue(placement.flatRight)
    }

    @Test
    fun innerCalloutStaysCenteredAndRounded() {
        val placement = PopupGeometry.placeCallout(
            keyCenterX = 636f,
            bubbleWidth = bubbleWidth,
            allowedLeft = contentLeft,
            allowedRight = contentRight,
            flattenEdges = true,
        )

        assertEquals(636f - bubbleWidth / 2f, placement.left, 0.01f)
        assertFalse(placement.flatLeft)
        assertFalse(placement.flatRight)
    }

    @Test
    fun landscapeEdgeAlsoFlattensAgainstContentEdge() {
        // iOS 18 flattens the outer side of edge callouts in landscape too.
        val placement = PopupGeometry.placeCallout(
            keyCenterX = 427.6f,
            bubbleWidth = 278f,
            allowedLeft = 327.6f,
            allowedRight = 2472.4f,
            flattenEdges = true,
        )

        assertEquals(327.6f, placement.left, 0.01f)
        assertTrue(placement.flatLeft)
        assertFalse(placement.flatRight)
    }

    @Test
    fun flattenEdgesFalsePreservesUnflattenedPlacement() {
        val placement = PopupGeometry.placeCallout(
            keyCenterX = 427.6f,
            bubbleWidth = 278f,
            allowedLeft = 327.6f,
            allowedRight = 2472.4f,
            flattenEdges = false,
        )

        assertEquals(327.6f, placement.left, 0.01f)
        assertFalse(placement.flatLeft)
        assertFalse(placement.flatRight)
    }

    @Test
    fun portraitNormalAccentBarUsesKeyWidthAnd13ptOverhang() {
        val metrics = KeyboardMetrics.compute(1272, 3.5f, suggestionBarVisible = true)
        val pt = metrics.appearance.visualPtPx
        // Letter 'c': keyW = 37.8pt, L=0, R=4 (N=5).
        val keyLeft = 158.4f * pt
        val keyRight = keyLeft + 37.8f * pt
        val g = PopupGeometry.computeAccentGeometry(
            keyLeft = keyLeft,
            keyRight = keyRight,
            keyHeight = metrics.keyHeightPx,
            hostWidth = 1272,
            count = 5,
            selected = 0,
            metrics = metrics,
        )

        assertEquals(37.8f * pt, g.pillWidth, 0.05f)
        assertEquals(43.8f * pt, g.cellPitch, 0.05f)
        assertEquals(keyLeft - 13.0f * pt, g.barLeft, 0.1f)
        assertEquals((keyLeft + keyRight) / 2f, g.firstCellCenterX, 0.05f)
        assertFalse(g.flatLeft)
        assertFalse(g.flatRight)
        // Anchor cell center in bar aligns with keyCenterInBar.
        assertEquals(g.keyCenterInBar, g.cellCenterInBar(0), 0.05f)
    }

    @Test
    fun portraitCompactAccentBarTriggersAt11ItemsAndKeeps13ptOuterOverhang() {
        val metrics = KeyboardMetrics.compute(1272, 3.5f, suggestionBarVisible = true)
        val pt = metrics.appearance.visualPtPx
        // Letter 'a': L=0, R=11 (N=12).
        val keyLeft = 25.9f * pt
        val keyRight = keyLeft + 37.8f * pt
        val g = PopupGeometry.computeAccentGeometry(
            keyLeft = keyLeft,
            keyRight = keyRight,
            keyHeight = metrics.keyHeightPx,
            hostWidth = 1272,
            count = 12,
            selected = 0,
            metrics = metrics,
        )

        assertEquals(24.0f * pt, g.pillWidth, 0.05f)
        assertEquals(30.0f * pt, g.cellPitch, 0.05f)
        // Even in compact mode, barLeft stays keyLeft - 13pt so outer S-shoulder stays uniform.
        assertEquals(keyLeft - 13.0f * pt, g.barLeft, 0.1f)
        assertEquals(g.keyCenterInBar, g.cellCenterInBar(0), 0.05f)
        assertFalse(g.flatLeft)
        assertFalse(g.flatRight)
    }

    @Test
    fun portraitEdgeTenItemBarClampsFlushWithoutShiftingCells() {
        val metrics = KeyboardMetrics.compute(1272, 3.5f, suggestionBarVisible = true)
        val pt = metrics.appearance.visualPtPx
        // Letter 'e': col 2, L=2, R=7 (N=10).
        val keyLeft = (4.0f + 2 * 43.8f) * pt
        val keyRight = keyLeft + 37.8f * pt
        val keyCenter = (keyLeft + keyRight) / 2f
        val g = PopupGeometry.computeAccentGeometry(
            keyLeft = keyLeft,
            keyRight = keyRight,
            keyHeight = metrics.keyHeightPx,
            hostWidth = 1272,
            count = 10,
            selected = 2,
            metrics = metrics,
        )

        assertTrue(g.flatLeft)
        assertTrue(g.flatRight)
        assertEquals(0f, g.barLeft, 0.01f)
        assertEquals(1272f, g.barWidth, 0.01f)
        assertEquals(37.8f * pt, g.pillWidth, 0.05f)
        assertEquals(43.8f * pt, g.cellPitch, 0.05f)
        // Anchor cell (index 2) stays strictly centered over 'e'.
        assertEquals(keyCenter, g.barLeft + g.cellCenterInBar(2), 0.05f)
        // Hit-testing maps each cell center back to its exact index.
        for (i in 0 until 10) {
            val cellX = g.barLeft + g.cellCenterInBar(i)
            assertEquals(i, g.indexAt(cellX, 10))
        }
    }

    @Test
    fun landscapeCompactTriggersAt11ItemsDespiteAmpleHorizontalSpace() {
        val metrics = KeyboardMetrics.compute(2800, 3.5f, suggestionBarVisible = true, landscape = true)
        val pt = metrics.appearance.visualPtPx
        // Landscape 'o': L=10, R=0 (N=11), keyW ~ 67pt.
        val keyW = 67.0f * pt
        val keyLeft = 1800f
        val g = PopupGeometry.computeAccentGeometry(
            keyLeft = keyLeft,
            keyRight = keyLeft + keyW,
            keyHeight = metrics.keyHeightPx,
            hostWidth = 2800,
            count = 11,
            selected = 10,
            metrics = metrics,
        )

        assertEquals(38.7f * pt, g.pillWidth, 0.05f)
        assertEquals(44.0f * pt, g.cellPitch, 0.05f)
        assertFalse(g.flatLeft)
        assertFalse(g.flatRight)
        assertEquals(g.keyCenterInBar, g.cellCenterInBar(10), 0.05f)
    }

    @Test
    fun narrowWindowFallbackShrinksCellsToKeepAllCandidatesInsideWindow() {
        val metrics = KeyboardMetrics.compute(720, 2.0f, suggestionBarVisible = true)
        // Place a 12-item key near right edge in a cramped window so fallback engages.
        val g = PopupGeometry.computeAccentGeometry(
            keyLeft = 500f,
            keyRight = 560f,
            keyHeight = metrics.keyHeightPx,
            hostWidth = 720,
            count = 12,
            selected = 1,
            metrics = metrics,
        )

        assertTrue(g.barLeft >= 0f)
        assertTrue(g.barLeft + g.barWidth <= 720f + 0.01f)
        val lastRight = g.barLeft + g.cellCenterInBar(11) + g.pillWidth / 2f
        assertTrue("last pill should stay inside window: $lastRight", lastRight <= 720f + 0.01f)
    }
}
