package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.ime.chinese.CandidateSelection
import com.copydeep.deepkey.ime.chinese.ChineseEngine
import com.copydeep.deepkey.ime.chinese.ComposingState
import com.copydeep.deepkey.ime.prediction.Capitalization
import com.copydeep.deepkey.ime.prediction.EnglishHistorySnapshot
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.Suggestion
import com.copydeep.deepkey.ime.prediction.SuggestionEligibility

/**
 * Engine-neutral coordinator between the IME service and the prediction /
 * Chinese engines. The keyboard only sees plain suggestion and candidate
 * strings; composing text is forwarded to the editor by the service.
 */
class InputSession(
    private val predictor: EnglishPredictor,
    private var chinese: ChineseEngine,
) {

    private var eligible = false
    private var englishLearningAllowed = false
    private var chineseLearningAllowed = true

    var suggestions: List<Suggestion> = emptyList()
        private set

    /** Current Chinese composing state, or null when not composing. */
    var chineseComposing: ComposingState? = null
        private set

    fun updateLearningPolicy(info: EditorInfo) {
        englishLearningAllowed = SuggestionEligibility.allowsEnglishLearning(
            info.inputType,
            info.imeOptions,
        )
        chineseLearningAllowed = SuggestionEligibility.allowsPersonalizedLearning(
            info.inputType,
            info.imeOptions,
        )
        chinese.setLearningEnabled(chineseLearningAllowed)
    }

    fun startInput(
        info: EditorInfo,
        before: CharSequence?,
        after: CharSequence?,
        capitalization: Capitalization,
    ) {
        eligible = SuggestionEligibility.isEligible(info.inputType)
        updateLearningPolicy(info)
        updateContext(before, after, capitalization)
    }

    fun updateContext(
        before: CharSequence?,
        after: CharSequence?,
        capitalization: Capitalization,
    ) {
        suggestions = if (eligible) {
            predictor.suggest(before, after, capitalization = capitalization)
        } else {
            emptyList()
        }
    }

    fun takeSuggestion(index: Int): Suggestion? = suggestions.getOrNull(index)

    fun recordCommitted(text: String, previousWord: String?) {
        if (!englishLearningAllowed) return
        predictor.recordCommitted(text, previousWord)
    }

    fun recordWordBefore(before: CharSequence?) {
        if (!englishLearningAllowed) return
        predictor.recordWordBefore(before)
    }

    fun clearEnglishHistory(): Boolean = predictor.clearHistory()

    fun englishHistorySnapshot(): EnglishHistorySnapshot? =
        predictor.historySnapshot()

    fun inputChinese(letter: Char): ComposingState? {
        chineseComposing = chinese.input(letter)
        return chineseComposing
    }

    fun deleteChinese(): ComposingState? {
        chineseComposing = chinese.backspace()
        return chineseComposing
    }

    fun selectChineseCandidate(index: Int): CandidateSelection? {
        val selection = chinese.select(index) ?: return null
        chineseComposing = selection.state
        return selection
    }

    fun commitChinese(): String? {
        val text = chinese.commit() ?: return null
        chineseComposing = null
        return text
    }

    /** Rebuilds a composition after the input view was recreated. */
    fun restoreChinese(buffer: String): ComposingState? {
        chineseComposing = chinese.restore(buffer)
        return chineseComposing
    }

    fun resetChinese() {
        chinese.reset()
        chineseComposing = null
    }

    /** Swaps in a Chinese engine (librime once deployed, or fallback during reset). */
    fun replaceChineseEngine(engine: ChineseEngine, closePrevious: Boolean = true) {
        if (chinese === engine) return
        if (closePrevious) chinese.close()
        chinese = engine
        chinese.setLearningEnabled(chineseLearningAllowed)
        chineseComposing = null
    }

    fun close() {
        predictor.close()
        chinese.close()
    }
}
