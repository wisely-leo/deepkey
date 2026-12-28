package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceTrackpadControllerTest {

    private class FakeHost : SpaceTrackpadController.Host {
        private data class Task(val at: Long, val runnable: Runnable)

        private val tasks = mutableListOf<Task>()
        private var now = 0L

        override val stepPx = 10f
        var allowMove: (Int) -> Boolean = { true }
        val activeChanges = mutableListOf<Boolean>()
        val cursorMoves = mutableListOf<Int>()
        var feedbacks = 0
        var invalidations = 0

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            tasks += Task(now + delayMs, runnable)
        }

        override fun removeCallbacks(runnable: Runnable) {
            tasks.removeAll { it.runnable === runnable }
        }

        override fun setActive(active: Boolean) {
            activeChanges += active
        }

        override fun moveCursor(direction: Int): Boolean {
            cursorMoves += direction
            return allowMove(direction)
        }

        override fun feedback() {
            feedbacks++
        }

        override fun invalidate() {
            invalidations++
        }

        fun advance(milliseconds: Long) {
            val target = now + milliseconds
            while (true) {
                val next = tasks.filter { it.at <= target }.minByOrNull { it.at } ?: break
                tasks.remove(next)
                now = next.at
                next.runnable.run()
            }
            now = target
        }
    }

    @Test
    fun longPressActivatesTheTrackpad() {
        val host = FakeHost()
        val controller = SpaceTrackpadController(host)

        controller.start(1, 0f)
        assertFalse(controller.isActive)
        assertEquals(1, controller.activePointerId)

        host.advance(GestureTuning().longPressMs - 1)
        assertFalse(controller.isActive)

        host.advance(1)
        assertTrue(controller.isActive)
        assertEquals(listOf(true), host.activeChanges)
        assertEquals(1, host.feedbacks)
    }

    @Test
    fun movingBeforeActivationOnlyTracksTheFinger() {
        val host = FakeHost()
        val controller = SpaceTrackpadController(host)

        controller.start(1, 0f)
        controller.move(100f)
        assertTrue(host.cursorMoves.isEmpty())

        host.advance(GestureTuning().longPressMs)
        controller.move(150f)

        assertEquals(listOf(1, 1, 1, 1, 1), host.cursorMoves)
        // Only the activation feedback remains; cursor steps are silent.
        assertEquals(1, host.feedbacks)
    }

    @Test
    fun movementIsConsumedInThresholdStepsWithRemainder() {
        val host = FakeHost()
        val controller = SpaceTrackpadController(host)

        controller.start(1, 0f)
        host.advance(GestureTuning().longPressMs)

        controller.move(25f)
        assertEquals(2, host.cursorMoves.size)

        controller.move(30f)
        assertEquals(3, host.cursorMoves.size)
        assertTrue(host.cursorMoves.all { it == 1 })
    }

    @Test
    fun leftwardMovementStepsTheCursorLeft() {
        val host = FakeHost()
        val controller = SpaceTrackpadController(host)

        controller.start(1, 0f)
        host.advance(GestureTuning().longPressMs)
        controller.move(-25f)

        assertEquals(listOf(-1, -1), host.cursorMoves)
    }

    @Test
    fun cancelRemovesTheTimerAndDeactivates() {
        val host = FakeHost()
        val controller = SpaceTrackpadController(host)

        controller.start(1, 0f)
        host.advance(GestureTuning().longPressMs)
        assertTrue(controller.isActive)

        controller.cancel()
        host.advance(5_000)

        assertFalse(controller.isActive)
        assertEquals(-1, controller.activePointerId)
        assertEquals(listOf(true, false), host.activeChanges)
        assertTrue(host.cursorMoves.isEmpty())
    }

    @Test
    fun aNewPressReplacesTheOldLongPressTimer() {
        val host = FakeHost()
        val controller = SpaceTrackpadController(host)

        controller.start(1, 0f)
        host.advance(200)
        controller.start(2, 0f)

        host.advance(GestureTuning().longPressMs - 1)
        assertFalse(controller.isActive)

        host.advance(1)
        assertTrue(controller.isActive)
        assertEquals(2, controller.activePointerId)
    }

    @Test
    fun nonFiniteCoordinatesAndSilentCancelAreSafe() {
        val host = FakeHost()
        val controller = SpaceTrackpadController(host)

        controller.start(1, Float.NaN)
        assertEquals(-1, controller.activePointerId)

        controller.start(2, 0f)
        host.advance(GestureTuning().longPressMs)
        assertTrue(controller.isActive)
        controller.move(Float.POSITIVE_INFINITY)
        controller.move(Float.NEGATIVE_INFINITY)
        controller.move(Float.NaN)
        assertTrue(host.cursorMoves.isEmpty())

        // Silent cancel (used when detaching/hiding) skips triggering fade-out callback.
        val before = host.activeChanges.size
        controller.cancel(notifyDeactivated = false)
        assertFalse(controller.isActive)
        assertEquals(before, host.activeChanges.size)
    }

    @Test
    fun hittingBoundaryStopsSpinningInSameDirectionAndUnlocksOnReverse() {
        val host = FakeHost()
        var stepsRemainingLeft = 1
        host.allowMove = { dir ->
            if (dir < 0) {
                if (stepsRemainingLeft > 0) {
                    stepsRemainingLeft--
                    true
                } else {
                    false
                }
            } else {
                true
            }
        }
        val controller = SpaceTrackpadController(host)

        controller.start(1, 0f)
        host.advance(GestureTuning().longPressMs)

        // Large single swipe left (100px = 10 steps) stops immediately after hitting boundary.
        controller.move(-100f)
        assertEquals(listOf(-1, -1), host.cursorMoves)

        // Continuing to push left into the boundary emits ZERO additional IPCs.
        controller.move(-200f)
        assertEquals(listOf(-1, -1), host.cursorMoves)

        // Reversing direction immediately unlocks movement right.
        controller.move(-185f) // +15px right -> 1 step right
        assertEquals(listOf(-1, -1, 1), host.cursorMoves)
    }
}
