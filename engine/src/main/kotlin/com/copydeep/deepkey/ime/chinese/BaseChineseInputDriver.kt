package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.spi.PackCustomEvent
import com.copydeep.deepkey.core.spi.PackInputDriver
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.ime.ChineseInputController
import com.copydeep.deepkey.ime.prediction.ChinesePredictor

/**
 * Shared host contract implemented by `:app` for Chinese composing keyboard
 * packs (`:packs:zh-qwerty`, `:packs:zh-t9`, or custom Chinese packs).
 */
interface ChineseDriverHost {
    val chineseInput: ChineseInputController
    fun canCompose(): Boolean
    fun isLearningAllowed(): Boolean
    fun textBeforeCursor(maxChars: Int): CharSequence?
    fun commit(text: String)
    fun delete(isRepeat: Boolean): Boolean
    fun space()
    fun performReturn()
    fun moveCursor(direction: Int): Boolean
    fun resetLearning()
    fun onPredictionCommitted(text: String, contextBefore: CharSequence?)
    fun onBeforeCandidateSelect() = Unit
    fun exitKaomoji()
    fun openKaomojiStrip(): Boolean
    fun recordKaomoji(text: String)
    fun refreshSuggestions(refreshAutoCaps: Boolean = true)
}

/**
 * Shared [PackInputDriver] base encapsulating the common Chinese composing,
 * accent commit, Return 确认, offline next-word prediction, and kaomoji
 * handling shared by [com.copydeep.deepkey.packs.zhqwerty.ZhQwertyInputDriver]
 * and [com.copydeep.deepkey.packs.zht9.ZhT9InputDriver].
 */
