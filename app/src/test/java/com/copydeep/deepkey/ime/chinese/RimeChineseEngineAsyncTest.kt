package com.copydeep.deepkey.ime.chinese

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
        val menuCalls = ArrayList<String>()
        val selectCalls = ArrayList<Int>()
        var clearCalls = 0
        var destroyCalls = 0

        override fun selectSchema(session: Long, schemaId: String): Boolean = true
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
            val rows = responses[currentInput].orEmpty().take(limit)
            spans[0] = 0
            return Array(rows.size) { i ->
                spans[i + 1] = rows[i].end
                if (comments != null) comments[i] = rows[i].comment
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
    fun restoreAfterEditQueriesAsynchronouslyAndKeepsCandidatesVisible() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val delivered = ArrayList<ComposingState>()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "n" to listOf(CandidateRow("你", 1)),
                "ni" to listOf(CandidateRow("你", 2), CandidateRow("拟", 2)),
                "nih" to listOf(CandidateRow("你好", 3)),
                "nh" to listOf(CandidateRow("你好", 2)),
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

        for (ch in "nih") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("你好"), engine.composing?.candidates)
        bridge.setInputCalls.clear()
        delivered.clear()

        val provisional = engine.restoreAfterEdit("nh", null, deferQuery = false)
        assertNotNull(provisional)
        assertEquals("nh", provisional!!.text)
        // The previous menu stays visible while the worker re-queries the edit.
        assertEquals(listOf("你好"), provisional.candidates)
        assertTrue("restoreAfterEdit must not query synchronously", bridge.setInputCalls.isEmpty())
        assertEquals(0, delivered.size)

        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("nh"), bridge.setInputCalls)
        assertEquals(1, delivered.size)
        assertEquals("nh", delivered[0].text)
        assertEquals(listOf("你好"), engine.composing?.candidates)
    }

    @Test
    fun restoreAfterEditDeferKeepsCandidatesFrozenUntilFlush() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "n" to listOf(CandidateRow("你", 1)),
                "ni" to listOf(CandidateRow("你", 2), CandidateRow("拟", 2)),
                "nih" to listOf(CandidateRow("你好", 3)),
                "nh" to listOf(CandidateRow("你好", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "nih") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("你好"), engine.composing?.candidates)
        bridge.setInputCalls.clear()

        // Hold-delete repeat ticks inside the buffer: no query, frozen menu.
        val frozen = engine.restoreAfterEdit("nh", null, deferQuery = true)
        assertEquals("nh", frozen?.text)
        assertEquals(listOf("你好"), frozen?.candidates)
        val frozenAgain = engine.restoreAfterEdit("n", null, deferQuery = true)
        assertEquals("n", frozenAgain?.text)
        assertEquals(listOf("你好"), frozenAgain?.candidates)
        assertEquals(0, worker.pendingCount)
        assertTrue(bridge.setInputCalls.isEmpty())

        // Finger release: the single deferred query runs for the final buffer.
        engine.flushDeferredQuery()
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("n"), bridge.setInputCalls)
        assertEquals("n", engine.composing?.text)
        assertEquals(listOf("你"), engine.composing?.candidates)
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
    fun previewCandidatesQueriesAPrefixAndRestoresTheLiveComposition() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2)),
                "nihao" to listOf(CandidateRow("你好", 5)),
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
        assertEquals(listOf("你好"), engine.composing?.candidates)
        val previews = ArrayList<List<String>?>()
        engine.previewCandidates("ni") { previews.add(it) }
        // The preview must not touch the live composition before the worker runs.
        assertTrue(previews.isEmpty())
        assertEquals(listOf("nihao"), bridge.setInputCalls)
        worker.drainAll()
        // The worker queried the prefix, then handed the session back to the live input.
        assertEquals(listOf("nihao", "ni", "nihao"), bridge.setInputCalls)
        assertTrue("result must wait for main thread delivery", previews.isEmpty())
        main.drainAll()
        assertEquals(1, previews.size)
        assertEquals(listOf("你"), previews[0])
        // Live state is untouched: same text, same candidates, same native input.
        assertEquals("nihao", engine.composing?.text)
        assertEquals(listOf("你好"), engine.composing?.candidates)
        assertEquals("nihao", bridge.currentInput)
        // And the cached live menu is still selectable.
        assertEquals("你好", engine.select(0)?.committed)
    }
    @Test
    fun previewResultIsDroppedWhenTheBufferChangesBeforeTheWorkerRuns() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf(
                "ni" to listOf(CandidateRow("你", 2)),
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
        for (ch in "ni") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        val previews = ArrayList<List<String>?>()
        engine.previewCandidates("n") { previews.add(it) }
        // Typing another letter queues a live query and invalidates the preview.
        engine.input('h')
        engine.input('a')
        worker.drainAll()
        main.drainAll()
        assertTrue("a queued preview must drop itself once the buffer changed", previews.isEmpty())
        // The preview never set its input: only the live queries ran.
        assertEquals(listOf("ni", "niha"), bridge.setInputCalls)
        assertEquals("niha", engine.composing?.text)
        assertEquals(listOf("你哈"), engine.composing?.candidates)
        assertEquals("niha", bridge.currentInput)
    }
    @Test
    fun previewForTheWholeBufferIsRefusedWithoutAQuery() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = FakeNativeBridge(
            mutableMapOf("ni" to listOf(CandidateRow("你", 2))),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )
        for (ch in "ni") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        val previews = ArrayList<List<String>?>()
        engine.previewCandidates("ni") { previews.add(it) }
        assertEquals(1, previews.size)
        assertNull(previews[0])
        assertEquals(0, worker.pendingCount)
    }
}
