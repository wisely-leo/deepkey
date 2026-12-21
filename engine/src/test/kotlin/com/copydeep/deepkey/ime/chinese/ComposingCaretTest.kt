package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Editing rules for the insertion point kept inside an unfinished pinyin. */
class ComposingCaretTest {

    @Test
    fun moveStopsAtBothEnds() {
        assertEquals(4, ComposingCaret.move(3, 5, 1))
        assertEquals(2, ComposingCaret.move(3, 5, -1))
        assertEquals(5, ComposingCaret.move(5, 5, 1))
        assertEquals(0, ComposingCaret.move(0, 5, -1))
        assertEquals(0, ComposingCaret.move(4, 0, -1))
    }

    @Test
    fun insertLandsAtTheCaret() {
        assertEquals("nihaoo", ComposingCaret.insert("nihao", 5, 'o'))
        assertEquals("nhiao", ComposingCaret.insert("nhao", 2, 'i'))
        assertEquals("anihao", ComposingCaret.insert("nihao", 0, 'a'))
        // Out-of-range indices append instead of crashing.
        assertEquals("nihaoa", ComposingCaret.insert("nihao", 99, 'a'))
    }

    @Test
    fun deleteBeforeRemovesOnlyThePrecedingLetter() {
        assertEquals("nhao", ComposingCaret.deleteBefore("nihao", 2))
        assertEquals("niao", ComposingCaret.deleteBefore("nihao", 3))
        assertEquals("niha", ComposingCaret.deleteBefore("nihao", 5))
        assertNull(ComposingCaret.deleteBefore("nihao", 0))
        assertEquals("niha", ComposingCaret.deleteBefore("nihao", 99))
    }

    @Test
    fun splitIndexSkipsApostrophes() {
        val display = "ni'hao"
        assertEquals(0, ComposingCaret.splitIndex(display, 0))
        assertEquals(1, ComposingCaret.splitIndex(display, 1))
        // The separator belongs to the syllable that follows it.
        assertEquals(3, ComposingCaret.splitIndex(display, 2))
        assertEquals(4, ComposingCaret.splitIndex(display, 3))
        assertEquals(display.length, ComposingCaret.splitIndex(display, 5))
    }

    @Test
    fun letterCountIgnoresSeparators() {
        assertEquals(5, ComposingCaret.letterCount("ni'hao"))
        assertEquals(3, ComposingCaret.letterCount("ni'h"))
        assertEquals(0, ComposingCaret.letterCount("'"))
    }

    @Test
    fun aCaretBeforeTheSpanEndConfirmsTheEditorCaret() {
        val span = "ni'hao"
        val start = 10
        val end = start + span.length

        assertTrue(ComposingCaret.canConfirmComposingCaret(start + 1, start, end))
        assertTrue(ComposingCaret.canConfirmComposingCaret(end - 1, start, end))
        // A one-letter pinyin (`n`) only has the span start as an inside
        // position, so the boundary must count as a confirmation too.
        assertTrue(ComposingCaret.canConfirmComposingCaret(start, start, end))
        // `setComposingText` parks the caret at the end: not a user position.
        assertFalse(ComposingCaret.canConfirmComposingCaret(end, start, end))
        assertFalse(ComposingCaret.canConfirmComposingCaret(start - 1, start, end))
        assertFalse(ComposingCaret.canConfirmComposingCaret(end + 1, start, end))
        // No span at all and an empty span prove nothing.
        assertFalse(ComposingCaret.canConfirmComposingCaret(5, -1, 9))
        assertFalse(ComposingCaret.canConfirmComposingCaret(5, 5, 5))
    }

    @Test
    fun theComposingRangeIncludesBothEdges() {
        val start = 10
        val end = 16

        assertTrue(ComposingCaret.isWithinComposing(start, start, end))
        assertTrue(ComposingCaret.isWithinComposing(end, start, end))
        assertTrue(ComposingCaret.isWithinComposing(start + 3, start, end))
        assertFalse(ComposingCaret.isWithinComposing(start - 1, start, end))
        assertFalse(ComposingCaret.isWithinComposing(end + 1, start, end))
        // A missing span (start < 0) and an impossible range are rejected.
        assertFalse(ComposingCaret.isWithinComposing(5, -1, 9))
        assertFalse(ComposingCaret.isWithinComposing(5, 10, 9))
    }

    @Test
    fun digitOffsetsRoundTripThroughTheDisplayedReading() {
        // Nine-key digits map one-to-one onto the reading's letters, so a digit
        // offset must survive the trip to a display offset and back.
        for (display in listOf("pan'zi", "ni'hao", "gao'p")) {
            val letters = ComposingCaret.letterCount(display)
            for (digit in 0..letters) {
                val offset = ComposingCaret.splitIndex(display, digit)
                assertEquals(digit, ComposingCaret.letterCount(display.substring(0, offset)))
                assertTrue(offset in 0..display.length)
            }
        }
    }

