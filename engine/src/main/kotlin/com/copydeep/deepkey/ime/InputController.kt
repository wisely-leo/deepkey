package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.spi.EditorGateway
import com.copydeep.deepkey.core.text.GraphemeText

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.ime.prediction.Suggestion
import kotlin.math.max
import kotlin.math.min

class InputController(
    private val connectionProvider: () -> InputConnection?,
) : EditorGateway {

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
    private var trackedCandidatesStart = -1
    private var trackedCandidatesEnd = -1
    private var expectedCommitSel = -1
    private var expectedCommitArmed = false

    fun onSelectionChanged(
        start: Int,
        end: Int,
        candidatesStart: Int = -1,
        candidatesEnd: Int = -1,
    ) {
        if (start >= 0 && end >= 0) {
            trackedSelectionStart = start
            trackedSelectionEnd = end
            if (candidatesStart >= 0 && candidatesEnd >= candidatesStart) {
                trackedCandidatesStart = candidatesStart
                trackedCandidatesEnd = candidatesEnd
            } else {
                trackedCandidatesStart = -1
                trackedCandidatesEnd = -1
            }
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
        trackedCandidatesStart = -1
        trackedCandidatesEnd = -1
        clearExpectedSelectionEcho()
    }

    /** Arms single-use selection-echo suppression once a post-commit refresh has completed. */
    fun armCommitSelectionEcho() {
        if (expectedCommitSel >= 0) {
            expectedCommitArmed = true
        }
    }

    fun clearExpectedSelectionEcho() {
        expectedCommitSel = -1
        expectedCommitArmed = false
    }

    /**
     * Returns `true` when [selStart]/[selEnd] is the exact non-composing echo
     * of our just-refreshed [commit] (always clears the single-use expectation).
     */
    fun consumeExpectedSelectionEcho(
        selStart: Int,
        selEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ): Boolean {
        val matched = expectedCommitArmed &&
            expectedCommitSel >= 0 &&
            candidatesStart < 0 &&
            candidatesEnd < 0 &&
            selStart == expectedCommitSel &&
            selEnd == expectedCommitSel
        clearExpectedSelectionEcho()
        return matched
    }

    /**
     * Absolute caret offset the editor last reported, or -1 when unknown.
     * Used by the spacebar trackpad to ask the editor for character bounds
     * around the caret before a preview-cursor drag starts.
     */
    val cursorIndex: Int
        get() = trackedSelectionStart

    /**
     * True when the editor last reported a selection that is not collapsed,
     * in either direction (select-all included). Read from the same
     * `onUpdateSelection` report as [cursorIndex], so it costs no IPC.
     */
    val hasSelection: Boolean
        get() = trackedSelectionStart >= 0 &&
            trackedSelectionEnd >= 0 &&
            trackedSelectionStart != trackedSelectionEnd

    /**
     * Puts the editor caret [offset] characters into the marked text. Standard
     * editors keep the composing span when only the selection moves, which lets
     * the user edit the pinyin with the real caret instead of a drawn marker.
     * Returns false when the editor has not reported a composing span yet.
     */
    override fun selectInComposing(offset: Int, composingLength: Int): Boolean {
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
     *
     * Any live selection is collapsed through the drop: editors in Android's
     * selection mode (`META_SELECTING`) answer a collapsed `setSelection` with
     * `Selection.extendSelection`, which only moves the selection edge instead
     * of replacing the selection with a caret. Clearing the meta state first
     * makes the same call collapse the selection, so a drop always lands as a
     * caret even when text was selected (select-all included).
     */
    fun setCursorAt(index: Int): Boolean {
        flushDeletion()
        if (index < 0) return false
        val connection = ic ?: return false
        if (hasSelection) {
            runCatching { connection.clearMetaKeyStates(META_SELECTING) }
        }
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
    override fun markComposingRange(start: Int, end: Int, text: String, caret: Int): Boolean {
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
    override fun textAround(start: Int, end: Int): String? {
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

    override fun textBeforeCursor(maxChars: Int): CharSequence? =
        ic?.getTextBeforeCursor(maxChars, 0)

    override fun commit(text: String) {
        flushDeletion()
        clearComposingBounds()
        val connection = ic ?: return
        val prevStart = trackedSelectionStart
        val prevEnd = trackedSelectionEnd
        val prevCandStart = trackedCandidatesStart
        val prevCandEnd = trackedCandidatesEnd
        resetSelection()
        if (text.length <= COMMIT_CHUNK_SIZE) {
            if (prevStart >= 0 && prevStart == prevEnd && text.isNotEmpty()) {
                val baseOffset = if (prevCandStart >= 0 && prevCandEnd >= prevCandStart) {
                    prevCandStart
                } else {
                    prevStart
                }
                expectedCommitSel = baseOffset + text.length
            }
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
    override fun batchEdit(block: () -> Unit) {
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
    override fun setComposingText(text: String) {
        flushDeletion()
        resetSelection()
        ic?.setComposingText(text, 1)
    }

    /**
     * Re-enters composition for [text] after a configuration change. The
     * [existingText] may still be marked as composing, or it may have been
     * committed as literal text by the old input view (including provisional
     * T9 echo text that differs from rebuilt [text]); remove it first so
     * selecting a candidate replaces it instead of appending.
     */
    override fun replaceWithComposing(text: String, existingText: String) {
        tryReplaceWithComposing(text, existingText)
    }

    override fun tryReplaceWithComposing(text: String, existingText: String): Boolean {
        flushDeletion()
        if (text.isEmpty()) return false
        val connection = ic ?: return false
        resetSelection()
        connection.beginBatchEdit()
        try {
            // End any still-active composing span before deleting: AOSP
            // BaseInputConnection.deleteSurroundingText() skips the composing
            // span and would otherwise delete committed text preceding it.
            connection.finishComposingText()
            if (existingText.isNotEmpty()) {
                val before = connection.getTextBeforeCursor(existingText.length, 0)?.toString()
                if (before != existingText) return false
                val deleted = connection.deleteSurroundingText(existingText.length, 0) ||
                    connection.deleteSurroundingTextInCodePoints(
                        existingText.codePointCount(0, existingText.length),
                        0,
                    )
                if (!deleted) return false
            }
            return connection.setComposingText(text, 1)
        } finally {
            connection.endBatchEdit()
        }
    }

    /** Removes an empty composing span after the buffer has been cleared. */
    override fun clearComposing() {
        flushDeletion()
        clearComposingBounds()
        val connection = ic ?: return
        resetSelection()
        connection.beginBatchEdit()
        try {
            connection.setComposingText("", 1)
            connection.finishComposingText()
        } finally {
            connection.endBatchEdit()
        }
    }

    override fun finishComposing() {
        clearComposingBounds()
        trackedCandidatesStart = -1
        trackedCandidatesEnd = -1
        clearExpectedSelectionEcho()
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
        resetSelection()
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
        val selected: CharSequence?
        val before: CharSequence?
        var effectiveSelStart = trackedSelectionStart
        var effectiveSelEnd = trackedSelectionEnd
        if (rawKeyInput) {
            selected = null
            before = null
        } else {
            val extracted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                connection.getSurroundingText(DELETE_CONTEXT, 0, 0)?.let {
                    extractSurroundingForDelete(it.text, it.selectionStart, it.selectionEnd, it.offset)
                }
            } else {
                null
            }
            if (extracted != null) {
                selected = extracted.selected
                before = extracted.before
                if (extracted.absStart >= 0 && extracted.absEnd >= 0) {
                    effectiveSelStart = extracted.absStart
                    effectiveSelEnd = extracted.absEnd
                }
            } else {
                selected = connection.getSelectedText(0)
                before = if (!selected.isNullOrEmpty()) {
                    null
                } else {
                    connection.getTextBeforeCursor(DELETE_CONTEXT, 0)
                }
            }
        }
        val action = resolveDeleteAction(
            isRawKeyInput = rawKeyInput,
            selected = selected,
            before = before,
            trackedSelStart = effectiveSelStart,
            trackedSelEnd = effectiveSelEnd,
            isRepeat = isRepeat,
        )
        return when (action) {
            DeleteAction.SendDeleteKey -> {
                resetSelection()
                sendVirtualKey(connection, KeyEvent.KEYCODE_DEL)
                true
            }
            DeleteAction.ClearSelection -> {
                selected?.let { rememberDeletion(it.toString()) }
                clearExpectedSelectionEcho()
                trackedCandidatesStart = -1
                trackedCandidatesEnd = -1
                connection.commitText("", 1)
                if (effectiveSelStart >= 0 && effectiveSelEnd >= 0 && effectiveSelStart != effectiveSelEnd) {
                    val collapsed = min(effectiveSelStart, effectiveSelEnd)
                    trackedSelectionStart = collapsed
                    trackedSelectionEnd = collapsed
                } else {
                    resetSelection()
                }
                true
            }
            is DeleteAction.DeleteCluster -> {
                val removed = before?.toString()?.takeLast(action.utf16Length)
                if (removed != null && removed.isNotEmpty()) rememberDeletion(removed)
                clearExpectedSelectionEcho()
                trackedCandidatesStart = -1
                trackedCandidatesEnd = -1
                val deleted = connection.deleteSurroundingText(action.utf16Length, 0) ||
                    connection.deleteSurroundingTextInCodePoints(action.codePoints, 0)
                if (deleted) {
                    if (effectiveSelStart >= 0 && effectiveSelStart == effectiveSelEnd) {
                        trackedSelectionStart = (effectiveSelStart - action.utf16Length).coerceAtLeast(0)
                        trackedSelectionEnd = trackedSelectionStart
                    }
                } else {
                    resetSelection()
                    sendVirtualKey(connection, KeyEvent.KEYCODE_DEL)
                }
                true
            }
            DeleteAction.CompatDeleteOnce -> {
                clearExpectedSelectionEcho()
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

    /**
     * Wipes the whole editor; used by the up-slide on the hold bubble. The
     * wiped text is kept as one deletion run so the undo-delete gesture puts
     * it back.
     */
    fun clearAll(): Boolean {
        val connection = ic ?: return false
        // BaseInputConnection.commitText() replaces a live composing region
        // instead of the selection, so an active pinyin buffer would be the
        // only thing wiped. Commit the composing text first: the characters
        // stay in the editor and are deleted below with the rest.
        connection.finishComposingText()
        val before = connection.getTextBeforeCursor(CLEAR_CONTEXT, 0)
        val after = connection.getTextAfterCursor(CLEAR_CONTEXT, 0)
        val beforeLen = before?.length ?: 0
        val afterLen = after?.length ?: 0
        // Only remember text that was read in full; a capped window cannot be
        // restored faithfully, so undo history stays empty for it.
        val cleared = if (
            before != null && after != null &&
            beforeLen < CLEAR_CONTEXT && afterLen < CLEAR_CONTEXT
        ) {
            before.toString() + after.toString()
        } else {
            null
        }
        var selectedByAction: String? = null
        val wipeBySelectAll: () -> Boolean = {
            wipeAttempt(
                connection,
                verifiedByAttempt = { selectedByAction != null },
            ) {
                // A rejected Select All leaves the caret untouched; committing
                // an empty text there would "succeed" without deleting anything.
                if (!connection.performContextMenuAction(android.R.id.selectAll)) {
                    return@wipeAttempt false
                }
                selectedByAction = connection.getSelectedText(0)
                    ?.toString()
                    ?.takeIf { it.isNotEmpty() }
                connection.commitText("", 1)
            }
        }
        val wiped = when {
            // Editors that hide their text from getTextBeforeCursor still
            // honour Select All, which lets the wipe work there too.
            beforeLen == 0 && afterLen == 0 -> wipeBySelectAll()
            // One side unreadable: the offsets may not cover the document,
            // so the system Select All action is tried first.
            before == null || after == null -> (
                wipeBySelectAll() ||
                    wipeReadableText(connection, before, after, beforeLen, afterLen)
                )
            else -> wipeReadableText(connection, before, after, beforeLen, afterLen)
        }
        if (!wiped) return false
        flushDeletion()
        deletedRuns.clear()
        val remembered = cleared ?: selectedByAction
        if (remembered != null) rememberCleared(remembered)
        return true
    }

    /**
     * Wipes a document whose text window was readable. Selection + commit is
     * the normal path, the system Select All action covers connections that
     * reject setSelection, and deleteSurroundingText covers connections that
     * ignore both selection and an empty commit. Each attempt is verified
     * against the text the connection still reports, because some editors
     * return true while doing nothing.
     */
    private fun wipeReadableText(
        connection: InputConnection,
        before: CharSequence?,
        after: CharSequence?,
        beforeLen: Int,
        afterLen: Int,
    ): Boolean {
        val totalLen = beforeLen + afterLen
        // A window that was readable before the wipe must read back empty;
        // sides the editor hides stay unverifiable and are not counted.
        val verifyReadableSides: () -> Boolean = {
            readableSidesEmptied(
                connection = connection,
                beforeUnreadable = before == null,
                afterUnreadable = after == null,
            )
        }
        if (
            wipeAttempt(connection, verifiedByAttempt = verifyReadableSides) {
                connection.setSelection(0, totalLen) && connection.commitText("", 1)
            }
        ) {
            return true
        }
        if (
            wipeAttempt(connection, verifiedByAttempt = verifyReadableSides) {
                connection.performContextMenuAction(android.R.id.selectAll) &&
                    connection.commitText("", 1)
            }
        ) {
            return true
        }
        val beforeCodePoints = before?.let { Character.codePointCount(it, 0, it.length) } ?: beforeLen
        val afterCodePoints = after?.let { Character.codePointCount(it, 0, it.length) } ?: afterLen
        return wipeAttempt(connection, verifiedByAttempt = verifyReadableSides) {
            connection.setSelection(beforeLen, beforeLen)
            connection.deleteSurroundingText(beforeLen, afterLen) ||
                connection.deleteSurroundingTextInCodePoints(beforeCodePoints, afterCodePoints)
        }
    }

    /**
     * Confirms a wipe against the sides the connection exposed before it: every
     * readable side must now read back empty, and at least one side must have
     * been readable at all (otherwise there is nothing to verify against).
     */
    private fun readableSidesEmptied(
        connection: InputConnection,
        beforeUnreadable: Boolean,
        afterUnreadable: Boolean,
    ): Boolean {
        if (beforeUnreadable && afterUnreadable) return false
        connection.setSelection(0, 0)
        if (!beforeUnreadable) {
            val before = connection.getTextBeforeCursor(1, 0) ?: return false
            if (before.isNotEmpty()) return false
        }
        if (!afterUnreadable) {
            val after = connection.getTextAfterCursor(1, 0) ?: return false
            if (after.isNotEmpty()) return false
        }
        return true
    }

    /**
     * Runs one wipe attempt inside a batch edit and checks whether it took.
     *
     * An editor that hides its text cannot be read back to confirm the wipe
     * ([documentEmptied] returns null). Such an attempt only counts as a
     * success when [verifiedByAttempt] proves text was actually selected, so
     * a rejected Select All can never be reported as a successful wipe.
     */
    private fun wipeAttempt(
        connection: InputConnection,
        verifiedByAttempt: () -> Boolean = { false },
        attempt: () -> Boolean,
    ): Boolean {
        var accepted = false
        connection.beginBatchEdit()
        try {
            accepted = attempt()
        } finally {
            connection.endBatchEdit()
        }
        if (!accepted) return false
        return when (documentEmptied(connection)) {
            true -> true
            false -> false
            null -> verifiedByAttempt()
        }
    }

    /**
     * True when the editor reports no text around the caret, false when
     * readable text remains, and null when the connection hides its text.
     * The selection is collapsed first: while a full-range selection is active
     * getTextAfterCursor() returns "" even though text is still there.
     */
    private fun documentEmptied(connection: InputConnection): Boolean? {
        connection.setSelection(0, 0)
        val before = connection.getTextBeforeCursor(1, 0)
        val after = connection.getTextAfterCursor(1, 0)
        if (before == null || after == null) return null
        return before.isEmpty() && after.isEmpty()
    }

    /** Records a whole-document wipe as the newest undo run. */
    private fun rememberCleared(text: String) {
        if (text.isEmpty()) return
        deletedRuns.addLast(text)
        while (deletedRuns.size > DELETION_HISTORY_DEPTH) deletedRuns.removeFirst()
    }

    override fun space() {
        commit(" ")
    }

    fun performReturn(editorInfo: EditorInfo?) {
        flushDeletion()
        val connection = ic ?: return
        dispatchReturn(
            behavior = ReturnKey.resolve(editorInfo).behavior,
            performAction = { actionId -> connection.performEditorAction(actionId) },
            commitNewline = {
                resetSelection()
                connection.commitText("\n", 1)
            },
            sendEnterKey = {
                resetSelection()
                sendVirtualKey(connection, KeyEvent.KEYCODE_ENTER)
            },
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
            resetSelection()
            sendDpadKey(connection, direction)
            return true
        }

        val action = resolveCursorMoveForConnection(connection, direction)
        return when (action) {
            CursorMoveAction.ClampAtBoundary -> false
            is CursorMoveAction.SetSelection -> {
                if (connection.setSelection(action.index, action.index)) {
                    clearExpectedSelectionEcho()
                    trackedCandidatesStart = -1
                    trackedCandidatesEnd = -1
                    trackedSelectionStart = action.index
                    trackedSelectionEnd = action.index
                    true
                } else {
                    // Boundary was already confirmed non-empty; fall back to
                    // touch-mode-safe DPAD for editors that ignore setSelection.
                    resetSelection()
                    sendDpadKey(connection, direction)
                    true
                }
            }
            is CursorMoveAction.SendDpad -> {
                resetSelection()
                sendDpadKey(connection, action.direction)
                true
            }
        }
    }

    internal fun resolveCursorMoveForConnection(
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
        val before = if (direction < 0 || trackedSelectionStart >= 0) {
            connection.getTextBeforeCursor(CURSOR_CONTEXT, 0)
        } else {
            null
        }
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

    internal data class DeleteContext(
        val selected: CharSequence?,
        val before: CharSequence?,
        val absStart: Int = -1,
        val absEnd: Int = -1,
    )

    companion object {
        /** Enough context for any emoji grapheme cluster. */
        const val DELETE_CONTEXT = 64

        /** Longest editor text inspected before Select All wipes it. */
        const val CLEAR_CONTEXT = 100_000

        /** Delete runs kept for the undo slide. */
        const val DELETION_HISTORY_DEPTH = 8

        /** Surrounding text window inspected on each cursor trackpad step. */
        const val CURSOR_CONTEXT = 64

        /**
         * `MetaKeyKeyListener.META_SELECTING` is @hide; the value is kept here
         * because `InputConnection.clearMetaKeyStates` takes the plain bit
         * mask. While the bit is set, `BaseInputConnection.setSelection(i, i)`
         * extends the existing selection instead of collapsing it.
         */
        const val META_SELECTING = 0x800

        /** Safe per-IPC chunk size for large clipboard pastes (~8 KB UTF-16). */
        const val COMMIT_CHUNK_SIZE = 4096

        /** Local window around each chunk edge for grapheme-safe splitting. */
        private const val CHUNK_CLUSTER_WINDOW = 64

        /**
         * True when [editorInfo] represents a raw-key / non-rich input field
         * (bare `TYPE_NULL` terminals/games or classless password compat hacks
         * such as Termux `0x00080090`), excluding malformed classless text
         * fields carrying text-exclusive flags (e.g. `0x20000`).
         */
        internal fun isRawKeyInput(editorInfo: EditorInfo?): Boolean =
            editorInfo != null && isRawKeyInputType(editorInfo.inputType)

        internal fun isRawKeyInputType(inputType: Int): Boolean =
            EditorFieldProfile.from(inputType).isRawKeyInput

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
            // `before` is known to be empty here: nothing sits before the
            // caret. A held repeat must stop instead of dispatching a key
            // event (and its haptic tick) on every tick for text that is not
            // there. The first press may still probe once with KEYCODE_DEL
            // when the selection is unconfirmed (rich-text block boundary,
            // custom InputConnection).
            if (before.isEmpty() && isRepeat) return DeleteAction.NoOp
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
                    (selectionTrusted || (before != null && minSel >= before.length))
                return if (consistent) {
                    CursorMoveAction.SetSelection(maxSel + step)
                } else {
                    CursorMoveAction.SendDpad(direction)
                }
            }
        }

        /** Dispatches a resolved [ReturnKey.Behavior] to the concrete IME callbacks. */
        fun dispatchReturn(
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
            var windowStart = max(start, limit - CHUNK_CLUSTER_WINDOW)
            // Back up to a safe cluster start so surrogate pairs, Regional Indicator
            // runs, ZWJ chains, and combining marks spanning the 64-char window edge
            // are never sliced mid-cluster.
            while (windowStart > start) {
                if (Character.isLowSurrogate(text[windowStart])) {
                    windowStart--
                    continue
                }
                val cpAt = Character.codePointAt(text, windowStart)
                val cpBefore = Character.codePointBefore(text, windowStart)
                val joinedAcrossEdge = isClusterExtendOrJoiner(cpAt) ||
                    cpBefore == ZWJ_CODE_POINT ||
                    (isRegionalIndicator(cpAt) && isRegionalIndicator(cpBefore))
                if (!joinedAcrossEdge) break
                windowStart -= Character.charCount(cpBefore)
            }
            val windowEnd = min(text.length, limit + CHUNK_CLUSTER_WINDOW)
            val localEnd = GraphemeText.floorClusterBoundary(
                text.substring(windowStart, windowEnd),
                limit - windowStart,
            )
            val candidate = windowStart + localEnd
            if (candidate > start) return candidate
            // Pathological single cluster exceeding maxChunkSize (or maxChunkSize == 1
            // on a supplementary code point): never split a UTF-16 surrogate pair.
            if (Character.isHighSurrogate(text[limit - 1]) &&
                limit < text.length &&
                Character.isLowSurrogate(text[limit])
            ) {
                return if (limit - 1 > start) limit - 1 else min(text.length, limit + 1)
            }
            return limit
        }

        /** Extracts (selected, before, absStart, absEnd) from a single API 31+ SurroundingText payload, or null if bounds are unknown. */
        internal fun extractSurroundingForDelete(
            text: CharSequence,
            selectionStart: Int,
            selectionEnd: Int,
            offset: Int = -1,
        ): DeleteContext? {
            if (selectionStart < 0 || selectionEnd < 0) return null
            val length = text.length
            val start = min(selectionStart, selectionEnd).coerceIn(0, length)
            val end = max(selectionStart, selectionEnd).coerceIn(0, length)
            val absStart = if (offset >= 0) offset + start else -1
            val absEnd = if (offset >= 0) offset + end else -1
            return if (end > start) {
                DeleteContext(
                    selected = text.subSequence(start, end),
                    before = null,
                    absStart = absStart,
                    absEnd = absEnd,
                )
            } else {
                DeleteContext(
                    selected = null,
                    before = text.subSequence(0, start),
                    absStart = absStart,
                    absEnd = absEnd,
                )
            }
        }

        private const val ZWJ_CODE_POINT = 0x200D

        private fun isClusterExtendOrJoiner(codePoint: Int): Boolean {
            if (codePoint == ZWJ_CODE_POINT ||
                codePoint == 0xFE0E ||
                codePoint == 0xFE0F ||
                codePoint in 0x1F3FB..0x1F3FF ||
                codePoint in 0xE0020..0xE007F
            ) {
                return true
            }
            val type = Character.getType(codePoint)
            return type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
        }

        private fun isRegionalIndicator(codePoint: Int): Boolean =
            codePoint in 0x1F1E6..0x1F1FF
    }
}
