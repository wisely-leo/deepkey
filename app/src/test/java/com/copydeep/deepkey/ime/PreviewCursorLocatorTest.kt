package com.copydeep.deepkey.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewCursorLocatorTest {

    private fun box(index: Int, left: Float, top: Float, right: Float, bottom: Float) =
        PreviewCursorLocator.CharBox(index, left, top, right, bottom)

    @Test
    fun noReportedBoxesHaveNoLanding() {
        assertNull(PreviewCursorLocator.locate(emptyList(), 0f, 0f))
    }

    @Test
    fun snapsToNearestCharacterBoundaryOnOneLine() {
        val boxes = (0..2).map { box(it, it * 10f, 0f, it * 10f + 10f, 20f) }
        assertEquals(0, PreviewCursorLocator.locate(boxes, 2f, 10f))
        assertEquals(1, PreviewCursorLocator.locate(boxes, 8f, 10f))
        assertEquals(2, PreviewCursorLocator.locate(boxes, 18f, 10f))
        assertEquals(3, PreviewCursorLocator.locate(boxes, 29f, 10f))
        assertEquals(0, PreviewCursorLocator.locate(boxes, -50f, 10f))
        assertEquals(3, PreviewCursorLocator.locate(boxes, 90f, 10f))
    }

    @Test
    fun choosesTheLineClosestToTheDraggedPoint() {
        val firstLine = (0..2).map { box(it, it * 10f, 0f, it * 10f + 10f, 20f) }
        val secondLine = (3..5).map { box(it, (it - 3) * 10f, 40f, (it - 3) * 10f + 10f, 60f) }
        val boxes = firstLine + secondLine
        assertEquals(4, PreviewCursorLocator.locate(boxes, 8f, 45f))
        assertEquals(6, PreviewCursorLocator.locate(boxes, 45f, 55f))
    }

    @Test
    fun aPointBelowTheLastLineStaysOnThatLine() {
        val boxes = (0..1).map { box(it, it * 10f, 0f, it * 10f + 10f, 20f) }
        assertEquals(2, PreviewCursorLocator.locate(boxes, 100f, 500f))
        assertEquals(0, PreviewCursorLocator.locate(boxes, -100f, -500f))
    }

    @Test
    fun snapIndexReusesPrebuiltLinesAcrossQueries() {
        val firstLine = (0..2).map { box(it, it * 10f, 0f, it * 10f + 10f, 20f) }
        val secondLine = (3..5).map { box(it, (it - 3) * 10f, 40f, (it - 3) * 10f + 10f, 60f) }
        val index = PreviewCursorSnapIndex(secondLine + firstLine)
        assertEquals(1, index.locate(8f, 10f))
        assertEquals(4, index.locate(8f, 45f))
        assertEquals(6, index.locate(45f, 55f))
    }

    @Test
    fun wrappedLinesAreSeparatedByTheirVerticalBand() {
        val boxes = listOf(
            box(0, 0f, 0f, 10f, 20f),
            box(1, 10f, 0f, 20f, 20f),
            box(2, 0f, 30f, 10f, 50f),
            box(3, 10f, 30f, 20f, 50f),
        )
        assertEquals(1, PreviewCursorLocator.locate(boxes, 6f, 5f))
        assertEquals(2, PreviewCursorLocator.locate(boxes, 4f, 40f))
    }
}