package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ComposingState

import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RimeChineseEngineAsyncTest {

    private class ManualExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()

        val pendingCount: Int get() = queue.size

        override fun execute(command: Runnable) {
            queue.addLast(command)
        }

        fun runNext(): Boolean {
            val next = queue.pollFirst() ?: return false
            next.run()
            return true
        }

        fun drainAll(): Int {
            var ran = 0
            while (runNext()) ran++
            return ran
        }
    }

    private data class CandidateRow(
        val text: String,
        val end: Int,
        val comment: String = "",
    )

    private class FakeNativeBridge(
        private val responses: MutableMap<String, List<CandidateRow>> = LinkedHashMap(),
    ) : RimeChineseEngine.NativeBridge {
        var currentInput = ""
        val setInputCalls = ArrayList<String>()
        val selectSchemaCalls = ArrayList<String>()
        val menuCalls = ArrayList<String>()
        val menuLimits = ArrayList<Int>()
        val selectCalls = ArrayList<Int>()
        var clearCalls = 0
        var destroyCalls = 0
        var failSchemaId: String? = null

        override fun selectSchema(session: Long, schemaId: String): Boolean {
            selectSchemaCalls.add(schemaId)
            return schemaId != failSchemaId
        }
        override fun setOption(session: Long, option: String, value: Boolean) = Unit

        override fun setInput(session: Long, input: String): Boolean {
            currentInput = input
            setInputCalls.add(input)
            return true
        }

        override fun menu(
            session: Long,
            limit: Int,
            spans: IntArray,
            comments: Array<String?>?,
        ): Array<String> {
            menuCalls.add(currentInput)
            menuLimits.add(limit)
            val rows = responses[currentInput].orEmpty().take(limit)
            spans[0] = 0
            return Array(rows.size) { i ->
                spans[i + 1] = rows[i].end
                if (comments != null && i < comments.size) comments[i] = rows[i].comment
                rows[i].text
            }
        }

        override fun select(session: Long, index: Int): String {
            selectCalls.add(index)
            val row = responses[currentInput]?.getOrNull(index) ?: return ""
            val consumed = row.end.coerceIn(0, currentInput.length)
            currentInput = currentInput.substring(consumed)
            return row.text
        }

        override fun clear(session: Long) {
            currentInput = ""
            clearCalls++
        }

        override fun destroySession(session: Long) {
            destroyCalls++
        }
    }

    @Test
    fun asyncInputReturnsProvisionalStateImmediatelyAndDeliversOnCompletion() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "n" to listOf(CandidateRow("你", 1)),
                "ni" to listOf(CandidateRow("你", 2), CandidateRow("拟", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        val provisional1 = engine.input('n')
        assertNotNull(provisional1)
        assertEquals("n", provisional1!!.text)
        assertTrue(provisional1.candidates.isEmpty())
        assertTrue("nativeSetInput must not run synchronously on main thread", bridge.setInputCalls.isEmpty())

        worker.drainAll()
        assertEquals(listOf("n"), bridge.setInputCalls)
        assertTrue("result must wait for main thread delivery", delivered.isEmpty())

        main.drainAll()
        assertEquals(1, delivered.size)
        assertEquals(listOf("你"), delivered[0].candidates)
        assertEquals(listOf("你"), engine.composing?.candidates)

        // Second tap preserves previous candidates visually while querying so the strip does not flash blank.
        val provisional2 = engine.input('i')
        assertEquals("ni", provisional2?.text)
        assertEquals(listOf("你"), provisional2?.candidates)

        worker.drainAll()
        main.drainAll()
        assertEquals(2, delivered.size)
        assertEquals(listOf("你", "拟"), engine.composing?.candidates)
    }

    @Test
    fun rapidTypingCoalescesIntermediateQueuedQueries() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "nihao" to listOf(CandidateRow("你好", 5)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        for (ch in "nihao") {
            engine.input(ch)
        }
        assertEquals("nihao", engine.composing?.text)
        assertTrue(bridge.setInputCalls.isEmpty())

        worker.drainAll()
        main.drainAll()

        // All intermediate queries ("n", "ni", "nih", "niha") were coalesced away.
        assertEquals(listOf("nihao"), bridge.setInputCalls)
        assertEquals(1, delivered.size)
        assertEquals(listOf("你好"), engine.composing?.candidates)
    }

    @Test
    fun staleResultDiscardedWhenResetOrEditedBeforeMainDelivery() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        engine.input('n')
        engine.input('i')
        worker.drainAll() // worker computed "ni" and posted to main

        // User resets before main thread processes the posted result.
        engine.reset()
        assertNull(engine.composing)

        main.drainAll()
        assertTrue("stale result must be discarded after reset", delivered.isEmpty())
        assertNull(engine.composing)

        worker.drainAll()
        assertEquals(1, bridge.clearCalls)
    }

    @Test
    fun t9ProvisionalStatePreservesFormattedPinyinAndUpdatesPinyinOptionsImmediately() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64" to listOf(CandidateRow("你", 2, comment = "ni")),
                "644" to listOf(CandidateRow("你", 2, comment = "ni")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        engine.input('6')
        engine.input('4')
        worker.drainAll()
        main.drainAll()
        assertEquals("ni", engine.composing?.text)

        // Third tap keeps "ni" (instead of flashing raw "644") while immediately updating pinyin options.
        val provisional = engine.input('4')
        assertNotNull(provisional)
        assertEquals("ni", provisional!!.text)
        assertEquals("644", provisional.rawBuffer)
        assertEquals(listOf("你"), provisional.candidates)
        assertTrue(provisional.pinyinOptions.contains("ni"))

        worker.drainAll()
        main.drainAll()
        assertEquals("ni 4", engine.composing?.text)
    }

    @Test
    fun commitAndSelectSynchronizeBarrierWhenQueryIsStillInFlight() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64426" to listOf(CandidateRow("你好", 5, comment = "ni hao")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "64426") engine.input(ch)
        // Worker has NOT run yet; user immediately presses Space (commit).
        assertTrue(bridge.setInputCalls.isEmpty())
        val committed = engine.commit()
        assertEquals("你好", committed)
        assertNull(engine.composing)
        assertEquals(listOf(0), bridge.selectCalls)

        // Earlier queued tasks must all be skipped cleanly.
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("64426"), bridge.setInputCalls)
        assertNull(engine.composing)
    }

    @Test
    fun prefixSelectCommitsSynchronouslyAndRefreshesRemainingAsynchronously() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "nihao" to listOf(CandidateRow("你好", 5), CandidateRow("你", 2)),
                "hao" to listOf(CandidateRow("好", 3)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        for (ch in "nihao") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        delivered.clear()

        // Pick prefix candidate index 1 ("你", consumes 2 bytes -> "hao" remains).
        val sel = engine.select(1)
        assertNotNull(sel)
        assertEquals("你", sel!!.committed)
        assertNotNull(sel.state)
        assertEquals("hao", sel.state!!.text)
        assertTrue("provisional remaining candidates must be empty after prefix commit", sel.state!!.candidates.isEmpty())

        worker.drainAll()
        main.drainAll()
        assertEquals(1, delivered.size)
        assertEquals("hao", engine.composing?.text)
        assertEquals(listOf("好"), engine.composing?.candidates)
    }

    @Test
    fun markClosingAndCloseSuppressInFlightDeliveryAndDestroyOnce() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 42L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        engine.input('n')
        engine.input('i')
        worker.drainAll() // queued delivery on main

        engine.markClosing()
        assertNull(engine.composing)
        assertFalse(engine.setSchema(ChineseSchema.T9))

        main.drainAll()
        assertTrue(delivered.isEmpty())

        engine.close()
        engine.close()
        assertEquals(1, bridge.destroyCalls)
    }

    @Test
    fun deleteRepeatFollowsIosTwoUpdateContractWithFrozenCandidatesAndTrimmedText() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64426" to listOf(CandidateRow("你好", 5, comment = "ni hao")),
                "6442" to listOf(CandidateRow("你哈", 4, comment = "ni ha")),
                "64" to listOf(CandidateRow("你", 2, comment = "ni")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        for (ch in "64426") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        assertEquals("ni hao", engine.composing?.text)
        bridge.setInputCalls.clear()
        delivered.clear()

        // Press #1 (isRepeat = false): 1st candidate update.
        val afterPress1 = engine.backspace(deferQuery = false)
        assertEquals("ni ha", afterPress1?.text)
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("6442"), bridge.setInputCalls)
        assertEquals(listOf("你哈"), engine.composing?.candidates)

        // Repeat ticks (isRepeat = true): zero native queries, candidates stay frozen, text trims per tick.
        val afterTick1 = engine.backspace(deferQuery = true)
        assertEquals("ni h", afterTick1?.text)
        assertEquals(listOf("你哈"), afterTick1?.candidates)
        val afterTick2 = engine.backspace(deferQuery = true)
        assertEquals("ni", afterTick2?.text)
        assertEquals(listOf("你哈"), afterTick2?.candidates)
        assertEquals(0, worker.pendingCount)
        assertEquals(listOf("6442"), bridge.setInputCalls)

        // Finger release: 2nd candidate update fires once for remaining "64".
        engine.flushDeferredQuery()
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("6442", "64"), bridge.setInputCalls)
        assertEquals("ni", engine.composing?.text)
        assertEquals(listOf("你"), engine.composing?.candidates)
    }

    @Test
    fun deleteRepeatToEmptyClearsImmediatelyWithoutWaitingForFlush() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        engine.input('n')
        engine.input('i')
        worker.drainAll()
        main.drainAll()
        bridge.setInputCalls.clear()

        assertEquals("n", engine.backspace(deferQuery = true)?.text)
        assertNull(engine.backspace(deferQuery = true))
        assertNull(engine.composing)
        assertNull(engine.flushDeferredQuery())
        assertTrue(bridge.setInputCalls.isEmpty())
    }

    @Test
    fun selectingFrozenCandidateDuringDeleteRepeatSynchronizesToCurrentBuffer() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "nihao" to listOf(CandidateRow("你好", 5)),
                "ni" to listOf(CandidateRow("你", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "nihao") engine.input(ch)
        worker.drainAll()
        main.drainAll()

        // Repeat-delete down to "ni" (candidates still frozen at ["你好"]).
        engine.backspace(deferQuery = true)
        engine.backspace(deferQuery = true)
        engine.backspace(deferQuery = true)
        assertEquals(listOf("你好"), engine.composing?.candidates)

        // Boundary case: user taps candidate 0 while delete-repeat is active.
        val selection = engine.select(0)
        assertNotNull(selection)
        assertEquals("你", selection!!.committed)
        assertNull(selection.state)
    }

    @Test
    fun progressiveDeliveryBreaksStarvationWhileRejectingStaleLongerQueries() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64" to listOf(CandidateRow("你", 2, comment = "ni")),
                "6442" to listOf(CandidateRow("你哈", 4, comment = "ni ha")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        // Query 1 ("64") runs on worker; before main delivers it, user keeps typing "42".
        engine.input('6')
        engine.input('4')
        worker.drainAll() // completes "64" and posts to main
        engine.input('4') // worker busy/pending -> appends '4'
        engine.input('2')

        // Main processes completed "64": monotonic forward prefix -> delivers progressively with tail "42"!
        main.drainAll()
        assertEquals(1, delivered.size)
        assertEquals("ni 42", delivered[0].text)
        assertEquals(listOf("你"), delivered[0].candidates)

        // Worker now completes "6442"; before main processes it, user backspaces to "644".
        worker.drainAll()
        engine.backspace(deferQuery = false)
        val beforeCount = delivered.size
        main.runNext() // delivers stale longer "6442" -> must be rejected!
        assertEquals("stale longer query after backspace must not resurrect deleted chars", beforeCount, delivered.size)
    }

    @Test
    fun syncBarrierReusesCompletedWorkerResultWithoutDoubleQuery() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64426" to listOf(CandidateRow("你好", 5, comment = "ni hao")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "64426") engine.input(ch)
        worker.drainAll() // worker finished "64426", posted to main (not yet drained)
        assertEquals(listOf("64426"), bridge.setInputCalls)

        // User presses Space before main processes the posted delivery.
        assertEquals("你好", engine.commit())
        // Barrier reused worker's cached result instead of calling setInput a second time!
        assertEquals(listOf("64426"), bridge.setInputCalls)
    }

    @Test
    fun t9BurstPreservesFirstBufferedKeystrokeInProvisionalTextAndLiteralText() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64" to listOf(CandidateRow("你", 2, comment = "ni")),
                "644" to listOf(CandidateRow("你", 2, comment = "ni")),
                "6442" to listOf(CandidateRow("你哈", 4, comment = "ni ha")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        engine.input('6')
        engine.input('4')
        worker.drainAll()
        main.drainAll()
        assertEquals("ni", engine.composing?.text)

        // First tap of a burst keeps "ni" visually to avoid raw-digit flash, but
        // literalText() already includes '4' so Return (确认) never drops it.
        val after4 = engine.input('4')
        assertEquals("ni", after4?.text)
        assertEquals("ni4", engine.literalText())

        // Second burst tap while '4' is still in flight echoes BOTH '4' and '2'.
        val after2 = engine.input('2')
        assertEquals("ni42", after2?.text)
        assertEquals("ni42", engine.literalText())
    }

    @Test
    fun fastConsecutivePrefixSelectReusesSessionWithoutResettingInput() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "nihao" to listOf(CandidateRow("你好", 5), CandidateRow("你", 2)),
                "hao" to listOf(CandidateRow("好", 3)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "nihao") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        bridge.setInputCalls.clear()

        // Pick prefix "你" -> queues async query with reuseSession = true.
        val first = engine.select(1)
        assertEquals("你", first?.committed)
        assertEquals("hao", first?.state?.text)

        // Immediately select remaining candidate before worker runs: barrier must
        // reuse the session instead of calling setInput("hao") and wiping prefix learning.
        val second = engine.select(0)
        assertEquals("好", second?.committed)
        assertNull(second?.state)
        assertTrue("expected session reuse without setInput", bridge.setInputCalls.isEmpty())
    }

    @Test
    fun configureSwitchesSchemaAndFuzzyPinyinInASingleNativeCall() {
        val bridge = FakeNativeBridge()
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialFuzzyPinyin = true,
            bridge = bridge,
        )

        // No-op when both match current configuration.
        assertTrue(engine.configure(ChineseSchema.QWERTY, fuzzyPinyin = true))
        assertTrue(bridge.selectSchemaCalls.isEmpty())

        // Changing both schema and fuzzyPinyin performs exactly one native selectSchema.
        assertTrue(engine.configure(ChineseSchema.T9, fuzzyPinyin = false))
        assertEquals(listOf("t9_exact"), bridge.selectSchemaCalls)
        assertEquals(ChineseSchema.T9, engine.schema)

        // Calling again with same state is a no-op.
        assertTrue(engine.configure(ChineseSchema.T9, fuzzyPinyin = false))
        assertEquals(1, bridge.selectSchemaCalls.size)
    }

    @Test
    fun outOfRangeSelectNotifiesAsyncStateListenerAfterBarrierSync() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2), CandidateRow("拟", 2), CandidateRow("尼", 2)),
                "nih" to listOf(CandidateRow("你好", 3)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        engine.input('n')
        engine.input('i')
        worker.drainAll()
        main.drainAll()
        assertEquals(3, engine.composing?.candidates?.size)
        delivered.clear()

        // Type 'h' so new query "nih" only has 1 candidate, then tap stale index 2 before worker runs.
        engine.input('h')
        val result = engine.select(2)
        assertNull(result)
        assertEquals(listOf("你好"), engine.composing?.candidates)
        assertEquals(1, delivered.size)
        assertEquals(listOf("你好"), delivered.single().candidates)
    }

    @Test
    fun prefixSessionReuseSkipsShadowSetInputSoConfirmedPrefixIsPreserved() {
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ninihso" to listOf(CandidateRow("你", 2)),
                "nihso" to listOf(CandidateRow("你和是哦", 5), CandidateRow("你", 2)),
                "nihao" to listOf(CandidateRow("你好", 5)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "ninihso") engine.input(ch)
        bridge.setInputCalls.clear()

        // Pick prefix "你" (raw candidate) -> remaining "nihso" reuses session
        // and must NOT call setInput("nihao") which would clear librime's confirmed prefix.
        val rawIndex = engine.composing!!.candidates.indexOf("你")
        assertTrue(rawIndex >= 0)
        val selection = engine.select(rawIndex)
        assertEquals("你", selection?.committed)
        assertEquals("nihso", selection?.state?.text)
        assertTrue(
            "shadow setInput('nihao') must not overwrite a reused confirmed-prefix session: ${bridge.setInputCalls}",
            "nihao" !in bridge.setInputCalls,
        )
    }

    @Test
    fun t9BackspaceUnlockClearsPendingEcho() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64" to listOf(CandidateRow("你", 2, comment = "ni")),
                "mi" to listOf(CandidateRow("米", 2, comment = "mi")),
                "mi4" to listOf(CandidateRow("米", 2, comment = "mi")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        engine.input('6')
        engine.input('4')
        worker.drainAll()
        main.drainAll()
        engine.selectPinyin(0) // locks "mi" (first option for 64)
        worker.drainAll()
        main.drainAll()

        // Idle fast tap holds '4' in t9PendingEcho (display text for locked "mi" is "mi'").
        engine.input('4')
        assertEquals("mi'4", engine.literalText())
        engine.backspace(deferQuery = false)
        worker.drainAll()
        main.drainAll()
        assertEquals("mi'", engine.literalText())

        // Now unlock via backspace (rawShrank == false): literalText must stay clean without stale echo.
        engine.backspace(deferQuery = false)
        assertEquals("mi'", engine.literalText())
        worker.drainAll()
        main.drainAll()
        assertEquals("ni", engine.literalText())
    }

    @Test
    fun rejectedAsyncQueryFallsBackToSyncRefreshImmediately() {
        val rejectingWorker = Executor { throw java.util.concurrent.RejectedExecutionException("shutting down") }
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2), CandidateRow("拟", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = rejectingWorker,
            mainExecutor = main,
            bridge = bridge,
        )

        engine.input('n')
        val state = engine.input('i')
        assertNotNull(state)
        assertEquals("sync fallback must populate real candidates on rejection", listOf("你", "拟"), state!!.candidates)
    }

    @Test
    fun asyncConfigureAppliesSchemaOffMainThreadAndBeforeNextQuery() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "64" to listOf(CandidateRow("你", 2, comment = "ni")),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialFuzzyPinyin = true,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        // Switching schema in async mode must not block on native selectSchema on main thread.
        assertTrue(engine.configure(ChineseSchema.T9, fuzzyPinyin = false))
        assertTrue(bridge.selectSchemaCalls.isEmpty())

        // Even if typing immediately coalesces the eager schema task, the query applies the new schema first.
        engine.input('6')
        engine.input('4')
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("t9_exact"), bridge.selectSchemaCalls)
        assertEquals(listOf("你"), engine.composing?.candidates)
    }

    @Test
    fun asyncTypingUsesInitialMenuLimitExpandsLazilyAndCommitUsesCompactLimit() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val manyRows = List(60) { i -> CandidateRow("字$i", 2) }
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to manyRows,
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            onAsyncStateUpdated = { delivered.add(it) },
            bridge = bridge,
        )

        engine.input('n')
        engine.input('i')
        worker.drainAll()
        main.drainAll()

        assertEquals(listOf(RimeCandidatePipeline.INITIAL_MENU_LIMIT), bridge.menuLimits)
        assertEquals(RimeCandidatePipeline.INITIAL_MENU_LIMIT, engine.composing?.candidates?.size)
        assertTrue(engine.composing?.hasMoreCandidates == true)
        assertEquals(listOf("ni"), bridge.setInputCalls)

        // Expanding requests full MENU_LIMIT without redundant setInput on matching session.
        engine.expandCandidates()
        worker.drainAll()
        main.drainAll()

        assertEquals(
            listOf(RimeCandidatePipeline.INITIAL_MENU_LIMIT, RimeCandidatePipeline.MENU_LIMIT),
            bridge.menuLimits,
        )
        assertEquals(60, engine.composing?.candidates?.size)
        assertFalse(engine.composing?.hasMoreCandidates == true)
        assertEquals(listOf("ni"), bridge.setInputCalls)

        // Second expand call is a no-op once full menu is loaded.
        engine.expandCandidates()
        assertEquals(0, worker.pendingCount)

        // Immediate commit while query is in flight uses COMMIT_MENU_LIMIT (16).
        engine.reset()
        worker.drainAll()
        bridge.menuLimits.clear()
        engine.input('n')
        engine.input('i')
        assertEquals("字0", engine.commit())
        assertEquals(listOf(RimeCandidatePipeline.COMMIT_MENU_LIMIT), bridge.menuLimits)
    }

    @Test
    fun fallbackEnglishLexiconDoesNotUnfreezeDeleteRepeatCandidates() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "nihao" to listOf(CandidateRow("你好", 5)),
                "niha" to listOf(CandidateRow("你哈", 4)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "nihao") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        bridge.setInputCalls.clear()

        // Enter deferred delete repeat; attaching English lexicon must NOT trigger a query.
        engine.backspace(deferQuery = true)
        engine.setFallbackEnglishLexicon(
            com.copydeep.deepkey.ime.prediction.AssetLexicon.fromData(words = mapOf("niha" to 100L)),
        )
        assertEquals(0, worker.pendingCount)
        assertTrue(bridge.setInputCalls.isEmpty())

        // Calling expandCandidates() during deferred delete repeat must also be a no-op
        // so flushing afterward delivers fresh candidates cleanly.
        engine.expandCandidates()
        assertEquals(0, worker.pendingCount)
        engine.flushDeferredQuery()
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("你哈"), engine.composing?.candidates)
    }

    @Test
    fun failedSyncConfigureRollsBackDesiredSchemaId() {
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2)),
            ),
        ).apply {
            failSchemaId = "t9"
        }
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialFuzzyPinyin = true,
            queryExecutor = null,
            mainExecutor = null,
            bridge = bridge,
        )

        assertFalse(engine.configure(ChineseSchema.T9, fuzzyPinyin = true))
        assertEquals(ChineseSchema.QWERTY, engine.schema)

        // Subsequent input must continue using the prior QWERTY schema rather than retrying failed "t9".
        bridge.selectSchemaCalls.clear()
        engine.input('n')
        val state = engine.input('i')
        assertNotNull(state)
        assertEquals(listOf("你"), state!!.candidates)
        assertTrue(bridge.selectSchemaCalls.isEmpty())
    }
}
