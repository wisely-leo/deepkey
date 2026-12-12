package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nine-key digit -> pinyin expansion used by the simple nine-key grid. */
class T9PinyinTest {

    @Test
    fun digitsOfFollowsThePhoneKeypad() {
        assertEquals("726", T9Pinyin.digitsOf("san"))
        assertEquals("9999", T9Pinyin.digitsOf("wwwz"))
        assertNull(T9Pinyin.digitsOf("hi!"))
        assertNull(T9Pinyin.digitsOf(""))
    }

    @Test
    fun digitOfIsCaseInsensitiveAndRejectsNonLetters() {
        assertEquals('2', T9Pinyin.digitOf('A'))
        assertEquals('9', T9Pinyin.digitOf('z'))
        assertNull(T9Pinyin.digitOf('1'))
        assertNull(T9Pinyin.digitOf(' '))
    }

    @Test
    fun singleDigitExpandsToEveryMatchingSyllable() {
        // Only the vowel syllables fit in one key: a=2, e=3, o=6.
        assertEquals(listOf("a"), T9Pinyin.spellings("2"))
        assertEquals(listOf("e"), T9Pinyin.spellings("3"))
        assertEquals(listOf("o"), T9Pinyin.spellings("6"))
        // b/c/a share key 2, so 22 is "ba" or "ca" -- never a single syllable.
        assertTrue(T9Pinyin.spellings("22").containsAll(listOf("ba", "ca")))
    }

    @Test
    fun threeDigitsExposeAllReadings() {
        val spellings = T9Pinyin.spellings("726")
        assertTrue(spellings.contains("san"))
        assertTrue(spellings.contains("ran"))
        assertTrue(spellings.contains("sao"))
    }

    @Test
    fun fourDigitsExposeAllSingleSyllables() {
        // 7426 = p(7)i(4)a(2)n(6) and s(7)h(4)a(2)n(6).
        val spellings = T9Pinyin.spellings("7426")
        assertTrue(spellings.contains("qian"))
        assertTrue(spellings.contains("shan"))
    }

    @Test
    fun multiSyllableDigitsConcatenateReadings() {
        // 426736 = "hao" + "ren": rime re-segments the concatenation itself.
        assertTrue(T9Pinyin.spellings("426736").contains("haoren"))
    }

    @Test
    fun invalidDigitsYieldNoSpellings() {
        assertTrue(T9Pinyin.spellings("").isEmpty())
        assertTrue(T9Pinyin.spellings("1").isEmpty())
        assertTrue(T9Pinyin.spellings("7260").isEmpty())
    }

    @Test
    fun limitCapsTheNumberOfReadings() {
        assertTrue(T9Pinyin.spellings("726", limit = 2).size <= 2)
    }

    @Test
    fun completeBuffersCoverEveryDigit() {
        val readings = T9Pinyin.readings("726")
        assertTrue(readings.isNotEmpty())
        assertTrue(readings.all { it.second == 3 })
    }

    @Test
    fun unfinishedSyllablesFallBackToTheLongestCompletePrefix() {
        // 4267 does not segment as a whole syllable; 426 = gao/hao does.
        val readings = T9Pinyin.readings("4267")
        assertTrue(readings.isNotEmpty())
        assertTrue(readings.all { it.second == 3 })
        assertTrue(readings.map { it.first }.contains("hao"))
    }

    /**
     * A lone key has no syllable of its own on most digits (`4` can only be
     * `g`, `h` or `i`). Those keys used to answer with nothing at all, which
     * made them look broken; they now offer their letters as abbreviations.
     */
    @Test
    fun aSingleDigitKeyOffersItsLetters() {
        assertEquals(listOf("g", "h", "i"), T9Pinyin.readings("4").map { it.first })
        assertEquals(listOf("j", "k", "l"), T9Pinyin.readings("5").map { it.first })
        assertEquals(listOf("p", "q", "r", "s"), T9Pinyin.readings("7").map { it.first })
        assertEquals(listOf("t", "u", "v"), T9Pinyin.readings("8").map { it.first })
        assertEquals(listOf("w", "x", "y", "z"), T9Pinyin.readings("9").map { it.first })
        assertTrue("a lone letter covers the single digit", T9Pinyin.readings("4").all { it.second == 1 })
    }

    @Test
    fun singleLetterSyllablesComeFirstOnTheirKey() {
        assertEquals("a", T9Pinyin.readings("2").first().first)
        assertEquals("e", T9Pinyin.readings("3").first().first)
        assertEquals("o", T9Pinyin.readings("6").first().first)
    }

