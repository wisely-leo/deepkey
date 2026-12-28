package com.copydeep.deepkey.ime

/**
 * Tracks whether the host editor has acknowledged our active composing span
 * (shared across Chinese pinyin composing and T9 punctuation cycling).
 *
 * Editors emit transient `candidatesStart = -1` callbacks before acknowledging
 * a newly opened composing span; only once an active span has been observed
 * should a subsequent `(-1, -1)` callback tear down local composing state.
 */
class ComposingSpanTracker {

    var observedInEditor: Boolean = false
        private set

    fun reset() {
        observedInEditor = false
    }

    /**
     * Updates observation state from `InputMethodService.onUpdateSelection`.
     * Returns `true` when the editor previously acknowledged our composing
     * span and has now cleared it — either explicitly with `(-1, -1)` or via
     * a collapsed empty span `(pos, pos)` as emitted by some WebView editors.
     */
    fun onSelectionUpdate(
        hasLocalComposing: Boolean,
        candidatesStart: Int,
        candidatesEnd: Int,
    ): Boolean {
        if (!hasLocalComposing) {
            observedInEditor = false
            return false
        }
        if (candidatesStart >= 0 && candidatesEnd > candidatesStart) {
            observedInEditor = true
            return false
        }
        val cleared = (candidatesStart < 0 && candidatesEnd < 0) ||
            (candidatesStart >= 0 && candidatesEnd <= candidatesStart)
        if (cleared && observedInEditor) {
            observedInEditor = false
            return true
        }
        return false
    }
}
