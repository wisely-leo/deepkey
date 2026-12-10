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
}
