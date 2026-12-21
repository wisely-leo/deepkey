package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.model.ShiftState

import com.copydeep.deepkey.keyboard.tuning.GestureTuning

/**
 * Shift / Caps Lock / chord / temporary slide state machine.
 *
 * The controller is deliberately clock-injected so the double-tap window can be
 * tested on the JVM. The keyboard view owns touch ownership and key presses;
 * this class only decides the modifier state.
 */
internal class ShiftController(
    private val host: Host,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val doubleTapMs: Long = GestureTuning().shiftDoubleTapMs,
    private val longPressMs: Long = GestureTuning().longPressMs,
) {
    interface Host {
        fun onStateChanged(state: ShiftState)
        fun invalidate()
        /**
         * Shift was held long enough to be a gesture rather than a modifier tap.
         * The modifier state has already been restored; the host segments the
         * pinyin instead of changing case.
         */
        fun onSyllableBreak() {}
    }

    var state: ShiftState = ShiftState.OFF
        private set

    /** True when Shift was toggled by a tap rather than auto-capitalization. */
    var manual: Boolean = false
        private set

    /** True after the user manually tapped Shift OFF, preventing stale AutoCaps from flipping it back on. */
    private var autoCapsSuppressed: Boolean = false

    private var holdPointer = -1
    private var holdDownAt = NO_TAP
    private var holdPrevious = ShiftState.OFF
    private var holdPreviousManual = false
    private var chordUsed = false
    private var lastTapAt = NO_TAP
    private var slidePointer = -1
    private var slidePrevious = ShiftState.OFF
    private var slidePreviousManual = false

    val isHeld: Boolean get() = holdPointer >= 0

    val holdPointerId: Int get() = holdPointer

    val isSliding: Boolean get() = slidePointer >= 0

    val slidePointerId: Int get() = slidePointer

    fun resetForEditor(capitalize: Boolean) {
        clearHold()
        clearSlide()
        lastTapAt = NO_TAP
        manual = false
        autoCapsSuppressed = false
        setState(if (capitalize) ShiftState.SHIFT else ShiftState.OFF)
        host.invalidate()
    }

    /** Re-applies the modifier state captured before a rotation. */
    fun restore(state: ShiftState, manual: Boolean) {
        clearHold()
        clearSlide()
        lastTapAt = NO_TAP
        this.manual = manual
        autoCapsSuppressed = false
        setState(state)
        host.invalidate()
    }

    /** Language switch or a full keyboard reset. */
    fun reset() {
        clearHold()
        clearSlide()
        lastTapAt = NO_TAP
        manual = false
        autoCapsSuppressed = false
        setState(ShiftState.OFF)
        host.invalidate()
    }

    fun onShiftDown(pointerId: Int) {
        holdPointer = pointerId
        holdDownAt = clock()
        holdPrevious = state
        holdPreviousManual = manual
        chordUsed = false
        if (state == ShiftState.OFF) setState(ShiftState.SHIFT)
        host.invalidate()
    }

    /** A character key was pressed while Shift was held by another finger. */
    fun onChordKeyDown() {
        if (holdPointer >= 0) chordUsed = true
    }

    fun onShiftUp() {
        if (holdPointer < 0) return
        val heldFor = clock() - holdDownAt
        if (chordUsed) {
            setState(holdPrevious)
            manual = holdPreviousManual
            lastTapAt = NO_TAP
        } else if (heldFor >= longPressMs) {
            // A long press is a gesture, not a modifier tap: restore the state
            // from before the press so the finger does not also arm Shift, and
            // let the host break the pinyin into syllables instead.
            setState(holdPrevious)
            manual = holdPreviousManual
            lastTapAt = NO_TAP
            host.onSyllableBreak()
        } else {
            val now = clock()
            val doubleTap = lastTapAt != NO_TAP && now - lastTapAt < doubleTapMs
            val next = when (holdPrevious) {
                ShiftState.CAPS -> ShiftState.OFF
                ShiftState.SHIFT -> if (doubleTap) ShiftState.CAPS else ShiftState.OFF
                // A double-tap can also start from OFF: the first tap enables
                // Shift (or cancels auto-Shift) and the second locks Caps Lock.
                ShiftState.OFF -> if (doubleTap) ShiftState.CAPS else ShiftState.SHIFT
            }
            setState(next)
            // Turning Caps Lock off must not arm an immediate re-lock on the next tap.
            lastTapAt = if (holdPrevious == ShiftState.CAPS || next == ShiftState.CAPS) NO_TAP else now
            manual = next == ShiftState.SHIFT
            autoCapsSuppressed = next == ShiftState.OFF
        }
        clearHold()
        host.invalidate()
    }

    fun cancelHold() {
        if (holdPointer < 0) return
        setState(holdPrevious)
        manual = holdPreviousManual
        clearHold()
        host.invalidate()
    }

    /**
     * The Shift finger moved onto another key. Keep the current SHIFT state but
     * release the hold so the target key can own the gesture.
     */
    fun beginSlide(pointerId: Int) {
        slidePointer = pointerId
        slidePrevious = holdPrevious
        slidePreviousManual = holdPreviousManual
        clearHold()
    }

    /** Restores the pre-hold Shift state when an active temporary slide is cancelled. */
    fun cancelSlide() {
        if (slidePointer < 0) return
        restoreAfterSlide()
    }

    /** Slide ended on a blacklisted key: restore the pre-hold Shift state. */
    fun restoreAfterSlide() {
        val previous = slidePrevious
        val previousManual = slidePreviousManual
        clearSlide()
        clearHold()
        setState(previous)
        manual = previousManual
        host.invalidate()
    }

    fun clearSlide() {
        slidePointer = -1
        slidePrevious = ShiftState.OFF
        slidePreviousManual = false
    }

    /**
     * Consumes one-shot Shift right before committing a character/accent,
     * without emitting an intermediate [Host.onStateChanged] refresh: the
     * commit listener runs `suggestions.refresh()` immediately afterward (so
     * `CAP_CHARACTERS` / `CAP_WORDS` can re-enable AutoCaps without being
     * overwritten, and manual Shift triggers only one refresh).
     */
    fun consumeOneShotBeforeCommit() {
        manual = false
        autoCapsSuppressed = false
        lastTapAt = NO_TAP
        if (!isHeld && !isSliding && state != ShiftState.CAPS) {
            state = ShiftState.OFF
        }
    }

    /** A character or accent was committed: one-shot Shift turns off. */
    fun onCharCommitted() {
        manual = false
        autoCapsSuppressed = false
        lastTapAt = NO_TAP
        if (!isHeld && !isSliding && state != ShiftState.CAPS) setState(ShiftState.OFF)
    }

    fun setAutoCaps(shouldCapitalize: Boolean) {
        if (!shouldCapitalize) {
            autoCapsSuppressed = false
        }
        if (state == ShiftState.CAPS || isHeld || isSliding || manual) return
        if (shouldCapitalize && autoCapsSuppressed) return
        setState(if (shouldCapitalize) ShiftState.SHIFT else ShiftState.OFF)
    }

    private fun setState(next: ShiftState) {
        if (state == next) return
        state = next
        host.onStateChanged(next)
    }

    private fun clearHold() {
        holdPointer = -1
        holdDownAt = NO_TAP
        chordUsed = false
        holdPrevious = ShiftState.OFF
        holdPreviousManual = false
    }

    private companion object {
        const val NO_TAP = Long.MIN_VALUE / 2
    }
}
