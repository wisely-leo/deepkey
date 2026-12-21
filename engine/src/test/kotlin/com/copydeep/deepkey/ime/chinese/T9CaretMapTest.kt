package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class T9CaretMapTest {
    @Test
    fun lockedRawCountMeasuresOnlyLetters() {
        assertEquals(0, T9CaretMap.lockedRawCount("426", null))
        assertEquals(2, T9CaretMap.lockedRawCount("426", "mi"))
        assertEquals(5, T9CaretMap.lockedRawCount("42678", "mi'gao"))
        assertEquals(3, T9CaretMap.lockedRawCount("42678", "~gao"))
    }

    @Test
    fun lockedRawCountNeverExceedsBuffer() {
        assertEquals(3, T9CaretMap.lockedRawCount("426", "mi'gao"))
    }

    @Test
    fun charOffsetMapsTheUnlockedTail() {
        val raw = "426"
        assertEquals(0, T9CaretMap.charOffset(raw, null, raw, 0))
        assertEquals(2, T9CaretMap.charOffset(raw, null, raw, 2))
        assertEquals(3, T9CaretMap.charOffset(raw, null, raw, 3))
    }

    @Test
    fun charOffsetAfterALockedSyllableSkipsTheSeparator() {
        val raw = "426"
        val display = "mi'6"
        assertEquals(3, T9CaretMap.charOffset(raw, "mi", display, 2))
        assertEquals(4, T9CaretMap.charOffset(raw, "mi", display, 3))
    }

    @Test
    fun unknownDisplayEndsTheMapping() {
        val raw = "426"
        assertNull(T9CaretMap.charOffset(raw, null, "mi 6", 1))
        assertNull(T9CaretMap.rawIndex(raw, null, "mi 6", 1))
    }

    @Test
    fun rawIndexRoundTripsThroughCharOffset() {
        val raw = "42678"
        val display = "mi'678"
        for (index in 2..raw.length) {
            val offset = T9CaretMap.charOffset(raw, "mi", display, index)!!
            assertEquals(index, T9CaretMap.rawIndex(raw, "mi", display, offset))
        }
    }

    @Test
    fun emptyBufferHasNoPosition() {
        assertNull(T9CaretMap.charOffset("", null, "", 0))
        assertNull(T9CaretMap.rawIndex("", null, "", 0))
    }
}