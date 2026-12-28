package com.copydeep.deepkey.core.model

/**
 * Spatial touch metadata captured for one QWERTY Chinese letter keystroke.
 */
data class PinyinTapHint(
    val primaryChar: Char,
    val secondaryChar: Char? = null,
    val edgeBias: Float = 0f,
)

/**
 * Chinese composing state: readable composing [text] shown as marked text in
 * the editor, ordered [candidates] shown in the candidate bar, and T9-specific
 * first-syllable [pinyinOptions] / [selectedPinyinIndex].
 */
data class ComposingState(
    val text: String,
    val candidates: List<String>,
    val pinyinOptions: List<String> = emptyList(),
    val selectedPinyinIndex: Int = -1,
    val rawBuffer: String = text,
    val lockedPinyin: String? = pinyinOptions.getOrNull(selectedPinyinIndex),
    val hasMoreCandidates: Boolean = false,
)

/**
 * Result of picking a candidate. [committed] is text to write now (possibly
 * empty); [state] is the remaining composition, or null when it finished.
 */
data class CandidateSelection(
    val committed: String,
    val state: ComposingState?,
)

/** Origin of a candidate produced by a Chinese candidate pipeline. */
sealed interface CandidateSource {
    data class RimeRaw(val originalIndex: Int) : CandidateSource
    data class RimeShadow(val originalIndex: Int, val shadowQuery: String) : CandidateSource
    /** Curated high-frequency short English word injected by the 26-key mixed-input catalog. */
    data object MixedEnglish : CandidateSource
}

/**
 * Strongly typed candidate entry replacing parallel raw arrays inside
 * RimeChineseEngine so raw Rime and shadow-corrected candidates share one
 * clean pipeline.
 */
data class ResolvedCandidate(
    val text: String,
    val consumedRawLength: Int,
    val source: CandidateSource,
)

/** Active Chinese librime schema backing [ChineseEngine]. */
enum class ChineseSchema(
    val schemaId: String,
    val exactSchemaId: String,
) {
    QWERTY(
        schemaId = "rime_ice",
        exactSchemaId = "rime_ice_exact",
    ),
    T9(
        schemaId = "t9",
        exactSchemaId = "t9_exact",
    ),
    ;

    /** Resolves the deployed librime schema id for the active fuzzy-pinyin mode. */
    fun resolveSchemaId(fuzzyPinyin: Boolean): String =
        if (fuzzyPinyin) schemaId else exactSchemaId
}

/**
 * Engine-neutral Chinese input front end.
 */
interface ChineseEngine {

    val schema: ChineseSchema
        get() = ChineseSchema.QWERTY

    val composing: ComposingState?

    fun literalText(): String? = composing?.text

    fun setSchema(schema: ChineseSchema): Boolean = schema == ChineseSchema.QWERTY

    fun setFuzzyPinyinEnabled(enabled: Boolean): Boolean = true

    fun setPinyinCorrectionEnabled(enabled: Boolean): Boolean = true

    fun setMixedEnglishEnabled(enabled: Boolean): Boolean = true

    fun configure(
        schema: ChineseSchema,
        fuzzyPinyin: Boolean,
        pinyinCorrection: Boolean = true,
        mixedEnglish: Boolean = true,
    ): Boolean =
        setFuzzyPinyinEnabled(fuzzyPinyin) &&
            setPinyinCorrectionEnabled(pinyinCorrection) &&
            setMixedEnglishEnabled(mixedEnglish) &&
            setSchema(schema)

    fun input(letter: Char): ComposingState?

    fun input(letter: Char, tapHint: PinyinTapHint?): ComposingState? = input(letter)

    fun backspace(): ComposingState?

    fun backspace(deferQuery: Boolean): ComposingState? = backspace()

    fun flushDeferredQuery(): ComposingState? = composing

    fun selectPinyin(index: Int): ComposingState? = composing

    fun cyclePinyin(): ComposingState? = composing

    /** Requests loading remaining candidates when the engine initially served a compact page. */
    fun expandCandidates(): ComposingState? = composing

    fun select(index: Int): CandidateSelection?

    fun commit(): String?

    fun restore(buffer: String, lockedPinyin: String? = null): ComposingState?

    /**
     * Rebuilds the composition after an in-place edit inside the pinyin.
     *
     * Unlike [restore], an engine with an async query executor should do the
     * candidate query off the main thread and hand the provisional state back
     * immediately (the final state is delivered through its async callback).
     * When [deferQuery] is true (long-press delete repeat) the candidate list
     * stays frozen until [flushDeferredQuery] runs on release.
     */
    fun restoreAfterEdit(
        buffer: String,
        lockedPinyin: String? = null,
        deferQuery: Boolean = false,
    ): ComposingState? = restore(buffer, lockedPinyin)

    /**
     * Candidate preview for [buffer] without changing the live composition.
     *
     * Used to follow the in-pinyin insertion point: the controller asks for the
     * spelling before the caret and swaps the candidate list while the result
     * is still valid. Engines with no spare query path keep the default and
     * pass null, which leaves the full-buffer candidates on screen.
     */
    fun previewCandidates(buffer: String, onResult: (List<String>?) -> Unit) {
        onResult(null)
    }

    fun setLearningEnabled(enabled: Boolean) {}

    fun reset()

    fun close() {}

    companion object {
        const val MAX_BUFFER = 64

        /**
         * Keeps lowercase ASCII pinyin letters and single syllable separators,
         * capped at [MAX_BUFFER]. Repeated separators collapse and a leading one
         * is dropped, while a trailing separator is kept: the manual
         * syllable-break gesture appends one at the end (`fang'`) so the next
         * letters start a new syllable, the same way the nine-key delimiter
         * already reaches rime.
         */
        fun sanitizePinyinBuffer(buffer: String): String =
            buildString(buffer.length.coerceAtMost(MAX_BUFFER)) {
                for (ch in buffer) {
                    val lower = ch.lowercaseChar()
                    when {
                        lower in 'a'..'z' -> {
                            if (length < MAX_BUFFER) append(lower)
                        }
                        lower == '\'' && isNotEmpty() && last() != '\'' && length < MAX_BUFFER ->
                            append(lower)
                    }
                }
            }
    }
}
