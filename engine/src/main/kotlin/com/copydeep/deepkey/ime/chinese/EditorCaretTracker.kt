package com.copydeep.deepkey.ime.chinese

/**
 * Capability probe for the editor's own caret inside an unfinished pinyin.
 *
 * The editor proves it can host a caret inside its marked text by answering
 * the first selection move with a caret before the span's end. Until then the
 * keyboard waits; if the editor ends the composition or ignores the move, the
 * probe is rejected and the keyboard stops consuming cursor moves (the caller
 * then falls back to the original finish-composition behaviour) instead of
 * editing an invisible buffer.
 *
 * Pure Kotlin so the transitions can be unit tested without a Handler or an
 * InputConnection. The controller owns the selection calls and timers; this
 * class only decides what those reports mean.
 */
internal class EditorCaretTracker {
    /** True once the editor keeps the composition alive with a caret inside it. */
    var caretMode: Boolean = false
        private set
    /** Waiting for the editor to confirm the first inside-composition move. */
    var probing: Boolean = false
        private set
    /** The editor ended the composition on that probe; stop probing it. */
    var rejected: Boolean = false
        private set

    enum class Move {
        /** This editor refused the caret; leave the move to the original path. */
        Rejected,

        /** The editor already proved it can host the caret. */
        UseEditor,

        /** Started a probe: move the caret and wait for the selection report. */
        StartProbe,
    }

    /** The keyboard wants to move the editor caret inside the composing span. */
    fun onMoveRequested(): Move = when {
        rejected -> Move.Rejected
        caretMode || probing -> Move.UseEditor
        else -> {
            probing = true
            Move.StartProbe
        }
    }

    /**
     * The editor reported a selection inside a live composing span.
     * Returns true when this report confirmed a pending probe.
     */
    fun onSpanReported(selection: Int, start: Int, end: Int): Boolean {
        if (!probing) return false
        if (!ComposingCaret.canConfirmComposingCaret(selection, start, end)) return false
        probing = false
        caretMode = true
        rejected = false
        return true
    }

    /**
     * The editor no longer reports a composing span. Returns true when the
     * report rejected an in-flight probe.
     */
    fun onSpanEnded(): Boolean {
        if (!probing) return false
        probing = false
        caretMode = false
        rejected = true
        return true
    }

    /** The probe timer fired without a confirming selection. */
    fun onProbeTimeout() {
        if (!probing) return
        probing = false
        rejected = true
    }

    /** Drops a pending probe without rejecting the editor. */
    fun cancelProbe() {
        probing = false
    }

    /** Forgets the capability (new field). */
    fun reset() {
        caretMode = false
        probing = false
        rejected = false
    }
}
