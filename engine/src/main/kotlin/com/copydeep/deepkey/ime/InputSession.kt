package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.core.model.CandidateSelection
import com.copydeep.deepkey.core.model.ChineseEngine
import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.ime.chinese.RimeChineseEngine
import com.copydeep.deepkey.ime.prediction.Capitalization
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.Suggestion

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
    private var englishAllCapsField = false
    private var chineseLearningAllowed = false

    init {
        syncFallbackEnglishLexicon()
    }

    val hasEnglishPredictor: Boolean
        get() = predictor != null

    fun setPredictor(englishPredictor: EnglishPredictor) {
        predictor = englishPredictor
        syncFallbackEnglishLexicon()
    }

    var suggestions: List<Suggestion> = emptyList()
        private set

    /** Current Chinese composing state, or null when not composing. */
    val chineseComposing: ComposingState?
        get() = chinese.composing

    /** Full literal reading to commit when ending Chinese composing without picking a candidate. */
    fun chineseLiteralText(): String? = chinese.literalText()

    fun updateEditorPolicy(info: EditorInfo) =
        updateEditorPolicy(EditorFieldProfile.from(info))

    fun updateEditorPolicy(profile: EditorFieldProfile) {
        eligible = profile.showsEnglishSuggestions
        if (!eligible) suggestions = emptyList()
        englishLearningAllowed = profile.allowsEnglishLearning
        englishAllCapsField = profile.isAllCaps
        chineseLearningAllowed = profile.allowsPersonalizedLearning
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

    fun recordCommitted(text: String, previousWord: String?, displayText: String? = null) {
        if (!englishLearningAllowed) return
        predictor?.recordCommitted(
            text = text,
            previousWord = previousWord,
            allowAllCapsDisplay = !englishAllCapsField,
            displayText = displayText,
        )
    }

    fun recordWordBefore(before: CharSequence?) {
        if (!englishLearningAllowed) return
        predictor?.recordWordBefore(before, allowAllCapsDisplay = !englishAllCapsField)
    }

    val chineseSchema: ChineseSchema
        get() = chinese.schema

    fun setChineseSchema(schema: ChineseSchema): Boolean = chinese.setSchema(schema)

    fun configureChinese(
        schema: ChineseSchema,
        fuzzyPinyin: Boolean,
        pinyinCorrection: Boolean = true,
        mixedEnglish: Boolean = true,
    ): Boolean = chinese.configure(schema, fuzzyPinyin, pinyinCorrection, mixedEnglish)

    fun inputChinese(letter: Char, tapHint: PinyinTapHint? = null): ComposingState? =
        chinese.input(letter, tapHint)

    fun deleteChinese(deferQuery: Boolean = false): ComposingState? =
        chinese.backspace(deferQuery)

    fun flushChineseDelete(): ComposingState? = chinese.flushDeferredQuery()

    fun selectChinesePinyin(index: Int): ComposingState? = chinese.selectPinyin(index)

    fun cycleChinesePinyin(): ComposingState? = chinese.cyclePinyin()

    fun expandChineseCandidates(): ComposingState? = chinese.expandCandidates()

    fun selectChineseCandidate(index: Int): CandidateSelection? = chinese.select(index)

    fun commitChinese(): String? = chinese.commit()

    /** Rebuilds a composition after the input view was recreated. */
    fun restoreChinese(buffer: String, lockedPinyin: String? = null): ComposingState? =
        chinese.restore(buffer, lockedPinyin)

    /**
     * Rebuilds the composition from an edit inside the pinyin buffer. For a
     * synchronous engine the returned state is already final; for an async one
     * a provisional state returns immediately and the final candidate list
     * arrives through the async callback. `deferQuery` follows the
     * hold-delete freeze contract.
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
        syncFallbackEnglishLexicon()
    }

    fun close() {
        (chinese as? RimeChineseEngine)?.setFallbackEnglishLexicon(null)
        predictor = null
        suggestions = emptyList()
    }

    private fun syncFallbackEnglishLexicon() {
        (chinese as? RimeChineseEngine)?.setFallbackEnglishLexicon(predictor?.wordLexicon)
    }
}
