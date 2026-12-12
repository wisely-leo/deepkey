package com.copydeep.deepkey.ime.chinese

/**
 * Result of picking a candidate. [committed] is text to write now (possibly
 * empty); [state] is the remaining composition, or null when it finished.
 */
data class CandidateSelection(
    val committed: String,
    val state: ComposingState?,
)

/**
 * Engine-neutral Chinese input front end. [RimeChineseEngine] is the
 * librime-backed production engine and [PendingChineseEngine] buffers raw
 * pinyin during cold start.
 */
interface ChineseEngine {

    /** Current pinyin buffer and candidates, or null when not composing. */
    val composing: ComposingState?

    /** Appends a pinyin letter and returns the new state. */
    fun input(letter: Char): ComposingState?

    /** Removes the last pinyin letter; returns null when the buffer is empty. */
    fun backspace(): ComposingState?

    /** Commits candidate [index], possibly leaving a prefix of the input. */
    fun select(index: Int): CandidateSelection?

    /** Commits the default candidate, or the raw buffer when none matches. */
    fun commit(): String?

    /** Rebuilds the composition for [buffer] after a configuration change. */
    fun restore(buffer: String): ComposingState?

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
