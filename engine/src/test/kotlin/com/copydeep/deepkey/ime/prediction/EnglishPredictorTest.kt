package com.copydeep.deepkey.ime.prediction

import java.io.File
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
    fun aNewSentenceResetsPreviousWordAndShowsCapitalizedStarters() {
        val suggestions = predictor().suggest("Hello. ")

        assertEquals(listOf("I", "The", "I'm"), suggestions.map { it.label })
        assertTrue(suggestions.all { it.kind == SuggestionKind.PREDICTION })
        assertTrue(suggestions.all { it.previousWord == null })
    }

    @Test
    fun aNewlineResetsPreviousWordAndShowsCapitalizedStarters() {
        val suggestions = predictor().suggest("Hello\n")

        assertEquals(listOf("I", "The", "I'm"), suggestions.map { it.label })
        assertTrue(suggestions.all { it.kind == SuggestionKind.PREDICTION })
        assertTrue(suggestions.all { it.previousWord == null })
    }

    @Test
    fun midSentenceStartersLowercaseNonPronouns() {
        val suggestions = predictor().suggest("unknown ")

        assertEquals(listOf("I", "the", "I'm"), suggestions.map { it.label })
        val shifted = predictor().suggest("unknown ", capitalization = Capitalization.SHIFT)
        assertEquals(listOf("I", "The", "I'm"), shifted.map { it.label })
    }

    @Test
    fun recordWordBeforeDoesNotLearnCrossSentenceBigrams() {
        val recorded = mutableListOf<Pair<String?, String>>()
        val predictor = predictor(recordingHistory(recorded))

        predictor.recordWordBefore("Hello. World")
        predictor.recordWordBefore("First\nSecond")

        assertEquals(listOf(null to "world", null to "second"), recorded)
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

    @Test
    fun canonicalDisplayAndContractionSuggestionsKeepLiteralFirst() {
        val lexicon = AssetLexicon.fromEntries(
            words = listOf(
                WordEntry("i", 5000L, "I"),
                WordEntry("i'm", 2000L, "I'm"),
                WordEntry("don't", 3000L, "don't"),
                WordEntry("ok", 1500L, "OK"),
                WordEntry("important", 400L, "important"),
            ),
        )
        val predictor = EnglishPredictor(lexicon, prior = { 1.0 })

        val dont = predictor.suggest("dont")
        assertEquals(listOf("“dont”", "don't"), dont.map { it.label })
        assertEquals(4, dont[1].replacePrefix)

        val im = predictor.suggest("im")
        assertEquals(listOf("“im”", "I'm", "important"), im.map { it.label })

        val imCaps = predictor.suggest("IM")
        assertEquals(listOf("“IM”", "I'M", "IMPORTANT"), imCaps.map { it.label })

        // Canonical casing (i -> I, ok -> OK) is offered as a suggestion without rewriting.
        val lowerI = predictor.suggest("i")
        assertEquals("“i”", lowerI[0].label)
        assertEquals("I", lowerI[1].label)
        assertTrue(predictor.suggest("I").drop(1).none { it.label == "I" })

        val lowerOk = predictor.suggest("ok")
        assertEquals(listOf("“ok”", "OK"), lowerOk.map { it.label })
        assertEquals(listOf("“OK”"), predictor.suggest("OK").map { it.label })
    }

    @Test
    fun digitBearingPreviousWordIsDroppedFromBigramLearning() {
        val recorded = mutableListOf<Pair<String?, String>>()
        val predictor = predictor(recordingHistory(recorded))

        predictor.recordWordBefore("123456 hello")
        predictor.recordCommitted("world", "987654")
        predictor.recordWordBefore("hello' world")

        assertEquals(
            listOf(
                null to "hello",
                null to "world",
                "hello" to "world",
            ),
            recorded,
        )
    }

    @Test
    fun curlyApostropheNormalizesForCompletionsPredictionsAndLearning() {
        val lexicon = AssetLexicon.fromEntries(
            words = listOf(WordEntry("don't", 3000L, "don't")),
            bigrams = mapOf("don't" to listOf(WordEntry("know", 1000L, "know"))),
        )
        val recorded = mutableListOf<Pair<String?, String>>()
        val predictor = EnglishPredictor(lexicon, recordingHistory(recorded), prior = { 1.0 })

        val completions = predictor.suggest("don’")
        assertEquals(listOf("“don’”", "don't"), completions.map { it.label })

        val next = predictor.suggest("don’t ")
        assertEquals("know", next.first().label)

        predictor.recordWordBefore("don’t know")
        assertEquals(listOf("don't" to "know"), recorded)
    }

    @Test
    fun previousWordStopsAtCjkEmojiAndNonWhitespacePunctuation() {
        val recorded = mutableListOf<Pair<String?, String>>()
        val predictor = predictor(recordingHistory(recorded))

        predictor.recordWordBefore("hello你好 world")
        predictor.recordWordBefore("hello, world")
        predictor.recordWordBefore("hello😀 world")
        predictor.recordWordBefore("hello) world")

        assertEquals(
            listOf(
                null to "world",
                null to "world",
                null to "world",
                null to "world",
            ),
            recorded,
        )
        // Must not predict "there" (the continuation of "hello") across a comma.
        assertTrue(predictor.suggest("hello, ").none { it.label == "there" })
    }

    @Test
    fun fallbackCorrectionsFillEmptySlotsWithoutOverridingExactCompletionsOrValidWords() {
        val lexicon = AssetLexicon.fromEntries(
            words = listOf(
                WordEntry("the", 50_000L),
                WordEntry("hello", 15_000L),
                WordEntry("hellos", 1_000L),
                WordEntry("help", 12_000L),
                WordEntry("you", 40_000L),
                WordEntry("toy", 45_000L),
                WordEntry("see", 10_000L),
            ),
            bigrams = mapOf(
                "see" to listOf(WordEntry("you", 9_000L)),
            ),
        )
        val predictor = EnglishPredictor(lexicon, prior = { 1.0 })

        // Typo with 0 exact completions: literal stays Slot 0, correction fills Slot 1 with preserved case.
        val teh = predictor.suggest("Teh")
        assertEquals("“Teh”", teh[0].label)
        assertEquals(SuggestionKind.LITERAL, teh[0].kind)
        assertEquals("The", teh[1].label)
        assertEquals(SuggestionKind.COMPLETION, teh[1].kind)
        assertEquals(3, teh[1].replacePrefix)

        // ALL CAPS preserves casing.
        assertEquals("THE", predictor.suggest("TEH")[1].label)

        // Exact known word ("hello") does NOT pull in 1-edit neighbors like "help" to fill Slot 2.
        val hello = predictor.suggest("hello")
        assertEquals(listOf("“hello”", "hellos"), hello.map { it.label })

        // Static bigram context ("see yoy") boosts "you" ahead of higher-unigram "toy".
        val seeYoy = predictor.suggest("see yoy")
        assertEquals("you", seeYoy[1].label)

        // Digit-bearing tokens never trigger spelling corrections.
        assertEquals(listOf("“th3”"), predictor.suggest("th3").map { it.label })
    }

    @Test
    fun leadingApostropheDoesNotBreakQuotedWordSuggestionsOrPolluteHistory() {
        val lexicon = AssetLexicon.fromEntries(
            words = listOf(
                WordEntry("the", 50_000L),
                WordEntry("hello", 15_000L),
                WordEntry("help", 12_000L),
                WordEntry("there", 10_000L),
            ),
            bigrams = mapOf(
                "hello" to listOf(WordEntry("there", 9_000L)),
            ),
        )
        val recorded = mutableListOf<Pair<String?, String>>()
        val predictor = EnglishPredictor(lexicon, recordingHistory(recorded), prior = { 1.0 })

        // Quoted prefix completes cleanly and replacePrefix preserves the opening quote.
        val quotedCompletions = predictor.suggest("I said 'hel")
        assertEquals(listOf("“hel”", "hello", "help"), quotedCompletions.map { it.label })
        assertEquals(3, quotedCompletions[1].replacePrefix)

        // Quoted typo still gets fallback spelling correction and preserves capitalization.
        val quotedTypo = predictor.suggest("I said 'Teh")
        assertEquals(listOf("“Teh”", "The"), quotedTypo.map { it.label })
        assertEquals(3, quotedTypo[1].replacePrefix)

        // Quoted completed word learns clean word without leading/trailing apostrophes.
        predictor.recordWordBefore("I said 'hello'")
        predictor.recordWordBefore("'hello' world")
        predictor.recordCommitted("'Hello'", "'There'")
        assertEquals(
            listOf(
                null to "hello",
                "hello" to "world",
                "There" to "hello",
            ),
            recorded,
        )

        // Bigram prediction after a quoted word still hits the lexicon.
        val afterQuoted = predictor.suggest("I said 'hello' ")
        assertEquals("there", afterQuoted.first().label)
    }

    @Test
    fun wordsExceedingMaxLearnableLengthAreIgnored() {
        val recorded = mutableListOf<Pair<String?, String>>()
        val predictor = predictor(recordingHistory(recorded))
        val exact32 = "a".repeat(32)
        val tooLong33 = "a".repeat(33)

        predictor.recordCommitted(tooLong33, "hello")
        predictor.recordWordBefore("hello $tooLong33")
        assertTrue(recorded.isEmpty())

        predictor.recordCommitted(exact32, "hello")
        assertEquals(listOf("hello" to exact32), recorded)
    }

    @Test
    fun learnedOovWordsAndBigramsRecallAtCountTwoWithSchemeBCasingAndSlotGuardrails() {
        val file = File.createTempFile("en-predictor-oov", ".tsv").apply { delete() }
        try {
            var now = 1_700_000_000L
            val lexicon = AssetLexicon.fromEntries(
                words = listOf(
                    WordEntry("the", 50_000L),
                    WordEntry("that", 40_000L),
                    WordEntry("deep", 20_000L),
                    WordEntry("deeper", 10_000L),
                    WordEntry("deeply", 8_000L),
                    WordEntry("note", 30_000L),
                    WordEntry("using", 15_000L),
                    WordEntry("good", 12_000L),
                    WordEntry("morning", 9_000L),
                    WordEntry("i", 50_000L, "I"),
                ),
                bigrams = mapOf(
                    "good" to listOf(WordEntry("morning", 9_000L)),
                ),
            )
            val history = FileUserHistory.load(file, clockSeconds = { now })
            val predictor = EnglishPredictor(lexicon, history, prior = { 1.0 })

            // Single occurrence (count = 1) must NOT surface as OOV completion or new bigram.
            predictor.recordWordBefore("using DeepKey")
            predictor.recordWordBefore("typo tehx")
            assertFalse(predictor.suggest("deepk").any { it.label == "DeepKey" })
            assertEquals(listOf("“tehx”"), predictor.suggest("tehx").map { it.label })
            assertFalse(predictor.suggest("using ").any { it.label == "DeepKey" })

            // Second occurrence (count = 2) unlocks OOV completion + Scheme-B camelCase display
            // ahead of 1-edit fallback corrections ("deep"), and fills empty static bigram slots.
            now += 60
            predictor.recordWordBefore("using DeepKey")
            assertEquals(listOf("“deepk”", "DeepKey", "deep"), predictor.suggest("deepk").map { it.label })
            assertEquals(listOf("“deepkey”", "DeepKey"), predictor.suggest("deepkey").map { it.label })
            assertEquals(listOf("“DeepKey”"), predictor.suggest("DeepKey").map { it.label })
            assertEquals("DeepKey", predictor.suggest("using ").first().label)

            // 3-char prefix keeps static Slot 1 ("deep") and surfaces OOV "DeepKey" at Slot 2.
            val dee = predictor.suggest("dee")
            assertEquals(listOf("“dee”", "deep", "DeepKey"), dee.map { it.label })

            // 2-char prefix protects rich static completions ("the", "that"), while sparse 2-char backfills OOV.
            repeat(2) {
                now += 10
                predictor.recordWordBefore("check thxyz")
                predictor.recordWordBefore("build zkSync")
            }
            assertEquals(listOf("“th”", "the", "that"), predictor.suggest("th").map { it.label })
            assertEquals(listOf("“zk”", "zkSync"), predictor.suggest("zk").map { it.label })

            // Learned OOV word (count >= 2) suppresses noisy 1-edit fallback correction ("kote" -> "note").
            assertEquals(listOf("“kote”", "note"), predictor.suggest("kote").map { it.label })
            repeat(2) {
                now += 10
                predictor.recordWordBefore("hello kote")
            }
            assertEquals(listOf("“kote”"), predictor.suggest("kote").map { it.label })

            // Scheme-B casing rules:
            // - TitleCase ("Coroutine") is ignored (immune to sentence-start AutoCaps pollution).
            // - Short ALL-CAPS ("LGTM") is preserved only when allowAllCapsDisplay = true,
            //   and self-heals back to lowercase if user explicitly types "lgtm".
            // - CamelCase ("DeepKey") is NOT erased when user lazily types "deepkey".
            repeat(2) {
                now += 10
                predictor.recordWordBefore("Coroutine")
                predictor.recordWordBefore("ship LGTM", allowAllCapsDisplay = true)
                predictor.recordWordBefore("code ABCD", allowAllCapsDisplay = false)
            }
            assertEquals(listOf("“corou”", "coroutine"), predictor.suggest("corou").map { it.label })
            assertEquals(listOf("“lgt”", "LGTM"), predictor.suggest("lgt").map { it.label })
            assertEquals(listOf("“abc”", "abcd"), predictor.suggest("abc").map { it.label })

            // Typing lowercase heals ALL-CAPS LGTM -> lgtm, but preserves camelCase DeepKey.
            now += 10
            predictor.recordWordBefore("ship lgtm")
            predictor.recordWordBefore("using deepkey")
            assertEquals(listOf("“lgt”", "lgtm"), predictor.suggest("lgt").map { it.label })
            assertEquals(listOf("“deepk”", "DeepKey", "deep"), predictor.suggest("deepk").map { it.label })

            // Bigram promotion reserves at least one slot for static continuations ("good morning").
            repeat(2) {
                now += 10
                predictor.recordWordBefore("good DeepKey")
                predictor.recordWordBefore("good zkSync")
                predictor.recordWordBefore("good kote")
            }
            val afterGood = predictor.suggest("good ").map { it.label }
            assertEquals(3, afterGood.size)
            assertTrue("static continuation 'morning' must keep at least 1 slot: $afterGood", "morning" in afterGood)
            history.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun leadingSpaceSuppressedAfterOpeningBracketsPrefixesAndOpeningQuotes() {
        val predictor = predictor()

        // Unambiguous opening / attaching punctuation never inserts a leading space.
        for (input in listOf("(", "Hello (", "[", "{", "“", "‘", "well-", "http://", "#", "@", "$")) {
            val suggestions = predictor.suggest(input)
            assertTrue("expected suggestions for '$input'", suggestions.isNotEmpty())
            assertFalse("'$input' must not insert leading space", suggestions.first().leadingSpace)
        }

        // Opening ambiguous quotes suppress leading space; closing quotes preserve leading space.
        for (opening in listOf("\"", "Hello \"", "I said '", "(\"", "(\"\"")) {
            assertFalse("opening quote '$opening' must not insert leading space", predictor.suggest(opening).first().leadingSpace)
        }
        for (closing in listOf("\"Hello\"", "Hello.'", "(hello)", "Hello.", "Hello,")) {
            assertTrue("closing/terminal '$closing' must keep leading space", predictor.suggest(closing).first().leadingSpace)
        }
    }

    @Test
    fun accentedLatinTokensStayIntactAndFollowSchemeBOovCasing() {
        val file = File.createTempFile("en-predictor-accent", ".tsv").apply { delete() }
        try {
            var now = 1_700_000_000L
            val lexicon = AssetLexicon.fromEntries(
                words = listOf(
                    WordEntry("very", 50_000L),
                    WordEntry("the", 80_000L),
                ),
            )
            val history = FileUserHistory.load(file) { now }
            val predictor = EnglishPredictor(lexicon, history, prior = { 1.0 })

            // Accented prefix "naïv" must NOT split into ASCII token "v" -> "very".
            val naiv = predictor.suggest("naïv")
            assertEquals(listOf("“naïv”"), naiv.map { it.label })

            // Accented OOV word learns cleanly without misclassifying Éclair / CAFé / deÉp.
            repeat(2) {
                now += 10
                predictor.recordWordBefore("Éclair", allowAllCapsDisplay = true)
                predictor.recordWordBefore("CAFé", allowAllCapsDisplay = true)
                predictor.recordWordBefore("deÉp", allowAllCapsDisplay = true)
            }
            assertEquals(listOf("“écl”", "éclair"), predictor.suggest("écl").map { it.label })
            assertEquals(listOf("“deé”", "deÉp"), predictor.suggest("deé").map { it.label })
            assertFalse(isShortAllCapsDisplay("CAFé"))
            assertFalse(isAllLowerLetters("Éclair"))
            assertTrue(isCamelCaseDisplay("deÉp"))
            history.close()
        } finally {
            file.delete()
        }
    }
}
