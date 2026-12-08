package com.copydeep.deepkey.ime.prediction

/** A lexicon entry. [display] preserves the source's spelling/casing. */
data class WordEntry(
    val word: String,
    val count: Long,
    val display: String = word,
)

/**
 * Read-only word knowledge used by [EnglishPredictor]. Implementations are
 * expected to return entries sorted by descending frequency.
 */
interface Lexicon {

    /** Words that start with [prefix] (case-insensitive), excluding [prefix]. */
    fun completions(prefix: String, limit: Int): List<WordEntry>

    /** Words that most often follow [word] (case-insensitive). */
    fun nextWords(word: String, limit: Int): List<WordEntry>

    /** Suggestions shown at the start of an empty field. */
    fun starters(limit: Int): List<String> = DEFAULT_STARTERS.take(limit)

    companion object {
        val DEFAULT_STARTERS = listOf("I", "The", "I'm")
    }
}
