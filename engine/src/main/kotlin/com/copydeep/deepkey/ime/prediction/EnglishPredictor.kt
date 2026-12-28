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
    fun recordCommitted(
        text: String,
        previousWord: String?,
        allowAllCapsDisplay: Boolean = true,
        displayText: String? = null,
    ) {
        val rawWord = extractRawWord(displayText ?: text)
        val word = rawWord?.let(::asciiLower) ?: normalizeWord(text)
        if (word.isEmpty() || word.length > MAX_LEARNABLE_WORD_LENGTH || containsDigit(word)) return
        recordWithCasing(
            previousWord = sanitizePreviousWord(previousWord),
            lowerWord = word,
            rawForm = rawWord?.takeIf { !containsDigit(it) && it.length <= MAX_LEARNABLE_WORD_LENGTH },
            allowAllCapsDisplay = allowAllCapsDisplay,
        )
    }

    /** Records the trailing word when the user commits a space. */
    fun recordWordBefore(
        before: CharSequence?,
        allowAllCapsDisplay: Boolean = true,
    ) {
        val context = parse(before?.toString().orEmpty())
        val rawWord = rawLearnableWord(context.currentToken) ?: return
        if (containsDigit(rawWord)) return
        val word = asciiLower(rawWord)
        recordWithCasing(
            previousWord = sanitizePreviousWord(context.previousWord),
            lowerWord = word,
            rawForm = rawWord,
            allowAllCapsDisplay = allowAllCapsDisplay,
        )
    }

    private fun recordWithCasing(
        previousWord: String?,
        lowerWord: String,
        rawForm: String?,
        allowAllCapsDisplay: Boolean,
    ) {
        val hist = history ?: return
        if (rawForm == null || lexicon.containsWord(lowerWord)) {
            hist.record(previousWord, lowerWord, display = null, clearNonCamelDisplay = false)
            return
        }
        val display = rawForm.takeIf { isEligibleOovDisplay(it, allowAllCapsDisplay) }
        val clearNonCamel = display == null && isAllLowerLetters(rawForm)
        hist.record(
            previousWord = previousWord,
            word = lowerWord,
            display = display,
            clearNonCamelDisplay = clearNonCamel,
        )
    }

    private fun addLiteral(context: Context, out: MutableList<Suggestion>) {
        val token = context.currentToken
        val rawLearnable = if (containsDigit(token)) null else rawLearnableWord(token)
        out += Suggestion(
            label = "“$token”",
            commitText = "",
            kind = SuggestionKind.LITERAL,
            replacePrefix = 0,
            learnWord = rawLearnable?.let(::asciiLower),
            previousWord = context.previousWord,
            learnDisplay = rawLearnable,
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

        val staticRaw = lexicon.completions(lowerToken, limit * 6)
        val historyHits = if (lowerToken.length >= MIN_HISTORY_COMPLETION_PREFIX_LENGTH && !containsDigit(token)) {
            history?.completions(lowerToken, limit * 2, MIN_HISTORY_RECALL_COUNT).orEmpty()
        } else {
            emptyList()
        }

        val oovHits = ArrayList<EnglishHistoryEntry>()
        val staticPool: List<WordEntry> = if (historyHits.isEmpty()) {
            staticRaw
        } else {
            val staticKeys = HashSet<String>(staticRaw.size * 2)
            for (entry in staticRaw) staticKeys.add(asciiLower(entry.word))
            var merged: ArrayList<WordEntry>? = null
            for (hit in historyHits) {
                val exactStatic = lexicon.lookupExact(hit.word)
                if (exactStatic != null) {
                    if (staticKeys.add(asciiLower(exactStatic.word))) {
                        if (merged == null) merged = ArrayList(staticRaw)
                        merged.add(exactStatic)
                    }
                } else {
                    oovHits.add(hit)
                }
            }
            merged ?: staticRaw
        }

        val staticCandidates = rankCandidates(staticPool, lowerPrevious)

        fun tryAppendCompletion(wordKey: String, canonicalDisplay: String, learnDisplay: String? = null): Boolean {
            if (out.size >= limit) return false
            val display = displayCompletion(canonicalDisplay, token, capitalization)
            if (display == token) return false
            val key = asciiLower(wordKey)
            if (!seen.add(key)) return false
            out += Suggestion(
                label = display,
                commitText = display,
                kind = SuggestionKind.COMPLETION,
                replacePrefix = prefixLength,
                learnWord = key,
                previousWord = context.previousWord,
                learnDisplay = learnDisplay,
            )
            return true
        }

        if (oovHits.isEmpty()) {
            for (entry in staticCandidates) {
                if (out.size >= limit) break
                tryAppendCompletion(entry.word, entry.display)
            }
        } else if (staticCandidates.isEmpty()) {
            for (hit in oovHits) {
                if (out.size >= limit) break
                tryAppendCompletion(hit.word, hit.display ?: hit.word, hit.display)
            }
        } else if (lowerToken.length >= MIN_OOV_COMPETE_PREFIX_LENGTH) {
            // Keep Slot 1 for the top static completion; allow at most 1 OOV slot
            // to surface alongside static candidates once prefix length >= 3.
            val remainingSlots = limit - out.size
            val staticLeadSlots = (remainingSlots - 1).coerceAtLeast(1)
            var staticIdx = 0
            var staticAdded = 0
            while (staticIdx < staticCandidates.size && staticAdded < staticLeadSlots && out.size < limit) {
                val entry = staticCandidates[staticIdx++]
                if (tryAppendCompletion(entry.word, entry.display)) staticAdded++
            }
            var oovIdx = 0
            while (oovIdx < oovHits.size && out.size < limit) {
                val hit = oovHits[oovIdx++]
                if (tryAppendCompletion(hit.word, hit.display ?: hit.word, hit.display)) break
            }
            while (staticIdx < staticCandidates.size && out.size < limit) {
                val entry = staticCandidates[staticIdx++]
                tryAppendCompletion(entry.word, entry.display)
            }
            while (oovIdx < oovHits.size && out.size < limit) {
                val hit = oovHits[oovIdx++]
                tryAppendCompletion(hit.word, hit.display ?: hit.word, hit.display)
            }
        } else {
            // Short 2-char prefixes: keep core static completions intact; OOV only backfills empty slots.
            for (entry in staticCandidates) {
                if (out.size >= limit) break
                tryAppendCompletion(entry.word, entry.display)
            }
            for (hit in oovHits) {
                if (out.size >= limit) break
                tryAppendCompletion(hit.word, hit.display ?: hit.word, hit.display)
            }
        }

        // Fallback 1-edit spelling suggestions only when exact prefix
        // completions leave empty slots and the token is not already a known
        // static or learned (`count >= 2`) word.
        val isKnownWord = lexicon.containsWord(lowerToken) ||
            history?.isLearnedWord(lowerToken, MIN_HISTORY_RECALL_COUNT) == true
        if (out.size < limit && !containsDigit(token) && !isKnownWord) {
            val corrections = rankCorrections(
                raw = lexicon.corrections(lowerToken, limit * 6),
                lowerPreviousWord = lowerPrevious,
            )
            for (entry in corrections) {
                if (out.size >= limit) break
                tryAppendCompletion(entry.word, entry.display)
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

        fun tryAppendPrediction(wordKey: String, canonicalDisplay: String, learnDisplay: String? = null): Boolean {
            if (out.size >= limit) return false
            val key = asciiLower(wordKey)
            if (!seen.add(key)) return false
            val display = displayPrediction(canonicalDisplay, capitalization, context.sentenceStart)
            out += predictionSuggestion(display, context, previous, learnDisplay)
            return true
        }

        if (lowerPrevious != null) {
            val staticCandidates = rankCandidates(lexicon.nextWords(lowerPrevious, limit * 6), lowerPrevious)
            val historyCandidates = history?.nextWords(lowerPrevious, limit * 2, MIN_HISTORY_RECALL_COUNT).orEmpty()

            if (historyCandidates.isEmpty()) {
                for (entry in staticCandidates) {
                    if (out.size >= limit) break
                    tryAppendPrediction(entry.word, entry.display)
                }
            } else if (staticCandidates.isEmpty()) {
                for (hit in historyCandidates) {
                    if (out.size >= limit) break
                    val canonical = lexicon.lookupExact(hit.word)?.display ?: hit.display ?: hit.word
                    tryAppendPrediction(hit.word, canonical, hit.display)
                }
            } else {
                val topHistoryCap = minOf(MAX_HISTORY_PREDICTION_TOP_SLOTS, (limit - 1).coerceAtLeast(1))
                var histIdx = 0
                var promoted = 0
                while (histIdx < historyCandidates.size && promoted < topHistoryCap && out.size < limit) {
                    val hit = historyCandidates[histIdx++]
                    val canonical = lexicon.lookupExact(hit.word)?.display ?: hit.display ?: hit.word
                    if (tryAppendPrediction(hit.word, canonical, hit.display)) promoted++
                }
                for (entry in staticCandidates) {
                    if (out.size >= limit) break
                    tryAppendPrediction(entry.word, entry.display)
                }
                while (histIdx < historyCandidates.size && out.size < limit) {
                    val hit = historyCandidates[histIdx++]
                    val canonical = lexicon.lookupExact(hit.word)?.display ?: hit.display ?: hit.word
                    tryAppendPrediction(hit.word, canonical, hit.display)
                }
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
        learnDisplay: String? = null,
    ): Suggestion = Suggestion(
        label = display,
        commitText = display,
        kind = SuggestionKind.PREDICTION,
        replacePrefix = 0,
        leadingSpace = context.needsLeadingSpace,
        learnWord = display.lowercase(Locale.ROOT),
        previousWord = previousWord,
        learnDisplay = learnDisplay,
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
        val wordScores = DoubleArray(n)
        val bigramScores = DoubleArray(n)
        hist.batchDecayedCounts(lowerPreviousWord, entries, wordScores, bigramScores)
        for (i in 0 until n) {
            val ws = wordScores[i]
            val bs = bigramScores[i]
            if (ws > 0.0 || bs > 0.0) {
                scores[i] *= 1.0 + 0.15 * ln(1.0 + ws + 2.0 * bs)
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
        val needsLeadingSpace: Boolean,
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
        val needsLeadingSpace = requiresLeadingSpace(text)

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
            needsLeadingSpace = needsLeadingSpace,
        )
    }

    /**
     * Returns whether a next-word prediction committed after [text] needs a
     * leading space. Suppresses spaces after whitespace, unambiguous opening
     * brackets/quotes and attaching prefix punctuation, and distinguishes
     * opening vs closing ambiguous quotes (`"`, `'`, `’`) via lookbehind.
     */
    private fun requiresLeadingSpace(text: String): Boolean {
        if (text.isEmpty()) return false
        val last = text[text.length - 1]
        if (last.isWhitespace() || isNoLeadingSpaceChar(last)) return false
        if (isAmbiguousQuote(last)) {
            var i = text.length - 2
            while (i >= 0 && isAmbiguousQuote(text[i])) i--
            if (i < 0) return false
            val prev = text[i]
            return !(prev.isWhitespace() || isNoLeadingSpaceChar(prev))
        }
        return true
    }

    private fun isNoLeadingSpaceChar(character: Char): Boolean = when (character) {
        '(', '[', '{',
        '“', '‘', '«', '「', '『', '（', '【', '《',
        '¡', '¿',
        '-', '–', '—', '/', '\\',
        '#', '@', '$',
        -> true
        else -> false
    }

    private fun isAmbiguousQuote(character: Char): Boolean =
        character == '"' || character == '\'' || character == '’'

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

    private fun extractRawWord(text: String): String? {
        var start = 0
        var end = text.length
        while (start < end && !isTokenCharacter(text[start])) start++
        while (end > start && !isTokenCharacter(text[end - 1])) end--
        if (start >= end) return null
        val cleaned = normalizeApostrophes(text.substring(start, end)).trim('\'')
        return cleaned.ifEmpty { null }
    }

    private fun normalizeWord(text: String): String =
        extractRawWord(text)?.lowercase(Locale.ROOT).orEmpty()

    /**
     * Trims outer straight/curly apostrophes while preserving internal letter
     * case so Scheme-B OOV casing (`DeepKey`, `ColorOS`, `LGTM`) can be
     * evaluated before lowercasing the storage key.
     */
    private fun rawLearnableWord(text: String): String? =
        normalizeApostrophes(text)
            .trim('\'')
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
            isApostrophe(character) ||
            (character.code >= 0x80 &&
                character.isLetter() &&
                Character.UnicodeScript.of(character.code) == Character.UnicodeScript.LATIN)

    private fun containsDigit(text: String): Boolean = text.any { it.isDigit() }

    private companion object {
        const val MAX_CONTEXT_CHARS = 160
        const val MAX_LEARNABLE_WORD_LENGTH = 32
        const val BIGRAM_BOOST_WINDOW = 8
        const val STATIC_BIGRAM_CORRECTION_BOOST = 1.6
        const val MIN_HISTORY_RECALL_COUNT = 2
        const val MIN_HISTORY_COMPLETION_PREFIX_LENGTH = 2
        const val MIN_OOV_COMPETE_PREFIX_LENGTH = 3
        const val MAX_HISTORY_PREDICTION_TOP_SLOTS = 2
    }
}
