package com.copydeep.deepkey.ime

import android.os.Handler
import com.copydeep.deepkey.ime.chinese.ChineseEngine
import com.copydeep.deepkey.ime.chinese.ComposingCaret
import com.copydeep.deepkey.ime.chinese.ComposingState
import com.copydeep.deepkey.ime.chinese.PinyinSegmentation
import com.copydeep.deepkey.ime.chinese.T9CaretMap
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
    private val onComposingSpanEnded: () -> Unit = {},
) {

    private var currentFieldKey: EditorFieldKey? = null
    private var pendingComposition: ComposingState? = null
    private var pendingFieldKey: EditorFieldKey? = null
    private var lastComposingText: String? = null
    /**
     * Insertion point inside the pinyin buffer (letters), or null when the edit
     * point sits at the end (the normal append case). The editor cannot host a
     * cursor inside marked text, so the keyboard keeps this one itself.
     */
    private var composingCaret: Int? = null
    /**
     * Nine-key digit insertion point in [ComposingState.rawBuffer] (raw tokens),
     * or null at the end. Kept separately because T9 raw tokens (`2`-`9`) are
     * not letters: the same position cannot be expressed as a letter index.
     */
    private var t9Caret: Int? = null
    /**
     * True while the nine-key path owns the buffer. That path already builds
     * its own reading with separators, and the editor must show exactly the
     * spelling rime received, so the QWERTY display pass stays off.
     */
    private var t9Composing = false
    /**
     * True once the editor proved it keeps the marked text alive while its own
     * caret sits inside it. The pinyin chip is then unnecessary: the real caret
     * is visible in the input field.
     */
    private var editorCaretMode = false
    /** Waiting for the editor to confirm the first inside-composition move. */
    private var editorCaretProbe = false
    /** The editor ended the composition on that probe; stop probing it. */
    private var editorCaretRejected = false
    /** Absolute bounds of the marked text as last reported by the editor. */
    private var composingBounds: Pair<Int, Int>? = null
    /**
     * Notified with the letter index when a caret move reported by the editor is
     * adopted. The nine-key path keeps its own digit insertion point, so it has
     * to hear about taps that land inside the pinyin.
     */
    var onComposingCaretMoved: ((Int) -> Unit)? = null
    private var configurationChangeInProgress = false

    private val clearConfigurationChange = Runnable {
        configurationChangeInProgress = false
    }

    private val clearPendingComposition = Runnable {
        clearPending()
    }
    /**
     * Editors that ignore a selection inside marked text never answer; after
     * this delay the keyboard stops waiting and edits the buffer directly.
     */
    private val finishEditorCaretProbe = Runnable {
        if (!editorCaretProbe) return@Runnable
        editorCaretProbe = false
        editorCaretRejected = true
    }

    /**
     * Moves the insertion point inside the unfinished pinyin instead of the
     * editor selection. Returns true while a composition exists: the caller must
     * then leave the editor cursor alone, because moving it would finish the
     * marked text and turn the pinyin into literal letters.
     */
    fun moveComposingCaret(direction: Int): Boolean {
        if (!isChineseMode()) return false
        // The nine-key path moves its digit insertion point instead: the raw
        // token buffer is edited directly and rime re-expands the reading.
        if (t9Composing) return moveT9Caret(direction)
        val state = sessionProvider()?.chineseComposing ?: return false
        val length = ComposingCaret.letterCount(state.text)
        if (length <= 0) return false
        val current = composingCaret ?: length
        val next = ComposingCaret.move(current, length, direction)
        if (next == current) return true
        if (placeEditorCaret(next)) return true
        // The editor cannot host a caret inside its marked text. The insertion
        // point still lives in the buffer: the next edit lands there even
        // though no caret of its own can be shown for it.
        composingCaret = next
        return true
    }

    /**
     * Wants the insertion point at [letterIndex] inside the pinyin, preferring
     * the editor's own caret: standard editors keep the marked text alive when
     * only the selection moves, so the user edits the pinyin in the input field.
     *
     * Returns true when the real caret owns the position, false when the editor
     * refuses and the caller has to edit the buffer without a visible caret.
     */
    fun placeEditorCaret(letterIndex: Int): Boolean {
        if (!isChineseMode() || editorCaretRejected) return false
        val state = sessionProvider()?.chineseComposing ?: return false
        val buffer = state.text
        if (buffer.isEmpty()) return false
        val target = letterIndex.coerceIn(0, ComposingCaret.letterCount(buffer))
        composingCaret = target
        val display = displayComposing(buffer)
        return placeEditorCaretAt(display, ComposingCaret.splitIndex(display, target))
    }

    /**
     * Places the editor caret at [offset] inside [display]. The first inside
     * move probes the editor: only a caret strictly between the marked-text
     * bounds proves that the composition survives a selection move.
     */
    private fun placeEditorCaretAt(display: String, offset: Int): Boolean {
        if (!isChineseMode() || editorCaretRejected) return false
        if (editorCaretMode || editorCaretProbe) {
            // Already proven (or still probing): every step is just another
            // selection move inside the marked text.
            moveEditorCaretAt(display, offset)
            return true
        }
        if (!moveEditorCaretAt(display, offset)) return false
        editorCaretProbe = true
        handler.removeCallbacks(finishEditorCaretProbe)
        handler.postDelayed(finishEditorCaretProbe, EDITOR_CARET_PROBE_MS)
        return true
    }

    /**
     * Mirrors the editor's own selection back into the pinyin buffer. The caller
     * forwards every `onUpdateSelection`; `candidatesStart/End` are the absolute
     * bounds the editor reports for the marked text, or -1 when it ended it.
     */
    fun onEditorSelection(selStart: Int, candidatesStart: Int, candidatesEnd: Int) {
        if (!isChineseMode()) return
        val state = sessionProvider()?.chineseComposing
        if (state == null || state.text.isEmpty()) {
            composingBounds = null
            return
        }
        if (candidatesStart >= 0 && candidatesEnd >= candidatesStart) {
            composingBounds = candidatesStart to candidatesEnd
            // Only a caret strictly inside the marked text proves the editor
            // can host it: setComposingText always reports the caret at the
            // span's end, so that position must never be mistaken for an
            // insertion point the user placed.
            val inside = ComposingCaret.isInsideComposing(selStart, candidatesStart, candidatesEnd)
            if (editorCaretProbe && inside) {
                // The composition survived a caret move: use the real caret.
                editorCaretProbe = false
                editorCaretMode = true
                editorCaretRejected = false
                handler.removeCallbacks(finishEditorCaretProbe)
            }
            if (editorCaretMode && inside) {
                val display = displayComposing(state.text)
                val offset = (selStart - candidatesStart).coerceIn(0, display.length)
                if (t9Composing) {
                    // Nine-key: keep the digit insertion point in raw tokens.
                    val raw = t9RawIndex(state, offset, display)
                    t9Caret = raw?.takeIf { it < state.rawBuffer.length }
                } else {
                    val moved = ComposingCaret.letterCount(display.substring(0, offset))
                    composingCaret = moved
                    onComposingCaretMoved?.invoke(moved)
                }
            }
            return
        }
        // The editor no longer reports a composing span.
        val bounds = composingBounds
        composingBounds = null
        if (editorCaretProbe) {
            // Moving the caret killed the composition. Put the same characters
            // back as marked text (verified first) if the editor allows it.
            editorCaretProbe = false
            editorCaretMode = false
            editorCaretRejected = true
            composingCaret = null
            handler.removeCallbacks(finishEditorCaretProbe)
            if (!rescueComposition(state.text, bounds)) {
                sessionProvider()?.resetChinese()
                clearPending()
            }
        } else if (editorCaretMode && bounds != null) {
            // The composition ended outside the trackpad (the user tapped
            // elsewhere or the editor committed it). Drop stale candidates.
            // Guarded by [bounds]: a late callback for a commit can arrive
            // after the next syllable already started, and that new pinyin
            // must not be wiped.
            sessionProvider()?.resetChinese()
            clearPending()
            composingCaret = null
        }
    }

    private fun moveEditorCaretAt(display: String, offset: Int): Boolean =
        editor.selectInComposing(offset.coerceIn(0, display.length), display.length)

    /**
     * Re-marks the pinyin after an editor ended the composition on a caret
     * move. Only touches the old range when it still holds exactly the same
     * characters, so no other text can ever be overwritten.
     */
    private fun rescueComposition(buffer: String, bounds: Pair<Int, Int>?): Boolean {
        if (bounds == null) return false
        val display = displayComposing(buffer)
        val (start, end) = bounds
        if (start < 0 || end - start != display.length) return false
        if (editor.textAround(start, end) != display) return false
        return editor.markComposingRange(start, end, display)
    }

    val isComposing: Boolean
        get() = sessionProvider()?.chineseComposing != null

    /**
     * Handles a lowercase letter while composing; returns false for uppercase
     * letters, punctuation, and numbers.
     */
    fun inputChar(text: String): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        return when (classifyInput(text)) {
            InputAction.PINYIN_LETTER -> {
                t9Composing = false
                val caret = composingCaret
                val current = session.chineseComposing
                if (caret != null && current != null &&
                    caret < ComposingCaret.letterCount(current.text)
                ) {
                    // The insertion point sits inside the buffer: rebuild the
                    // whole spelling so rime re-segments from the edited text
                    // instead of appending after the last letter.
                    insertLetter(session, current.text, caret, text[0])
                } else {
                    composingCaret = null
                    updateComposing(session.inputChinese(text[0]))
                }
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

    /**
     * Handles a T9 composing token (`2`–`9` key tap, exact `a`–`z` flick/long-press,
     * or `'` syllable delimiter). Kept separate from [inputChar] so literal digits
     * and apostrophes on numbers/symbols pages never enter T9 composing.
     */
    fun inputT9Token(token: Char): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        t9Composing = true
        val state = session.chineseComposing
        val caret = t9Caret
        val lower = token.lowercaseChar()
        val isToken = lower in '2'..'9' || lower in 'a'..'z' || lower == '\''
        if (state != null && caret != null && isToken && caret < state.rawBuffer.length) {
            // Editing inside the buffer: the new token joins at the digit
            // insertion point and rime re-expands the whole reading, so a
            // locked prefix sitting before the edit keeps its syllables.
            val inserted = insertT9Token(state, caret, lower)
            if (inserted != null) {
                val locked = if (caret >= t9LockedRawCount(state)) state.lockedPinyin else null
                t9Caret = (caret + 1).takeIf { it < inserted.length }
                updateComposing(session.restoreChinese(inserted, locked))
                return true
            }
        }
        t9Caret = null
        updateComposing(session.inputChinese(token))
        return true
    }

    /** Toggles locking the T9 first-syllable pinyin option at [index]. */
    fun selectPinyin(index: Int): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        if (session.chineseComposing == null) return false
        // A new lock re-expands the reading, so the digit caret returns to the end.
        t9Caret = null
        updateComposing(session.selectChinesePinyin(index))
        return true
    }

    /** Cycles T9 first-syllable pinyin options via「选拼音」. */
    fun cyclePinyin(): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        if (session.chineseComposing == null) return false
        // Cycling changes the highlighted syllable, so the caret goes to the end.
        t9Caret = null
        updateComposing(session.cycleChinesePinyin())
        return true
    }

    /** Returns true when the backspace was consumed by the pinyin buffer. */
    fun delete(isRepeat: Boolean = false): Boolean {
        if (!isChineseMode()) return false
        val session = sessionProvider() ?: return false
        val state = session.chineseComposing ?: return false
        if (t9Composing) return deleteT9Token(state, session)
        val caret = composingCaret
        val letters = ComposingCaret.letterCount(state.text)
        if (caret == null || caret >= letters) {
            // Appending again: the backspace trims the last letter as usual and
            // the edit point leaves with it.
            composingCaret = null
            updateComposing(session.deleteChinese(deferQuery = isRepeat))
            return true
        }
        val buffer = state.text
        val edited = ComposingCaret.deleteBefore(buffer, caret) ?: return true
        if (edited.isEmpty()) {
            session.resetChinese()
            updateComposing(null)
            return true
        }
        composingCaret = (caret - 1).takeIf { it < ComposingCaret.letterCount(edited) }
        updateComposing(session.restoreChinese(edited))
        return true
    }


    /** Triggers the deferred post-repeat candidate refresh on Delete release. */
    fun finishDeleteRepeat(): Boolean {
        if (!isChineseMode()) return false
        val session = sessionProvider() ?: return false
        if (session.chineseComposing == null) return false
        updateComposing(session.flushChineseDelete())
        return true
    }
    /** Inserts [letter] at [caret] and rebuilds the composition from scratch. */
    private fun insertLetter(
        session: InputSession,
        buffer: String,
        caret: Int,
        letter: Char,
    ) {
        if (buffer.length >= ChineseEngine.MAX_BUFFER) return
        val at = caret.coerceIn(0, ComposingCaret.letterCount(buffer))
        val edited = ComposingCaret.insert(buffer, at, letter)
        composingCaret = (at + 1).takeIf { it < ComposingCaret.letterCount(edited) }
        updateComposing(session.restoreChinese(edited))
    }

    /**
     * Nine-key: moves the digit insertion point inside the raw T9 buffer.
     *
     * The locked pinyin prefix is read-only here because its syllables were
     * already confirmed from those digits; the editable region is the
     * unlocked tail that rime still expands.
     */
    private fun moveT9Caret(direction: Int): Boolean {
        val state = sessionProvider()?.chineseComposing ?: return false
        val raw = state.rawBuffer
        if (raw.isEmpty()) return false
        val locked = t9LockedRawCount(state)
        val current = t9Caret ?: raw.length
        val next = (current + direction).coerceIn(locked, raw.length)
        t9Caret = next.takeIf { it < raw.length }
        val display = displayComposing(state.text)
        val offset = t9CharOffset(state, next, display) ?: return true
        placeEditorCaretAt(display, offset)
        return true
    }

    /** Raw tokens covered by the locked nine-key pinyin prefix. */
    private fun t9LockedRawCount(state: ComposingState): Int =
        T9CaretMap.lockedRawCount(state.rawBuffer, state.lockedPinyin)

    /** Character offset in [display] for [rawIndex] raw T9 tokens. */
    private fun t9CharOffset(state: ComposingState, rawIndex: Int, display: String): Int? =
        T9CaretMap.charOffset(state.rawBuffer, state.lockedPinyin, display, rawIndex)

    /** Raw T9 token index for a character [offset] inside [display]. */
    private fun t9RawIndex(state: ComposingState, offset: Int, display: String): Int? =
        T9CaretMap.rawIndex(state.rawBuffer, state.lockedPinyin, display, offset)

    /** Inserts one raw token at [caret]; null when the buffer cannot grow. */
    private fun insertT9Token(state: ComposingState, caret: Int, token: Char): String? {
        val raw = state.rawBuffer
        if (raw.length >= ChineseEngine.MAX_BUFFER) return null
        if (token == '\'' && (caret <= 0 || raw[caret - 1] == '\'')) return null
        return raw.substring(0, caret) + token + raw.substring(caret)
    }

    /**
     * Nine-key backspace: at the end it unwinds the T9 buffer normally (pinyin
     * locks included), inside the buffer it drops the raw token before the
     * digit insertion point and re-expands the reading.
     */
    private fun deleteT9Token(state: ComposingState, session: InputSession): Boolean {
        val raw = state.rawBuffer
        val caret = t9Caret
        if (caret == null || caret >= raw.length) {
            t9Caret = null
            updateComposing(session.deleteChinese())
            return true
        }
        if (caret <= 0) return true
        val locked = if (caret - 1 >= t9LockedRawCount(state)) state.lockedPinyin else null
        val edited = raw.removeRange(caret - 1, caret)
        if (edited.isEmpty()) {
            t9Caret = null
            session.resetChinese()
            updateComposing(null)
            return true
        }
        t9Caret = (caret - 1).takeIf { it < edited.length }
        updateComposing(session.restoreChinese(edited, locked))
        return true
    }

    /**
     * Replaces the whole pinyin buffer at once (nine-key T9). Unlike
     * [inputChar] this rebuilds the composition from scratch, so deleting a
     * digit or switching to another reading cannot leave stale letters behind.
     * An empty [pinyin] drops the composition but keeps the engine clean.
     *
     * [caret] is the digit insertion point in letters; digits map one-to-one
     * onto the reading's letters, so the same index places the shared editor
     * caret after the rebuild. Null keeps it at the end.
     */
    fun setPinyin(pinyin: String, caret: Int? = null): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        t9Composing = true
        val session = sessionProvider() ?: return false
        // The rebuilt spelling invalidates any chip drawn for the old one; when
        // the editor owns the caret it is restored below instead.
        clearComposingCaret()
        val state = session.restoreChinese(pinyin)
        if (state == null || state.text.isEmpty()) {
            editor.clearComposing()
            clearPending()
            if (isChineseMode()) showCandidates(emptyList())
            return true
        }
        // A caret at the very end needs no selection call: setComposingText
        // leaves the editor caret there anyway.
        composingCaret = caret
            ?.coerceIn(0, ComposingCaret.letterCount(state.text))
            ?.takeIf { it < ComposingCaret.letterCount(state.text) }
        editor.setComposingText(displayComposing(state.text))
        remember(state)
        restoreEditorCaret(state.text)
        return true
    }

    /**
     * Long-press on Shift: forces or removes a syllable break in the pinyin.
     *
     * `xian` becomes `xi'an` so rime reads "西安" instead of "先"; pressing
     * again on an already segmented buffer removes every manual separator. The
     * insertion point decides where the break goes, so the space trackpad and
     * this gesture compose: park the caret, then segment exactly there.
     *
     * Returns true when the buffer changed.
     */
    /** True when a long-press on Shift has a pinyin buffer worth breaking. */
    fun canSyllableBreak(): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val state = sessionProvider()?.chineseComposing ?: return false
        return ComposingCaret.letterCount(state.text) >= 2
    }

    fun toggleSyllableBreak(): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        t9Composing = false
        val session = sessionProvider() ?: return false
        val state = session.chineseComposing ?: return false
        if (state.text.isEmpty()) return false
        val edit = ComposingCaret.toggleBreak(state.text, composingCaret) ?: return false
        composingCaret = edit.caret.takeIf { it < ComposingCaret.letterCount(edit.buffer) }
        updateComposing(session.restoreChinese(edit.buffer))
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
        clearComposingCaret()
        val session = sessionProvider() ?: return false
        val state = session.chineseComposing ?: return false
        if (state.text.isEmpty()) return false
        // finishComposingText keeps the marked pinyin in the editor and ends
        // the composition; resetting the engine drops its unused candidates.
        // The marked text may carry manual syllable separators (`xi'an`), so it
        // is rewritten as plain letters before it becomes literal text.
        editor.setComposingText(plainLetters(state.text))
        onComposingSpanEnded()
        lastComposingText = null
        editor.finishComposing()
        session.resetChinese()
        clearPending()
        return true
    }

    fun selectCandidate(index: Int): Boolean {
        if (!isChineseMode()) return false
        clearComposingCaret()
        val session = sessionProvider() ?: return false
        val selection = session.selectChineseCandidate(index) ?: return false
        val state = selection.state
        val hasRemaining = state != null && state.text.isNotEmpty()
        onComposingSpanEnded()
        if (selection.committed.isNotEmpty() && hasRemaining) {
            // Keep prefix commit + remaining composing span inside one batch
            // edit so the editor emits a single selection update instead of a
            // transient candidatesStart = -1 callback.
            editor.batchEdit {
                editor.commit(selection.committed)
                editor.setComposingText(displayComposing(state!!.text))
            }
            lastComposingText = displayComposing(state!!.text)
            remember(state)
            notifyCommitted(selection.committed)
        } else {
            if (selection.committed.isNotEmpty()) {
                editor.commit(selection.committed)
                notifyCommitted(selection.committed)
            }
            if (hasRemaining) {
                editor.setComposingText(displayComposing(state!!.text))
                lastComposingText = displayComposing(state.text)
                remember(state)
            } else {
                // commit() already terminated the composing span; only clear if nothing was committed.
                if (selection.committed.isEmpty()) editor.clearComposing()
                lastComposingText = null
                clearPending()
            }
        }
        return true
    }

    /** Commits the current default candidate (Space, punctuation/symbol jump keys, `^_^`). */
    fun commitPending(): Boolean {
        if (!isChineseMode()) return false
        clearComposingCaret()
        val session = sessionProvider() ?: return false
        if (session.chineseComposing == null) return false
        val text = session.commitChinese() ?: return false
        onComposingSpanEnded()
        lastComposingText = null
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
            lastComposingText = null
            clearPending()
            clearComposingCaret()
            resetEditorCaret()
        }
        currentFieldKey = fieldKey

        if (isChineseMode() && preserve && configurationChangeInProgress) {
            restore(fieldKey, sessionState, pending)
        }
    }

    fun onConfigurationChanged() {
        configurationChangeInProgress = true
        // The new input view cannot host the old insertion point, and the
        // marked text is restored with the caret at its end.
        clearComposingCaret()
        resetEditorCaret()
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
        clearComposingCaret()
        resetEditorCaret()
        // Drop the syllable separators before the marked text becomes literal.
        val state = sessionProvider()?.chineseComposing
        if (state != null && state.text.isNotEmpty()) {
            editor.setComposingText(plainLetters(state.text))
        }
        onComposingSpanEnded()
        lastComposingText = null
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
    fun onEngineReady(bufferedPinyin: String?, lockedPinyin: String? = null) {
        val session = sessionProvider()
        if (!bufferedPinyin.isNullOrEmpty() && isChineseMode() && canCompose() && session != null) {
            val restored = session.restoreChinese(bufferedPinyin, lockedPinyin)
            if (restored != null && restored.text.isNotEmpty()) {
                val shown = displayComposing(restored.text)
                editor.setComposingText(shown)
                lastComposingText = shown
                remember(restored)
            }
        }
    }

    /**
     * Syncs the editor composing span and rotation snapshot when an async Rime
     * query completes on the main thread. Skips redundant `setComposingText`
     * IPCs when the visible composing text is unchanged (the common QWERTY case).
     */
    fun onAsyncComposingUpdated(state: ComposingState) {
        if (!isChineseMode() || !isComposing || state.text.isEmpty()) return
        val shown = displayComposing(state.text)
        if (shown != lastComposingText) {
            editor.setComposingText(shown)
            lastComposingText = shown
        }
        remember(state)
    }

    /** Language switch or a full keyboard reset. */
    fun reset() {
        configurationChangeInProgress = false
        t9Composing = false
        handler.removeCallbacks(clearConfigurationChange)
        sessionProvider()?.resetChinese()
        lastComposingText = null
        clearPending()
        clearComposingCaret()
        resetEditorCaret()
    }

    fun onDestroy() {
        handler.removeCallbacks(clearConfigurationChange)
        handler.removeCallbacks(finishEditorCaretProbe)
        clearPending()
        resetEditorCaret()
    }

    private fun updateComposing(state: ComposingState?) {
        if (state == null || state.text.isEmpty()) {
            composingCaret = null
            t9Caret = null
            onComposingSpanEnded()
            lastComposingText = null
            editor.clearComposing()
            clearPending()
        } else {
            val shown = displayComposing(state.text)
            if (shown != lastComposingText) {
                editor.setComposingText(shown)
                lastComposingText = shown
            }
            remember(state)
            restoreEditorCaret(state.text)
        }
    }

    /** Puts the editor caret back at the buffer's insertion point after an edit. */
    private fun restoreEditorCaret(buffer: String) {
        if (!editorCaretMode) return
        val display = displayComposing(buffer)
        if (t9Composing) {
            val state = sessionProvider()?.chineseComposing ?: return
            val caret = t9Caret ?: return
            val offset = t9CharOffset(state, caret, display) ?: return
            moveEditorCaretAt(display, offset)
            return
        }
        val caret = composingCaret ?: return
        moveEditorCaretAt(display, ComposingCaret.splitIndex(display, caret))
    }

    /** Drops the pinyin insertion point. */
    private fun clearComposingCaret() {
        composingCaret = null
        t9Caret = null
        if (editorCaretProbe) {
            editorCaretProbe = false
            handler.removeCallbacks(finishEditorCaretProbe)
        }
    }

    /** Forgets which caret the old field accepted; the next field probes again. */
    private fun resetEditorCaret() {
        editorCaretMode = false
        editorCaretProbe = false
        editorCaretRejected = false
        composingBounds = null
        handler.removeCallbacks(finishEditorCaretProbe)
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
        val state = sessionState ?: pending?.let {
            session.restoreChinese(it.rawBuffer, it.lockedPinyin)
        }
        if (state == null || state.text.isEmpty()) {
            clearPending()
            return
        }
        // The editor holds the separator-formatted marked text, so compare and
        // restore using the same display form.
        val shown = displayComposing(state.text)
        val before = textBeforeCursor(shown.length)?.toString()
        if (before != shown) {
            // The field/cursor changed while rotating; do not resurrect text.
            session.resetChinese()
            clearPending()
            return
        }
        editor.replaceWithComposing(shown)
        lastComposingText = shown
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

    /**
     * Marked text shown in the editor. Pinyin syllables are separated with `'`
     * (`ni'hao`) so the composition reads the same way as the nine-key reading
     * row; anything that is not plain pinyin (Latin words, digits) is left as
     * typed, and the committed text never contains the separators.
     */
    private fun displayComposing(text: String): String =
        if (!t9Composing && isChineseMode() && text.all { it in 'a'..'z' }) {
            PinyinSegmentation.segment(text)
        } else {
            // English mode (or Latin text) keeps its letters exactly as typed.
            text
        }

    /** [text] without manual syllable separators, for literal commits. */
    private fun plainLetters(text: String): String = text.filter { it in 'a'..'z' }

    internal enum class InputAction {
        PINYIN_LETTER,
        UPPERCASE_LITERAL,
        NON_LETTER,
    }

    internal companion object {
        /** How long the editor gets to confirm a caret move inside marked text. */
        const val EDITOR_CARET_PROBE_MS = 600L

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
