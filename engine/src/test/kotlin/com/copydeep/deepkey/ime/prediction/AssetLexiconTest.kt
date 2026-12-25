package com.copydeep.deepkey.ime.prediction

import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetLexiconTest {

    @Test
    fun completionsReturnsTopKDescendingByCount() {
        val lexicon = AssetLexicon.fromData(
            words = mapOf(
                "start" to 100L,
                "state" to 500L,
                "stay" to 300L,
                "stand" to 400L,
                "star" to 200L,
                "apple" to 999L,
                "zebra" to 999L,
            ),
        )

        val top3 = lexicon.completions("ST", limit = 3)
        assertEquals(listOf("state", "stand", "stay"), top3.map { it.word })
        assertEquals(listOf(500L, 400L, 300L), top3.map { it.count })

        assertTrue(lexicon.completions("xyz", limit = 5).isEmpty())
        assertTrue(lexicon.completions("", limit = 5).isEmpty())
        assertTrue(lexicon.completions("st", limit = 0).isEmpty())
    }

    @Test
    fun nextWordsRespectsLimitAndCase() {
        val lexicon = AssetLexicon.fromData(
            words = emptyMap(),
            bigrams = mapOf(
                "thank" to listOf(
                    WordEntry("you", 1000L, "you"),
                    WordEntry("goodness", 100L, "goodness"),
                ),
            ),
        )
        assertEquals(listOf("you"), lexicon.nextWords("THANK", 1).map { it.word })
        assertEquals(listOf("you", "goodness"), lexicon.nextWords("thank", 5).map { it.word })
        assertTrue(lexicon.nextWords("missing", 3).isEmpty())
    }

    @Test
    fun apostropheFreeLookupSuggestsContractionsWithoutPollutingPlurals() {
        val lexicon = AssetLexicon.fromEntries(
            words = listOf(
                WordEntry("i'm", 2000L, "I'm"),
                WordEntry("don't", 3000L, "don't"),
                WordEntry("it's", 1800L, "it's"),
                WordEntry("let's", 1200L, "let's"),
                WordEntry("important", 500L, "important"),
                WordEntry("days", 900L, "days"),
                WordEntry("day's", 400L, "day's"),
            ),
        )

        val im = lexicon.completions("im", limit = 3)
        assertEquals(listOf("I'm", "important"), im.map { it.display })

        val dont = lexicon.completions("dont", limit = 3)
        assertEquals(listOf("don't"), dont.map { it.display })

        val its = lexicon.completions("its", limit = 3)
        assertEquals(listOf("it's"), its.map { it.display })

        val lets = lexicon.completions("lets", limit = 3)
        assertEquals(listOf("let's"), lets.map { it.display })

        // Possessives such as day's must not pollute plural lookups like days.
        val days = lexicon.completions("days", limit = 3)
        assertEquals(listOf("days"), days.map { it.display })
    }

    @Test
    fun parseReadsPreSortedWordsAndPreGroupedBigrams() {
        val words = """
            don't	400
            i	1000	I
            i'm	500	I'm
            ok	300	OK
            zebra	10
        """.trimIndent()
        val bigrams = """
            i	don't	300	have	200	am	100
            thank	you	500
        """.trimIndent()

        val lexicon = AssetLexicon.parse(
            BufferedReader(StringReader(words)),
            BufferedReader(StringReader(bigrams)),
        )

        assertEquals(listOf("I", "I'm"), lexicon.completions("i", 5).map { it.display })
        assertEquals(listOf("don't"), lexicon.completions("dont", 5).map { it.display })
        assertEquals(listOf("OK"), lexicon.completions("ok", 5).map { it.display })
        assertEquals(listOf("don't", "have", "am"), lexicon.nextWords("i", 5).map { it.word })
        assertEquals(listOf("you"), lexicon.nextWords("thank", 5).map { it.word })
    }

    @Test
    fun parseFallsBackGracefullyOnUnsortedWordsAndLegacyThreeColumnBigrams() {
        val words = """
            zebra	10
            apple	50
            Apple	100	Apple
            badline
            zero	0
            neg	-5
        """.trimIndent()
        val bigrams = """
            see	her	50
            see	you	500
            see	you	200
            see	him	100
            malformed
        """.trimIndent()

        val lexicon = AssetLexicon.parse(
            BufferedReader(StringReader(words)),
            BufferedReader(StringReader(bigrams)),
        )

        val apples = lexicon.completions("ap", 5)
        assertEquals(1, apples.size)
        assertEquals("Apple", apples[0].display)
        assertEquals(100L, apples[0].count)

        assertEquals(listOf("you", "him", "her"), lexicon.nextWords("see", 5).map { it.word })
        assertEquals(500L, lexicon.nextWords("see", 1)[0].count)
    }

    @Test
    fun shippedEnglishAssetsArePreSortedAndPreGrouped() {
        val dir = listOf(
            File("src/main/assets/prediction"),
            File("app/src/main/assets/prediction"),
            File("../app/src/main/assets/prediction"),
        ).first { it.isDirectory }
        val wordsFile = File(dir, "en_words.tsv")
        val bigramsFile = File(dir, "en_bigrams.tsv")

        var prevWord = ""
        wordsFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                val word = line.substringBefore('\t')
                assertTrue("en_words.tsv not strictly sorted at '$word' after '$prevWord'", word > prevWord)
                prevWord = word
            }
        }

        var prevKey = ""
        bigramsFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                val parts = line.split('\t')
                assertTrue("en_bigrams.tsv row has invalid column count: $line", parts.size >= 3 && parts.size % 2 == 1)
                val key = parts[0]
                assertTrue("en_bigrams.tsv not strictly grouped/sorted at '$key' after '$prevKey'", key > prevKey)
                prevKey = key
                var lastScore = Long.MAX_VALUE
                var i = 1
                while (i < parts.size) {
                    val score = parts[i + 1].toLong()
                    assertTrue("en_bigrams.tsv scores not descending for '$key'", score <= lastScore)
                    lastScore = score
                    i += 2
                }
            }
        }

        val lexicon = wordsFile.bufferedReader(Charsets.UTF_8).use { wr ->
            bigramsFile.bufferedReader(Charsets.UTF_8).use { br ->
                AssetLexicon.parse(wr, br)
            }
        }
        assertFalse(lexicon.isEmpty)
        assertTrue(lexicon.completions("hel", 10).any { it.word == "hello" })
        assertTrue(lexicon.completions("dont", 10).any { it.display == "don't" })
        assertEquals("don't", lexicon.lookupContraction("dont")?.display)
        assertEquals("I'm", lexicon.lookupContraction("IM")?.display)
        assertNull(lexicon.lookupContraction("hello"))
        assertTrue(lexicon.nextWords("i", 10).any { it.word == "don't" })

        // Single-letter precomputed table matches top-frequency completions and respects limit.
        val topS = lexicon.completions("s", 5)
        assertEquals(5, topS.size)
        for (i in 1 until topS.size) {
            assertTrue(topS[i - 1].count >= topS[i].count)
            assertTrue(topS[i].word.startsWith("s"))
        }
        assertEquals(topS, lexicon.completions("S", 5))
    }

    @Test
    fun parseInternsSharedStringsBetweenWordsAndBigrams() {
        val words = """
            thank	500
            you	1000
        """.trimIndent()
        val bigrams = """
            thank	you	900
        """.trimIndent()
        val lexicon = AssetLexicon.parse(
            BufferedReader(StringReader(words)),
            BufferedReader(StringReader(bigrams)),
        )
        val wordEntry = lexicon.completions("yo", 1).single()
        val bigramEntry = lexicon.nextWords("thank", 1).single()
        assertTrue("expected interned word String instance", wordEntry.word === bigramEntry.word)
        assertTrue("expected interned display String instance", wordEntry.display === bigramEntry.display)
    }

    @Test
    fun correctionsCoverTranspositionDeletionSubstitutionInsertionAndContractions() {
        val lexicon = AssetLexicon.fromEntries(
            words = listOf(
                WordEntry("the", 50_000L),
                WordEntry("because", 20_000L),
                WordEntry("hello", 15_000L),
                WordEntry("help", 12_000L),
                WordEntry("tomorrow", 10_000L),
                WordEntry("definitely", 8_000L),
                WordEntry("don't", 30_000L, "don't"),
                WordEntry("thanks", 9_000L),
                WordEntry("thinks", 8_000L),
            ),
        )

        // Exact known words return no corrections.
        assertTrue(lexicon.containsWord("thanks"))
        assertTrue(lexicon.corrections("thanks", 5).isEmpty())

        // Transposition: teh -> the, becuase -> because, dnot -> don't.
        assertEquals("the", lexicon.corrections("teh", 3).first().entry.word)
        assertEquals("because", lexicon.corrections("becuase", 3).first().entry.word)
        assertEquals("don't", lexicon.corrections("dnot", 3).first().entry.display)

        // Duplicate deletion: helllo -> hello.
        assertEquals("hello", lexicon.corrections("helllo", 3).first().entry.word)

        // Same-row QWERTY neighbor: tge -> the.
        assertEquals("the", lexicon.corrections("tge", 3).first().entry.word)

        // Double-letter insertion + neighbor: helo -> hello & help, tomorow -> tomorrow.
        val helo = lexicon.corrections("helo", 3).map { it.entry.word }
        assertTrue("expected hello in $helo", "hello" in helo)
        assertTrue("expected help in $helo", "help" in helo)
        assertEquals("tomorrow", lexicon.corrections("tomorow", 3).first().entry.word)

        // General insertion: becuse -> because.
        assertEquals("because", lexicon.corrections("becuse", 3).first().entry.word)

        // Cognitive vowel substitution: definately -> definitely.
        assertEquals("definitely", lexicon.corrections("definately", 3).first().entry.word)

        // Prefix-pruned general insertions including pos=0 and contractions (`dnt -> don't`, `theyr -> they're`).
        val contractionLexicon = AssetLexicon.fromEntries(
            words = listOf(
                WordEntry("the", 50_000L),
                WordEntry("don't", 30_000L, "don't"),
                WordEntry("they're", 25_000L, "they're"),
                WordEntry("didn't", 22_000L, "didn't"),
            ),
        )
        assertEquals("the", contractionLexicon.corrections("he", 3).first().entry.word)
        assertEquals("don't", contractionLexicon.corrections("dnt", 3).first().entry.display)
        assertEquals("they're", contractionLexicon.corrections("theyr", 3).first().entry.display)
        assertEquals("didn't", contractionLexicon.corrections("didt", 3).first().entry.display)

        // Leading or trailing apostrophes stay literal-only (never stripped by 1-edit deletion).
        assertTrue(lexicon.corrections("the'", 3).isEmpty())
        assertTrue(lexicon.corrections("'the", 3).isEmpty())
        assertTrue(lexicon.corrections("hello'", 3).isEmpty())
        val realPredictor = EnglishPredictor(lexicon)
        assertEquals(listOf("“The’”"), realPredictor.suggest("The’").map { it.label })
    }

    @Test
    fun shippedEnglishAssetsCorrectCommonTyposCleanly() {
        val dir = listOf(
            File("src/main/assets/prediction"),
            File("app/src/main/assets/prediction"),
            File("../app/src/main/assets/prediction"),
        ).first { it.isDirectory }
        val lexicon = File(dir, "en_words.tsv").bufferedReader(Charsets.UTF_8).use { wr ->
            File(dir, "en_bigrams.tsv").bufferedReader(Charsets.UTF_8).use { br ->
                AssetLexicon.parse(wr, br)
            }
        }
        val predictor = EnglishPredictor(lexicon)

        val cases = listOf(
            "teh" to "the",
            "becuase" to "because",
            "freind" to "friend",
            "helo" to "hello",
            "realy" to "really",
            "tomorow" to "tomorrow",
            "helllo" to "hello",
            "tge" to "the",
            "yoy" to "you",
            "gpod" to "good",
            "thnaks" to "thanks",
            "definately" to "definitely",
            "dnot" to "don't",
        )
        for ((typo, expected) in cases) {
            val suggestions = predictor.suggest(typo)
            assertEquals("literal slot must stay unchanged for $typo", "“$typo”", suggestions.first().label)
            val labels = suggestions.drop(1).map { it.label }
            assertTrue("expected '$expected' in QuickType suggestions for '$typo', got $labels", expected in labels)
        }
    }

    @Test
    fun fromEntriesDeduplicatesNormalizesAndCapsBigramsAndParseStripsBom() {
        val lexicon = AssetLexicon.fromEntries(
            words = listOf(
                WordEntry("Hello", 10L, "Hello"),
                WordEntry("hello", 50L, "hello"),
                WordEntry("world", 20L),
            ),
            bigrams = mapOf(
                "Hello" to listOf(
                    WordEntry("World", 100L),
                    WordEntry("world", 300L),
                    WordEntry("there", 200L),
                ),
            ),
        )
        assertFalse(lexicon.isEmpty)
        val completions = lexicon.completions("hel", 5)
        assertEquals(1, completions.size)
        assertEquals("hello", completions[0].word)
        assertEquals(50L, completions[0].count)

        val next = lexicon.nextWords("hello", 5)
        assertEquals(listOf("world", "there"), next.map { it.word })
        assertEquals(300L, next[0].count)

        val bomLexicon = AssetLexicon.parse(
            BufferedReader(StringReader("\uFEFFalpha\t42\n")),
            BufferedReader(StringReader("\uFEFFalpha\tbeta\t15\n")),
        )
        assertEquals(listOf("alpha"), bomLexicon.completions("al", 5).map { it.word })
        assertEquals(listOf("beta"), bomLexicon.nextWords("alpha", 5).map { it.word })
    }
}
