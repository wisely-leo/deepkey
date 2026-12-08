package com.copydeep.deepkey.keyboard.layout

import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateLayoutTest {

    private val metrics = KeyboardMetrics.compute(
        KeyboardEnvironment.synthetic(windowWidthPx = 1272, density = 3.5f),
        suggestionBarVisible = true,
    )

    private val measurer = TextMeasurer { it.length * 10f }

    @Test
    fun quickTypeSplitsTheContentBlockIntoThreeCells() {
        val cellWidth = QuickTypeStripLayout.cellWidth(300f)
        assertEquals(100f, cellWidth, 0.001f)
        assertEquals(20f, QuickTypeStripLayout.cellLeft(0, 20f, cellWidth), 0.001f)
        assertEquals(220f, QuickTypeStripLayout.cellLeft(2, 20f, cellWidth), 0.001f)
        assertEquals(0, QuickTypeStripLayout.indexAt(20f, 20f, 300f))
        assertEquals(1, QuickTypeStripLayout.indexAt(150f, 20f, 300f))
        assertEquals(2, QuickTypeStripLayout.indexAt(319f, 20f, 300f))
        assertEquals(-1, QuickTypeStripLayout.indexAt(10f, 20f, 300f))
    }

    @Test
    fun chineseStripUsesMeasuredWidthsAndScrollsToTheEnd() {
        val labels = listOf("a", "bb", "ccc")
        val layout = ChineseStripLayout(
            labels = labels,
            strip = metrics.strip,
            contentLeftPx = 0f,
            viewportWidthPx = 100f,
            measurer = measurer,
        )

        val padding = metrics.strip.cellPaddingPx * 2f
        val gap = metrics.strip.gapPx
        val firstWidth = 10f + padding
        assertEquals(firstWidth, layout.cellWidth(0), 0.001f)
        assertEquals(
            metrics.strip.leftInsetPx * 2f + (10f + 20f + 30f) + 3f * padding + 2f * gap,
            layout.contentWidthPx,
            0.001f,
        )
        assertEquals(layout.contentWidthPx - 100f, layout.maxScrollPx, 0.001f)
        assertEquals(0, layout.indexAt(layout.cellLeft(0, 0f) + 1f, 0f))
        assertEquals(-1, layout.indexAt(layout.contentWidthPx + 10f, 0f))
    }

    @Test
    fun chineseStripScrollForCandidateMatchesCumulativeCellWidths() {
        val layout = ChineseStripLayout(
            labels = listOf("a", "b", "c"),
            strip = metrics.strip,
            contentLeftPx = 0f,
            viewportWidthPx = 50f,
            measurer = measurer,
        )
        val gap = metrics.strip.gapPx
        assertEquals(0f, layout.scrollForCandidate(0), 0.001f)
        assertEquals(
            layout.cellWidth(0) + gap,
            layout.scrollForCandidate(1),
            0.001f,
        )
        assertEquals(
            layout.cellWidth(0) + gap + layout.cellWidth(1) + gap,
            layout.scrollForCandidate(2),
            0.001f,
        )
    }

    @Test
    fun emptyChineseStripHasNoScrollableContent() {
        val layout = ChineseStripLayout(
            labels = emptyList(),
            strip = metrics.strip,
            contentLeftPx = 0f,
            viewportWidthPx = 100f,
            measurer = measurer,
        )
        assertEquals(0f, layout.contentWidthPx, 0.001f)
        assertEquals(0f, layout.maxScrollPx, 0.001f)
        assertEquals(-1, layout.indexAt(0f, 0f))
    }

    @Test
    fun panelGridPutsShortCandidatesInTheHeaderAndWrapsLongOnes() {
        val labels = List(20) { "候选${it % 3}" }
        val layout = ChinesePanelLayout(
            labels = labels,
            panel = metrics.panel,
            gridLeftPx = 10f,
            gridWidthPx = 400f,
            headerHeightPx = 50f,
            rowHeightPx = 40f,
            viewportHeightPx = 200f,
            measurer = measurer,
        )

        assertTrue(layout.cells.isNotEmpty())
        assertEquals(labels.size, layout.cells.size)
        assertTrue(layout.gridRows > 0)
        assertEquals(0, layout.cells.first().row)
        assertTrue(layout.gridContentHeightPx > 0f)
        assertTrue(layout.maxScrollPx >= 0f)
    }

    @Test
    fun panelHitTestFindsTheCellUnderThePoint() {
        val labels = List(12) { "c$it" }
        val layout = ChinesePanelLayout(
            labels = labels,
            panel = metrics.panel,
            gridLeftPx = 0f,
            gridWidthPx = 400f,
            headerHeightPx = 50f,
            rowHeightPx = 40f,
            viewportHeightPx = 200f,
            measurer = measurer,
        )

        val first = layout.cells.first()
        val bounds = layout.cellBounds(first, 0f)
        assertEquals(first.index, layout.indexAt(bounds.centerX, bounds.centerY, 0f))
        assertEquals(-1, layout.indexAt(-10f, bounds.centerY, 0f))
    }

    @Test
    fun emptyPanelHasNoCells() {
        val layout = ChinesePanelLayout(
            labels = emptyList(),
            panel = metrics.panel,
            gridLeftPx = 0f,
            gridWidthPx = 400f,
            headerHeightPx = 50f,
            rowHeightPx = 40f,
            viewportHeightPx = 200f,
            measurer = measurer,
        )
        assertTrue(layout.cells.isEmpty())
        assertEquals(0, layout.gridRows)
        assertEquals(0f, layout.maxScrollPx, 0.001f)
    }
}
