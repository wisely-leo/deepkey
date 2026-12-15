package com.copydeep.deepkey.ime.chinese

/**
 * Result of picking a candidate. [committed] is text to write now (possibly
 * empty); [state] is the remaining composition, or null when it finished.
 */
data class CandidateSelection(
    val committed: String,
    val state: ComposingState?,
)

/** Active Chinese librime schema backing [ChineseEngine]. */
enum class ChineseSchema(val schemaId: String) {
    QWERTY("rime_ice"),
    T9("t9"),
}

/**
 * Engine-neutral Chinese input front end. [RimeChineseEngine] is the
 * librime-backed production engine and [PendingChineseEngine] buffers raw
 * input during cold start.
 */
interface ChineseEngine {

    /** Active schema (full-pinyin QWERTY vs 9-key T9). */
    val schema: ChineseSchema
        get() = ChineseSchema.QWERTY

    /** Current composing state, or null when not composing. */
    val composing: ComposingState?

    /** Switches the active schema and resets any in-progress composition. */
    fun setSchema(schema: ChineseSchema): Boolean = schema == ChineseSchema.QWERTY

    /** Appends an input character (QWERTY: `a`–`z`; T9: `2`–`9`, `a`–`z`, `'`). */
    fun input(letter: Char): ComposingState?

    /** Removes the last input token; returns null when the buffer is empty. */
    fun backspace(): ComposingState?

    /**
     * Removes the last input token. When [deferQuery] is true (during
     * press-and-hold delete repeat), keeps the candidate list frozen until
     * [flushDeferredQuery] runs on release (matching iOS 18's two-update contract).
     */
    fun backspace(deferQuery: Boolean): ComposingState? = backspace()

    /** Dispatches the final candidate refresh after deferred delete-repeat ticks. */
    fun flushDeferredQuery(): ComposingState? = composing

    /** Toggles locking the T9 first-syllable pinyin option at [index] (no-op in QWERTY). */
    fun selectPinyin(index: Int): ComposingState? = composing

    /** Cycles T9 first-syllable pinyin options (no-op in QWERTY). */
    fun cyclePinyin(): ComposingState? = composing

    /** Commits candidate [index], possibly leaving a prefix of the input. */
    fun select(index: Int): CandidateSelection?

    /** Commits the default candidate, or the raw buffer when none matches. */
    fun commit(): String?

    /** Rebuilds the composition for [buffer] (and optional T9 [lockedPinyin]). */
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

    /** Enables or disables persisting selections into the user dictionary. */
    fun setLearningEnabled(enabled: Boolean) {}

    fun reset()

    fun close() {}

    companion object {
        const val MAX_BUFFER = 64

        /**
         * Keeps lowercase ASCII pinyin letters and single syllable separators,
         * capped at [MAX_BUFFER]. Repeated separators collapse and a leading or
         * trailing one is dropped, so a buffer that carries a manual
         * segmentation (`xi'an`) is still a valid rime spelling.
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
                while (isNotEmpty() && last() == '\'') setLength(length - 1)
            }
    }
}
