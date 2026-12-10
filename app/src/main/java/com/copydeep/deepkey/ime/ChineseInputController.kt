package com.copydeep.deepkey.ime

import android.os.Handler
import com.copydeep.deepkey.ime.chinese.ComposingState
import com.copydeep.deepkey.ime.prediction.ChineseLearningTracker
import com.copydeep.deepkey.ime.prediction.ChinesePredictor
import com.copydeep.deepkey.keyboard.KeyboardView

/**
 * Owns Chinese composing: input, candidate selection, commit rules, and the
 * snapshot used to survive an input-view recreation during rotation.
 *
 * The service keeps lifecycle/prediction wiring; this controller keeps every
 * branch that differs between English and Chinese in one testable place.
 */
class ChineseInputController(
    private val editor: InputController,
    private val viewProvider: () -> KeyboardView?,
    private val sessionProvider: () -> InputSession?,
    private val handler: Handler,
    private val settleMs: Long,
    private val isChineseMode: () -> Boolean,
    private val canCompose: () -> Boolean,
    private val textBeforeCursor: (Int) -> CharSequence?,
    private val onWordCommitted: (committed: String, contextBeforeWord: CharSequence?) -> Unit = { _, _ -> },
) {

    private var currentFieldKey: EditorFieldKey? = null
    private var pendingComposition: ComposingState? = null
    private var pendingFieldKey: EditorFieldKey? = null
    private var configurationChangeInProgress = false

    private val clearConfigurationChange = Runnable {
        configurationChangeInProgress = false
    }

    private val clearPendingComposition = Runnable {
        clearPending()
    }

    /**
     * Handles a lowercase letter while composing; returns false for uppercase
     * letters, punctuation, and numbers.
     */
    fun inputChar(text: String): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        return when (classifyInput(text)) {
            InputAction.PINYIN_LETTER -> {
                updateComposing(session.inputChinese(text[0]))
                true
            }
            InputAction.UPPERCASE_LITERAL -> {
                // Uppercase letters commit directly as literal Latin characters;
                // keep any pending pinyin letters intact (e.g. "iOS", "macOS")
                // rather than replacing them with a Chinese candidate.
                commitTypedLetters()
                false
            }
            InputAction.NON_LETTER -> {
                // Punctuation and numbers commit the pending candidate first.
                commitPending()
                false
            }
        }
    }

    /** Returns true when the backspace was consumed by the pinyin buffer. */
    fun delete(): Boolean {
        if (!isChineseMode()) return false
        val session = sessionProvider() ?: return false
        if (session.chineseComposing == null) return false
        updateComposing(session.deleteChinese())
        return true
    }

    /**
     * Replaces the whole pinyin buffer at once (nine-key T9). Unlike
     * [inputChar] this rebuilds the composition from scratch, so deleting a
     * digit or switching to another reading cannot leave stale letters behind.
     * An empty [pinyin] drops the composition but keeps the engine clean.
     */
    fun setPinyin(pinyin: String): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        val state = session.restoreChinese(pinyin)
        if (state == null || state.text.isEmpty()) {
            editor.clearComposing()
            clearPending()
            if (isChineseMode()) showCandidates(emptyList())
            return true
        }
        editor.setComposingText(state.text)
        remember(state)
        return true
    }

    /** Commits the current candidate (Space). */
    fun space(): Boolean = commitPending()

    /**
     * Ends composing with the typed letters kept as literal text, without
     * committing a candidate. This matches the editor's focus-loss behaviour
     * and is used by Return, the language switch and accent selection.
     */
    fun commitTypedLetters(): Boolean {
        if (!isChineseMode()) return false
        val session = sessionProvider() ?: return false
        val state = session.chineseComposing ?: return false
        if (state.text.isEmpty()) return false
        // finishComposingText keeps the marked pinyin in the editor and ends
        // the composition; resetting the engine drops its unused candidates.
        editor.finishComposing()
        session.resetChinese()
        clearPending()
        return true
    }

    fun selectCandidate(index: Int): Boolean {
        if (!isChineseMode()) return false
        val session = sessionProvider() ?: return false
        val selection = session.selectChineseCandidate(index) ?: return false
        if (selection.committed.isNotEmpty()) {
            editor.commit(selection.committed)
            notifyCommitted(selection.committed)
        }
        val state = selection.state
        if (state != null && state.text.isNotEmpty()) {
            editor.setComposingText(state.text)
            remember(state)
        } else {
            // commit() already terminated the composing span; only clear if nothing was committed.
            if (selection.committed.isEmpty()) editor.clearComposing()
            clearPending()
        }
        return true
    }

    /** Commits the current default candidate (Space, punctuation/symbol jump keys, `^_^`). */
    fun commitPending(): Boolean {
        if (!isChineseMode()) return false
        val session = sessionProvider() ?: return false
        if (session.chineseComposing == null) return false
        val text = session.commitChinese() ?: return false
        editor.commit(text)
        clearPending()
        notifyCommitted(text)
        return true
    }

    private fun notifyCommitted(committed: String) {
        val after = textBeforeCursor(committed.length + ChinesePredictor.CONTEXT_CHARS)
        val before = ChineseLearningTracker.stripCommittedSuffix(after, committed) ?: return
        onWordCommitted(committed, before)
    }

    fun onStartInputView(fieldKey: EditorFieldKey) {
        val session = sessionProvider()
        val sessionState = session?.chineseComposing
        val pending = pendingComposition?.takeIf { pendingFieldKey == fieldKey }
        val preserve = fieldKey == currentFieldKey &&
            (sessionState != null || pending != null)

        if (!preserve) {
            session?.resetChinese()
            clearPending()
        }
        currentFieldKey = fieldKey

        if (isChineseMode() && preserve && configurationChangeInProgress) {
            restore(fieldKey, sessionState, pending)
        }
    }

    fun onConfigurationChanged() {
        configurationChangeInProgress = true
        handler.removeCallbacks(clearPendingComposition)
        handler.removeCallbacks(clearConfigurationChange)
        handler.postDelayed(clearConfigurationChange, settleMs)
        sessionProvider()?.chineseComposing?.let { state ->
            pendingComposition = state
            pendingFieldKey = currentFieldKey
        }
    }

    fun onFinishInputView() {
        // A rotation recreates the input view; keep the marked text so the
        // next start can show the same candidates instead of committing pinyin.
        if (configurationChangeInProgress) return
        editor.finishComposing()
        sessionProvider()?.resetChinese()
        if (isChineseMode()) showCandidates(emptyList())
        schedulePendingClear()
    }

    fun onFinishInput() {
        if (!configurationChangeInProgress) schedulePendingClear()
    }

    /**
     * Rime became ready; seamlessly restore any pinyin buffered while the
     * placeholder engine was active so the user gets real candidates without
     * losing typed letters.
     */
    fun onEngineReady(bufferedPinyin: String?) {
        val session = sessionProvider()
        if (!bufferedPinyin.isNullOrEmpty() && isChineseMode() && canCompose() && session != null) {
            val restored = session.restoreChinese(bufferedPinyin)
            if (restored != null && restored.text.isNotEmpty()) {
                editor.setComposingText(restored.text)
                remember(restored)
            }
        }
    }

    /** Language switch or a full keyboard reset. */
    fun reset() {
        configurationChangeInProgress = false
        handler.removeCallbacks(clearConfigurationChange)
        sessionProvider()?.resetChinese()
        clearPending()
    }

    fun onDestroy() {
        handler.removeCallbacks(clearConfigurationChange)
        handler.removeCallbacks(clearPendingComposition)
        clearPending()
    }

    private fun updateComposing(state: ComposingState?) {
        if (state == null || state.text.isEmpty()) {
            editor.clearComposing()
            clearPending()
        } else {
            editor.setComposingText(state.text)
            remember(state)
        }
    }

    private fun remember(state: ComposingState?) {
        if (state != null && state.text.isNotEmpty()) {
            pendingComposition = state
            pendingFieldKey = currentFieldKey
            handler.removeCallbacks(clearPendingComposition)
        } else {
            clearPending()
        }
    }

    private fun clearPending() {
        pendingComposition = null
        pendingFieldKey = null
        handler.removeCallbacks(clearPendingComposition)
    }

    /** Keeps the snapshot briefly so a rotation that starts with a finish works. */
    private fun schedulePendingClear() {
        handler.removeCallbacks(clearPendingComposition)
        handler.postDelayed(clearPendingComposition, settleMs)
    }

    /**
     * Re-attaches the last Chinese composition after an orientation change.
     * The Rime session normally survives, but [InputSession.restoreChinese]
     * rebuilds it if the system recreated the input view.
     */
    private fun restore(
        fieldKey: EditorFieldKey,
        sessionState: ComposingState?,
        pending: ComposingState?,
    ) {
        val session = sessionProvider() ?: return
        val state = sessionState ?: pending?.let { session.restoreChinese(it.text) }
        if (state == null || state.text.isEmpty()) {
            clearPending()
            return
        }
        val before = textBeforeCursor(state.text.length)?.toString()
        if (before != state.text) {
            // The field/cursor changed while rotating; do not resurrect text.
            session.resetChinese()
            clearPending()
            return
        }
        editor.replaceWithComposing(state.text)
        pendingComposition = state
        pendingFieldKey = fieldKey
        configurationChangeInProgress = true
        handler.removeCallbacks(clearPendingComposition)
        handler.removeCallbacks(clearConfigurationChange)
        handler.postDelayed(clearConfigurationChange, settleMs)
    }

    private fun showCandidates(candidates: List<String>) {
        viewProvider()?.setChineseCandidates(candidates)
    }

    internal enum class InputAction {
        PINYIN_LETTER,
        UPPERCASE_LITERAL,
        NON_LETTER,
    }

    internal companion object {
        fun classifyInput(text: String): InputAction {
            val ch = text.singleOrNull() ?: return InputAction.NON_LETTER
            return when (ch) {
                in 'a'..'z' -> InputAction.PINYIN_LETTER
                in 'A'..'Z' -> InputAction.UPPERCASE_LITERAL
                else -> InputAction.NON_LETTER
            }
        }
    }
}
