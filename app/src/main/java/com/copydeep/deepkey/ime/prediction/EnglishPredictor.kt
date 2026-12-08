package com.copydeep.deepkey.ime.prediction

import kotlin.math.ln

/**
 * Lightweight English QuickType model.
 *
 * When the user has a token in progress the first cell is the raw token in
 * quotes (the literal cell), followed by word completions. When there is no
 * token (after a space or punctuation) all cells are next-word predictions.
 * Capitalization follows the keyboard's Shift/Caps state, except when the
 * field is empty at a sentence start, where predictions stay capitalized.
 */
class EnglishPredictor(
    private val lexicon: Lexicon,
    private val history: UserHistory? = null,
    private val prior: (String) -> Double = ConversationalPrior::multiplier,
) {

    fun suggest(
        before: CharSequence?,
        after: CharSequence? = null,
        limit: Int = 3,
        capitalization: Capitalization = Capitalization.OFF,
    ): List<Suggestion> {
        if (limit <= 0) return emptyList()
        val context = parse(before?.toString().orEmpty())
        val results = ArrayList<Suggestion>(limit)

        if (context.currentToken.isNotEmpty()) {
            addLiteral(context, results)
            addCompletions(context, capitalization, limit, results)
        } else {
            addPredictions(context, capitalization, limit, results)
        }
        return results
    }

    /** Records a suggestion the user accepted. */
    fun recordCommitted(text: String, previousWord: String?) {
        val word = normalizeWord(text)
        if (word.isEmpty() || containsDigit(word)) return
        history?.record(previousWord, word)
    }

    /** Records the trailing word when the user commits a space. */
    fun recordWordBefore(before: CharSequence?) {
        val context = parse(before?.toString().orEmpty())
        val word = learnableWord(context.currentToken) ?: return
        if (containsDigit(word)) return
        history?.record(context.previousWord, word)
    }

    fun clearHistory(): Boolean =
        (history as? FileUserHistory)?.clearAndConfirm() ?: run {
            history?.clear()
            true
        }

    fun historySnapshot(): EnglishHistorySnapshot? =
        (history as? FileUserHistory)?.snapshot()

    fun close() {
        history?.close()
    }

    private fun addLiteral(context: Context, out: MutableList<Suggestion>) {
        val token = context.currentToken
        out += Suggestion(
            label = "“$token”",
            commitText = "",
            kind = SuggestionKind.LITERAL,
            replacePrefix = 0,
            learnWord = if (containsDigit(token)) null else learnableWord(token),
            previousWord = context.previousWord,
        )
    }

    private fun addCompletions(
        context: Context,
        capitalization: Capitalization,
        limit: Int,
        out: MutableList<Suggestion>,
    ) {
        if (out.size >= limit) return
        val token = context.currentToken
        val prefixLength = token.codePointCount(0, token.length)
        val seen = HashSet<String>()
        val candidates = lexicon.completions(token.lowercase(), limit * 6)
            .asSequence()
            .filter { !it.word.equals(token, ignoreCase = true) }
            .map { it to score(it, context.previousWord) }
            .sortedByDescending { it.second }

        for ((entry, _) in candidates) {
            if (out.size >= limit) break
            if (!seen.add(entry.word.lowercase())) continue
            val display = displayCompletion(entry.display, token, capitalization)
            out += Suggestion(
                label = display,
                commitText = display,
                kind = SuggestionKind.COMPLETION,
                replacePrefix = prefixLength,
                learnWord = display.lowercase(),
                previousWord = context.previousWord,
            )
        }
    }

    private fun addPredictions(
        context: Context,
        capitalization: Capitalization,
        limit: Int,
        out: MutableList<Suggestion>,
    ) {
        val previous = context.previousWord
        val seen = HashSet<String>()

        if (previous != null) {
            val candidates = lexicon.nextWords(previous.lowercase(), limit * 6)
                .asSequence()
                .map { it to score(it, previous) }
                .sortedByDescending { it.second }
            for ((entry, _) in candidates) {
                if (out.size >= limit) break
                if (!seen.add(entry.word.lowercase())) continue
                val display = displayPrediction(entry.display, capitalization, context.sentenceStart)
                out += predictionSuggestion(display, context, previous)
            }
        }

        if (out.size < limit) {
            for (starter in lexicon.starters(limit)) {
                if (out.size >= limit) break
                if (!seen.add(starter.lowercase())) continue
                val display = displayStarter(starter, capitalization)
                out += predictionSuggestion(display, context, previous)
            }
        }
    }

    private fun predictionSuggestion(
        display: String,
        context: Context,
        previousWord: String?,
    ): Suggestion = Suggestion(
        label = display,
        commitText = display,
        kind = SuggestionKind.PREDICTION,
        replacePrefix = 0,
        leadingSpace = context.hasText && !context.endsWithWhitespace,
        learnWord = display.lowercase(),
        previousWord = previousWord,
    )

    private fun score(entry: WordEntry, previousWord: String?): Double {
        var score = entry.count.toDouble() * prior(entry.word)
        val history = history ?: return score
        val wordCount = history.wordCount(entry.word)
        val pairCount = if (previousWord.isNullOrEmpty()) {
            0
        } else {
            history.bigramCount(previousWord.lowercase(), entry.word)
        }
        if (wordCount > 0 || pairCount > 0) {
            score *= 1.0 + 0.15 * ln(1.0 + wordCount + 2.0 * pairCount)
        }
        return score
    }

    private data class Context(
        val currentToken: String,
        val previousWord: String?,
        val sentenceStart: Boolean,
        val endsWithWhitespace: Boolean,
        val hasText: Boolean,
    )

    private fun parse(raw: String): Context {
        val text = if (raw.length > MAX_CONTEXT_CHARS) {
            raw.substring(raw.length - MAX_CONTEXT_CHARS)
        } else {
            raw
        }
        var index = text.length - 1
        while (index >= 0 && isTokenCharacter(text[index])) index--
        val currentToken = text.substring(index + 1)
        val endsWithWhitespace = text.isNotEmpty() && text.last().isWhitespace()

        var previousEnd = index
        while (previousEnd >= 0 && !isTokenCharacter(text[previousEnd])) previousEnd--
        var previousStart = previousEnd
        while (previousStart >= 0 && isTokenCharacter(text[previousStart])) previousStart--
        val previousWord = if (previousEnd > previousStart) {
            text.substring(previousStart + 1, previousEnd + 1)
        } else {
            null
        }

        var last = text.length - 1
        while (last >= 0 && (text[last].isWhitespace() || text[last] in CLOSERS)) last--
        val sentenceStart = last < 0 ||
            text[last] == '.' ||
            text[last] == '!' ||
            text[last] == '?' ||
            text[last] == '\n' ||
            text[last] == '\r'

        return Context(
            currentToken = currentToken,
            previousWord = previousWord,
            sentenceStart = sentenceStart,
            endsWithWhitespace = endsWithWhitespace,
            hasText = text.isNotEmpty(),
        )
    }

    private fun displayCompletion(
        word: String,
        prefix: String,
        capitalization: Capitalization,
    ): String {
        val base = applyCase(word, prefix)
        return when (capitalization) {
            Capitalization.CAPS -> base.uppercase()
            Capitalization.SHIFT -> capitalize(base)
            Capitalization.OFF -> base
        }
    }

    private fun displayPrediction(
        word: String,
        capitalization: Capitalization,
        sentenceStart: Boolean,
    ): String = when (capitalization) {
        Capitalization.CAPS -> word.uppercase()
        Capitalization.SHIFT -> capitalize(word)
        Capitalization.OFF -> if (sentenceStart) capitalize(word) else word
    }

    private fun displayStarter(word: String, capitalization: Capitalization): String =
        if (capitalization == Capitalization.CAPS) word.uppercase() else word

    private fun applyCase(word: String, prefix: String): String {
        if (prefix.isEmpty()) return word
        val letters = prefix.filter { it.isLetter() }
        if (letters.length >= 2 && letters.all { it.isUpperCase() }) {
            return word.uppercase()
        }
        return if (prefix.first().isUpperCase()) capitalize(word) else word
    }

    private fun capitalize(word: String): String =
        word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    private fun normalizeWord(text: String): String {
        var start = 0
        var end = text.length
        while (start < end && !isTokenCharacter(text[start])) start++
        while (end > start && !isTokenCharacter(text[end - 1])) end--
        return if (start < end) text.substring(start, end).lowercase() else ""
    }

    /**
     * A token may end with an apostrophe (the straight key value or a curly
     * `’` chosen from long-press); trailing apostrophes are not part of the
     * learned word, so tapping the literal cell does not record `the’`.
     */
    private fun learnableWord(text: String): String? =
        text.trimEnd('\'', '’').lowercase().ifEmpty { null }

    private fun isTokenCharacter(character: Char): Boolean =
        character in 'a'..'z' ||
            character in 'A'..'Z' ||
            character.isDigit() ||
            character == '\'' ||
            character == '’'

    private fun containsDigit(text: String): Boolean = text.any { it.isDigit() }

    private companion object {
        const val MAX_CONTEXT_CHARS = 160
        const val CLOSERS = "\"'’”)]}>"
    }
}
