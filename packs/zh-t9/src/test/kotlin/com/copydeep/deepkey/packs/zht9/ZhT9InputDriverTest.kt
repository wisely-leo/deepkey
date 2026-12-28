package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.core.model.CandidateSelection
import com.copydeep.deepkey.core.model.ChineseEngine
import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.spi.EditorGateway
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.core.spi.PackSurfaceState
import com.copydeep.deepkey.ime.ChineseInputController
import com.copydeep.deepkey.ime.InputSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZhT9InputDriverTest {

    private class FakeT9Engine : ChineseEngine {
        override val schema: ChineseSchema = ChineseSchema.T9
        private val tokens = StringBuilder()
        var lockedIndex = -1
        private val options = listOf("ni", "mi", "oj")

        override val composing: ComposingState?
            get() = if (tokens.isEmpty()) {
                null
            } else {
                ComposingState(
                    text = tokens.toString(),
                    rawBuffer = tokens.toString(),
                    candidates = listOf("你", "米"),
                    pinyinOptions = options,
                    selectedPinyinIndex = lockedIndex,
                )
            }

        override fun literalText(): String? = tokens.toString().takeIf { it.isNotEmpty() }
        override fun input(letter: Char): ComposingState? = input(letter, null)
        override fun input(letter: Char, tapHint: PinyinTapHint?): ComposingState? {
            tokens.append(letter)
            return composing
        }
        override fun backspace(): ComposingState? = backspace(false)
        override fun backspace(deferQuery: Boolean): ComposingState? {
            if (tokens.isNotEmpty()) tokens.deleteCharAt(tokens.lastIndex)
            return composing
        }
        override fun select(index: Int): CandidateSelection? {
            val chosen = composing?.candidates?.getOrNull(index) ?: return null
            tokens.clear()
            lockedIndex = -1
            return CandidateSelection(committed = chosen, state = null)
        }
        override fun commit(): String? {
            val chosen = composing?.candidates?.firstOrNull() ?: return null
            tokens.clear()
            lockedIndex = -1
            return chosen
        }
        override fun selectPinyin(index: Int): ComposingState? {
            lockedIndex = if (lockedIndex == index) -1 else index
            return composing
        }
        override fun cyclePinyin(): ComposingState? {
            lockedIndex = (lockedIndex + 1) % options.size
            return composing
        }
        override fun restore(buffer: String, lockedPinyin: String?): ComposingState? {
            tokens.clear()
            tokens.append(buffer)
            return composing
        }
        override fun reset() {
            tokens.clear()
            lockedIndex = -1
        }
    }

    private class FakeEditor : EditorGateway {
        val committed = mutableListOf<String>()
        var markedText: String? = null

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
        }
        override fun space() { committed += " " }
    }

    private class ImmediateScheduler : MainScheduler {
        override fun post(runnable: Runnable) = runnable.run()
        override fun postDelayed(runnable: Runnable, delayMs: Long) = Unit
        override fun removeCallbacks(runnable: Runnable) = Unit
    }

    private class FakeHost : ZhT9InputDriver.Host {
        val engine = FakeT9Engine()
        val editor = FakeEditor()
        val session = InputSession(predictor = null, chinese = engine)
        override val chineseInput = ChineseInputController(
            editor = editor,
            onClearCandidates = {},
            sessionProvider = { session },
            scheduler = ImmediateScheduler(),
            settleMs = 50L,
            isChineseMode = { true },
            canCompose = { true },
        )
        override val scheduler: MainScheduler = ImmediateScheduler()
        override val punctCycleTimeoutMs: Long = 1500L
        var returns = 0
        var lastSurfaceState: PackSurfaceState? = null
        var lastPunctCandidates: List<String>? = null
        var punctTimeoutRefreshes = 0

        override fun setComposingText(text: String) = editor.setComposingText(text)
        override fun finishComposing() = editor.finishComposing()
        override fun clearComposing() = editor.clearComposing()
        override fun onComposingSpanEnded() = Unit
        override fun updatePackState(state: PackSurfaceState) { lastSurfaceState = state }
        override fun setPackPunctuationStrip(candidates: List<String>?, statePayload: PackSurfaceState?) {
            lastPunctCandidates = candidates
            if (statePayload != null) lastSurfaceState = statePayload
        }
        override fun onPunctTimeoutConfirmed() { punctTimeoutRefreshes++ }

        override fun canCompose(): Boolean = true
        override fun isLearningAllowed(): Boolean = true
        override fun textBeforeCursor(maxChars: Int): CharSequence = editor.textBeforeCursor(maxChars)
        override fun commit(text: String) = editor.commit(text)
        override fun delete(isRepeat: Boolean): Boolean = true
        override fun space() = editor.space()
        override fun performReturn() { returns++ }
        override fun moveCursor(direction: Int): Boolean = true
        override fun resetLearning() = Unit
        override fun onPredictionCommitted(text: String, contextBefore: CharSequence?) = Unit
        override fun onBeforeCandidateSelect() = Unit
        override fun exitKaomoji() = Unit
        override fun openKaomojiStrip(): Boolean = true
        override fun recordKaomoji(text: String) = Unit
        override fun refreshSuggestions(refreshAutoCaps: Boolean) = Unit
    }

    @Test
    fun t9TokensPinyinCyclingAndPunctuationTapCycleWorkEndToEnd() {
        val host = FakeHost()
        val driver = ZhT9InputDriver(host)

        assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.Token('6'))))
        assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.Token('4'))))
        assertTrue(driver.isComposing)

        assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.PinyinCycle)))
        assertEquals(0, host.engine.lockedIndex)
        assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.PinyinSelected(1))))
        assertEquals(1, host.engine.lockedIndex)

        // Tapping T9 punct commits pending Chinese candidate first and opens punct composing cycle.
        assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.PunctuationTap(T9FlickSpec.KEY_PUNCT_ZH))))
        assertEquals(listOf("你"), host.editor.committed)
        assertTrue(driver.punctCycler.isActive)
        assertTrue(driver.isComposing)

        // Confirming punct via driver lifecycle commits the marked punctuation mark.
        assertTrue(driver.onConfirmAuxiliaryTransient())
        assertFalse(driver.punctCycler.isActive)
        assertEquals(listOf("你", "，"), host.editor.committed)

        // Resetting auxiliary transient drops pending punct without touching the new field's InputConnection.
        assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.PunctuationTap(T9FlickSpec.KEY_PUNCT_ZH))))
        assertTrue(driver.punctCycler.isActive)
        driver.onResetAuxiliaryTransient()
        assertFalse(driver.punctCycler.isActive)
        assertEquals(listOf("你", "，"), host.editor.committed)

        // Syncing composing state emits typed ZhT9SurfaceState.PinyinOptions.
        driver.onComposingStateChanged(
            ComposingState(
                text = "ni",
                rawBuffer = "64",
                candidates = listOf("你"),
                pinyinOptions = listOf("ni", "mi"),
                selectedPinyinIndex = 0,
            ),
        )
        assertEquals(
            ZhT9SurfaceState.PinyinOptions(listOf("ni", "mi"), 0),
            host.lastSurfaceState,
        )
    }

    @Test
    fun chineseNumeralAccentsCommitPendingCandidateInsteadOfRawT9Digits() {
        val host = FakeHost()
        val driver = ZhT9InputDriver(host)

        for (numeral in listOf("一", "壹", "零")) {
            host.editor.committed.clear()
            assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.Token('6'))))
            assertTrue(driver.onEvent(PackKeyEvent.Custom(ZhT9Event.Token('4'))))
            assertTrue(driver.onEvent(PackKeyEvent.AccentSelected(numeral)))
            assertEquals("T9 numeral $numeral must commit pending candidate", listOf("你", numeral), host.editor.committed)
        }
    }
}
