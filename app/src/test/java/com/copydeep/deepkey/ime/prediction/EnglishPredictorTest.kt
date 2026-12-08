package com.copydeep.deepkey.ime.prediction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishPredictorTest {

    private class FakeLexicon : Lexicon {
        private val words = listOf(
            WordEntry("hello", 1000),
            WordEntry("help", 800),
            WordEntry("hell", 500),
            WordEntry("helm", 100),
            WordEntry("he", 2000),
            WordEntry("hellos", 600),
            WordEntry("issue", 900),
            WordEntry("issues", 800),
            WordEntry("island", 700),
        )

        override fun completions(prefix: String, limit: Int): List<WordEntry> =
            words.filter { it.word.startsWith(prefix.lowercase()) }.take(limit)

        override fun nextWords(word: String, limit: Int): List<WordEntry> = when (word.lowercase()) {
            "i" -> listOf(
                WordEntry("am", 1000),
                WordEntry("have", 900),
                WordEntry("think", 800),
            )
            "hello" -> listOf(WordEntry("there", 1000))
            "want" -> listOf(WordEntry("to", 1000))
            "the" -> listOf(
                WordEntry("first", 1000),
                WordEntry("only", 900),
                WordEntry("most", 800),
            )
            else -> emptyList()
        }.take(limit)
    }

    private fun predictor(history: UserHistory? = null) =
        EnglishPredictor(FakeLexicon(), history, prior = { 1.0 })

    private fun recordingHistory(recorded: MutableList<Pair<String?, String>>) =
        object : UserHistory {
            override fun wordCount(word: String): Int = 0
            override fun bigramCount(previousWord: String, word: String): Int = 0
            override fun record(previousWord: String?, word: String) {
                recorded += previousWord to word
            }
        }

    @Test
    fun nonLatinTextIsNotAnEnglishToken() {
        val suggestions = predictor().suggest("你好")

        assertTrue(
            "CJK text should not produce an English literal cell: $suggestions",
            suggestions.none { it.kind == SuggestionKind.LITERAL },
        )
    }

    @Test
    fun emptyFieldShowsStarters() {
        val suggestions = predictor().suggest("")

        assertEquals(listOf("I", "The", "I'm"), suggestions.map { it.label })
        assertTrue(suggestions.all { it.kind == SuggestionKind.PREDICTION })
        assertTrue(suggestions.all { it.replacePrefix == 0 })
        assertTrue(suggestions.all { it.commitText == it.label })
    }

    @Test
    fun typingAPrefixShowsTheLiteralThenCompletions() {
        val suggestions = predictor().suggest("hel")

        assertEquals(3, suggestions.size)
        assertEquals(SuggestionKind.LITERAL, suggestions[0].kind)
        assertEquals("“hel”", suggestions[0].label)
        assertEquals("", suggestions[0].commitText)
        assertEquals("hel", suggestions[0].learnWord)
        assertEquals(listOf("hello", "help"), suggestions.drop(1).map { it.label })
        assertTrue(
            suggestions.drop(1).all {
                it.kind == SuggestionKind.COMPLETION && it.replacePrefix == 3
            },
        )
    }

    @Test
    fun completionFollowsTheTypedCase() {
        val capitalized = predictor().suggest("Hel")
        assertEquals("“Hel”", capitalized.first().label)
        assertEquals("Hello", capitalized[1].label)

        val upper = predictor().suggest("HEL")
        assertEquals("“HEL”", upper.first().label)
        assertEquals("HELLO", upper[1].label)
    }

    @Test
    fun previousWordPredictsTheNextWord() {
        val suggestions = predictor().suggest("I ")

        assertEquals(listOf("am", "have", "think"), suggestions.map { it.label })
        assertTrue(suggestions.all { it.kind == SuggestionKind.PREDICTION })
        assertTrue(suggestions.none { it.leadingSpace })
    }

    @Test
    fun aNewSentenceCapitalizesThePrediction() {
        val suggestions = predictor().suggest("Hello. ")

        assertEquals("There", suggestions.first().label)
        assertTrue(suggestions.all { it.kind == SuggestionKind.PREDICTION })
    }

    @Test
    fun punctuationWithoutASpaceGetsALeadingSpace() {
        val suggestion = predictor().suggest("Hello.").first()

        assertTrue(suggestion.leadingSpace)
    }

    @Test
    fun theExactPrefixIsNotSuggestedAgain() {
        val lexicon = object : Lexicon {
            override fun completions(prefix: String, limit: Int) = listOf(
                WordEntry(prefix, 100),
                WordEntry("${prefix}s", 10),
            )

            override fun nextWords(word: String, limit: Int) = emptyList<WordEntry>()
        }

        val suggestions = EnglishPredictor(lexicon).suggest("he")
        assertEquals(listOf("“he”", "hes"), suggestions.map { it.label })
    }

    @Test
    fun localHistoryCanReorderCompletions() {
        val history = object : UserHistory {
            override fun wordCount(word: String): Int = if (word == "hell") 10_000 else 0
            override fun bigramCount(previousWord: String, word: String): Int = 0
            override fun record(previousWord: String?, word: String) = Unit
        }

        // The literal cell stays first; the boosted word wins among completions.
        assertEquals("hell", predictor(history).suggest("hel")[1].label)
    }

    @Test
    fun conversationalWordsGetAPrior() {
        val predictor = EnglishPredictor(
            FakeLexicon(),
            prior = ConversationalPrior::multiplier,
        )

        assertEquals("hello", predictor.suggest("hel")[1].label)
    }

    @Test
    fun aCompletedWordIsRecordedWithItsContext() {
        val recorded = mutableListOf<Pair<String?, String>>()

        predictor(recordingHistory(recorded)).recordWordBefore("I want")

        assertEquals(listOf("I" to "want"), recorded)
    }

    @Test
    fun acceptingASuggestionIsRecordedNormalized() {
        val recorded = mutableListOf<Pair<String?, String>>()

        predictor(recordingHistory(recorded)).recordCommitted("Hello!", "there")

        assertEquals(listOf("there" to "hello"), recorded)
    }

    @Test
    fun anApostropheStaysInsideTheCurrentWord() {
        val suggestions = predictor().suggest("I'm ")

        assertFalse(suggestions.isEmpty())
        assertEquals("I", suggestions.first().label)
    }

    @Test
    fun theLiteralCellQuotesTheCurrentToken() {
        val suggestions = predictor().suggest("The First Lady is")

        assertEquals(SuggestionKind.LITERAL, suggestions[0].kind)
        assertEquals("“is”", suggestions[0].label)
        assertEquals("", suggestions[0].commitText)
        assertTrue(suggestions[0].appendSpace)
        assertEquals("is", suggestions[0].learnWord)
        assertEquals(listOf("issue", "issues"), suggestions.drop(1).map { it.label })
    }

    @Test
    fun aCompleteWordStillHasALiteralCell() {
        val suggestions = predictor().suggest("hello")

        assertEquals("“hello”", suggestions[0].label)
        assertEquals(listOf("hellos"), suggestions.drop(1).map { it.label })
    }

    @Test
    fun aCurlyApostropheStaysInsideTheCurrentWord() {
        val suggestions = predictor().suggest("The’")

        assertEquals(1, suggestions.size)
        assertEquals(SuggestionKind.LITERAL, suggestions[0].kind)
        assertEquals("“The’”", suggestions[0].label)
        assertEquals("the", suggestions[0].learnWord)
    }

    @Test
    fun aTrailingApostropheIsNotLearned() {
        val suggestions = predictor().suggest("hello'")

        assertEquals(SuggestionKind.LITERAL, suggestions[0].kind)
        assertEquals("hello", suggestions[0].learnWord)
    }

    @Test
    fun digitsStayInTheLiteralCellAndAreNotLearned() {
        val suggestions = predictor().suggest("The on123")

        assertEquals(1, suggestions.size)
        assertEquals(SuggestionKind.LITERAL, suggestions[0].kind)
        assertEquals("“on123”", suggestions[0].label)
        assertNull(suggestions[0].learnWord)
    }

    @Test
    fun aSymbolEndsTheLiteralCell() {
        val suggestions = predictor().suggest("The on123.")

        assertTrue(suggestions.none { it.kind == SuggestionKind.LITERAL })
        assertTrue(suggestions.isNotEmpty())
    }

    @Test
    fun shiftCapitalizesPredictions() {
        val shift = predictor().suggest("The ", capitalization = Capitalization.SHIFT)
        assertEquals(listOf("First", "Only", "Most"), shift.map { it.label })

        val caps = predictor().suggest("The ", capitalization = Capitalization.CAPS)
        assertEquals(listOf("FIRST", "ONLY", "MOST"), caps.map { it.label })
    }

    @Test
    fun shiftCapitalizesCompletionsButNotTheLiteral() {
        val shift = predictor().suggest("hel", capitalization = Capitalization.SHIFT)
        assertEquals("“hel”", shift[0].label)
        assertEquals(listOf("Hello", "Help"), shift.drop(1).map { it.label })

        val caps = predictor().suggest("hel", capitalization = Capitalization.CAPS)
        assertEquals("“hel”", caps[0].label)
        assertEquals(listOf("HELLO", "HELP"), caps.drop(1).map { it.label })
    }

    @Test
    fun sentenceStartDoesNotCapitalizeTypedLowercase() {
        val suggestions = predictor().suggest("h", capitalization = Capitalization.OFF)

        assertEquals("“h”", suggestions[0].label)
        assertTrue(suggestions.drop(1).all { it.label.first().isLowerCase() })
    }

    @Test
    fun digitTokensAreNotLearned() {
        val recorded = mutableListOf<Pair<String?, String>>()
        val history = recordingHistory(recorded)
        val predictor = predictor(history)

        predictor.recordCommitted("on123", "The")
        predictor.recordWordBefore("The on123")
        assertTrue(recorded.isEmpty())

        predictor.recordCommitted("hello", "The")
        assertEquals(listOf("The" to "hello"), recorded)
    }
}