    @Test
    fun everyDigitKeyAnswersWithReadings() {
        for (digit in '2'..'9') {
            assertTrue("key $digit answered nothing", T9Pinyin.readings(digit.toString()).isNotEmpty())
        }
    }

    @Test
    fun composingReadingsSeparateSyllablesWithApostrophes() {
        val reading = T9Pinyin.composingReadings("426736")
            .first { it.spelling == "haoren" }
        assertEquals("hao'ren", reading.display)
        assertEquals(6, reading.digits)
        assertTrue(reading.usable)
    }

    @Test
    fun unfinishedTailIsShownAsLetters() {
        val readings = T9Pinyin.composingReadings("4267")
        assertTrue(readings.isNotEmpty())
        assertTrue("prefix should cover 426 only", readings.all { it.digits == 3 })
        assertTrue(
            "the pending key must not appear as a digit",
            readings.none { it.display.any { ch -> ch.isDigit() } },
        )
        // `7` becomes its key letter so the tap still answers visibly.
        assertTrue(readings.any { it.display == "gao'p" })
    }

    @Test
    fun unmatchedBufferFallsBackToLetters() {
        val readings = T9Pinyin.composingReadings("77")
        assertEquals(1, readings.size)
        val reading = readings.single()
        assertEquals("pp", reading.display)
        assertEquals("pp", reading.spelling)
        assertTrue("letters can still match rime abbreviations", reading.usable)
        // The pair API keeps the same letter reading.
        assertEquals(listOf("pp" to 2), T9Pinyin.readings("77"))
    }

    @Test
    fun emptyAndNonKeypadBuffersHaveNoReadingRow() {
        assertTrue(T9Pinyin.composingReadings("").isEmpty())
        assertTrue(T9Pinyin.composingReadings("1").isEmpty())
        assertTrue(T9Pinyin.composingReadings("7260").isEmpty())
    }

    @Test
    fun segmentSpellingSplitsSyllablesForTheEditor() {
        assertEquals("ni'hao", T9Pinyin.segmentSpelling("nihao"))
        assertEquals("pan'zi", T9Pinyin.segmentSpelling("panzi"))
        assertEquals("zhong'guo", T9Pinyin.segmentSpelling("zhongguo"))
        // One syllable stays whole: `xian` is not re-read as `xi'an`.
        assertEquals("xian", T9Pinyin.segmentSpelling("xian"))
    }

    @Test
    fun segmentSpellingKeepsTheUnfinishedSyllableVisible() {
        // One pending letter stands in for the syllable still being typed.
        assertEquals("ni'h", T9Pinyin.segmentSpelling("nih"))
        assertEquals("ni'hao'm", T9Pinyin.segmentSpelling("nihaom"))
        assertEquals("ni'h'ma", T9Pinyin.segmentSpelling("nihma"))
    }

    @Test
    fun segmentSpellingLeavesNonPinyinAlone() {
        assertEquals("n", T9Pinyin.segmentSpelling("n"))
        assertEquals("", T9Pinyin.segmentSpelling(""))
        // Two pending letters in a row are not pinyin.
        assertEquals("abc", T9Pinyin.segmentSpelling("abc"))
        assertEquals("nihm", T9Pinyin.segmentSpelling("nihm"))
        // Already-formatted text passes through unchanged.
        assertEquals("ni'hao", T9Pinyin.segmentSpelling("ni'hao"))
    }

    @Test
    fun syllableBreakPrefersTwoCompleteSyllables() {
        // `xian` is the classic ambiguity: 先 vs 西安.
        assertEquals(2, T9Pinyin.syllableBreakIndex("xian"))
        assertEquals(2, T9Pinyin.syllableBreakIndex("nihao"))
        assertEquals(3, T9Pinyin.syllableBreakIndex("zhuang"))
        // No split reads as pinyin on both sides.
        assertNull(T9Pinyin.syllableBreakIndex("n"))
        assertNull(T9Pinyin.syllableBreakIndex("abc"))
        assertNull(T9Pinyin.syllableBreakIndex(""))
    }

    @Test
    fun syllableBreakFallsBackToAPossibleTail() {
        // `fang` has no clean two-syllable reading, but `fan|g` can still be
        // typed on to `fan'ga`-style input, so the head wins over nothing.
        assertEquals(3, T9Pinyin.syllableBreakIndex("fang"))
    }
}
