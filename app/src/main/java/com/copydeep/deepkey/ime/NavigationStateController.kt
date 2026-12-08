package com.copydeep.deepkey.ime

import com.copydeep.deepkey.keyboard.KeyboardUiState

/**
 * Keeps the keyboard's navigation state across a rotation for the same editor
 * field. The input view may be rebuilt and [DeepKeyService.onStartInputView]
 * resets it through `onEditorInfo`, so this controller snapshots the old view
 * in [onConfigurationChanged] and re-applies it to every input-view start
 * within a short settle window (one rotation can emit more than one start).
 *
 * This mirrors the Chinese composing snapshot in [ChineseInputController]: a
 * short settle window distinguishes a rotation restart from a real field
 * change, and a different [EditorFieldKey] discards the snapshot.
 */
class NavigationStateController(
    private val host: Host,
    private val settleMs: Long,
) {

    interface Host {
        fun currentFieldKey(): EditorFieldKey?
        fun snapshotUiState(): KeyboardUiState?
        fun restoreUiState(state: KeyboardUiState)
        fun postDelayed(runnable: Runnable, delayMs: Long)
        fun removeCallbacks(runnable: Runnable)
    }

    private var pending: KeyboardUiState? = null
    private var pendingFieldKey: EditorFieldKey? = null
    private var configurationChangeInProgress = false

    private val clearConfigurationChange = Runnable {
        configurationChangeInProgress = false
    }

    private val clearPending = Runnable {
        clearPendingState()
    }

    /** Captures the current view before the rotation rebuilds it. */
    fun onConfigurationChanged() {
        val state = host.snapshotUiState()
        val fieldKey = host.currentFieldKey()
        if (state == null || fieldKey == null) {
            reset()
            return
        }
        pending = state
        pendingFieldKey = fieldKey
        configurationChangeInProgress = true
        host.removeCallbacks(clearConfigurationChange)
        host.removeCallbacks(clearPending)
        host.postDelayed(clearConfigurationChange, settleMs)
        host.postDelayed(clearPending, settleMs)
    }

    /**
     * Applies the snapshot after the new view has been reset and returns the
     * applied state, or null when nothing was restored. The snapshot is kept
     * for the rest of the settle window because the framework can call
     * onStartInputView several times during one rotation (finish/start pairs);
     * only the field key check or the timer clears it.
     */
    fun restore(fieldKey: EditorFieldKey): KeyboardUiState? {
        val state = pending ?: return null
        if (pendingFieldKey != fieldKey) {
            reset()
            return null
        }
        if (!configurationChangeInProgress) {
            clearPendingState()
            return null
        }
        host.restoreUiState(state)
        // Extend the window so the next start of the same rotation still sees
        // the snapshot instead of the reset letters page.
        host.removeCallbacks(clearConfigurationChange)
        host.removeCallbacks(clearPending)
        host.postDelayed(clearConfigurationChange, settleMs)
        host.postDelayed(clearPending, settleMs)
        return state
    }

    fun onFinishInputView() {
        if (!configurationChangeInProgress) schedulePendingClear()
    }

    fun onFinishInput() {
        if (!configurationChangeInProgress) schedulePendingClear()
    }

    fun reset() {
        host.removeCallbacks(clearConfigurationChange)
        host.removeCallbacks(clearPending)
        configurationChangeInProgress = false
        pending = null
        pendingFieldKey = null
    }

    private fun schedulePendingClear() {
        host.removeCallbacks(clearPending)
        host.postDelayed(clearPending, settleMs)
    }

    private fun clearPendingState() {
        pending = null
        pendingFieldKey = null
        host.removeCallbacks(clearPending)
    }
}
