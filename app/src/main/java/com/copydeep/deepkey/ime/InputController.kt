package com.copydeep.deepkey.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.ime.prediction.Suggestion
import kotlin.math.max
import kotlin.math.min

class InputController internal constructor(
    private val connectionProvider: () -> InputConnection?,
) {

    constructor(service: InputMethodService) : this(
        connectionProvider = { service.currentInputConnection },
    )

    private val ic: InputConnection?
        get() = connectionProvider()

    private var trackedSelectionStart = -1
    private var trackedSelectionEnd = -1
    /** Absolute bounds of the marked text reported by the editor, or -1. */
    private var composingStart = -1
    /** Runs of characters removed by [delete], oldest first, for the undo slide. */
    private val deletedRuns = ArrayDeque<String>()
    /** Current run, kept in commit order (deleting backwards prepends). */
    private val pendingDeletion = StringBuilder()

    fun onSelectionChanged(
        start: Int,
        end: Int,
        candidatesStart: Int = -1,
        candidatesEnd: Int = -1,
    ) {
        if (start >= 0 && end >= 0) {
            trackedSelectionStart = start
            trackedSelectionEnd = end
        } else {
            resetSelection()
        }
        if (candidatesStart >= 0 && candidatesEnd >= candidatesStart) {
            composingStart = candidatesStart
        } else {
            composingStart = -1
        }
    }

    fun resetSelection() {
        trackedSelectionStart = -1
        trackedSelectionEnd = -1
    }

    /**
     * Absolute caret offset the editor last reported, or -1 when unknown.
     * Used by the spacebar trackpad to ask the editor for character bounds
     * around the caret before a preview-cursor drag starts.
     */
    val cursorIndex: Int
        get() = trackedSelectionStart

    /**
     * Puts the editor caret [offset] characters into the marked text. Standard
     * editors keep the composing span when only the selection moves, which lets
     * the user edit the pinyin with the real caret instead of a drawn marker.
     * Returns false when the editor has not reported a composing span yet.
     */
    fun selectInComposing(offset: Int, composingLength: Int): Boolean {
        val start = composingStart
        if (start < 0 || composingLength <= 0) return false
        val connection = ic ?: return false
        val target = (start + offset).coerceIn(start, start + composingLength)
        // Always send the selection: setComposingText has just moved the editor
        // caret to the end of the buffer, so the locally tracked position is
        // stale even when it happens to equal the target.
        if (!connection.setSelection(target, target)) return false
        trackedSelectionStart = target
        trackedSelectionEnd = target
        return true
    }

    /**
     * Moves the editor caret to an absolute text offset and remembers it.
     * Used by the spacebar trackpad's preview cursor drop.
     */
    fun setCursorAt(index: Int): Boolean {
        flushDeletion()
        if (index < 0) return false
        val connection = ic ?: return false
        val accepted = runCatching { connection.setSelection(index, index) }.getOrDefault(false)
        if (!accepted) return false
        trackedSelectionStart = index
        trackedSelectionEnd = index
        return true
    }

    /**
     * Re-marks [start, end) as composing text without changing the characters.
     * Used to keep the pinyin alive when an editor dropped the composing span
     * (for example while its own cursor handle was dragged) even though the
     * text is unchanged.
     */
    fun markComposingRange(start: Int, end: Int, text: String, caret: Int = -1): Boolean {
        if (start < 0 || end < start || text.isEmpty()) return false
        val connection = ic ?: return false
        connection.beginBatchEdit()
        try {
            connection.setSelection(start, end)
            connection.setComposingText(text, 1)
            if (caret >= 0) {
                // Re-establishes the dragged caret before the batch closes so
                // the editor emits one selection update instead of two.
                val target = caret.coerceIn(start, end)
                connection.setSelection(target, target)
                trackedSelectionStart = target
                trackedSelectionEnd = target
            }
        } finally {
            connection.endBatchEdit()
        }
        composingStart = start
        return true
    }

    /**
     * Text of `[start, end)` rebuilt from the current caret, or null when the
     * caret is outside the range. Used to verify a range before re-marking it.
     */
    fun textAround(start: Int, end: Int): String? {
        if (start < 0 || end < start) return null
        val caret = trackedSelectionStart
        if (caret < start || caret > end) return null
        val connection = ic ?: return null
        val before = if (caret > start) {
            connection.getTextBeforeCursor(caret - start, 0)?.toString() ?: return null
        } else {
            ""
        }
        val after = if (caret < end) {
            connection.getTextAfterCursor(end - caret, 0)?.toString() ?: return null
        } else {
            ""
        }
        return before + after
    }

    fun commit(text: String) {
        flushDeletion()
        clearComposingBounds()
        val connection = ic ?: return
        if (text.length <= COMMIT_CHUNK_SIZE) {
            connection.commitText(text, 1)
            return
        }
        // Long pastes (e.g. up to 65K clipboard items) are chunked inside a
        // batch edit on safe grapheme boundaries to stay well under Android's
        // per-transaction Binder IPC limit.
        connection.beginBatchEdit()
        try {
            var start = 0
            while (start < text.length) {
                val end = nextCommitChunkEnd(text, start, COMMIT_CHUNK_SIZE)
                connection.commitText(text.substring(start, end), 1)
                start = end
            }
        } finally {
            connection.endBatchEdit()
        }
    }

    /** Runs [block] inside a single editor batch edit when an input connection is active. */
    fun batchEdit(block: () -> Unit) {
        val connection = ic
        if (connection == null) {
            block()
            return
        }
        connection.beginBatchEdit()
        try {
            block()
        } finally {
            connection.endBatchEdit()
        }
    }

    /** Shows or replaces the pinyin buffer as marked text in the editor. */
    fun setComposingText(text: String) {
        flushDeletion()
        ic?.setComposingText(text, 1)
    }

    /**
     * Re-enters composition for [text] after a configuration change. The text
     * may still be marked as composing, or it may have been committed as
     * literal text by the old input view; remove it first so selecting a
     * candidate replaces it instead of appending.
     */
    fun replaceWithComposing(text: String) {
        flushDeletion()
        if (text.isEmpty()) return
        val connection = ic ?: return
        connection.beginBatchEdit()
        try {
            val before = connection.getTextBeforeCursor(text.length, 0)?.toString()
            if (before == text) {
                if (!connection.deleteSurroundingText(text.length, 0)) {
                    val codePoints = text.codePointCount(0, text.length)
                    connection.deleteSurroundingTextInCodePoints(codePoints, 0)
                }
            }
            connection.setComposingText(text, 1)
        } finally {
            connection.endBatchEdit()
        }
    }

    /** Removes an empty composing span after the buffer has been cleared. */
    fun clearComposing() {
        flushDeletion()
        clearComposingBounds()
        val connection = ic ?: return
        connection.beginBatchEdit()
        try {
            connection.setComposingText("", 1)
            connection.finishComposingText()
        } finally {
            connection.endBatchEdit()
        }
    }

    fun finishComposing() {
        clearComposingBounds()
        ic?.finishComposingText()
    }

    private fun clearComposingBounds() {
        composingStart = -1
    }

    /**
     * Applies a QuickType cell. Completions replace the typed prefix; next-word
     * predictions may need a leading space after punctuation.
     */
    fun commitSuggestion(suggestion: Suggestion) {
        flushDeletion()
        val connection = ic ?: return
        val text = buildString {
            if (suggestion.leadingSpace) append(' ')
            append(suggestion.commitText)
            if (suggestion.appendSpace) append(' ')
        }
        connection.beginBatchEdit()
        try {
            deleteBeforeCursor(connection, suggestion.replacePrefix)
            connection.commitText(text, 1)
        } finally {
            connection.endBatchEdit()
        }
    }

    private fun deleteBeforeCursor(connection: InputConnection, count: Int) {
        if (count <= 0) return
        if (connection.deleteSurroundingTextInCodePoints(count, 0)) return
        if (connection.deleteSurroundingText(count, 0)) return
        // Last resort for editors that only honour key events.
        repeat(count) {
            sendVirtualKey(connection, KeyEvent.KEYCODE_DEL)
        }
    }

    /**
     * Deletes one grapheme cluster, active selection, or virtual backspace key
     * depending on [editorInfo] and connection state.
     *
     * Returns `true` when key repeat should continue while the Delete key is
     * held, and `false` once the cursor is confirmed at the start of a normal
     * text field.
     */
    fun delete(editorInfo: EditorInfo? = null, isRepeat: Boolean = false): Boolean {
        val connection = ic ?: return false
        val rawKeyInput = isRawKeyInput(editorInfo)
        val selected = if (rawKeyInput) null else connection.getSelectedText(0)
        val before = if (rawKeyInput || !selected.isNullOrEmpty()) {
            null
        } else {
            connection.getTextBeforeCursor(DELETE_CONTEXT, 0)
        }
        val action = resolveDeleteAction(
            isRawKeyInput = rawKeyInput,
            selected = selected,
            before = before,
            trackedSelStart = trackedSelectionStart,
            trackedSelEnd = trackedSelectionEnd,
            isRepeat = isRepeat,
        )
        return when (action) {
            DeleteAction.SendDeleteKey -> {
                sendVirtualKey(connection, KeyEvent.KEYCODE_DEL)
                true
            }
            DeleteAction.ClearSelection -> {
                selected?.let { rememberDeletion(it.toString()) }
                connection.commitText("", 1)
                if (trackedSelectionStart >= 0 && trackedSelectionEnd >= 0) {
                    val collapsed = min(trackedSelectionStart, trackedSelectionEnd)
                    trackedSelectionStart = collapsed
                    trackedSelectionEnd = collapsed
                }
                true
            }
            is DeleteAction.DeleteCluster -> {
                val removed = before?.toString()?.takeLast(action.utf16Length)
                if (removed != null && removed.isNotEmpty()) rememberDeletion(removed)
                val deleted = connection.deleteSurroundingText(action.utf16Length, 0) ||
                    connection.deleteSurroundingTextInCodePoints(action.codePoints, 0)
                if (deleted) {
                    if (trackedSelectionStart >= 0 && trackedSelectionStart == trackedSelectionEnd) {
                        trackedSelectionStart = (trackedSelectionStart - action.utf16Length).coerceAtLeast(0)
                        trackedSelectionEnd = trackedSelectionStart
                    }
                } else {
                    sendVirtualKey(connection, KeyEvent.KEYCODE_DEL)
                }
                true
            }
            DeleteAction.CompatDeleteOnce -> {
                // Safe AOSP LatinIME compatibility ping for custom editors/wrappers
                // that observe deleteSurroundingText(1, 0) at index 0, without
                // leaking a raw KEYCODE_DEL event or starting key repeat.
                connection.deleteSurroundingText(1, 0)
                false
            }
            DeleteAction.NoOp -> false
        }
    }

    /**
     * Ends the current run of deletes. Anything that is not a delete (typing,
     * a candidate, return, cursor movement) seals the run, so a later undo
     * slide restores that run as a whole instead of mixing it with new text.
     */
    private fun flushDeletion() {
        if (pendingDeletion.isEmpty()) return
        deletedRuns.addLast(pendingDeletion.toString())
        pendingDeletion.setLength(0)
        while (deletedRuns.size > DELETION_HISTORY_DEPTH) deletedRuns.removeFirst()
    }

    private fun rememberDeletion(text: String) {
        if (text.isEmpty()) return
        // Deletes walk backwards through the text, so a run is rebuilt by
        // prepending each removed cluster.
        pendingDeletion.insert(0, text)
    }

    /** Restores the last run of characters removed by [delete]. */
    fun undoDelete(): Boolean {
        if (ic == null) return false
        flushDeletion()
        if (deletedRuns.isEmpty()) return false
        commit(deletedRuns.removeLast())
        return true
    }

    /** Wipes the whole editor; used by the up-slide on the hold bubble. */
    fun clearAll(): Boolean {
        val connection = ic ?: return false
        val before = connection.getTextBeforeCursor(CLEAR_CONTEXT, 0)?.length ?: 0
        val after = connection.getTextAfterCursor(CLEAR_CONTEXT, 0)?.length ?: 0
        if (before == 0 && after == 0) {
            // Editors that hide their text from getTextBeforeCursor still
            // honour Select All, which lets the wipe work there too.
            connection.performContextMenuAction(android.R.id.selectAll)
            return connection.commitText("", 1)
        }
        flushDeletion()
        deletedRuns.clear()
        connection.beginBatchEdit()
        try {
            // Selecting everything and committing an empty string is the only
            // way to also drop the text after the cursor. Editors that reject
            // setSelection fall back to the system Select All action.
            if (!connection.setSelection(0, before + after) || !connection.commitText("", 1)) {
                connection.performContextMenuAction(android.R.id.selectAll)
                connection.commitText("", 1)
            }
        } finally {
            connection.endBatchEdit()
        }
        return true
    }

    fun space() {
        commit(" ")
    }

    fun performReturn(editorInfo: EditorInfo?) {
        flushDeletion()
        val connection = ic ?: return
        dispatchReturn(
            behavior = ReturnKey.resolve(editorInfo, chinese = false).behavior,
            performAction = { actionId -> connection.performEditorAction(actionId) },
            commitNewline = { connection.commitText("\n", 1) },
            sendEnterKey = { sendVirtualKey(connection, KeyEvent.KEYCODE_ENTER) },
        )
    }

    /**
     * Moves the editor cursor by one grapheme cluster in [direction] (`< 0`
     * left, `> 0` right).
     *
     * Prefers [InputConnection.setSelection] and clamps at text boundaries so
     * synthetic `KEYCODE_DPAD_LEFT/RIGHT` events cannot escape the editor and
     * shift Android view focus onto neighboring controls when the field is
     * empty or the cursor is already at the start/end. Falls back to
     * touch-mode-preserving DPAD key events only for raw-key editors
     * (`TYPE_NULL`) or connections that reject `setSelection`.
     */
    fun moveCursor(direction: Int, editorInfo: EditorInfo? = null): Boolean {
        flushDeletion()
        if (direction == 0) return false
        val connection = ic ?: return false
        if (isRawKeyInput(editorInfo)) {
            sendDpadKey(connection, direction)
            return true
        }

        val action = resolveCursorMoveForConnection(connection, direction)
        return when (action) {
            CursorMoveAction.ClampAtBoundary -> false
            is CursorMoveAction.SetSelection -> {
                if (connection.setSelection(action.index, action.index)) {
                    trackedSelectionStart = action.index
                    trackedSelectionEnd = action.index
                    true
                } else {
                    // Boundary was already confirmed non-empty; fall back to
                    // touch-mode-safe DPAD for editors that ignore setSelection.
                    sendDpadKey(connection, direction)
                    true
                }
            }
            is CursorMoveAction.SendDpad -> {
                sendDpadKey(connection, action.direction)
                true
            }
        }
    }

    private fun resolveCursorMoveForConnection(
        connection: InputConnection,
        direction: Int,
    ): CursorMoveAction {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val surrounding = connection.getSurroundingText(CURSOR_CONTEXT, CURSOR_CONTEXT, 0)
            if (surrounding != null &&
                surrounding.selectionStart >= 0 &&
                surrounding.selectionEnd >= 0
            ) {
                val text = surrounding.text
                val relStart = min(surrounding.selectionStart, surrounding.selectionEnd)
                    .coerceIn(0, text.length)
                val relEnd = max(surrounding.selectionStart, surrounding.selectionEnd)
                    .coerceIn(0, text.length)
                val before = text.subSequence(0, relStart)
                val selected = text.subSequence(relStart, relEnd)
                val after = text.subSequence(relEnd, text.length)
                val hasOffset = surrounding.offset >= 0
                val absStart = if (hasOffset) surrounding.offset + relStart else trackedSelectionStart
                val absEnd = if (hasOffset) surrounding.offset + relEnd else trackedSelectionEnd
                return resolveCursorMove(
                    direction = direction,
                    isRawKeyInput = false,
                    before = before,
                    selected = selected,
                    after = after,
                    absStart = absStart,
                    absEnd = absEnd,
                    selectionTrusted = hasOffset,
                )
            }
        }

        val selected = connection.getSelectedText(0)
        val before = if (direction < 0) connection.getTextBeforeCursor(CURSOR_CONTEXT, 0) else null
        val after = if (direction > 0) connection.getTextAfterCursor(CURSOR_CONTEXT, 0) else null
        return resolveCursorMove(
            direction = direction,
            isRawKeyInput = false,
            before = before,
            selected = selected,
            after = after,
            absStart = trackedSelectionStart,
            absEnd = trackedSelectionEnd,
            selectionTrusted = false,
        )
    }

    private fun sendDpadKey(connection: InputConnection, direction: Int) {
        val keyCode = if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        sendVirtualKey(connection, keyCode)
    }

    /**
     * Dispatches a standard soft-keyboard down/up key pair matching
     * [InputMethodService.sendDownUpKeyEvents]: valid uptime timestamps,
     * [KeyCharacterMap.VIRTUAL_KEYBOARD], and
     * `FLAG_SOFT_KEYBOARD | FLAG_KEEP_TOUCH_MODE`.
     */
    private fun sendVirtualKey(connection: InputConnection, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        connection.sendKeyEvent(
            KeyEvent(
                now,
                now,
                KeyEvent.ACTION_DOWN,
                keyCode,
                0,
                0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                flags,
            ),
        )
        connection.sendKeyEvent(
            KeyEvent(
                now,
                now,
                KeyEvent.ACTION_UP,
                keyCode,
                0,
                0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                flags,
            ),
        )
    }

    internal sealed interface DeleteAction {
        /** Dispatch a virtual `KEYCODE_DEL` down/up event pair and allow repeat. */
        data object SendDeleteKey : DeleteAction

        /** Replace the active selection via `commitText("", 1)` and allow repeat. */
        data object ClearSelection : DeleteAction

        /** Delete one grapheme cluster before the cursor and allow repeat. */
        data class DeleteCluster(val utf16Length: Int, val codePoints: Int) : DeleteAction

        /**
         * One-shot `deleteSurroundingText(1, 0)` compatibility ping at confirmed
         * `[0, 0]` on initial tap, matching AOSP LatinIME without leaking a raw
         * key event or starting key repeat.
         */
        data object CompatDeleteOnce : DeleteAction

        /** Confirmed start of document during repeat: stop immediately. */
        data object NoOp : DeleteAction
    }

    internal sealed interface CursorMoveAction {
        data object ClampAtBoundary : CursorMoveAction
        data class SetSelection(val index: Int) : CursorMoveAction
        data class SendDpad(val direction: Int) : CursorMoveAction
    }

    internal companion object {
        /** Enough context for any emoji grapheme cluster. */
        const val DELETE_CONTEXT = 64

        /** Longest editor text inspected before Select All wipes it. */
        const val CLEAR_CONTEXT = 100_000

        /** Delete runs kept for the undo slide. */
        const val DELETION_HISTORY_DEPTH = 8

        /** Surrounding text window inspected on each cursor trackpad step. */
        const val CURSOR_CONTEXT = 64

        /** Safe per-IPC chunk size for large clipboard pastes (~8 KB UTF-16). */
        const val COMMIT_CHUNK_SIZE = 4096

        /** Local window around each chunk edge for grapheme-safe splitting. */
        private const val CHUNK_CLUSTER_WINDOW = 64

        /**
         * True when [editorInfo] represents a raw-key / non-rich input field
         * whose [InputType.TYPE_MASK_CLASS] is [InputType.TYPE_NULL] — covering
         * both standard `TYPE_NULL` terminals/games and char-based compatibility
         * hacks (e.g. Termux `enforce-char-based-input`) that omit a class bit.
         */
        internal fun isRawKeyInput(editorInfo: EditorInfo?): Boolean =
            editorInfo != null && isRawKeyInputType(editorInfo.inputType)

        internal fun isRawKeyInputType(inputType: Int): Boolean =
            (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL

        /**
         * Resolves how to execute one backspace press/repeat following Android's
         * `InputConnection` contract and AOSP LatinIME's `InputLogic`:
         * - Raw-key (`TYPE_NULL` class) connections always dispatch `KEYCODE_DEL`
         *   directly without probing `getTextBeforeCursor()`, because terminals
         *   such as Termux use `BaseInputConnection(view, true)` whose cleared
         *   `Editable` returns `""` instead of `null`.
         * - Standard text connections delete active selections or full grapheme
         *   clusters; when `before` is unavailable or cursor position is not
         *   confirmed at `(0, 0)`, they fall back to `KEYCODE_DEL`.
         * - At confirmed `(0, 0)` in a standard text field, an initial tap issues
         *   a safe, non-failing `deleteSurroundingText(1, 0)` compatibility ping
         *   (without starting repeat), and repeat ticks stop immediately.
         */
        internal fun resolveDeleteAction(
            isRawKeyInput: Boolean,
            selected: CharSequence?,
            before: CharSequence?,
            trackedSelStart: Int,
            trackedSelEnd: Int,
            isRepeat: Boolean,
        ): DeleteAction {
            if (isRawKeyInput) return DeleteAction.SendDeleteKey
            if (!selected.isNullOrEmpty()) return DeleteAction.ClearSelection
            if (before == null) return DeleteAction.SendDeleteKey
            if (before.isNotEmpty()) {
                // Delete the whole grapheme cluster: skin-tone, ZWJ and flag
                // emoji span several code points and splitting one corrupts it.
                val clusterLength = GraphemeText.lastClusterLength(before)
                if (clusterLength > 0) {
                    val start = (before.length - clusterLength).coerceAtLeast(0)
                    val codePoints = Character.codePointCount(before, start, before.length)
                    return DeleteAction.DeleteCluster(
                        utf16Length = clusterLength,
                        codePoints = codePoints,
                    )
                }
            }
            val confirmedAtStart = trackedSelStart == 0 && trackedSelEnd == 0
            if (!confirmedAtStart) return DeleteAction.SendDeleteKey
            return if (isRepeat) DeleteAction.NoOp else DeleteAction.CompatDeleteOnce
        }

        /**
         * Resolves how to execute one cursor trackpad step without letting
         * unhandled DPAD key events escape the editor and steal view focus.
         */
        internal fun resolveCursorMove(
            direction: Int,
            isRawKeyInput: Boolean,
            before: CharSequence?,
            selected: CharSequence?,
            after: CharSequence?,
            absStart: Int,
            absEnd: Int,
            selectionTrusted: Boolean,
        ): CursorMoveAction {
            if (direction == 0) return CursorMoveAction.ClampAtBoundary
            if (isRawKeyInput) return CursorMoveAction.SendDpad(direction)

            val hasAbs = absStart >= 0 && absEnd >= 0
            val minSel = if (hasAbs) min(absStart, absEnd) else -1
            val maxSel = if (hasAbs) max(absStart, absEnd) else -1
            val hasSelectedText = !selected.isNullOrEmpty()
            val hasTrustedSelectionSpan = selectionTrusted && hasAbs && minSel != maxSel

            if (hasSelectedText || hasTrustedSelectionSpan) {
                return if (hasAbs && minSel != maxSel) {
                    CursorMoveAction.SetSelection(if (direction < 0) minSel else maxSel)
                } else {
                    CursorMoveAction.SendDpad(direction)
                }
            }

            if (direction < 0) {
                if (before != null && before.isEmpty()) return CursorMoveAction.ClampAtBoundary
                if (before == null) {
                    return if (selectionTrusted && hasAbs && minSel == 0) {
                        CursorMoveAction.ClampAtBoundary
                    } else {
                        CursorMoveAction.SendDpad(direction)
                    }
                }
                val step = GraphemeText.lastClusterLength(before)
                val consistent = hasAbs && minSel == maxSel &&
                    (selectionTrusted || minSel >= before.length)
                return if (consistent) {
                    CursorMoveAction.SetSelection((minSel - step).coerceAtLeast(0))
                } else {
                    CursorMoveAction.SendDpad(direction)
                }
            } else {
                if (after != null && after.isEmpty()) return CursorMoveAction.ClampAtBoundary
                if (after == null) return CursorMoveAction.SendDpad(direction)
                val step = GraphemeText.firstClusterLength(after)
                val consistent = hasAbs && minSel == maxSel &&
                    (selectionTrusted || before == null || minSel >= before.length)
                return if (consistent) {
                    CursorMoveAction.SetSelection(maxSel + step)
                } else {
                    CursorMoveAction.SendDpad(direction)
                }
            }
        }

        /** Dispatches a resolved [ReturnKey.Behavior] to the concrete IME callbacks. */
        internal fun dispatchReturn(
            behavior: ReturnKey.Behavior,
            performAction: (Int) -> Unit,
            commitNewline: () -> Unit,
            sendEnterKey: () -> Unit,
        ) {
            when (behavior) {
                is ReturnKey.Behavior.PerformAction -> performAction(behavior.actionId)
                ReturnKey.Behavior.CommitNewline -> commitNewline()
                ReturnKey.Behavior.SendEnterKey -> sendEnterKey()
            }
        }

        /**
         * Returns the exclusive end offset for the next commit chunk starting
         * at [start], aligned to a grapheme cluster boundary so surrogate pairs
         * and multi-codepoint emoji are never split across `commitText` calls.
         */
        fun nextCommitChunkEnd(
            text: String,
            start: Int,
            maxChunkSize: Int = COMMIT_CHUNK_SIZE,
        ): Int {
            val safeChunk = max(1, maxChunkSize)
            if (text.length - start <= safeChunk) return text.length
            val limit = start + safeChunk
            val windowStart = max(start, limit - CHUNK_CLUSTER_WINDOW)
            val windowEnd = min(text.length, limit + CHUNK_CLUSTER_WINDOW)
            val localEnd = GraphemeText.floorClusterBoundary(
                text.substring(windowStart, windowEnd),
                limit - windowStart,
            )
            val candidate = windowStart + localEnd
            if (candidate > start) return candidate
            // Pathological single cluster exceeding the window: avoid splitting a surrogate pair.
            return if (limit - 1 > start && Character.isHighSurrogate(text[limit - 1])) {
                limit - 1
            } else {
                limit
            }
        }
    }
}
