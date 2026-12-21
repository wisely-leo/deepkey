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
        // The long-press boundary stays exactly where the user put it.
        assertEquals("xi'an", PinyinSegmentation.segment("xi'an"))
        assertEquals("ni'hao", PinyinSegmentation.segment("ni'hao"))
    }

    @Test
    fun aManualSeparatorKeepsTheAutomaticDisplayOnBothSides() {
        // One manual break only pins its own boundary: the letters before and
        // after it still show their automatic syllables (`ni'hao` before the
        // break must not collapse into `nihao` just because `'` is present).
        assertEquals("ni'hao'ma", PinyinSegmentation.segment("nihao'ma"))
        assertEquals("wo'ai'ni", PinyinSegmentation.segment("wo'aini"))
        assertEquals("xian'ma", PinyinSegmentation.segment("xian'ma"))
        assertEquals("ni'hao'ma'", PinyinSegmentation.segment("ni'hao'ma'"))
    }

    @Test
    fun aTrailingManualSeparatorKeepsTheAutomaticDisplayBeforeIt() {
        // The syllable-break gesture appends `'` at the buffer end; the letters
        // before it still read as syllables (`ni'hao'`).
        assertEquals("ni'hao'", PinyinSegmentation.segment("nihao'"))
        assertEquals("xian'", PinyinSegmentation.segment("xian'"))
        assertEquals("ni'hao'", PinyinSegmentation.segment("ni'hao'"))
        assertEquals("'", PinyinSegmentation.segment("'"))
    }

    @Test
    fun nonPinyinInputIsReturnedAsIs() {
        assertEquals("ni2", PinyinSegmentation.segment("ni2"))
        assertEquals("Ni", PinyinSegmentation.segment("Ni"))
    }

    @Test
    fun aRunThatCannotBeReadAsPinyinStillGetsSeparators() {
        // No reading covers these runs, but the marked text must still show
        // where the syllables start instead of reading as one unsegmented blob.
        assertEquals("zh'x", PinyinSegmentation.segment("zhx"))
        assertEquals("a'b'c", PinyinSegmentation.segment("abc"))
    }

    @Test
    fun aMixedRunKeepsItsReadableHeadAndCutsTheRestPerInitial() {
        // `zhapisbsbsb`: the table reads `zha` and `pi`, rime then reads the
        // abbreviation run `s b s b s b`. Previously the whole buffer fell back
        // to no separators at all.
        assertEquals(
            "zha'pi's'b's'b's'b",
            PinyinSegmentation.segment("zhapisbsbsb"),
        )
        assertEquals("n'h'n'h", PinyinSegmentation.segment("nhnh"))
    }
}