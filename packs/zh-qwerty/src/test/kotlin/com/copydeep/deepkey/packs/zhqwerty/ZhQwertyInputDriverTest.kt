package com.copydeep.deepkey.packs.zhqwerty

import com.copydeep.deepkey.core.model.CandidateSelection
import com.copydeep.deepkey.core.model.ChineseEngine
import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.spi.EditorGateway
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.ime.ChineseInputController
import com.copydeep.deepkey.ime.InputSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZhQwertyInputDriverTest {

    private class FakeChineseEngine : ChineseEngine {
        override val schema: ChineseSchema = ChineseSchema.QWERTY
        private val buffer = StringBuilder()
        var lastTapHint: PinyinTapHint? = null

        override val composing: ComposingState?
            get() = if (buffer.isEmpty()) {
                null
            } else {
                ComposingState(
                    text = buffer.toString(),
                    rawBuffer = buffer.toString(),
                    candidates = listOf("你好", "拟好"),
                )
            }

        override fun literalText(): String? = buffer.toString().takeIf { it.isNotEmpty() }

        override fun input(letter: Char): ComposingState? = input(letter, tapHint = null)

        override fun input(letter: Char, tapHint: PinyinTapHint?): ComposingState? {
            buffer.append(letter)
            lastTapHint = tapHint
            return composing
        }

        override fun backspace(): ComposingState? = backspace(deferQuery = false)

        override fun backspace(deferQuery: Boolean): ComposingState? {
            if (buffer.isNotEmpty()) buffer.deleteCharAt(buffer.lastIndex)
            return composing
        }

        override fun restore(buffer: String, lockedPinyin: String?): ComposingState? {
            this.buffer.clear()
            this.buffer.append(buffer)
            return composing
        }

        override fun select(index: Int): CandidateSelection? {
            val state = composing ?: return null
            val chosen = state.candidates.getOrNull(index) ?: return null
            buffer.clear()
            return CandidateSelection(committed = chosen, state = null)
        }

        override fun commit(): String? {
            val chosen = composing?.candidates?.firstOrNull() ?: return null
            buffer.clear()
            return chosen
        }

        override fun reset() {
            buffer.clear()
        }
    }

    private class FakeEditor : EditorGateway {
        val committed = mutableListOf<String>()
        var markedText: String? = null
        var finishedCount = 0
        /** Set false to emulate an editor that cannot host a caret in marked text. */
        var acceptComposingCaret = true
        val composingSelections = mutableListOf<Int>()
        override fun textBeforeCursor(maxChars: Int): CharSequence = committed.joinToString("")
        override fun commit(text: String) {
            markedText = null
            committed += text
        }
        override fun batchEdit(block: () -> Unit) = block()
        override fun setComposingText(text: String) { markedText = text }
        override fun replaceWithComposing(text: String, existingText: String) { markedText = text }
        override fun clearComposing() { markedText = null }
        override fun finishComposing() {
            markedText?.let { committed += it }
            markedText = null
            finishedCount++
        }
        override fun space() { committed += " " }
        override fun selectInComposing(offset: Int, composingLength: Int): Boolean {
            if (!acceptComposingCaret) return false
            composingSelections += offset
            return true
        }
    }

    private class ImmediateScheduler : MainScheduler {
        override fun post(runnable: Runnable) = runnable.run()
        override fun postDelayed(runnable: Runnable, delayMs: Long) = Unit
        override fun removeCallbacks(runnable: Runnable) = Unit
    }

    private class FakeHost : ZhQwertyInputDriver.Host {
        val engine = FakeChineseEngine()
        val editor = FakeEditor()
        val session = InputSession(predictor = null, chinese = engine)
        var composingSpanEndedCount = 0
        override val chineseInput = ChineseInputController(
            editor = editor,
            onClearCandidates = {},
            sessionProvider = { session },
            scheduler = ImmediateScheduler(),
            settleMs = 50L,
            isChineseMode = { true },
            canCompose = { true },
            onComposingSpanEnded = { composingSpanEndedCount++ },
        )
        var returns = 0
        var learningResets = 0
        var kaomojiOpened = 0
        val recordedKaomoji = mutableListOf<String>()
        val predictedCommits = mutableListOf<String>()

        override fun canCompose(): Boolean = true
        override fun isLearningAllowed(): Boolean = true
        override fun textBeforeCursor(maxChars: Int): CharSequence = editor.textBeforeCursor(maxChars)
        override fun commit(text: String) = editor.commit(text)
        override fun delete(isRepeat: Boolean): Boolean = true
        override fun space() = editor.space()
        override fun performReturn() { returns++ }
        override fun moveCursor(direction: Int): Boolean = true
        override fun resetLearning() { learningResets++ }
        override fun onPredictionCommitted(text: String, contextBefore: CharSequence?) { predictedCommits += text }
        override fun onBeforeCandidateSelect() = Unit
        override fun exitKaomoji() = Unit
        override fun openKaomojiStrip(): Boolean { kaomojiOpened++; return true }
        override fun recordKaomoji(text: String) { recordedKaomoji += text }
        override fun refreshSuggestions(refreshAutoCaps: Boolean) = Unit
    }

    @Test
    fun composingReturnCommitsTypedLettersAndAccentDistinguishesLettersVsPunctuation() {
        val host = FakeHost()
        val driver = ZhQwertyInputDriver(host)

        // Composing + Return acts as 确认: commits literal pinyin without performReturn().
        driver.onEvent(PackKeyEvent.CharTap("n", PinyinTapHint(primaryChar = 'n', secondaryChar = 'b', edgeBias = 0.4f)))
        assertEquals('b', host.engine.lastTapHint?.secondaryChar)
        driver.onEvent(PackKeyEvent.CharTap("i"))
        assertTrue(driver.isComposing)
        driver.onEvent(PackKeyEvent.Return)
        assertFalse(driver.isComposing)
        assertEquals(listOf("ni"), host.editor.committed)
        assertEquals(0, host.returns)

        // Tone-marked accent keeps literal pinyin; punctuation accent commits top candidate first.
        host.editor.committed.clear()
        driver.onEvent(PackKeyEvent.CharTap("n"))
        driver.onEvent(PackKeyEvent.AccentSelected("ā"))
        assertEquals(listOf("n", "ā"), host.editor.committed)

        host.editor.committed.clear()
        driver.onEvent(PackKeyEvent.CharTap("n"))
        driver.onEvent(PackKeyEvent.AccentSelected("…"))
        assertEquals(listOf("你好", "…"), host.editor.committed)

        // Chinese numeral accents (一/壹/零) belong to HAN script, NOT Latin,
        // so they must commit the pending Chinese candidate rather than raw pinyin.
        for (numeral in listOf("一", "壹", "零")) {
            host.editor.committed.clear()
            driver.onEvent(PackKeyEvent.CharTap("n"))
            driver.onEvent(PackKeyEvent.CharTap("i"))
            driver.onEvent(PackKeyEvent.AccentSelected(numeral))
            assertEquals("numeral $numeral must commit pending candidate", listOf("你好", numeral), host.editor.committed)
        }
    }

    @Test
    fun kaomojiAndPredictionEventsCommitAndLearnProperly() {
        val host = FakeHost()
        val driver = ZhQwertyInputDriver(host)

        driver.onEvent(PackKeyEvent.CharTap("n"))
        assertTrue(driver.onEvent(PackKeyEvent.KaomojiOpen))
        assertEquals(1, host.kaomojiOpened)
        assertEquals(listOf("你好"), host.editor.committed)

        assertTrue(driver.onEvent(PackKeyEvent.KaomojiSelected("^_^")))
        assertEquals(listOf("^_^"), host.recordedKaomoji)
        assertTrue(driver.onEvent(PackKeyEvent.PredictionSelected("世界")))
        assertEquals(listOf("世界"), host.predictedCommits)
    }

    @Test
    fun moveCursorInsidePinyinMovesTheComposingCaretInsteadOfCommitting() {
        val host = FakeHost()
        val driver = ZhQwertyInputDriver(host)
        driver.onEvent(PackKeyEvent.CharTap("n"))
        driver.onEvent(PackKeyEvent.CharTap("i"))
        assertTrue(driver.isComposing)

        // Stepping the cursor left with an unfinished pinyin keeps the buffer
        // alive and moves the editor caret inside the marked text.
        assertTrue(driver.onEvent(PackKeyEvent.MoveCursor(-1)))
        assertEquals(listOf(1), host.editor.composingSelections)
        assertTrue(driver.isComposing)
        assertTrue(host.editor.committed.isEmpty())

        // An editor that cannot host a caret inside marked text falls back to
        // committing the typed letters and moving the editor cursor.
        val rejecting = FakeHost()
        rejecting.editor.acceptComposingCaret = false
        val fallback = ZhQwertyInputDriver(rejecting)
        fallback.onEvent(PackKeyEvent.CharTap("n"))
        fallback.onEvent(PackKeyEvent.CharTap("i"))
        assertTrue(fallback.onEvent(PackKeyEvent.MoveCursor(-1)))
        assertFalse(fallback.isComposing)
        assertEquals(listOf("ni"), rejecting.editor.committed)
    }
    @Test
    fun failedCandidateSelectPreservesComposingSpanUntilSelectionSucceeds() {
        val host = FakeHost()
        val driver = ZhQwertyInputDriver(host)

        driver.onEvent(PackKeyEvent.CharTap("n"))
        assertTrue(driver.isComposing)
        assertEquals(0, host.composingSpanEndedCount)

        // Out-of-bounds candidate index fails without resetting ComposingSpanTracker.
        assertFalse(driver.onEvent(PackKeyEvent.CandidateSelected(index = 99)))
        assertTrue(driver.isComposing)
        assertEquals(0, host.composingSpanEndedCount)

        // Valid candidate selection commits and ends composing span once.
        assertTrue(driver.onEvent(PackKeyEvent.CandidateSelected(index = 0)))
        assertFalse(driver.isComposing)
        assertEquals(1, host.composingSpanEndedCount)
        assertEquals(listOf("你好"), host.editor.committed)
    }
}
