package com.copydeep.deepkey.keyboard.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceTrackpadDragTest {

    private class DragHost : SpaceTrackpadController.Host {
        private val tasks = mutableListOf<Runnable>()

        override val stepPx = 10f
        val cursorMoves = mutableListOf<Int>()
        val dragSamples = mutableListOf<Pair<Float, Float>>()
        var takeover = false

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            tasks += runnable
        }

        override fun removeCallbacks(runnable: Runnable) {
            tasks.remove(runnable)
        }

        override fun setActive(active: Boolean) = Unit

        override fun moveCursor(direction: Int): Boolean {
            cursorMoves += direction
            return true
        }

        override fun drag(x: Float, y: Float): Boolean {
            dragSamples += x to y
            return takeover
        }

        override fun feedback() = Unit

        override fun invalidate() = Unit

        fun activate() {
            tasks.forEach { it.run() }
            tasks.clear()
        }
    }

    @Test
    fun aHostThatTakesOverSkipsTheSteppedCursorMoves() {
        val host = DragHost()
        val controller = SpaceTrackpadController(host)
        controller.start(1, 100f, 50f)
        host.activate()
        assertTrue(controller.isActive)
        host.takeover = true

        controller.move(140f, 80f)
        controller.move(-50f, -30f)

        assertEquals(listOf(140f to 80f, -50f to -30f), host.dragSamples)
        assertTrue(host.cursorMoves.isEmpty())
    }

    @Test
    fun withoutTakeoverTheHorizontalSteppingStillRuns() {
        val host = DragHost()
        val controller = SpaceTrackpadController(host)
        controller.start(1, 0f, 0f)
        host.activate()

        controller.move(25f, 40f)

        assertEquals(listOf(25f to 40f), host.dragSamples)
        assertEquals(listOf(1, 1), host.cursorMoves)
    }

    @Test
    fun aHostWithoutDragOverrideKeepsTheSteppedCursorMoves() {
        var steps = 0
        val host = object : SpaceTrackpadController.Host {
            override val stepPx = 10f

            override fun postDelayed(runnable: Runnable, delayMs: Long) = runnable.run()

            override fun removeCallbacks(runnable: Runnable) = Unit

            override fun setActive(active: Boolean) = Unit

            override fun moveCursor(direction: Int): Boolean {
                steps += direction
                return true
            }

            override fun feedback() = Unit

            override fun invalidate() = Unit
        }
        val controller = SpaceTrackpadController(host)
        controller.start(1, 0f)
        controller.move(15f)

        assertEquals(1, steps)
    }
}