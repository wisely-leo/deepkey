package com.copydeep.deepkey.packs.zht9

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class T9PunctuationCyclerTest {

    private lateinit var host: FakeHost
    private lateinit var cycler: T9PunctuationCycler

    @Before
    fun setUp() {
        host = FakeHost()
        cycler = T9PunctuationCycler(host, timeoutMs = 850L)
    }

    @Test
    fun chinesePunctuationCyclesInPlaceAndConfirmsOnTimeout() {
        assertEquals("，", cycler.tap(T9PunctSet.CHINESE))
        assertTrue(cycler.isActive)
        assertEquals("t9:punct_zh", cycler.activeKeyId)
        assertEquals(T9PunctSet.CHINESE.stripCandidates, host.lastStripCandidates)
        assertEquals(850L, host.lastScheduledDelayMs)

        assertEquals("。", cycler.tap(T9PunctSet.CHINESE))
        assertEquals("？", cycler.tap(T9PunctSet.CHINESE))
        assertEquals("！", cycler.tap(T9PunctSet.CHINESE))
        assertEquals("，", cycler.tap(T9PunctSet.CHINESE))
        assertEquals(listOf("set:，", "set:。", "set:？", "set:！", "set:，"), host.editorOps)

        // Timeout confirms composing punctuation in place and clears highlight/strip.
        host.fireTimeout()
        assertFalse(cycler.isActive)
        assertNull(cycler.activeKeyId)
        assertNull(host.lastActiveKeyId)
        assertNull(host.lastStripCandidates)
        assertEquals("finish", host.editorOps.last())
    }

    @Test
    fun numericPunctuationCyclesHalfWidthMarksAndReplacesOnCandidatePick() {
        assertEquals(".", cycler.tap(T9PunctSet.NUMERIC))
        assertEquals(",", cycler.tap(T9PunctSet.NUMERIC))
        assertEquals(":", cycler.tap(T9PunctSet.NUMERIC))
        assertEquals(".", cycler.tap(T9PunctSet.NUMERIC))
        assertEquals("t9:punct_num", host.lastActiveKeyId)
        assertEquals(T9PunctSet.NUMERIC.stripCandidates, host.lastStripCandidates)

        assertTrue(cycler.selectCandidate("%"))
        assertFalse(cycler.isActive)
        assertNull(host.lastActiveKeyId)
        assertFalse(host.hasPendingTimeout)
        assertEquals("commit:%", host.editorOps.last())
    }

    @Test
    fun backspaceClearsComposingPunctuationAndPanelExpandPausesTimeout() {
        cycler.tap(T9PunctSet.CHINESE)
        cycler.setPanelExpanded(true)
        assertFalse("panel expand pauses timeout", host.hasPendingTimeout)

        cycler.setPanelExpanded(false)
        assertTrue("panel collapse re-arms timeout", host.hasPendingTimeout)

        assertTrue(cycler.backspace())
        assertFalse(cycler.isActive)
        assertEquals("clear", host.editorOps.last())
        assertFalse(cycler.backspace())
    }

    @Test
    fun confirmAndSwitchSetBehaveCleanly() {
        cycler.tap(T9PunctSet.CHINESE)
        assertEquals(".", cycler.tap(T9PunctSet.NUMERIC))
        assertEquals(listOf("set:，", "finish", "set:."), host.editorOps)
        assertTrue(cycler.confirm())
        assertFalse(cycler.confirm())
        assertEquals("finish", host.editorOps.last())
    }

    @Test
    fun nonComposingTapCommitsPrimaryMarkDirectlyWithoutOpeningCycle() {
        assertEquals(".", cycler.tap(T9PunctSet.NUMERIC, allowComposing = false))
        assertFalse(cycler.isActive)
        assertNull(cycler.activeKeyId)
        assertNull(host.lastActiveKeyId)
        assertNull(host.lastStripCandidates)
        assertFalse(host.hasPendingTimeout)
        assertEquals(listOf("commit:."), host.editorOps)

        // Repeated taps stay direct commits rather than cycling to "," or ":".
        assertEquals(".", cycler.tap(T9PunctSet.NUMERIC, allowComposing = false))
        assertEquals(listOf("commit:.", "commit:."), host.editorOps)
    }

    @Test
    fun nonComposingTapConfirmsPriorActiveCycleBeforeDirectCommit() {
        cycler.tap(T9PunctSet.CHINESE)
        assertTrue(cycler.isActive)

        assertEquals(".", cycler.tap(T9PunctSet.NUMERIC, allowComposing = false))
        assertFalse(cycler.isActive)
        assertNull(host.lastActiveKeyId)
        assertNull(host.lastStripCandidates)
        assertFalse(host.hasPendingTimeout)
        assertEquals(listOf("set:，", "finish", "commit:."), host.editorOps)
    }

    private class FakeHost : T9PunctuationCycler.Host {
        val editorOps = mutableListOf<String>()
        var lastActiveKeyId: String? = null
        var lastStripCandidates: List<String>? = null
        var lastScheduledDelayMs: Long = -1L
        private var pendingTimeout: (() -> Unit)? = null

        val hasPendingTimeout: Boolean get() = pendingTimeout != null

        fun fireTimeout() {
            val action = pendingTimeout ?: error("No pending timeout")
            pendingTimeout = null
            action()
        }

        override fun scheduleTimeout(delayMs: Long, action: () -> Unit) {
            lastScheduledDelayMs = delayMs
            pendingTimeout = action
        }

        override fun cancelTimeout() {
            pendingTimeout = null
        }

        override fun setComposingPunctuation(text: String) {
            editorOps += "set:$text"
        }

        override fun commitReplacement(text: String) {
            editorOps += "commit:$text"
        }

        override fun finishComposingPunctuation() {
            editorOps += "finish"
        }

        override fun clearComposingPunctuation() {
            editorOps += "clear"
        }

        override fun onStateChanged(activeKeyId: String?, stripCandidates: List<String>?) {
            lastActiveKeyId = activeKeyId
            lastStripCandidates = stripCandidates
        }
    }
}
