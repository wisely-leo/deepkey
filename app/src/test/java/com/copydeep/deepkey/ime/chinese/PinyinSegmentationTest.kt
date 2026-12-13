package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Display segmentation of an unfinished pinyin buffer. The spelling handed to
 * rime never changes; only the marked text the user reads carries the
 * separators.
 */
class PinyinSegmentationTest {

    @Test
    fun aSingleLetterOrTheEmptyBufferIsUntouched() {
        assertEquals("", PinyinSegmentation.segment(""))
        assertEquals("a", PinyinSegmentation.segment("a"))
        assertEquals("n", PinyinSegmentation.segment("n"))
    }

    @Test
    fun aWholeSyllableNeverGetsASeparator() {
        // `xian` reads as one syllable, so it must not turn into `xi'an` on
        // its own; only the manual gesture does that.
        assertEquals("xian", PinyinSegmentation.segment("xian"))
        assertEquals("fang", PinyinSegmentation.segment("fang"))
        assertEquals("zhuang", PinyinSegmentation.segment("zhuang"))
        assertEquals("shuang", PinyinSegmentation.segment("shuang"))
        assertEquals("ni", PinyinSegmentation.segment("ni"))
    }

    @Test
    fun twoSyllablesAreSeparated() {
        assertEquals("ni'hao", PinyinSegmentation.segment("nihao"))
        assertEquals("zhong'guo", PinyinSegmentation.segment("zhongguo"))
    }

    @Test
    fun everySyllableGetsItsOwnSeparator() {
        assertEquals("wo'ai'ni", PinyinSegmentation.segment("woaini"))
    }

    @Test
    fun aManualSeparatorSurvivesTheDisplayPass() {
        // The long-press gesture wins: an already segmented buffer is shown
        // exactly as the user built it.
        assertEquals("xi'an", PinyinSegmentation.segment("xi'an"))
        assertEquals("ni'hao", PinyinSegmentation.segment("ni'hao"))
    }

    @Test
    fun nonPinyinInputIsReturnedAsIs() {
        assertEquals("ni2", PinyinSegmentation.segment("ni2"))
        assertEquals("Ni", PinyinSegmentation.segment("Ni"))
    }

    @Test
    fun aRunThatCannotBeReadAsPinyinStaysWhole() {
        // No split reads as syllables, and two lone initials in a row are not
        // a reading either, so the buffer is left alone instead of being
        // peppered with separators.
        assertEquals("zhx", PinyinSegmentation.segment("zhx"))
        assertEquals("abc", PinyinSegmentation.segment("abc"))
    }
}