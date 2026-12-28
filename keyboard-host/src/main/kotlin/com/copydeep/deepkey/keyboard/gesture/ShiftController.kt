package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.keyboard.tuning.GestureTuning

/**
 * Shift / Caps Lock / chord / temporary slide state machine.
 *
 * Uses the same explicit [Mode] model (`PENDING` / `SLIDE` / `CHORD`) as
 * [PlaneSwitchController] so chording permanently locks out accidental slide
 * transitions, and non-Shift key actions clear the Caps Lock double-tap window.
 */
internal class ShiftController(
    private val host: Host,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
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

    /** Explicit interaction mode of an active Shift press (mirrors [PlaneSwitchController.Mode]). */
    enum class Mode {
        /** Shift pressed and still eligible for tap, chord, or slide past `moveSlopPx`. */
        PENDING,
        /** Shift finger slid past `moveSlopPx` onto another key to pick one capitalized target. */
        SLIDE,
        /** Shift held while a second finger acted on another key; permanently blocks slide drift. */
        CHORD,
    }

    private data class ActiveGesture(
        val pointerId: Int,
        val previousState: ShiftState,
        val previousManual: Boolean,
        var mode: Mode = Mode.PENDING,
        val downX: Float = Float.NaN,
        val downY: Float = Float.NaN,
        val downAt: Long = 0L,
    )

    var state: ShiftState = ShiftState.OFF
        private set

    /** True when Shift was toggled by a tap rather than auto-capitalization. */
    var manual: Boolean = false
        private set

    /** True after the user manually tapped Shift OFF, preventing stale AutoCaps from flipping it back on. */
    private var autoCapsSuppressed: Boolean = false

    private var gesture: ActiveGesture? = null
    private var lastTapAt = NO_TAP

    val mode: Mode? get() = gesture?.mode

    val isHeld: Boolean get() = gesture?.let { it.mode != Mode.SLIDE } == true

    val holdPointerId: Int get() = gesture?.takeIf { it.mode != Mode.SLIDE }?.pointerId ?: -1

    val isSliding: Boolean get() = gesture?.mode == Mode.SLIDE

    val slidePointerId: Int get() = gesture?.takeIf { it.mode == Mode.SLIDE }?.pointerId ?: -1

    val isChordActive: Boolean get() = gesture?.mode == Mode.CHORD

    fun resetForEditor(capitalize: Boolean) {
        gesture = null
        lastTapAt = NO_TAP
        manual = false
        autoCapsSuppressed = false
        setState(if (capitalize) ShiftState.SHIFT else ShiftState.OFF, notify = false)
        host.invalidate()
    }

    /** Re-applies the modifier state captured before a rotation. */
    fun restore(state: ShiftState, manual: Boolean) {
        gesture = null
        lastTapAt = NO_TAP
        this.manual = manual
        autoCapsSuppressed = false
        setState(state, notify = false)
        host.invalidate()
    }

    /** Language switch or a full keyboard reset. */
    fun reset() {
        gesture = null
        lastTapAt = NO_TAP
        manual = false
        autoCapsSuppressed = false
        setState(ShiftState.OFF, notify = false)
        host.invalidate()
    }

    fun onShiftDown(
        pointerId: Int,
        downX: Float = Float.NaN,
        downY: Float = Float.NaN,
    ) {
        gesture = ActiveGesture(
            pointerId = pointerId,
            previousState = state,
            previousManual = manual,
            mode = Mode.PENDING,
            downX = downX,
            downY = downY,
            downAt = clock(),
        )
        if (state == ShiftState.OFF) setState(ShiftState.SHIFT)
        host.invalidate()
    }

    /**
     * Another key was pressed while Shift was held by another finger. Promotes
     * [Mode.PENDING] to [Mode.CHORD], permanently locking out slide transitions
     * if the Shift thumb drifts slightly onto an adjacent key.
     */
    fun onChordKeyDown() {
        val active = gesture ?: return
        if (active.mode == Mode.PENDING) {
            active.mode = Mode.CHORD
        }
    }

    /**
     * Any non-Shift key press breaks the Shift double-tap window so rapid
     * `Shift -> Delete/Space/Return -> Shift` never accidentally locks Caps.
     */
    fun onNonShiftKeyAction() {
        lastTapAt = NO_TAP
    }

    /**
     * True only when [pointerId] still owns a [Mode.PENDING] Shift hold and has
     * moved at least [moveSlopPx] from its press origin (when coordinates were
     * provided). Always `false` once in [Mode.CHORD].
     */
    fun canBeginSlide(pointerId: Int, x: Float, y: Float, moveSlopPx: Float): Boolean {
        val active = gesture ?: return false
        if (active.pointerId != pointerId || active.mode != Mode.PENDING) return false
        if (active.downX.isFinite() && active.downY.isFinite() && moveSlopPx > 0f) {
            val dx = x - active.downX
            val dy = y - active.downY
            if (dx * dx + dy * dy < moveSlopPx * moveSlopPx) return false
        }
        return true
    }

    fun onShiftUp() {
        val active = gesture ?: return
        if (active.mode == Mode.SLIDE) return
        gesture = null
        if (active.mode == Mode.CHORD) {
            // Preserve explicit CAPS or manual SHIFT across a chord; consume
            // non-manual AutoCaps SHIFT so sentence-start Shift+A produces "Ab".
            val next = when {
                active.previousState == ShiftState.CAPS -> ShiftState.CAPS
                active.previousState == ShiftState.SHIFT && active.previousManual -> ShiftState.SHIFT
                else -> ShiftState.OFF
            }
            manual = next == ShiftState.SHIFT && active.previousManual
            autoCapsSuppressed = false
            lastTapAt = NO_TAP
            setState(next)
        } else if (clock() - active.downAt >= longPressMs) {
            // A long press is a gesture, not a modifier tap: restore the state
            // from before the press so the finger does not also arm Shift, and
            // let the host break the pinyin into syllables instead.
            setState(active.previousState)
            manual = active.previousManual
            lastTapAt = NO_TAP
            host.onSyllableBreak()
        } else {
            val now = clock()
            val doubleTap = lastTapAt != NO_TAP && now - lastTapAt < doubleTapMs
            val next = when (active.previousState) {
                ShiftState.CAPS -> ShiftState.OFF
                ShiftState.SHIFT -> if (doubleTap) ShiftState.CAPS else ShiftState.OFF
                // A double-tap can also start from OFF: the first tap enables
                // Shift (or cancels auto-Shift) and the second locks Caps Lock.
                ShiftState.OFF -> if (doubleTap) ShiftState.CAPS else ShiftState.SHIFT
            }
            setState(next)
            // Turning Caps Lock off must not arm an immediate re-lock on the next tap.
            lastTapAt = if (active.previousState == ShiftState.CAPS || next == ShiftState.CAPS) NO_TAP else now
            manual = next == ShiftState.SHIFT
            autoCapsSuppressed = next == ShiftState.OFF
        }
        host.invalidate()
    }

    fun cancelHold() {
        val active = gesture ?: return
        if (active.mode == Mode.SLIDE) return
        gesture = null
        manual = active.previousManual
        setState(active.previousState)
        host.invalidate()
    }

    /**
     * The Shift finger moved past `moveSlopPx` onto another key while still in
     * [Mode.PENDING]. Keeps the current SHIFT state and transitions to [Mode.SLIDE].
     */
    fun beginSlide(pointerId: Int): Boolean {
        val active = gesture ?: return false
        if (active.pointerId != pointerId || active.mode != Mode.PENDING) return false
        active.mode = Mode.SLIDE
        return true
    }

    /** Restores the pre-hold Shift state when an active temporary slide is cancelled. */
    fun cancelSlide() {
        if (!isSliding) return
        restoreAfterSlide()
    }

    /** Slide ended on a blacklisted key: restore the pre-hold Shift state. */
    fun restoreAfterSlide() {
        val active = gesture ?: return
        if (active.mode != Mode.SLIDE) return
        gesture = null
        manual = active.previousManual
        setState(active.previousState)
        host.invalidate()
    }

    fun clearSlide() {
        if (gesture?.mode == Mode.SLIDE) {
            gesture = null
        }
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

    fun setAutoCaps(shouldCapitalize: Boolean) {
        if (!shouldCapitalize) {
            autoCapsSuppressed = false
        }
        if (state == ShiftState.CAPS || isHeld || isSliding || manual) return
        if (shouldCapitalize && autoCapsSuppressed) return
        val next = if (shouldCapitalize) ShiftState.SHIFT else ShiftState.OFF
        if (state != next) {
            setState(next, notify = false)
            host.invalidate()
        }
    }

    private fun setState(next: ShiftState, notify: Boolean = true) {
        if (state == next) return
        state = next
        if (notify) host.onStateChanged(next)
    }

    private companion object {
        const val NO_TAP = Long.MIN_VALUE / 2
    }
}