abstract class BaseChineseInputDriver(
    protected val chineseHost: ChineseDriverHost,
) : PackInputDriver {

    override val isComposing: Boolean
        get() = chineseHost.chineseInput.isComposing

    protected open fun finishPackTransientBeforeInput() {
        chineseHost.exitKaomoji()
    }

    protected open fun handleDeleteBeforeChinese(isRepeat: Boolean): Boolean = false

    /** Shifts long-press syllable break: off on nine-key, which has its own「分隔」key. */
    protected open fun allowsSyllableBreak(): Boolean = true

    protected open fun onBeforeKaomojiOpen() = Unit

    protected open fun handleCustomEvent(payload: PackCustomEvent): Boolean = false

    protected open fun onAfterReset() = Unit

    override fun onEvent(event: PackKeyEvent): Boolean = when (event) {
        is PackKeyEvent.CharTap -> {
            finishPackTransientBeforeInput()
            if (chineseHost.chineseInput.inputChar(event.text, event.tapHint)) {
                chineseHost.refreshSuggestions()
            } else {
                chineseHost.resetLearning()
                chineseHost.commit(event.text)
                chineseHost.refreshSuggestions()
            }
            true
        }
        is PackKeyEvent.AccentSelected -> {
            finishPackTransientBeforeInput()
            // Tone-marked Latin letters keep typed pinyin as literal text;
            // Chinese numerals (一~九/壹~玖) and punctuation variants commit the
            // default candidate first.
            if (containsLatinLetter(event.text)) {
                chineseHost.chineseInput.commitTypedLetters()
            } else {
                chineseHost.chineseInput.commitPending()
            }
            chineseHost.resetLearning()
            chineseHost.commit(event.text)
            chineseHost.refreshSuggestions()
            true
        }
        is PackKeyEvent.Delete -> {
            chineseHost.exitKaomoji()
            if (handleDeleteBeforeChinese(event.isRepeat)) {
                chineseHost.refreshSuggestions()
                true
            } else {
                when (chineseHost.chineseInput.delete(isRepeat = event.isRepeat)) {
                    ChineseInputController.DeleteOutcome.Handled -> {
                        chineseHost.refreshSuggestions()
                        true
                    }
                    ChineseInputController.DeleteOutcome.StopRepeat -> {
                        // Consumed, but nothing was removed: tell the repeat
                        // controller to stop instead of spinning on a no-op.
                        chineseHost.refreshSuggestions()
                        false
                    }
                    ChineseInputController.DeleteOutcome.NotHandled -> {
                        chineseHost.resetLearning()
                        val deleted = chineseHost.delete(event.isRepeat)
                        chineseHost.refreshSuggestions()
                        deleted
                    }
                }
            }
        }
        PackKeyEvent.DeleteRepeatEnded -> {
            chineseHost.chineseInput.finishDeleteRepeat()
            chineseHost.refreshSuggestions()
            true
        }
        PackKeyEvent.SyllableBreak -> {
            if (!allowsSyllableBreak()) {
                false
            } else if (chineseHost.chineseInput.toggleSyllableBreak()) {
                chineseHost.refreshSuggestions()
                true
            } else {
                false
            }
        }
        PackKeyEvent.Space -> {
            finishPackTransientBeforeInput()
            if (chineseHost.chineseInput.space()) {
                chineseHost.refreshSuggestions()
            } else {
                chineseHost.resetLearning()
                chineseHost.space()
                chineseHost.refreshSuggestions()
            }
            true
        }
        PackKeyEvent.Return -> {
            val wasComposing = chineseHost.chineseInput.isComposing
            finishPackTransientBeforeInput()
            val committedPinyin = chineseHost.chineseInput.commitTypedLetters()
            chineseHost.resetLearning()
            if (wasComposing && committedPinyin) {
                chineseHost.refreshSuggestions()
            } else {
                chineseHost.performReturn()
                chineseHost.refreshSuggestions()
            }
            true
        }
        is PackKeyEvent.MoveCursor -> {
            // An unfinished pinyin buffer stays editable: every step moves
            // the insertion point inside the buffer instead of finishing the
            // marked text and committing the letters.
            if (chineseHost.chineseInput.moveComposingCaret(event.direction)) {
                true
            } else {
                finishPackTransientBeforeInput()
                val committedPinyin = chineseHost.chineseInput.commitTypedLetters()
                chineseHost.resetLearning()
                val moved = chineseHost.moveCursor(event.direction)
                if (committedPinyin || moved) {
                    chineseHost.refreshSuggestions()
                }
                committedPinyin || moved
            }
        }
        PackKeyEvent.TrackpadEnded -> {
            chineseHost.refreshSuggestions()
            true
        }
        is PackKeyEvent.SuggestionSelected -> false
        is PackKeyEvent.CandidateSelected -> {
            // ChineseInputController.selectCandidate() resets the observed
            // composing span via onComposingSpanEnded() only after the pick
            // succeeds, so a failed selection leaves external-cancel tracking intact.
            val selected = chineseHost.chineseInput.selectCandidate(event.index)
            if (selected) chineseHost.refreshSuggestions()
            selected
        }
        is PackKeyEvent.PredictionSelected -> {
            finishPackTransientBeforeInput()
            val learningAllowed = chineseHost.isLearningAllowed()
            val before = if (learningAllowed) {
                chineseHost.textBeforeCursor(ChinesePredictor.CONTEXT_CHARS)
            } else {
                null
            }
            chineseHost.commit(event.text)
            chineseHost.onPredictionCommitted(event.text, before)
            chineseHost.refreshSuggestions()
            true
        }
        PackKeyEvent.KaomojiOpen -> {
            if (!chineseHost.canCompose()) {
                false
            } else {
                onBeforeKaomojiOpen()
                chineseHost.chineseInput.commitPending()
                val opened = chineseHost.openKaomojiStrip()
                if (opened) chineseHost.refreshSuggestions()
                opened
            }
        }
        is PackKeyEvent.KaomojiSelected -> {
            chineseHost.resetLearning()
            if (chineseHost.isLearningAllowed()) {
                chineseHost.recordKaomoji(event.text)
            }
            chineseHost.commit(event.text)
            chineseHost.exitKaomoji()
            chineseHost.refreshSuggestions()
            true
        }
        PackKeyEvent.KaomojiClosed -> {
            chineseHost.refreshSuggestions()
            true
        }
        is PackKeyEvent.PageChanged,
        is PackKeyEvent.ShiftChanged,
        -> {
            chineseHost.refreshSuggestions(refreshAutoCaps = false)
            true
        }
        is PackKeyEvent.Custom -> handleCustomEvent(event.payload)
    }

    override fun onCommitTransient(commitTypedLetters: Boolean) {
        finishPackTransientBeforeInput()
        if (commitTypedLetters) {
            chineseHost.chineseInput.commitTypedLetters()
        } else {
            chineseHost.chineseInput.commitPending()
        }
    }

    override fun onReset() {
        chineseHost.exitKaomoji()
        onAfterReset()
        chineseHost.chineseInput.reset()
        chineseHost.resetLearning()
    }

    companion object {
        internal fun containsLatinLetter(text: String): Boolean {
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN) return true
                i += Character.charCount(cp)
            }
            return false
        }
    }
}
