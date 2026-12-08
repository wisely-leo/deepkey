package com.copydeep.deepkey.ime

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.ime.prediction.Suggestion
import kotlin.math.max
import kotlin.math.min

class InputController(private val service: InputMethodService) {

    private val ic: InputConnection?
        get() = service.currentInputConnection

    fun commit(text: String) {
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

    /** Shows or replaces the pinyin buffer as marked text in the editor. */
    fun setComposingText(text: String) {
        ic?.setComposingText(text, 1)
    }

    /**
     * Re-enters composition for [text] after a configuration change. The text
     * may still be marked as composing, or it may have been committed as
     * literal text by the old input view; remove it first so selecting a
     * candidate replaces it instead of appending.
     */
    fun replaceWithComposing(text: String) {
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
        ic?.finishComposingText()
    }

    /**
     * Applies a QuickType cell. Completions replace the typed prefix; next-word
     * predictions may need a leading space after punctuation.
     */
    fun commitSuggestion(suggestion: Suggestion) {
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
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        }
    }

    fun delete(): Boolean {
        val connection = ic ?: return false
        // If text is currently selected (including Select All starting at 0),
        // delete the selection instead of trying to delete before it.
        if (!connection.getSelectedText(0).isNullOrEmpty()) {
            connection.commitText("", 1)
            return true
        }
        val before = connection.getTextBeforeCursor(DELETE_CONTEXT, 0) ?: return false
        if (before.isEmpty()) return false
        // Delete the whole grapheme cluster: skin-tone, ZWJ and flag emoji are
        // made of several code points, and removing one leaves a different
        // emoji behind.
        val clusterLength = GraphemeText.lastClusterLength(before)
        if (clusterLength <= 0) return false
        if (connection.deleteSurroundingText(clusterLength, 0)) return true
        val cluster = before.toString().takeLast(clusterLength)
        val codePoints = cluster.codePointCount(0, cluster.length)
        if (connection.deleteSurroundingTextInCodePoints(codePoints, 0)) return true
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        return true
    }

    fun space() {
        commit(" ")
    }

    fun performReturn(editorInfo: EditorInfo?) {
        val connection = ic ?: return
        dispatchReturn(
            behavior = ReturnKey.resolve(editorInfo, chinese = false).behavior,
            performAction = { actionId -> connection.performEditorAction(actionId) },
            commitNewline = { connection.commitText("\n", 1) },
            sendEnterKey = { service.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER) },
        )
    }

    fun moveCursor(direction: Int) {
        val connection = ic ?: return
        val key = if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    internal companion object {
        /** Enough context for any emoji grapheme cluster. */
        const val DELETE_CONTEXT = 64

        /** Safe per-IPC chunk size for large clipboard pastes (~8 KB UTF-16). */
        const val COMMIT_CHUNK_SIZE = 4096

        /** Local window around each chunk edge for grapheme-safe splitting. */
        private const val CHUNK_CLUSTER_WINDOW = 64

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
