package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.model.ShiftState

import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShiftControllerTest {

    private class FakeHost : ShiftController.Host {
        val states = mutableListOf<ShiftState>()
        var invalidations = 0

        override fun onStateChanged(state: ShiftState) {
            states += state
        }

        override fun invalidate() {
            invalidations++
        }
    }

    private class Fixture {
        val host = FakeHost()
        var now = 10_000L
        val controller = ShiftController(host, clock = { now })
    }

    @Test
    fun shiftDownTurnsShiftOnAndATapLeavesItOn() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertTrue(fixture.controller.isHeld)

        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertFalse(fixture.controller.isHeld)
        assertTrue(fixture.controller.manual)
    }

    @Test
    fun aSecondTapInsideTheWindowLocksCaps() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertTrue(fixture.controller.manual)

        fixture.now += 100
        fixture.controller.onShiftDown(2)
        fixture.controller.onShiftUp()

        assertEquals(ShiftState.CAPS, fixture.controller.state)
        assertFalse(fixture.controller.manual)
    }

    @Test
    fun aSlowSecondTapDoesNotLockCaps() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        fixture.now += GestureTuning().shiftDoubleTapMs

        fixture.controller.onShiftDown(2)
        fixture.controller.onShiftUp()

        assertEquals(ShiftState.OFF, fixture.controller.state)
    }

    @Test
    fun aChordRestoresTheStateFromBeforeTheHold() {
        val fixture = Fixture()

        // First tap leaves Shift on; the next hold is a momentary modifier.
        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        fixture.controller.onShiftDown(2)
        fixture.controller.onChordKeyDown()
        fixture.controller.onShiftUp()

        assertEquals(ShiftState.SHIFT, fixture.controller.state)
    }

    @Test
    fun cancellingAHoldRestoresThePreviousState() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        fixture.controller.onShiftDown(2)
        fixture.controller.cancelHold()

        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertFalse(fixture.controller.isHeld)
    }

    @Test
    fun slidingKeepsShiftOnAndRestoringReturnsThePreHoldState() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.beginSlide(1)
        assertFalse(fixture.controller.isHeld)
        assertTrue(fixture.controller.isSliding)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        fixture.controller.restoreAfterSlide()
        assertEquals(ShiftState.OFF, fixture.controller.state)
        assertFalse(fixture.controller.manual)
        assertFalse(fixture.controller.isSliding)
    }

    @Test
    fun cancelSlideRestoresPreHoldStateAndIsNoOpWhenIdle() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        fixture.controller.cancelSlide()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        fixture.controller.reset()
        fixture.controller.onShiftDown(2)
        fixture.controller.beginSlide(2)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        fixture.controller.cancelSlide()
        assertEquals(ShiftState.OFF, fixture.controller.state)
        assertFalse(fixture.controller.isSliding)
    }

    @Test
    fun committingACharacterTurnsOneShotShiftOffButKeepsCaps() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        fixture.controller.consumeOneShotBeforeCommit()
        assertEquals(ShiftState.OFF, fixture.controller.state)

        // A single Shift tap right after typing a character must not lock Caps.
        fixture.now += 100
        fixture.controller.onShiftDown(2)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        // A genuine double-tap locks Caps, which persists across characters.
        fixture.now += 100
        fixture.controller.onShiftDown(3)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.CAPS, fixture.controller.state)
        fixture.controller.consumeOneShotBeforeCommit()
        assertEquals(ShiftState.CAPS, fixture.controller.state)
    }

    @Test
    fun earlyBootClockAndTurningCapsOffDoNotFalselyLockCaps() {
        val host = FakeHost()
        var now = 0L
        val controller = ShiftController(host, clock = { now })

        // First tap at t=0 must enter SHIFT, never CAPS.
        controller.onShiftDown(1)
        controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, controller.state)

        // Double-tap enters CAPS.
        now += 100
        controller.onShiftDown(2)
        controller.onShiftUp()
        assertEquals(ShiftState.CAPS, controller.state)

        // Tap turns CAPS off; tapping again immediately must enter SHIFT, not CAPS.
        now += 100
        controller.onShiftDown(3)
        controller.onShiftUp()
        assertEquals(ShiftState.OFF, controller.state)

        now += 100
        controller.onShiftDown(4)
        controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, controller.state)
    }

    @Test
    fun autoCapsDoesNotClearActiveShiftSlideAndSlideRestoresAutoCapsFlag() {
        val fixture = Fixture()
        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertFalse(fixture.controller.manual)

        fixture.controller.onShiftDown(1)
        fixture.controller.beginSlide(1)
        fixture.controller.setAutoCaps(false)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        fixture.controller.restoreAfterSlide()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertFalse(fixture.controller.manual)
    }

    @Test
    fun autoCapsDoesNotOverrideManualShiftHoldOrCaps() {
        val fixture = Fixture()

        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        fixture.controller.setAutoCaps(false)
        assertEquals(ShiftState.OFF, fixture.controller.state)

        fixture.controller.onShiftDown(1)
        fixture.controller.setAutoCaps(false)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        fixture.controller.cancelHold()
        fixture.controller.setAutoCaps(true)
        fixture.controller.onShiftDown(2)
        fixture.controller.onShiftUp()
        fixture.now += 100
        fixture.controller.onShiftDown(3)
        fixture.controller.onShiftUp()
        fixture.controller.setAutoCaps(false)
        assertEquals(ShiftState.CAPS, fixture.controller.state)
    }

    @Test
    fun resetForEditorClearsHoldAndSlideAndAppliesAutoCaps() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.beginSlide(1)
        fixture.controller.resetForEditor(capitalize = true)

        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertFalse(fixture.controller.isHeld)
        assertFalse(fixture.controller.isSliding)

        fixture.controller.resetForEditor(capitalize = false)
        assertEquals(ShiftState.OFF, fixture.controller.state)
    }

    @Test
    fun resetTurnsShiftOffAndClearsManualState() {
        val fixture = Fixture()

        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        fixture.controller.reset()

        assertEquals(ShiftState.OFF, fixture.controller.state)
        assertFalse(fixture.controller.manual)
    }

    @Test
    fun consumeOneShotBeforeCommitPreservesSubsequentAutoCapsAndProtectsActiveSlide() {
        val fixture = Fixture()

        // Manual one-shot Shift turns off silently before commit so CAP_CHARACTERS
        // re-enabling AutoCaps is preserved and no duplicate onStateChanged fires.
        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        val statesBefore = fixture.host.states.size
        fixture.controller.consumeOneShotBeforeCommit()
        assertEquals(ShiftState.OFF, fixture.controller.state)
        assertFalse(fixture.controller.manual)
        assertEquals(statesBefore, fixture.host.states.size)

        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        // While one finger is mid-Shift-slide, another finger committing a char
        // must not turn off SHIFT before the slide finger releases.
        fixture.controller.reset()
        fixture.controller.onShiftDown(2)
        fixture.controller.beginSlide(2)
        fixture.controller.consumeOneShotBeforeCommit()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
    }

    @Test
    fun manuallyCancellingAutoCapsStaysOffUntilNextCharOrAutoCapsFalse() {
        val fixture = Fixture()
        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        // User explicitly taps Shift off at sentence start.
        fixture.controller.onShiftDown(1)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.OFF, fixture.controller.state)

        // Stale delayed onUpdateSelection re-sending setAutoCaps(true) must not flip Shift back on.
        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.OFF, fixture.controller.state)

        // Committing a character clears the suppression so subsequent AutoCaps works again.
        fixture.controller.consumeOneShotBeforeCommit()
        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)

        // Moving away from sentence start (setAutoCaps(false)) also clears the suppression.
        fixture.controller.onShiftDown(2)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.OFF, fixture.controller.state)
        fixture.controller.setAutoCaps(false)
        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
    }

    @Test
    fun chordLocksOutSlideMoveSlopGuardsSlideAndAutoCapsChordConsumesShift() {
        val fixture = Fixture()

        // Move slop blocks premature slide on small jitter.
        fixture.controller.onShiftDown(1, downX = 20f, downY = 20f)
        assertFalse(fixture.controller.canBeginSlide(1, x = 25f, y = 20f, moveSlopPx = 10f))
        assertTrue(fixture.controller.canBeginSlide(1, x = 31f, y = 20f, moveSlopPx = 10f))

        // Once another key chords, slide is permanently locked out even past moveSlopPx.
        fixture.controller.onChordKeyDown()
        assertTrue(fixture.controller.isChordActive)
        assertFalse(fixture.controller.canBeginSlide(1, x = 80f, y = 20f, moveSlopPx = 10f))
        assertFalse(fixture.controller.beginSlide(1))
        assertFalse(fixture.controller.isSliding)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.OFF, fixture.controller.state)

        // Non-Shift key action clears double-tap window so Shift -> Delete -> Shift never locks Caps.
        fixture.controller.onShiftDown(2)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        fixture.now += 50
        fixture.controller.onNonShiftKeyAction()
        fixture.controller.onShiftDown(3)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.OFF, fixture.controller.state)

        // Sentence-start AutoCaps (non-manual SHIFT) + Shift chord consumes Shift on release ("Ab").
        fixture.controller.reset()
        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertFalse(fixture.controller.manual)
        fixture.controller.onShiftDown(4)
        fixture.controller.onChordKeyDown()
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.OFF, fixture.controller.state)
        assertFalse(fixture.controller.manual)

        // restoreAfterSlide when not sliding is a safe no-op.
        fixture.controller.onShiftDown(5)
        fixture.controller.onShiftUp()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        fixture.controller.restoreAfterSlide()
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
    }

    @Test
    fun programmaticAutoCapsAndResetsUpdateSilentlyWithoutReEntrantOnStateChanged() {
        val fixture = Fixture()

        fixture.controller.setAutoCaps(true)
        assertEquals(ShiftState.SHIFT, fixture.controller.state)
        assertTrue("setAutoCaps must not emit re-entrant onStateChanged", fixture.host.states.isEmpty())
        assertEquals(1, fixture.host.invalidations)

        fixture.controller.setAutoCaps(false)
        assertEquals(ShiftState.OFF, fixture.controller.state)
        assertTrue(fixture.host.states.isEmpty())
        assertEquals(2, fixture.host.invalidations)

        fixture.controller.resetForEditor(capitalize = true)
        fixture.controller.restore(ShiftState.CAPS, manual = false)
        fixture.controller.reset()
        assertEquals(ShiftState.OFF, fixture.controller.state)
        assertTrue("programmatic resets/restores must not emit onStateChanged", fixture.host.states.isEmpty())
    }
}
