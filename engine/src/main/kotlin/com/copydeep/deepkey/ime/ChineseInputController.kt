package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.ChineseEngine
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.spi.EditorGateway
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.ime.chinese.ComposingCaret
import com.copydeep.deepkey.ime.chinese.EditorCaretTracker
import com.copydeep.deepkey.ime.chinese.PinyinSegmentation
import com.copydeep.deepkey.ime.chinese.T9CaretMap
import com.copydeep.deepkey.ime.prediction.ChineseLearningTracker
import com.copydeep.deepkey.ime.prediction.ChinesePredictor

/**
 * Owns Chinese composing: input, candidate selection, commit rules, and the
 * snapshot used to survive an input-view recreation during rotation.
 *
 * Pure Kotlin over [EditorGateway] + [MainScheduler] so the full state machine
 * is unit-testable on the JVM with zero Android View or Handler dependencies.
 */
class ChineseInputController(
    private val editor: EditorGateway,
    private val onClearCandidates: () -> Unit,
    private val sessionProvider: () -> InputSession?,
    private val scheduler: MainScheduler,
    private val settleMs: Long,
    private val isChineseMode: () -> Boolean,
    private val canCompose: () -> Boolean,
    private val textBeforeCursor: (Int) -> CharSequence? = editor::textBeforeCursor,
    private val onWordCommitted: (committed: String, contextBeforeWord: CharSequence?) -> Unit = { _, _ -> },
    private val isLearningAllowed: () -> Boolean = { true },
    private val onComposingSpanEnded: () -> Unit = {},
    /**
     * True for raw-key fields (terminals, games: `TYPE_NULL` input class).
     * Their connection has no text buffer to host a caret inside marked text,
     * so the in-pinyin editing and caret preview stay off and cursor moves fall
     * back to the upstream finish-composition + DPAD path.
     */
    private val rawKeyInput: () -> Boolean = { false },
    /** Shows [caretPreviewCandidates] when the caret sits inside the pinyin. */
    private val onCandidatesChanged: () -> Unit = {},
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
    /** Capability probe for the editor's own caret inside the marked text. */
    private val editorCaret = EditorCaretTracker()
    /** Absolute bounds of the marked text as last reported by the editor. */
    private var composingBounds: Pair<Int, Int>? = null
    /**
     * Candidate preview for the spelling before the in-pinyin caret. Linked to
     * the buffer and caret it was requested for, so a late result can never
     * replace the list of another position.
     */
    private var caretPreview: List<String>? = null
    private var caretPreviewBuffer: String? = null
    private var caretPreviewCaret: Int = -1
    /** The spelling the shown preview was queried for (prefix of the buffer). */
    private var caretPreviewPrefix: String? = null
    private var caretPreviewRequested: Pair<String, Int>? = null
    private var caretPreviewSeq = 0
    private var configurationChangeInProgress = false

    private val clearConfigurationChange = Runnable {
        configurationChangeInProgress = false
    }

    private val clearPendingComposition = Runnable {
        clearPending()
    }

    /**
     * Editors that ignore a selection inside marked text never answer; after
     * this delay the keyboard gives up on the editor caret and leaves cursor
     * moves to the original finish-composition path.
     */
    private val finishEditorCaretProbe = Runnable {
        if (!editorCaret.probing) return@Runnable
        editorCaret.onProbeTimeout()
        // The editor ignored the probe: drop the invisible insertion point so
        // edits cannot land somewhere the user cannot see.
        composingCaret = null
        t9Caret = null
    }

    /**
     * Moves the insertion point inside the unfinished pinyin instead of the
     * editor selection. Returns true while a composition exists: the caller must
     * then leave the editor cursor alone, because moving it would finish the
     * marked text and turn the pinyin into literal letters.
     */
    fun moveComposingCaret(direction: Int): Boolean {
        if (!isChineseMode() || rawKeyInput()) return false
        // The nine-key path moves its digit insertion point instead: the raw
        // token buffer is edited directly and rime re-expands the reading.
        if (t9Composing) return moveT9Caret(direction)
        val state = sessionProvider()?.chineseComposing ?: return false
        val length = ComposingCaret.letterCount(state.text)
        if (length <= 0) return false
        val current = composingCaret ?: length
        val next = ComposingCaret.move(current, length, direction)
        if (next == current) return true
        if (placeEditorCaret(next)) {
            refreshCaretPreview()
            return true
        }
        // The editor refused the caret (or has not reported a composing span):
        // leave the move to the original path, which finishes the composition
        // and moves the editor cursor, instead of editing an invisible buffer.
        return false
    }

    /**
     * Places the in-pinyin insertion point at [displayOffset] characters into
     * the marked text, as dropped by the trackpad's preview cursor.
     *
     * Returns false when the editor cannot host a caret inside the marked text
     * (or the nine-key path owns the buffer): the service then falls back to
     * committing the pinyin and placing the editor selection.
     */
    fun setComposingCaretAtDisplayOffset(displayOffset: Int): Boolean {
        if (!isChineseMode() || rawKeyInput() || t9Composing) return false
        val state = sessionProvider()?.chineseComposing ?: return false
        val display = displayComposing(state.text)
        if (display.isEmpty() || displayOffset !in 0..display.length) return false
        val letter = ComposingCaret.letterCount(display.substring(0, displayOffset))
        if (!placeEditorCaret(letter)) return false
        refreshCaretPreview()
        return true
    }

    /**
     * Wants the insertion point at [letterIndex] inside the pinyin, preferring
     * the editor's own caret: standard editors keep the marked text alive when
     * only the selection moves, so the user edits the pinyin in the input field.
     *
     * Returns true when the real caret owns the position. False means the
     * editor refused (or has never reported) the composing span: the caller
     * then falls back to the original cursor-move behaviour.
     */
    private fun placeEditorCaret(letterIndex: Int): Boolean {
        if (!isChineseMode() || editorCaret.rejected) return false
        val state = sessionProvider()?.chineseComposing ?: return false
        val buffer = state.text
        if (buffer.isEmpty()) return false
        val target = letterIndex.coerceIn(0, ComposingCaret.letterCount(buffer))
        val display = displayComposing(buffer)
        if (!placeEditorCaretAt(display, ComposingCaret.splitIndex(display, target))) return false
        composingCaret = target
        return true
    }

    /**
     * Places the editor caret at [offset] inside [display]. The first inside
     * move probes the editor: a caret reported anywhere before the marked
     * text's end proves that the composition survives a selection move (the
     * span's start counts too, since a one-letter pinyin only has that inside
     * position).
     */
    private fun placeEditorCaretAt(display: String, offset: Int): Boolean {
        if (!isChineseMode() || rawKeyInput()) return false
        return when (editorCaret.onMoveRequested()) {
            EditorCaretTracker.Move.Rejected -> false
            EditorCaretTracker.Move.UseEditor -> {
                // Already proven (or still probing): every step is just another
                // selection move inside the marked text.
                moveEditorCaretAt(display, offset)
                true
            }
            EditorCaretTracker.Move.StartProbe -> {
                if (!moveEditorCaretAt(display, offset)) {
                    editorCaret.cancelProbe()
                    return false
                }
                scheduler.removeCallbacks(finishEditorCaretProbe)
                scheduler.postDelayed(finishEditorCaretProbe, EDITOR_CARET_PROBE_MS)
                true
            }
        }
    }

    /**
     * Mirrors the editor's own selection back into the pinyin buffer. The caller
     * forwards every `onUpdateSelection`; `candidatesStart/End` are the absolute
     * bounds the editor reports for the marked text, or -1 when it ended it.
     */
    fun onEditorSelection(selStart: Int, candidatesStart: Int, candidatesEnd: Int): Boolean {
        if (!isChineseMode()) return false
        // A raw-key field has no text buffer to host an editor caret inside
        // marked text: no probe, no selection mirroring, no caret preview.
        if (rawKeyInput()) return false
        val state = sessionProvider()?.chineseComposing
        if (state == null || state.text.isEmpty()) {
            composingBounds = null
            dropCaretPreview(notify = false)
            return false
        }
        if (candidatesStart >= 0 && candidatesEnd >= candidatesStart) {
            composingBounds = candidatesStart to candidatesEnd
            // `setComposingText` always reports the caret at the span's end, so
            // only a position before that end proves the editor kept a caret
            // inside the marked text. The span's start counts too: it is the
            // only inside position a one-letter pinyin has.
            val confirmed = editorCaret.onSpanReported(selStart, candidatesStart, candidatesEnd)
            if (confirmed) scheduler.removeCallbacks(finishEditorCaretProbe)
            if (editorCaret.caretMode &&
                ComposingCaret.isWithinComposing(selStart, candidatesStart, candidatesEnd)
            ) {
                val display = displayComposing(state.text)
                val offset = (selStart - candidatesStart).coerceIn(0, display.length)
                if (t9Composing) {
                    // Nine-key: keep the digit insertion point in raw tokens.
                    val raw = t9RawIndex(state, offset, display)
                    t9Caret = raw?.takeIf { it < state.rawBuffer.length }
                } else {
                    val moved = ComposingCaret.letterCount(display.substring(0, offset))
                    // Tapping the span's end returns to the normal append path,
                    // even while the editor keeps the marked text alive.
                    composingCaret = moved.takeIf { it < ComposingCaret.letterCount(state.text) }
                    refreshCaretPreview()
                }
            }
            return false
        }
        // The editor no longer reports a composing span. Some editors drop the
        // marking while their own cursor handle is dragged; the text is still
        // our pinyin, so put the composing span back instead of ending it.
        val bounds = composingBounds
        composingBounds = null
        if (bounds != null && rescueComposingSpan(state.text, bounds, selStart)) return true
        if (editorCaret.onSpanEnded()) {
            // The caret move killed the composition: this editor cannot host a
            // caret inside marked text. Stop consuming cursor moves (the
            // service falls back to finishing the composition) and drop the
            // stale buffer instead of keeping an invisible insertion point.
            composingCaret = null
            t9Caret = null
            dropCaretPreview(notify = false)
            scheduler.removeCallbacks(finishEditorCaretProbe)
            sessionProvider()?.resetChinese()
            clearPending()
        } else if (editorCaret.caretMode && bounds != null) {
            // The composition ended outside the trackpad (the user tapped
            // elsewhere or the editor committed it). Drop stale candidates.
            // Guarded by [bounds]: a late callback for a commit can arrive
            // after the next syllable already started, and that new pinyin
            // must not be wiped.
            sessionProvider()?.resetChinese()
            clearPending()
            composingCaret = null
            t9Caret = null
            dropCaretPreview(notify = false)
        }
        return false
    }

    /**
     * Re-marks the pinyin as composing text when an editor dropped the span
     * without the text changing (for example while its own cursor handle was
     * dragged over the pinyin) and puts the caret back where it was dragged.
     *
     * Never runs mid-probe: a span that disappears on our own probe is the
     * editor refusing a caret inside marked text, and undoing that would fight
     * the editor on every move. Only the exact old range is touched, and only
     * when it still holds the same characters.
     */
    private fun rescueComposingSpan(
        buffer: String,
        bounds: Pair<Int, Int>,
        selStart: Int,
    ): Boolean {
        if (t9Composing || editorCaret.probing) return false
        val display = displayComposing(buffer)
        val (start, end) = bounds
        if (start < 0 || end - start != display.length) return false
        if (editor.textAround(start, end) != display) return false
        val offset = if (selStart in start..end) {
            (selStart - start).coerceIn(0, display.length)
        } else {
            -1
        }
        // Marking the range and putting the dragged caret back happen in one
        // batch, so a handle move costs one selection update instead of two.
        val caret = if (offset >= 0) start + offset else -1
        if (!editor.markComposingRange(start, end, display, caret)) return false
        if (offset >= 0) {
            val moved = ComposingCaret.letterCount(display.substring(0, offset))
            composingCaret = moved.takeIf { it < ComposingCaret.letterCount(buffer) }
            refreshCaretPreview()
        }
        return true
    }

    private fun moveEditorCaretAt(display: String, offset: Int): Boolean =
        editor.selectInComposing(offset.coerceIn(0, display.length), display.length)

    val isComposing: Boolean
        get() = sessionProvider()?.chineseComposing != null

    /**
     * Candidates for the spelling before the in-pinyin insertion point, or null
     * when the bar should show the live list of the whole buffer.
     *
     * Bound to the buffer and caret the query ran for: anything that moved in
     * between (typed letter, committed candidate, another step) makes the list
     * stale, so the bar falls back to the live candidates instead of showing a
     * list for a position the caret no longer sits at.
     */
    val caretPreviewCandidates: List<String>?
        get() {
            val preview = caretPreview ?: return null
            if (t9Composing || composingCaret != caretPreviewCaret) return null
            val text = sessionProvider()?.chineseComposing?.text ?: return null
            return preview.takeIf { text == caretPreviewBuffer }
        }

    /**
     * Handles a lowercase letter while composing; returns false for uppercase
     * letters, punctuation, and numbers.
     */
    fun inputChar(text: String, tapHint: PinyinTapHint? = null): Boolean {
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
                    updateComposing(session.inputChinese(text[0], tapHint))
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
                updateComposing(session.restoreChineseAfterEdit(inserted, locked))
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

    /** Cycles T9 first-syllable pinyin options via `选拼音`. */
    fun cyclePinyin(): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        if (session.chineseComposing == null) return false
        // Cycling changes the highlighted syllable, so the caret goes to the end.
        t9Caret = null
        updateComposing(session.cycleChinesePinyin())
        return true
    }

    /**
     * Requests full candidate expansion when the engine initially served a
     * compact first page. Returns true only if candidates expanded synchronously.
     */
    fun expandCandidates(): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        val session = sessionProvider() ?: return false
        val before = session.chineseComposing ?: return false
        val after = session.expandChineseCandidates() ?: return false
        if (after !== before && after.candidates.size > before.candidates.size) {
            onAsyncComposingUpdated(after)
            return true
        }
        return false
    }

    /** Outcome of a Delete key event while Chinese is active. */
    enum class DeleteOutcome {
        /** Not consumed: the caller falls through to the editor delete. */
        NotHandled,

        /** Consumed; a held repeat may continue. */
        Handled,

        /** Consumed, but the repeat controller should stop (nothing left before the caret). */
        StopRepeat,
    }

    /** Returns how the backspace was handled by the pinyin buffer. */
    fun delete(isRepeat: Boolean = false): DeleteOutcome {
        if (!isChineseMode()) return DeleteOutcome.NotHandled
        val session = sessionProvider() ?: return DeleteOutcome.NotHandled
        val state = session.chineseComposing ?: return DeleteOutcome.NotHandled
        if (t9Composing) return deleteT9Token(state, session, isRepeat)
        val caret = composingCaret
        val letters = ComposingCaret.letterCount(state.text)
        if (caret == null || caret >= letters) {
            // Appending again: the backspace trims the last letter as usual and
            // the edit point leaves with it.
            composingCaret = null
            updateComposing(session.deleteChinese(deferQuery = isRepeat))
            return DeleteOutcome.Handled
        }
        if (caret <= 0) {
            // The insertion point is at the very start: there is nothing before
            // it. Consume the key but tell the caller to stop repeating instead
            // of reporting a successful deletion forever.
            return DeleteOutcome.StopRepeat
        }
        val buffer = state.text
        val edited = ComposingCaret.deleteBefore(buffer, caret)
            ?: return DeleteOutcome.StopRepeat
        if (edited.isEmpty()) {
            session.resetChinese()
            updateComposing(null)
            return DeleteOutcome.Handled
        }
        composingCaret = (caret - 1).takeIf { it < ComposingCaret.letterCount(edited) }
        updateComposing(session.restoreChineseAfterEdit(edited, deferQuery = isRepeat))
        return DeleteOutcome.Handled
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
        updateComposing(session.restoreChineseAfterEdit(edited))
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
        val previous = t9Caret
        val current = previous ?: raw.length
        val next = (current + direction).coerceIn(locked, raw.length)
        if (next == current) return true
        val display = displayComposing(state.text)
        val offset = t9CharOffset(state, next, display)
        if (offset == null) {
            t9Caret = next.takeIf { it < raw.length }
            return true
        }
        if (!placeEditorCaretAt(display, offset)) {
            // The editor refused the caret: leave the move to the original
            // finish-composition path instead of editing an invisible buffer.
            t9Caret = previous
            return false
        }
        t9Caret = next.takeIf { it < raw.length }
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
    private fun deleteT9Token(
        state: ComposingState,
        session: InputSession,
        isRepeat: Boolean,
    ): DeleteOutcome {
        val raw = state.rawBuffer
        val caret = t9Caret
        if (caret == null || caret >= raw.length) {
            t9Caret = null
            updateComposing(session.deleteChinese(deferQuery = isRepeat))
            return DeleteOutcome.Handled
        }
        if (caret <= 0) return DeleteOutcome.StopRepeat
        val locked = if (caret - 1 >= t9LockedRawCount(state)) state.lockedPinyin else null
        val edited = raw.removeRange(caret - 1, caret)
        if (edited.isEmpty()) {
            t9Caret = null
            session.resetChinese()
            updateComposing(null)
            return DeleteOutcome.Handled
        }
        t9Caret = (caret - 1).takeIf { it < edited.length }
        updateComposing(session.restoreChineseAfterEdit(edited, locked, deferQuery = isRepeat))
        return DeleteOutcome.Handled
    }

    /**
     * Long-press on Shift: adds or removes one manual syllable separator at
     * the insertion point.
     *
     * At the end of the buffer a separator is appended (`fang` → `fang'`) so
     * the next letters start a new syllable; inside the buffer it lands right
     * where the caret sits (`xia|n` → `xia'n`). The buffer is never segmented
     * as a whole, so a press only ever edits the boundary it is aimed at, and
     * pressing on an existing separator removes it.
     *
     * Returns true when the buffer changed.
     */
    fun toggleSyllableBreak(): Boolean {
        if (!isChineseMode() || !canCompose()) return false
        t9Composing = false
        val session = sessionProvider() ?: return false
        val state = session.chineseComposing ?: return false
        if (state.text.isEmpty()) return false
        val edit = ComposingCaret.toggleBreak(state.text, composingCaret) ?: return false
        composingCaret = edit.caret.takeIf { it < ComposingCaret.letterCount(edit.buffer) }
        updateComposing(session.restoreChineseAfterEdit(edit.buffer))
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
        val plain = plainLetters(state.text)
        if (plain != lastComposingText) {
            editor.setComposingText(plain)
        }
        onComposingSpanEnded()
        lastComposingText = null
        editor.finishComposing()
        session.resetChinese()
        clearPending()
        return true
    }

    fun selectCandidate(index: Int): Boolean {
        if (!isChineseMode()) return false
        // While the bar shows the candidates of the spelling before an
        // in-pinyin caret, a tap acts on that fragment, not on the whole buffer.
        if (caretPreviewCandidates != null) return selectPreviewCandidate(index)
        clearComposingCaret()
        val session = sessionProvider() ?: return false
        val selection = session.selectChineseCandidate(index) ?: return false
        return applySelection(selection.committed, selection.state)
    }

    /**
     * Taps a candidate the bar showed for the spelling *before* the in-pinyin
     * caret: commits it for that fragment and keeps the letters after the caret
     * composing, the way a candidate tap acts at the cursor.
     *
     * The fragment briefly becomes the live composition, so rime's own spans
     * decide how much of it the candidate consumes (a phrase takes the whole
     * fragment, one syllable only its head) and the learning path stays the
     * normal one. The suffix is appended back as the remaining spelling.
     */
    private fun selectPreviewCandidate(index: Int): Boolean {
        val session = sessionProvider() ?: return false
        val state = session.chineseComposing ?: return false
        val caret = composingCaret ?: return false
        val prefix = caretPreviewPrefix ?: return false
        if (t9Composing || caret >= ComposingCaret.letterCount(state.text)) return false
        val suffix = ComposingCaret.suffix(displayComposing(state.text), caret)
        val fragment = session.restoreChinese(prefix)
        if (fragment == null || fragment.text.isEmpty()) {
            // Could not rebuild the fragment: put the whole buffer back.
            session.restoreChinese(state.text)
            return false
        }
        val selection = session.selectChineseCandidate(index)
        if (selection == null) {
            // Out of range for the fragment's own menu: undo the rebuild.
            session.restoreChinese(state.text)
            return false
        }
        clearComposingCaret()
        val remainder = selection.state?.text.orEmpty()
        val nextBuffer = (remainder + suffix).trimStart('\'')
        val next = if (nextBuffer.isEmpty()) null else session.restoreChineseAfterEdit(nextBuffer)
        return applySelection(selection.committed, next)
    }

    /** Writes [committed] and keeps [state] composing in one consistent edit. */
    private fun applySelection(committed: String, state: ComposingState?): Boolean {
        val hasRemaining = state != null && state.text.isNotEmpty()
        onComposingSpanEnded()
        if (committed.isNotEmpty() && hasRemaining) {
            // Keep prefix commit + remaining composing span inside one batch
            // edit so the editor emits a single selection update instead of a
            // transient candidatesStart = -1 callback.
            val shown = displayComposing(state!!.text)
            editor.batchEdit {
                editor.commit(committed)
                editor.setComposingText(shown)
            }
            lastComposingText = shown
            remember(state)
            notifyCommitted(committed, trailingComposing = shown)
        } else {
            if (committed.isNotEmpty()) {
                editor.commit(committed)
                notifyCommitted(committed)
            }
            if (hasRemaining) {
                val shown = displayComposing(state!!.text)
                editor.setComposingText(shown)
                lastComposingText = shown
                remember(state)
            } else {
                // commit() already terminated the composing span; only clear if nothing was committed.
                if (committed.isEmpty()) editor.clearComposing()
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

    private fun notifyCommitted(committed: String, trailingComposing: String = "") {
        if (!isLearningAllowed()) return
        val after = textBeforeCursor(
            committed.length + trailingComposing.length + ChinesePredictor.CONTEXT_CHARS,
        )
        val before = extractContextBeforeCommit(after, committed, trailingComposing) ?: return
        onWordCommitted(committed, before)
    }

    fun onStartInputView(fieldKey: EditorFieldKey, restarting: Boolean = false) {
        val session = sessionProvider()
        val sessionState = session?.chineseComposing
        val pending = pendingComposition?.takeIf { pendingFieldKey == fieldKey }
        val isRotationOrRestart = configurationChangeInProgress || restarting
        val preserve = isChineseMode() &&
            isRotationOrRestart &&
            fieldKey == currentFieldKey &&
            (sessionState != null || pending != null)

        if (!preserve) {
            session?.resetChinese()
            lastComposingText = null
            clearPending()
            clearComposingCaret()
            resetEditorCaret()
        }
        currentFieldKey = fieldKey

        if (preserve) {
            restore(fieldKey, sessionState, pending)
        }
    }

    fun onConfigurationChanged() {
        configurationChangeInProgress = true
        // The new input view cannot host the old insertion point, and the
        // marked text is restored with the caret at its end.
        clearComposingCaret()
        resetEditorCaret()
        scheduler.removeCallbacks(clearPendingComposition)
        scheduler.removeCallbacks(clearConfigurationChange)
        scheduler.postDelayed(clearConfigurationChange, settleMs)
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
        // A provisional T9 reading (digits) has no separators: keep the editor's
        // current marked text so the digits commit as typed.
        val state = sessionProvider()?.chineseComposing
        if (state != null && state.text.isNotEmpty()) {
            val plain = plainLetters(state.text)
            if (plain.isNotEmpty()) editor.setComposingText(plain)
        }
        onComposingSpanEnded()
        lastComposingText = null
        editor.finishComposing()
        sessionProvider()?.resetChinese()
        if (isChineseMode()) onClearCandidates()
        schedulePendingClear()
    }

    fun onFinishInput() {
        if (!configurationChangeInProgress) {
            onComposingSpanEnded()
            lastComposingText = null
            sessionProvider()?.resetChinese()
            schedulePendingClear()
        }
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
            } else {
                onComposingSpanEnded()
                lastComposingText = null
                editor.finishComposing()
                clearPending()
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
        // An edit inside the buffer returned its provisional state before this
        // query finished; setComposingText parks the editor caret at the end of
        // the span, so put the real caret back at the insertion point.
        restoreEditorCaret(state.text)
        refreshCaretPreview()
    }

    /** Language switch or a full keyboard reset. */
    fun reset() {
        configurationChangeInProgress = false
        t9Composing = false
        scheduler.removeCallbacks(clearConfigurationChange)
        sessionProvider()?.resetChinese()
        lastComposingText = null
        clearPending()
        clearComposingCaret()
        resetEditorCaret()
    }

    fun onDestroy() {
        scheduler.removeCallbacks(clearConfigurationChange)
        scheduler.removeCallbacks(finishEditorCaretProbe)
        scheduler.removeCallbacks(clearPendingComposition)
        clearPending()
        resetEditorCaret()
    }

    private fun updateComposing(state: ComposingState?) {
        if (state == null || state.text.isEmpty()) {
            composingCaret = null
            t9Caret = null
            dropCaretPreview(notify = false)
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
            refreshCaretPreview()
        }
    }

    /** Puts the editor caret back at the buffer's insertion point after an edit. */
    private fun restoreEditorCaret(buffer: String) {
        if (!editorCaret.caretMode) return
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

    /**
     * Asks the engine for the candidates of the spelling before the insertion
     * point, so the bar follows the caret instead of the whole buffer.
     *
     * Only a caret strictly inside the pinyin has a prefix to show; at the end
     * the live list already is the answer. The request is skipped when it was
     * already made for this exact buffer and caret, so the calls after every
     * edit or selection update stay cheap.
     */
    private fun refreshCaretPreview() {
        val state = sessionProvider()?.chineseComposing
        val caret = composingCaret
        val letters = state?.let { ComposingCaret.letterCount(it.text) } ?: 0
        if (state == null || t9Composing || caret == null || caret >= letters) {
            // Append position (or no composition): the live list is current.
            dropCaretPreview(notify = true)
            return
        }
        val window = state.text to caret
        if (caretPreviewRequested == window) return
        val display = displayComposing(state.text)
        val prefix = ComposingCaret.prefix(display, caret)
        if (prefix.isEmpty()) {
            dropCaretPreview(notify = true)
            return
        }
        caretPreviewRequested = window
        val seq = ++caretPreviewSeq
        sessionProvider()?.previewChineseCandidates(prefix) { texts ->
            if (seq != caretPreviewSeq) return@previewChineseCandidates
            if (composingCaret != caret) return@previewChineseCandidates
            if (sessionProvider()?.chineseComposing?.text != state.text) return@previewChineseCandidates
            if (texts == null) {
                // The engine cannot answer for this fragment (placeholder
                // engine, query still deferred): show the live list again.
                dropCaretPreview(notify = true)
                return@previewChineseCandidates
            }
            caretPreview = texts
            caretPreviewBuffer = state.text
            caretPreviewCaret = caret
            caretPreviewPrefix = prefix
            onCandidatesChanged()
        }
    }

    /**
     * Drops the preview. Notifies only when the bar actually showed one, so
     * the many clears during an append stay silent.
     */
    private fun dropCaretPreview(notify: Boolean) {
        val shown = caretPreview != null
        caretPreview = null
        caretPreviewBuffer = null
        caretPreviewCaret = -1
        caretPreviewPrefix = null
        caretPreviewRequested = null
        caretPreviewSeq++
        if (notify && shown) onCandidatesChanged()
    }

    /** Drops the pinyin insertion point. */
    private fun clearComposingCaret() {
        composingCaret = null
        t9Caret = null
        dropCaretPreview(notify = false)
        if (editorCaret.probing) {
            editorCaret.cancelProbe()
            scheduler.removeCallbacks(finishEditorCaretProbe)
        }
    }

    /** Forgets which caret the old field accepted; the next field probes again. */
    private fun resetEditorCaret() {
        editorCaret.reset()
        composingBounds = null
        scheduler.removeCallbacks(finishEditorCaretProbe)
    }

    private fun remember(state: ComposingState?) {
        if (state != null && state.text.isNotEmpty()) {
            pendingComposition = state
            pendingFieldKey = currentFieldKey
            scheduler.removeCallbacks(clearPendingComposition)
        } else {
            clearPending()
        }
    }

    private fun clearPending() {
        pendingComposition = null
        pendingFieldKey = null
        scheduler.removeCallbacks(clearPendingComposition)
    }

    /** Keeps the snapshot briefly so a rotation that starts with a finish works. */
    private fun schedulePendingClear() {
        scheduler.removeCallbacks(clearPendingComposition)
        scheduler.postDelayed(clearPendingComposition, settleMs)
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
            lastComposingText = null
            clearPending()
            return
        }
        // The editor holds the separator-formatted marked text, so compare and
        // restore using the same display form.
        val shown = displayComposing(state.text)
        val pendingShown = pending?.let { p ->
            displayComposing(p.text).takeIf { it.isNotEmpty() && it != shown }
        }
        val matchedEditorText = matchEditorComposingText(shown, pendingShown)
        if (matchedEditorText == null) {
            // The field/cursor changed while rotating; do not resurrect text.
            session.resetChinese()
            lastComposingText = null
            clearPending()
            return
        }
        if (!editor.tryReplaceWithComposing(text = shown, existingText = matchedEditorText)) {
            onComposingSpanEnded()
            session.resetChinese()
            lastComposingText = null
            clearPending()
            return
        }
        lastComposingText = shown
        pendingComposition = state
        pendingFieldKey = fieldKey
        configurationChangeInProgress = true
        scheduler.removeCallbacks(clearPendingComposition)
        scheduler.removeCallbacks(clearConfigurationChange)
        scheduler.postDelayed(clearConfigurationChange, settleMs)
    }

    private fun matchEditorComposingText(stateText: String, pendingText: String?): String? {
        val first: String
        val second: String?
        if (pendingText == null) {
            first = stateText
            second = null
        } else if (pendingText.length > stateText.length) {
            first = pendingText
            second = stateText
        } else {
            first = stateText
            second = pendingText
        }
        val before = textBeforeCursor(first.length)?.toString() ?: return null
        if (before.endsWith(first)) return first
        if (second != null && before.endsWith(second)) return second
        return null
    }

    /**
     * Marked text shown in the editor. Pinyin syllables are separated with `'`
     * (`ni'hao`) so the composition reads the same way as the nine-key reading
     * row; manual separators stay in place while the letters between them are
     * still segmented (`nihao'ma` stays `ni'hao'ma`). Anything that is not
     * plain pinyin (Latin words, digits) is left as typed, and the committed
     * text never contains the separators.
     */
    private fun displayComposing(text: String): String =
        if (!t9Composing && isChineseMode() && text.all { it in 'a'..'z' || it == '\'' }) {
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

        fun extractContextBeforeCommit(
            after: CharSequence?,
            committed: String,
            trailingComposing: String = "",
        ): CharSequence? {
            val afterCommitted = if (trailingComposing.isEmpty()) {
                after
            } else {
                ChineseLearningTracker.stripCommittedSuffix(after, trailingComposing) ?: return null
            }
            return ChineseLearningTracker.stripCommittedSuffix(afterCommitted, committed)
        }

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
