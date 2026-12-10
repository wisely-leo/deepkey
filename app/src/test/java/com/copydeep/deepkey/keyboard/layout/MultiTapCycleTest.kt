package com.copydeep.deepkey.keyboard.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiTapCycleTest {

    private val punct = "punct"

    @Test
    fun firstTapStartsAtTheFirstChar() {
        val cycle = MultiTapCycle(windowMs = 800L)
        val first = cycle.tap(punct, 4, 1_000L)
        assertEquals(0, first.index)
        assertFalse(first.repeated)
    }

    @Test
    fun aSecondTapInsideTheWindowAdvances() {
        val cycle = MultiTapCycle(windowMs = 800L)
        cycle.tap(punct, 4, 1_000L)
        val second = cycle.tap(punct, 4, 1_300L)
        assertEquals(1, second.index)
        assertTrue(second.repeated)
    }

    @Test
    fun theRunWrapsBackToTheFirstChar() {
        val cycle = MultiTapCycle(windowMs = 800L)
        val seen = (0..4).map { step ->
            cycle.tap(punct, 4, 1_000L + step * 200L).index
        }
        assertEquals(listOf(0, 1, 2, 3, 0), seen)
    }

    @Test
    fun aSlowSecondTapRestartsTheRun() {
        val cycle = MultiTapCycle(windowMs = 800L)
        cycle.tap(punct, 4, 1_000L)
        val late = cycle.tap(punct, 4, 2_000L)
        assertEquals(0, late.index)
        assertFalse(late.repeated)
    }

    @Test
    fun anotherKeyStartsItsOwnRun() {
        val cycle = MultiTapCycle(windowMs = 800L)
        cycle.tap("nine:2", 3, 1_000L)
        val punctTap = cycle.tap(punct, 4, 1_100L)
        assertEquals(0, punctTap.index)
        assertFalse(punctTap.repeated)
    }

    /** Picking a chip must not restart the run; the next tap advances past it. */
    @Test
    fun pickingAVariantContinuesTheRunFromThere() {
        val cycle = MultiTapCycle(windowMs = 800L)
        cycle.tap(punct, 4, 1_000L)
        cycle.select(2, 1_200L)
        val next = cycle.tap(punct, 4, 1_400L)
        assertEquals(3, next.index)
        assertTrue(next.repeated)
    }

    @Test
    fun resetForgetsTheRun() {
        val cycle = MultiTapCycle(windowMs = 800L)
        cycle.tap(punct, 4, 1_000L)
        cycle.tap(punct, 4, 1_200L)
        cycle.reset()
        val after = cycle.tap(punct, 4, 1_300L)
        assertEquals(0, after.index)
        assertFalse(after.repeated)
    }
}
