package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputControllerTest {

    @Test
    fun dispatchReturnRoutesEachBehaviorExclusively() {
        val performed = mutableListOf<Int>()
        var newlines = 0
        var enterKeys = 0

        InputController.dispatchReturn(
            behavior = ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_SEARCH),
            performAction = { performed += it },
            commitNewline = { newlines++ },
            sendEnterKey = { enterKeys++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), performed)
        assertEquals(0, newlines)
        assertEquals(0, enterKeys)

        InputController.dispatchReturn(
            behavior = ReturnKey.Behavior.CommitNewline,
            performAction = { performed += it },
            commitNewline = { newlines++ },
            sendEnterKey = { enterKeys++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), performed)
        assertEquals(1, newlines)
        assertEquals(0, enterKeys)

        InputController.dispatchReturn(
            behavior = ReturnKey.Behavior.SendEnterKey,
            performAction = { performed += it },
            commitNewline = { newlines++ },
            sendEnterKey = { enterKeys++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), performed)
        assertEquals(1, newlines)
        assertEquals(1, enterKeys)
    }

    @Test
    fun commitChunkingPreservesExactTextAndNeverSplitsEmojiOrSurrogates() {
        val emoji = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" // 👨‍👩‍👧 ZWJ family
        val text = buildString {
            append("a".repeat(4095))
            append("😀")
            append("b".repeat(4094))
            append(emoji)
            append("c".repeat(5000))
        }

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val end = InputController.nextCommitChunkEnd(text, start, maxChunkSize = 4096)
            assertTrue("chunk must advance past start", end > start)
            assertTrue("chunk must stay within maxChunkSize", end - start <= 4096)
            val chunk = text.substring(start, end)
            assertFalse("chunk must not end on a high surrogate", Character.isHighSurrogate(chunk.last()))
            assertFalse("chunk must not start on a low surrogate", Character.isLowSurrogate(chunk.first()))
            chunks += chunk
            start = end
        }

        assertEquals(text, chunks.joinToString(""))
        assertTrue("expected multiple chunks", chunks.size >= 3)
        assertTrue("ZWJ family emoji stayed intact inside one chunk", chunks.any { it.contains(emoji) })
    }
}
