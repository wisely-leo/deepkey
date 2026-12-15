package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.ime.chinese.CandidateSelection
import com.copydeep.deepkey.ime.chinese.ChineseEngine
import com.copydeep.deepkey.ime.chinese.ChineseSchema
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
    private var predictor: EnglishPredictor? = null,
    private var chinese: ChineseEngine,
) {

    private var eligible = false
    private var englishLearningAllowed = false
    private var chineseLearningAllowed = false

    val hasEnglishPredictor: Boolean
        get() = predictor != null

    fun setPredictor(englishPredictor: EnglishPredictor) {
        predictor = englishPredictor
    }

    var suggestions: List<Suggestion> = emptyList()
        private set

    /** Current Chinese composing state, or null when not composing. */
    val chineseComposing: ComposingState?
        get() = chinese.composing

    fun updateEditorPolicy(info: EditorInfo) {
        eligible = SuggestionEligibility.showsSuggestions(info.inputType)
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

    fun updateContext(
        before: CharSequence?,
        capitalization: Capitalization,
    ) {
        val activePredictor = predictor
        suggestions = if (eligible && activePredictor != null) {
            activePredictor.suggest(before, capitalization = capitalization)
        } else {
            emptyList()
        }
    }

    fun takeSuggestion(index: Int): Suggestion? = suggestions.getOrNull(index)

    fun recordCommitted(text: String, previousWord: String?) {
        if (!englishLearningAllowed) return
        predictor?.recordCommitted(text, previousWord)
    }

    fun recordWordBefore(before: CharSequence?) {
        if (!englishLearningAllowed) return
        predictor?.recordWordBefore(before)
    }

    fun clearEnglishHistory(): Boolean = predictor?.clearHistory() ?: false

    fun englishHistorySnapshot(): EnglishHistorySnapshot? =
        predictor?.historySnapshot()

    val chineseSchema: ChineseSchema
        get() = chinese.schema

    fun setChineseSchema(schema: ChineseSchema): Boolean = chinese.setSchema(schema)

    fun inputChinese(letter: Char): ComposingState? = chinese.input(letter)

    fun deleteChinese(deferQuery: Boolean = false): ComposingState? =
        chinese.backspace(deferQuery)

    fun flushChineseDelete(): ComposingState? = chinese.flushDeferredQuery()

    fun selectChinesePinyin(index: Int): ComposingState? = chinese.selectPinyin(index)

    fun cycleChinesePinyin(): ComposingState? = chinese.cyclePinyin()

    fun selectChineseCandidate(index: Int): CandidateSelection? = chinese.select(index)

    fun commitChinese(): String? = chinese.commit()

    /** Rebuilds a composition after the input view was recreated. */
    fun restoreChinese(buffer: String, lockedPinyin: String? = null): ComposingState? =
        chinese.restore(buffer, lockedPinyin)

    /**
     * Rebuilds the composition after an in-place edit inside the pinyin. The
     * engine keeps the async query contract: with an executor the provisional
     * state returns immediately and the final candidate list arrives through
     * the async callback. `deferQuery` follows the hold-delete freeze contract.
     */
    fun restoreChineseAfterEdit(
        buffer: String,
        lockedPinyin: String? = null,
        deferQuery: Boolean = false,
    ): ComposingState? = chinese.restoreAfterEdit(buffer, lockedPinyin, deferQuery)

    /** Candidate preview for a prefix of the live composition (caret linkage). */
    fun previewChineseCandidates(buffer: String, onResult: (List<String>?) -> Unit) =
        chinese.previewCandidates(buffer, onResult)

    fun resetChinese() {
        chinese.reset()
    }

    /**
     * Swaps in a Chinese engine (librime once deployed, or placeholder during
     * reset). [RimeController] exclusively owns native session teardown.
     */
    fun replaceChineseEngine(engine: ChineseEngine) {
        if (chinese === engine) return
        chinese = engine
        chinese.setLearningEnabled(chineseLearningAllowed)
    }

    fun close() {
        predictor?.close()
        predictor = null
    }
}
