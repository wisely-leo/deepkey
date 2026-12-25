package com.copydeep.deepkey.ime.prediction

import com.copydeep.deepkey.ime.AutoCaps
import java.util.Locale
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
    /** False if the backing [Lexicon] failed to load its word table. */
    val isReady: Boolean
        get() = !lexicon.isEmpty

    /** Read-only access to the loaded English lexicon for shared Layer 2 mixed-English lookup. */
    internal val wordLexicon: Lexicon
        get() = lexicon

    fun suggest(
        before: CharSequence?,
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
        if (word.isEmpty() || word.length > MAX_LEARNABLE_WORD_LENGTH || containsDigit(word)) return
        history?.record(sanitizePreviousWord(previousWord), word)
    }

    /** Records the trailing word when the user commits a space. */
    fun recordWordBefore(before: CharSequence?) {
        val context = parse(before?.toString().orEmpty())
        val word = learnableWord(context.currentToken) ?: return
        if (containsDigit(word)) return
        history?.record(sanitizePreviousWord(context.previousWord), word)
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
        val lowerToken = normalizeLookupKey(token)
        val lowerPrevious = context.previousWord?.let(::normalizePreviousLookupKey)
        val prefixLength = token.codePointCount(0, token.length)
        val seen = HashSet<String>()
        val candidates = rankCandidates(lexicon.completions(lowerToken, limit * 6), lowerPrevious)
        for (entry in candidates) {
            if (out.size >= limit) break
            val display = displayCompletion(entry.display, token, capitalization)
            if (display == token) continue
            val key = asciiLower(entry.word)
            if (!seen.add(key)) continue
            out += Suggestion(
                label = display,
                commitText = display,
                kind = SuggestionKind.COMPLETION,
                replacePrefix = prefixLength,
                learnWord = asciiLower(display),
                previousWord = context.previousWord,
            )
        }
        // Fallback 1-edit spelling suggestions only when exact prefix
        // completions leave empty slots and the token is not already a valid word.
        if (out.size < limit && !containsDigit(token) && !lexicon.containsWord(lowerToken)) {
            val corrections = rankCorrections(
                raw = lexicon.corrections(lowerToken, limit * 6),
                lowerPreviousWord = lowerPrevious,
            )
            for (entry in corrections) {
                if (out.size >= limit) break
                val display = displayCompletion(entry.display, token, capitalization)
                if (display == token) continue
                val key = asciiLower(entry.word)
                if (!seen.add(key)) continue
                out += Suggestion(
                    label = display,
                    commitText = display,
                    kind = SuggestionKind.COMPLETION,
                    replacePrefix = prefixLength,
                    learnWord = asciiLower(display),
                    previousWord = context.previousWord,
                )
            }
        }
    }

    private fun addPredictions(
        context: Context,
        capitalization: Capitalization,
        limit: Int,
        out: MutableList<Suggestion>,
    ) {
        val previous = context.previousWord
        val lowerPrevious = previous?.let(::normalizePreviousLookupKey)
        val seen = HashSet<String>()

        if (lowerPrevious != null) {
            val candidates = rankCandidates(lexicon.nextWords(lowerPrevious, limit * 6), lowerPrevious)
            for (entry in candidates) {
                if (out.size >= limit) break
                val key = asciiLower(entry.word)
                if (!seen.add(key)) continue
                val display = displayPrediction(entry.display, capitalization, context.sentenceStart)
                out += predictionSuggestion(display, context, previous)
            }
        }

        if (out.size < limit) {
            for (starter in lexicon.starters(limit)) {
                if (out.size >= limit) break
                if (!seen.add(starter.lowercase(Locale.ROOT))) continue
                val display = displayStarter(starter, capitalization, context.sentenceStart)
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
        learnWord = display.lowercase(Locale.ROOT),
        previousWord = previousWord,
    )

    private fun rankCandidates(
        raw: List<WordEntry>,
        lowerPreviousWord: String?,
    ): List<WordEntry> {
        val n = raw.size
        if (n <= 1) return raw
        val scores = DoubleArray(n) { i ->
            val entry = raw[i]
            entry.count.toDouble() * prior(entry.word)
        }
        applyUserHistoryBoost(raw, lowerPreviousWord, scores)
        val ordered = ArrayList<WordEntry>(raw)
        sortByScoreDescending(ordered, scores)
        return ordered
    }

    private fun rankCorrections(
        raw: List<CorrectionEntry>,
        lowerPreviousWord: String?,
    ): List<WordEntry> {
        val n = raw.size
        if (n == 0) return emptyList()
        if (n == 1) return listOf(raw[0].entry)

        val entries = ArrayList<WordEntry>(n)
        for (i in 0 until n) entries.add(raw[i].entry)

        val nextWords = if (lowerPreviousWord != null) {
            lexicon.nextWords(lowerPreviousWord, BIGRAM_BOOST_WINDOW)
        } else {
            emptyList()
        }
        val scores = DoubleArray(n) { i ->
            val item = raw[i]
            var s = item.entry.count.toDouble() * item.penalty * prior(item.entry.word)
            if (nextWords.any { it.word == item.entry.word }) {
                s *= STATIC_BIGRAM_CORRECTION_BOOST
            }
            s
        }
        applyUserHistoryBoost(entries, lowerPreviousWord, scores)
        sortByScoreDescending(entries, scores)
        return entries
    }

    private fun applyUserHistoryBoost(
        entries: List<WordEntry>,
        lowerPreviousWord: String?,
        scores: DoubleArray,
    ) {
        val hist = history ?: return
        val n = entries.size
        val wordCounts = IntArray(n)
        val bigramCounts = IntArray(n)
        hist.batchCounts(lowerPreviousWord, entries, wordCounts, bigramCounts)
        for (i in 0 until n) {
            val wc = wordCounts[i]
            val bc = bigramCounts[i]
            if (wc > 0 || bc > 0) {
                scores[i] *= 1.0 + 0.15 * ln(1.0 + wc + 2.0 * bc)
            }
        }
    }

    /** Small candidate pool (<= 18): insertion sort preserves stability with zero Pair boxing. */
    private fun sortByScoreDescending(entries: ArrayList<WordEntry>, scores: DoubleArray) {
        for (i in 1 until entries.size) {
            val keyEntry = entries[i]
            val keyScore = scores[i]
            var j = i - 1
            while (j >= 0 && scores[j] < keyScore) {
                entries[j + 1] = entries[j]
                scores[j + 1] = scores[j]
                j--
            }
            entries[j + 1] = keyEntry
            scores[j + 1] = keyScore
        }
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
        var tokenStart = index + 1
        while (tokenStart < text.length && isApostrophe(text[tokenStart])) tokenStart++
        val currentToken = text.substring(tokenStart)
        val endsWithWhitespace = text.isNotEmpty() && text.last().isWhitespace()

        var previousEnd = index
        var crossedBoundary = tokenStart > index + 1
        while (!crossedBoundary && previousEnd >= 0 && !isTokenCharacter(text[previousEnd])) {
            val ch = text[previousEnd]
            if (isSentenceBoundary(ch) || !ch.isWhitespace()) {
                crossedBoundary = true
                break
            }
            previousEnd--
        }
        val previousWord = if (!crossedBoundary && previousEnd >= 0) {
            var previousStart = previousEnd
            while (previousStart >= 0 && isTokenCharacter(text[previousStart])) previousStart--
            var cleanStart = previousStart + 1
            var cleanEnd = previousEnd + 1
            while (cleanStart < cleanEnd && isApostrophe(text[cleanStart])) cleanStart++
            while (cleanEnd > cleanStart && isApostrophe(text[cleanEnd - 1])) cleanEnd--
            if (cleanEnd > cleanStart) {
                text.substring(cleanStart, cleanEnd)
            } else {
                null
            }
        } else {
            null
        }

        // Next-word predictions after terminal punctuation insert a leading space,
        // so treat `"Hello."` as a sentence start for prediction capitalization.
        val sentenceStart = AutoCaps.isSentenceStart(text, requireSpaceAfterTerminator = false)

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
            Capitalization.CAPS -> base.uppercase(Locale.ROOT)
            Capitalization.SHIFT -> capitalize(base)
            Capitalization.OFF -> base
        }
    }

    private fun displayPrediction(
        word: String,
        capitalization: Capitalization,
        sentenceStart: Boolean,
    ): String = when (capitalization) {
        Capitalization.CAPS -> word.uppercase(Locale.ROOT)
        Capitalization.SHIFT -> capitalize(word)
        Capitalization.OFF -> if (sentenceStart) capitalize(word) else word
    }

    private fun displayStarter(
        word: String,
        capitalization: Capitalization,
        sentenceStart: Boolean,
    ): String = when (capitalization) {
        Capitalization.CAPS -> word.uppercase(Locale.ROOT)
        Capitalization.SHIFT -> capitalize(word)
        Capitalization.OFF -> if (sentenceStart || isFirstPersonPronoun(word)) {
            word
        } else {
            word.lowercase(Locale.ROOT)
        }
    }

    private fun isFirstPersonPronoun(word: String): Boolean =
        word == "I" || word.startsWith("I'") || word.startsWith("I’")

    private fun isSentenceBoundary(character: Char): Boolean =
        character == '.' || character == '!' || character == '?' ||
            character == '\n' || character == '\r'

    private fun applyCase(word: String, prefix: String): String {
        if (prefix.isEmpty()) return word
        val letters = prefix.filter { it.isLetter() }
        if (letters.length >= 2 && letters.all { it.isUpperCase() }) {
            return word.uppercase(Locale.ROOT)
        }
        return if (prefix.first().isUpperCase()) capitalize(word) else word
    }

    private fun capitalize(word: String): String =
        word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }

    private fun normalizeWord(text: String): String {
        var start = 0
        var end = text.length
        while (start < end && !isTokenCharacter(text[start])) start++
        while (end > start && !isTokenCharacter(text[end - 1])) end--
        return if (start < end) {
            normalizeApostrophes(text.substring(start, end)).trim('\'').lowercase(Locale.ROOT)
        } else {
            ""
        }
    }

    /**
     * A token may start or end with a straight or curly apostrophe; outer
     * quote/apostrophe characters are not part of the learned word, so quoting
     * `'hello'` or tapping the literal cell for `the’` never pollutes history.
     */
    private fun learnableWord(text: String): String? =
        normalizeApostrophes(text)
            .trim('\'')
            .lowercase(Locale.ROOT)
            .takeIf { it.isNotEmpty() && it.length <= MAX_LEARNABLE_WORD_LENGTH }

    /**
     * Sanitizes a preceding context token before recording a bigram: drops
     * digit-bearing or overlong tokens (OTPs, PINs, URLs/hashes), normalizes
     * curly apostrophes, and strips leading/trailing apostrophes while preserving
     * letter case.
     */
    private fun sanitizePreviousWord(previousWord: String?): String? {
        if (previousWord.isNullOrEmpty()) return null
        val cleaned = normalizeApostrophes(previousWord).trim('\'')
        if (cleaned.isEmpty() || cleaned.length > MAX_LEARNABLE_WORD_LENGTH || containsDigit(cleaned)) {
            return null
        }
        return cleaned
    }

    private fun normalizePreviousLookupKey(text: String): String? =
        normalizeApostrophes(text).trim('\'').lowercase(Locale.ROOT).ifEmpty { null }

    private fun normalizeLookupKey(text: String): String =
        normalizeApostrophes(text).lowercase(Locale.ROOT)

    private fun normalizeApostrophes(text: String): String =
        if ('’' in text) text.replace('’', '\'') else text

    private fun isApostrophe(character: Char): Boolean =
        character == '\'' || character == '’'

    private fun isTokenCharacter(character: Char): Boolean =
        character in 'a'..'z' ||
            character in 'A'..'Z' ||
            character.isDigit() ||
            isApostrophe(character)

    private fun containsDigit(text: String): Boolean = text.any { it.isDigit() }

    private companion object {
        const val MAX_CONTEXT_CHARS = 160
        const val MAX_LEARNABLE_WORD_LENGTH = 32
        const val BIGRAM_BOOST_WINDOW = 8
        const val STATIC_BIGRAM_CORRECTION_BOOST = 1.6
    }
}