    @Test
    fun toggleBreakAppendsASeparatorAtTheBufferEnd() {
        val inserted = ComposingCaret.toggleBreak("fang", null)
        assertEquals("fang'", inserted?.buffer)
        assertEquals(4, inserted?.caret)
        // A second press on the same boundary takes the separator away again.
        val removed = ComposingCaret.toggleBreak("fang'", null)
        assertEquals("fang", removed?.buffer)
        assertEquals(4, removed?.caret)
        // A single letter still accepts the trailing break; no letters at all
        // (an empty or separator-only buffer) has nothing to separate.
        assertEquals("n'", ComposingCaret.toggleBreak("n", null)?.buffer)
        assertNull(ComposingCaret.toggleBreak("", null))
        assertNull(ComposingCaret.toggleBreak("'", null))
    }

    @Test
    fun toggleBreakInsertsAndRemovesAtTheCaret() {
        // The buffer is never re-segmented as a whole: the separator lands
        // exactly where the insertion point sits.
        assertEquals("xi'an", ComposingCaret.toggleBreak("xian", 2)?.buffer)
        assertEquals("xia'n", ComposingCaret.toggleBreak("xian", 3)?.buffer)
        // A caret at the buffer end appends a trailing separator.
        assertEquals("xian'", ComposingCaret.toggleBreak("xian", 4)?.buffer)
        // Before the first letter there is nothing to separate.
        assertNull(ComposingCaret.toggleBreak("xian", 0))
        // Pressing on an existing separator removes only that one.
        assertEquals("xian", ComposingCaret.toggleBreak("xi'an", 2)?.buffer)
        assertEquals("xi'an", ComposingCaret.toggleBreak("xi'an'", null)?.buffer)
    }

    @Test
    fun toggleBreakNeverReSegmentsTheRestOfTheBuffer() {
        // rime reads abbreviation runs (`s` = shi, `b` = bu) that the syllable
        // table cannot; the gesture still just adds the delimiter it was asked for.
        assertEquals("zhapisbsbsb'", ComposingCaret.toggleBreak("zhapisbsbsb", null)?.buffer)
        assertEquals("abc'", ComposingCaret.toggleBreak("abc", null)?.buffer)
        assertEquals("bs'bs", ComposingCaret.toggleBreak("bsbs", 2)?.buffer)
        // Earlier manual breaks stay exactly where they were.
        assertEquals("bs'bs'", ComposingCaret.toggleBreak("bs'bs", null)?.buffer)
        assertEquals("bs'bs".length, ComposingCaret.toggleBreak("bsbs", 2)?.buffer?.length)
    }

    @Test
    fun letterIndicesSkipManualSeparators() {
        // `xi'an`: x=0, i=1, a=3, n=4 in characters but 0,1,2,3 in letters.
        assertEquals(3, ComposingCaret.charIndex("xi'an", 2))
        assertEquals(5, ComposingCaret.charIndex("xi'an", 4))
        assertEquals("xi'ang", ComposingCaret.insert("xi'an", 4, 'g'))
        assertEquals("xi'zan", ComposingCaret.insert("xi'an", 2, 'z'))
        assertEquals("x'an", ComposingCaret.deleteBefore("xi'an", 2))
        assertEquals("xi'n", ComposingCaret.deleteBefore("xi'an", 3))
    }
    @Test
    fun prefixAndSuffixCutAtTheCaretWithoutAStraySeparator() {
        // The two fragments always reassemble into the whole spelling.
        for (display in listOf("ni'hao", "xi'an", "nihao")) {
            val letters = ComposingCaret.letterCount(display)
            for (index in 0..letters) {
                val prefix = ComposingCaret.prefix(display, index)
                val suffix = ComposingCaret.suffix(display, index)
                assertEquals(
                    display.filter { it in 'a'..'z' },
                    (prefix + suffix).filter { it in 'a'..'z' },
                )
                assertFalse(prefix.endsWith("'"))
                assertFalse(suffix.startsWith("'"))
            }
        }
        // Inside a syllable the cut splits it (`ni'h|ao`), at a syllable edge
        // the separator on the cut belongs to neither fragment.
        assertEquals("ni'h", ComposingCaret.prefix("ni'hao", 3))
        assertEquals("ao", ComposingCaret.suffix("ni'hao", 3))
        assertEquals("ni", ComposingCaret.prefix("ni'hao", 2))
        assertEquals("hao", ComposingCaret.suffix("ni'hao", 2))
        // Both edges.
        assertEquals("", ComposingCaret.prefix("ni'hao", 0))
        assertEquals("ni'hao", ComposingCaret.suffix("ni'hao", 0))
        assertEquals("ni'hao", ComposingCaret.prefix("ni'hao", 5))
        assertEquals("", ComposingCaret.suffix("ni'hao", 5))
    }
}