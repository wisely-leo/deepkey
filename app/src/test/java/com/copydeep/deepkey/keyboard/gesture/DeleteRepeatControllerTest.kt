package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.tuning.DeleteRepeatTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteRepeatControllerTest {

    private val timing = DeleteRepeatTuning()

    private class FakeHost : DeleteRepeatController.Host {
        private data class Task(val at: Long, val runnable: Runnable)

        private val tasks = mutableListOf<Task>()
        private var now = 0L

        var deletes = 0
        var deleteSucceeds = true
        var feedbacks = 0
        var invalidations = 0

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            tasks += Task(now + delayMs, runnable)
        }

        override fun removeCallbacks(runnable: Runnable) {
            tasks.removeAll { it.runnable === runnable }
        }

        override fun onDelete(): Boolean {
            deletes++
            return deleteSucceeds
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
    fun pressDeletesImmediatelyAndWaitsForTheStartDelay() {
        val host = FakeHost()
        val controller = DeleteRepeatController(host, timing)

        controller.start(1)
        assertEquals(1, host.deletes)
        assertEquals(0, host.feedbacks)
        assertTrue(controller.isActive)
        assertEquals(1, controller.activePointerId)

        host.advance(timing.startDelayMs - 1)
        assertEquals(1, host.deletes)

        host.advance(1)
        assertEquals(2, host.deletes)
        assertEquals(1, host.feedbacks)
    }

    @Test
    fun repeatUsesSlowThenFastIntervals() {
        val host = FakeHost()
        val controller = DeleteRepeatController(host, timing)

        controller.start(1)
        host.advance(
            timing.startDelayMs +
                (timing.slowTicks - 2) * timing.slowIntervalMs,
        )
        assertEquals(timing.slowTicks, host.deletes)

        host.advance(timing.fastIntervalMs - 1)
        assertEquals(timing.slowTicks, host.deletes)

        host.advance(1)
        assertEquals(timing.slowTicks + 1, host.deletes)
    }

    @Test
    fun cancelRemovesThePendingStarter() {
        val host = FakeHost()
        val controller = DeleteRepeatController(host, timing)

        controller.start(1)
        controller.cancel()
        host.advance(5_000)

        assertEquals(1, host.deletes)
        assertFalse(controller.isActive)
    }

    @Test
    fun failedDeletionStopsTheRepeat() {
        val host = FakeHost()
        val controller = DeleteRepeatController(host, timing)

        controller.start(1)
        host.deleteSucceeds = false
        host.advance(timing.startDelayMs)
        assertFalse(controller.isActive)
        assertEquals(2, host.deletes)

        host.advance(5_000)
        assertEquals(2, host.deletes)
        assertEquals(1, host.invalidations)
    }

    @Test
    fun aNewPressReplacesTheOldTimer() {
        val host = FakeHost()
        val controller = DeleteRepeatController(host, timing)

        controller.start(1)
        host.advance(200)
        controller.start(2)

        host.advance(timing.startDelayMs - 1)
        assertEquals(2, host.deletes)

        host.advance(1)
        assertEquals(3, host.deletes)
        assertEquals(2, controller.activePointerId)
    }
}
