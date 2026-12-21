package com.copydeep.deepkey.keyboard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPeekTest {

    @Test
    fun labelKeepsWholeSnippetBehindTheChipPrefix() {
        assertEquals("${ClipboardPeek.PREFIX}https://example.com/a", ClipboardPeek.label("https://example.com/a"))
    }

    @Test
    fun labelCollapsesNewlinesAndWhitespaceRuns() {
        assertEquals("${ClipboardPeek.PREFIX}a b c", ClipboardPeek.label("a\r\n  b\tc\n"))
    }

    @Test
    fun labelTrimsOuterWhitespaceAndIsNullForBlankText() {
        assertEquals("${ClipboardPeek.PREFIX}x", ClipboardPeek.label("   x   "))
        assertNull(ClipboardPeek.label(""))
        assertNull(ClipboardPeek.label("   \n\t "))
        assertNull(ClipboardPeek.label(null))
    }

    @Test
    fun windowAcceptsTheDeadlineAndRejectsAnythingAfter() {
        assertTrue(ClipboardPeek.isWithinWindow(nowMs = 0L, deadlineMs = ClipboardPeek.TTL_MS))
        assertTrue(ClipboardPeek.isWithinWindow(nowMs = ClipboardPeek.TTL_MS, deadlineMs = ClipboardPeek.TTL_MS))
        assertFalse(ClipboardPeek.isWithinWindow(nowMs = ClipboardPeek.TTL_MS + 1L, deadlineMs = ClipboardPeek.TTL_MS))
    }

    @Test
    fun windowIsFifteenSeconds() {
        assertEquals(15_000L, ClipboardPeek.TTL_MS)
    }
}