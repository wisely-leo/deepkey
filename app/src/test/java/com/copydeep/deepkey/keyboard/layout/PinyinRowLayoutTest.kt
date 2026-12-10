package com.copydeep.deepkey.keyboard.layout

import org.junit.Assert.assertEquals
import org.junit.Test

class PinyinRowLayoutTest {

    private fun layout(
        labels: List<String>,
        width: Float,
        cellPadding: Float = 10f,
        gap: Float = 4f,
    ): PinyinRowLayout = PinyinRowLayout(
        labels = labels,
        contentLeftPx = 0f,
        viewportWidthPx = width,
        cellPaddingPx = cellPadding,
        gapPx = gap,
        measurer = TextMeasurer { it.length * 10f },
    )

    @Test
    fun tapsMapToTheReadingTheyLandOn() {
        val row = layout(listOf("san", "ran", "sao", "pan"), width = 400f)
        // Every chip is measure(3 chars) + 2 * 10pt = 50pt wide with 4pt gaps.
        assertEquals(4, row.count)
        assertEquals(4, row.visibleCount)
        assertEquals(50f, row.cellWidth(0), 0.01f)
        assertEquals(0f, row.cellLeft(0), 0.01f)
        assertEquals(54f, row.cellLeft(1), 0.01f)
        assertEquals(0, row.indexAt(0f))
        assertEquals(0, row.indexAt(49f))
        assertEquals(1, row.indexAt(54f))
        assertEquals(2, row.indexAt(110f))
        // The gap between two chips commits nothing.
        assertEquals(-1, row.indexAt(52f))
        assertEquals(-1, row.indexAt(-4f))
        assertEquals(-1, row.indexAt(420f))
    }

    @Test
    fun readingsThatDoNotFitStopAtTheEdgeAndStayReachableByCycling() {
        val row = layout(listOf("san", "ran", "sao", "pan"), width = 60f)
        // chipless beyond the edge: the second chip starts at 54pt, the third
        // at 108pt, so only two are drawn.
        assertEquals(4, row.count)
        assertEquals(2, row.visibleCount)
        assertEquals(1, row.indexAt(54f))
        assertEquals(-1, row.indexAt(120f))
    }

    @Test
    fun scrollingMovesTheHitTargetsWithTheChips() {
        val row = layout(listOf("san", "ran", "sao", "pan"), width = 60f)
        // 4 chips of 50pt with 4pt gaps: 212pt of content in a 60pt window.
        assertEquals(212f, row.contentWidthPx, 0.01f)
        assertEquals(152f, row.maxScrollPx, 0.01f)
        assertEquals(0, row.indexAt(4f, scrollPx = 0f))
        assertEquals(1, row.indexAt(4f, scrollPx = 54f))
        assertEquals(2, row.indexAt(4f, scrollPx = 108f))
        // Fully scrolled, the same touch lands on the third chip.
        assertEquals(2, row.indexAt(4f, scrollPx = 152f))
        // The gap between two chips still commits nothing.
        assertEquals(-1, row.indexAt(9f, scrollPx = 152f))
    }

    @Test
    fun aRowThatFitsNeverScrolls() {
        val row = layout(listOf("san", "ran"), width = 400f)
        assertEquals(0f, row.maxScrollPx, 0.01f)
        // Asking for a chip that is already visible does not move the row.
        assertEquals(0f, row.scrollToShow(1, 0f), 0.01f)
    }

    @Test
    fun showingASelectedChipScrollsJustFarEnough() {
        val row = layout(listOf("san", "ran", "sao", "pan"), width = 60f)
        // The third chip starts at 108pt and ends at 158pt: 98pt puts it flush.
        assertEquals(98f, row.scrollToShow(2, 0f), 0.01f)
        // Scrolling back to the first chip clamps at the left edge.
        assertEquals(0f, row.scrollToShow(0, 120f), 0.01f)
        // The last chip cannot pull past the content end.
        val last = row.scrollToShow(3, 0f)
        assertEquals(152f, last, 0.01f)
        assertEquals(152f, row.scrollToShow(3, 999f), 0.01f)
    }

    @Test
    fun emptyRowAcceptsNoTouches() {
        val row = layout(emptyList(), width = 400f)
        assertEquals(0, row.count)
        assertEquals(0, row.visibleCount)
        assertEquals(-1, row.indexAt(10f))
    }
}