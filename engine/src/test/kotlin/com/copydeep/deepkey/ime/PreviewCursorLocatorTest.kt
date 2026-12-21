package com.copydeep.deepkey.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun locateInsertionReturnsTheCaretBarOnTheChosenLine() {
        val firstLine = (0..2).map { box(it, it * 10f, 0f, it * 10f + 10f, 20f) }
        val secondLine = (3..5).map { box(it, (it - 3) * 10f, 40f, (it - 3) * 10f + 10f, 60f) }
        val index = PreviewCursorSnapIndex(firstLine + secondLine)

        val top = index.locateInsertion(18f, 10f)!!
        assertEquals(2, top.offset)
        assertEquals(20f, top.x)
        assertEquals(0f, top.top)
        assertEquals(20f, top.bottom)

        val bottom = index.locateInsertion(8f, 45f)!!
        assertEquals(4, bottom.offset)
        assertEquals(10f, bottom.x)
        assertEquals(40f, bottom.top)
        assertEquals(60f, bottom.bottom)
    }

    @Test
    fun locateInsertionNeverLeavesTheReportedText() {
        val boxes = (0..2).map { box(it, it * 10f, 0f, it * 10f + 10f, 20f) }
        val index = PreviewCursorSnapIndex(boxes)

        val farLeft = index.locateInsertion(-500f, -200f)!!
        assertEquals(0, farLeft.offset)
        assertEquals(0f, farLeft.x)
        assertEquals(0f, farLeft.top)

        val farRight = index.locateInsertion(500f, 900f)!!
        assertEquals(3, farRight.offset)
        assertEquals(30f, farRight.x)
        assertEquals(20f, farRight.bottom)
    }

    @Test
    fun snapIndexBoundsCoverEveryReportedBox() {
        val boxes = listOf(
            box(0, 0f, 0f, 10f, 20f),
            box(1, 10f, 0f, 20f, 20f),
            box(2, 0f, 30f, 10f, 50f),
        )
        assertEquals(CursorBox(0f, 0f, 20f, 50f), PreviewCursorSnapIndex(boxes).bounds)
        assertNull(PreviewCursorSnapIndex(emptyList()).bounds)
    }

    private fun scrollAt(
        dragX: Float,
        dragY: Float,
        trendX: Int,
        trendY: Int,
        box: CursorBox?,
        margin: Float = 16f,
    ): CursorEdgeDirection? = PreviewCursorScroll.direction(
        dragX = dragX,
        dragY = dragY,
        trendX = trendX,
        trendY = trendY,
        box = box,
        edgeMarginX = margin,
        edgeMarginY = margin,
    )

    @Test
    fun edgeScrollStartsAtTheEdgeWhileTheDragStillPushesOutward() {
        val box = CursorBox(0f, 0f, 300f, 100f)

        // Away from the edges: no scroll whatever the trend.
        assertNull(scrollAt(150f, 50f, 1, 0, box))
        assertNull(scrollAt(150f, 50f, -1, 0, box))
        assertNull(scrollAt(150f, 50f, 0, 1, box))
        assertNull(scrollAt(150f, 50f, 0, -1, box))
        // At the edge while pushing outward: scrolls right away.
        assertEquals(CursorEdgeDirection.RIGHT, scrollAt(290f, 50f, 1, 0, box))
        assertEquals(CursorEdgeDirection.LEFT, scrollAt(10f, 50f, -1, 0, box))
        assertEquals(CursorEdgeDirection.DOWN, scrollAt(150f, 90f, 0, 1, box))
        assertEquals(CursorEdgeDirection.UP, scrollAt(150f, 10f, 0, -1, box))
        // At the edge without the outward push: no scroll.
        assertNull(scrollAt(290f, 50f, -1, 0, box))
        assertNull(scrollAt(10f, 50f, 1, 0, box))
        assertNull(scrollAt(290f, 50f, 0, 0, box))
        assertNull(scrollAt(150f, 90f, 0, -1, box))
        assertNull(scrollAt(150f, 10f, 0, 1, box))
        // Dragging past the text box still counts as the same edge.
        assertEquals(CursorEdgeDirection.RIGHT, scrollAt(400f, 50f, 1, 0, box))
        assertEquals(CursorEdgeDirection.UP, scrollAt(150f, -40f, 0, -1, box))
        assertNull(scrollAt(10f, 50f, -1, 0, null))
    }

    @Test
    fun narrowTextBoxPicksTheNearerEdgeWhenBothZonesOverlap() {
        val box = CursorBox(0f, 0f, 20f, 100f)
        assertEquals(CursorEdgeDirection.LEFT, scrollAt(5f, 50f, -1, 0, box))
        assertEquals(CursorEdgeDirection.RIGHT, scrollAt(15f, 50f, 1, 0, box))
        // The push has to point at the edge the cursor is nearer to.
        assertNull(scrollAt(5f, 50f, 1, 0, box))
        assertNull(scrollAt(15f, 50f, -1, 0, box))
    }

    @Test
    fun cornerScrollPicksTheCloserOfTwoReachedEdges() {
        val box = CursorBox(0f, 0f, 300f, 100f)
        // Near the left and bottom edges pushing both ways: the closer edge wins.
        assertEquals(CursorEdgeDirection.DOWN, scrollAt(5f, 96f, -1, 1, box))
        assertEquals(CursorEdgeDirection.LEFT, scrollAt(2f, 93f, -1, 1, box))
        assertEquals(CursorEdgeDirection.UP, scrollAt(297f, 2f, 1, -1, box))
        assertEquals(CursorEdgeDirection.RIGHT, scrollAt(297f, 6f, 1, -1, box))
        // In a corner pushing only along one axis still scrolls that axis.
        assertEquals(CursorEdgeDirection.RIGHT, scrollAt(297f, 96f, 1, 0, box))
        assertEquals(CursorEdgeDirection.DOWN, scrollAt(297f, 96f, 0, 1, box))
    }

    @Test
    fun cursorAccelerationKeepsShortDragsOneToOne() {
        assertEquals(0f, PreviewCursorAcceleration.travel(0f, 24f, 160f, 4f))
        assertEquals(10f, PreviewCursorAcceleration.travel(10f, 24f, 160f, 4f))
        assertEquals(24f, PreviewCursorAcceleration.travel(24f, 24f, 160f, 4f))
        assertEquals(-24f, PreviewCursorAcceleration.travel(-24f, 24f, 160f, 4f))
        // Disabled acceleration (no ramp or no extra gain) passes through.
        assertEquals(50f, PreviewCursorAcceleration.travel(50f, 24f, 0f, 4f))
        assertEquals(50f, PreviewCursorAcceleration.travel(50f, 24f, 160f, 1f))
    }

    @Test
    fun cursorAccelerationRampsSmoothlyAndRetracesItsPath() {
        val flat = 24f
        val ramp = 160f
        val gain = 4f
        val halfExtra = 80f
        val half = flat + halfExtra + (gain - 1f) * halfExtra * halfExtra / (2f * ramp)
        assertEquals(half, PreviewCursorAcceleration.travel(flat + halfExtra, flat, ramp, gain), 0.001f)
        // End of the ramp: the gain reaches its maximum.
        val rampEnd = flat + ramp + (gain - 1f) * ramp / 2f
        assertEquals(rampEnd, PreviewCursorAcceleration.travel(flat + ramp, flat, ramp, gain), 0.001f)
        // Past the ramp the cursor advances maxGain per dragged dp.
        assertEquals(
            rampEnd + gain * 100f,
            PreviewCursorAcceleration.travel(flat + ramp + 100f, flat, ramp, gain),
            0.001f,
        )
        // The travel is a pure function of the displacement: moving back
        // retraces the exact same path (no lag, no overshoot).
        assertEquals(
            -half,
            PreviewCursorAcceleration.travel(-(flat + halfExtra), flat, ramp, gain),
            0.001f,
        )
        var previous = Float.NEGATIVE_INFINITY
        var distance = 0f
        while (distance <= 500f) {
            val travel = PreviewCursorAcceleration.travel(distance, flat, ramp, gain)
            assertTrue(travel > previous)
            assertTrue(travel >= distance)
            previous = travel
            distance += 1f
        }
    }

    @Test
    fun cursorBoxClampsPointsIntoTheTextBox() {
        val box = CursorBox(10f, 20f, 110f, 80f)
        assertEquals(10f, box.clampX(-40f))
        assertEquals(110f, box.clampX(500f))
        assertEquals(55f, box.clampX(55f))
        assertEquals(20f, box.clampY(0f))
        assertEquals(80f, box.clampY(200f))
        assertEquals(20f, box.clampBarTop(10f, 24f))
        assertEquals(56f, box.clampBarTop(200f, 24f))
        assertEquals(38f, box.clampBarTop(50f, 24f))
        assertEquals(20f, box.clampBarTop(40f, 100f))
    }

    @Test
    fun verticalScrollLandsJustOutsideTheVisibleRange() {
        // First step down lands on the first character below the viewport.
        assertEquals(200, PreviewCursorLineScroll.target(100, 200, -1, -1, down = true))
        // Once the refreshed range came back wider, the next step follows it.
        assertEquals(230, PreviewCursorLineScroll.target(115, 230, 100, 200, down = true))
        // Up lands just above the viewport.
        assertEquals(99, PreviewCursorLineScroll.target(100, 200, -1, -1, down = false))
        assertEquals(59, PreviewCursorLineScroll.target(60, 170, 100, 200, down = false))
    }

    @Test
    fun verticalScrollStopsWhenTheVisibleRangeStopsGrowing() {
        // Down: the refreshed range ends where the previous one did: bottom reached.
        assertNull(PreviewCursorLineScroll.target(115, 230, 100, 230, down = true))
        // Up: the refreshed range starts where the previous one did: top reached.
        assertNull(PreviewCursorLineScroll.target(60, 170, 60, 170, down = false))
        // Scrolling up at the very start has nowhere to land.
        assertNull(PreviewCursorLineScroll.target(0, 50, -1, -1, down = false))
        // An empty range never scrolls.
        assertNull(PreviewCursorLineScroll.target(50, 50, -1, -1, down = true))
    }
}