package com.copydeep.deepkey.ime.prediction

import org.junit.Assert.assertEquals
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
}
