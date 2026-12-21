package com.copydeep.deepkey.keyboard.gesture

import android.graphics.RectF

/**
 * Press-and-hold on the delete key: once the repeat delay elapses the key
 * raises a small bubble, and sliding the finger up or down turns the hold into
 * a destructive action:
 *
 *  - up: wipe the whole editor,
 *  - down: restore the run of characters the hold just deleted.
 *
 * The row the finger currently points at is kept in [action] so the bubble can
 * highlight it. Nothing is executed here; [finish] returns the action for the
 * view to forward to the IME.
 */
class DeleteHoldController {

    enum class Action {
        NONE,
        CLEAR_ALL,
        UNDO_DELETE,
    }

    private var pointer = -1
    private var downY = 0f
    private var shown = false
    private var anchorLeft = 0f
    private var anchorTop = 0f
    private var anchorRight = 0f
    private var anchorBottom = 0f

    /** Row the finger has reached; [Action.NONE] until a threshold is crossed. */
    var action: Action = Action.NONE
        private set

    val isActive: Boolean get() = pointer >= 0

    val activePointerId: Int get() = pointer

    /** True once the long press has been recognised and the bubble is up. */
    val isBubbleVisible: Boolean get() = shown

    fun begin(
        pointerId: Int,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        downAtY: Float,
    ) {
        pointer = pointerId
        downY = downAtY
        shown = false
        action = Action.NONE
        anchorLeft = left
        anchorTop = top
        anchorRight = right
        anchorBottom = bottom
    }

    /** Called when the repeat timer fires; returns true if the bubble opened. */
    fun reveal(): Boolean {
        if (pointer < 0 || shown) return false
        shown = true
        return true
    }

    /**
     * Tracks the finger. Returns true when the highlighted row changed so the
     * view knows it has to repaint. A hold below the bubble never reports a
     * row, so a short tap can never clear or restore anything.
     */
    fun update(y: Float, thresholdPx: Float): Boolean {
        if (!shown) return false
        val travel = y - downY
        val next = when {
            travel <= -thresholdPx -> Action.CLEAR_ALL
            travel >= thresholdPx -> Action.UNDO_DELETE
            else -> Action.NONE
        }
        if (next == action) return false
        action = next
        return true
    }

    /** Ends the hold and returns what the release should do. Always resets. */
    fun finish(): Action {
        val result = if (shown) action else Action.NONE
        reset()
        return result
    }

    fun cancel() {
        reset()
    }

    /** Copies the key cap the bubble points at into [out]. */
    fun writeAnchor(out: RectF): Boolean {
        if (!shown) return false
        out.set(anchorLeft, anchorTop, anchorRight, anchorBottom)
        return true
    }

    private fun reset() {
        pointer = -1
        downY = 0f
        shown = false
        action = Action.NONE
        anchorLeft = 0f
        anchorTop = 0f
        anchorRight = 0f
        anchorBottom = 0f
    }
}
