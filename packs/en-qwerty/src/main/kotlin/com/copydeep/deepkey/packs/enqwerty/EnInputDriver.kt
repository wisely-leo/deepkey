package com.copydeep.deepkey.packs.enqwerty

import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.spi.PackInputDriver
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.ime.InputSession
import com.copydeep.deepkey.ime.prediction.Suggestion

/**
 * Input driver for [EnQwertyPack]: commits direct Latin characters, records
 * personalized English unigrams/bigrams on Space and QuickType taps, and
 * delegates deletion, Return, and cursor movement to the editor host.
 */
class EnInputDriver(
    private val host: Host,
) : PackInputDriver {

    interface Host {
        val beforeContextChars: Int
        fun session(): InputSession?
        fun isLearningAllowed(): Boolean
        fun textBeforeCursor(maxChars: Int): CharSequence?
        fun commit(text: String)
        fun commitSuggestion(suggestion: Suggestion)
        fun delete(isRepeat: Boolean): Boolean
        fun space()
        fun performReturn()
        fun moveCursor(direction: Int): Boolean
        fun onBeforeNonChineseInput()
        fun refreshSuggestions(refreshAutoCaps: Boolean = true)
    }

    override val packId: KeyboardPackId = KeyboardPackId.EN_QWERTY
    override val isComposing: Boolean = false

    override fun onEvent(event: PackKeyEvent): Boolean = when (event) {
        is PackKeyEvent.CharTap -> {
            host.onBeforeNonChineseInput()
            host.commit(event.text)
            host.refreshSuggestions()
            true
        }
        is PackKeyEvent.AccentSelected -> {
            host.onBeforeNonChineseInput()
            host.commit(event.text)
            host.refreshSuggestions()
            true
        }
        is PackKeyEvent.Delete -> {
            host.onBeforeNonChineseInput()
            val deleted = host.delete(event.isRepeat)
            host.refreshSuggestions()
            deleted
        }
        PackKeyEvent.DeleteRepeatEnded -> {
            host.refreshSuggestions()
            true
        }
        PackKeyEvent.Space -> {
            host.onBeforeNonChineseInput()
            if (host.isLearningAllowed()) {
                host.session()?.recordWordBefore(host.textBeforeCursor(host.beforeContextChars))
            }
            host.space()
            host.refreshSuggestions()
            true
        }
        PackKeyEvent.Return -> {
            host.onBeforeNonChineseInput()
            host.performReturn()
            host.refreshSuggestions()
            true
        }
        is PackKeyEvent.MoveCursor -> {
            host.onBeforeNonChineseInput()
            val moved = host.moveCursor(event.direction)
            if (moved) host.refreshSuggestions()
            moved
        }
        PackKeyEvent.TrackpadEnded -> {
            host.refreshSuggestions()
            true
        }
        is PackKeyEvent.SuggestionSelected -> {
            host.onBeforeNonChineseInput()
            val session = host.session() ?: return false
            val suggestion = session.takeSuggestion(event.index) ?: return false
            host.commitSuggestion(suggestion)
            if (host.isLearningAllowed()) {
                suggestion.learnWord?.let {
                    session.recordCommitted(it, suggestion.previousWord, displayText = suggestion.learnDisplay)
                }
            }
            host.refreshSuggestions()
            true
        }
        is PackKeyEvent.ShiftChanged -> {
            host.refreshSuggestions(refreshAutoCaps = false)
            true
        }
        is PackKeyEvent.CandidateSelected,
        is PackKeyEvent.PageChanged,
        is PackKeyEvent.PredictionSelected,
        PackKeyEvent.KaomojiOpen,
        is PackKeyEvent.KaomojiSelected,
        PackKeyEvent.KaomojiClosed,
        PackKeyEvent.SyllableBreak,
        is PackKeyEvent.Custom,
        -> false
    }

    override fun onCommitTransient(commitTypedLetters: Boolean) = Unit

    override fun onReset() = Unit
}
