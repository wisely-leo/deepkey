package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.ChineseSchema

import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RimeChineseEngineCorrectionTest {

    private class ManualExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            queue.addLast(command)
        }

        fun drainAll() {
            while (queue.isNotEmpty()) queue.pollFirst()!!.run()
        }
    }

    private data class Row(val text: String, val end: Int)

    private class RecordingBridge(
        private val responses: MutableMap<String, List<Row>>,
    ) : RimeChineseEngine.NativeBridge {
        var currentInput = ""
        val selectedSchemas = ArrayList<String>()
        val setInputCalls = ArrayList<String>()
        val selectedPairs = ArrayList<Pair<String, Int>>()

        override fun selectSchema(session: Long, schemaId: String): Boolean {
            selectedSchemas.add(schemaId)
            return true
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
            val rows = responses[currentInput].orEmpty().take(limit)
            spans[0] = 0
            return Array(rows.size) { i ->
                spans[i + 1] = rows[i].end
                rows[i].text
            }
        }

        override fun select(session: Long, index: Int): String {
            selectedPairs.add(currentInput to index)
            val row = responses[currentInput]?.getOrNull(index) ?: return ""
            val consumed = row.end.coerceIn(0, currentInput.length)
            currentInput = currentInput.substring(consumed)
            return row.text
        }

        override fun clear(session: Long) {
            currentInput = ""
        }

        override fun destroySession(session: Long) = Unit
    }

    @Test
    fun strongDeadStringPromotesCorrectedCandidateToTopAndPreservesRawComposingText() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "nihso" to listOf(Row("你和是哦", 5), Row("你", 2)),
                "nihao" to listOf(Row("你好", 5), Row("拟好", 5), Row("你", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "nihso") engine.input(ch)

        val composing = engine.composing
        assertNotNull(composing)
        // Marked text stays raw user input; Return commits literal "nihso".
        assertEquals("nihso", composing!!.text)
        assertEquals("nihso", engine.literalText())
        // Full-coverage corrected candidates promoted ahead of raw; prefix "你" from shadow excluded.
        assertEquals(listOf("你好", "拟好", "你和是哦", "你"), composing.candidates)

        // Space (commit) commits Slot 0 "你好" and learns under corrected query "nihao".
        assertEquals("你好", engine.commit())
        assertNull(engine.composing)
        assertEquals(listOf("nihao" to 0), bridge.selectedPairs)
    }

    @Test
    fun selectingRawCandidateAfterShadowQuerySwitchesRimeBackToRawQuery() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "nihso" to listOf(Row("你和是哦", 5), Row("你", 2)),
                "nihao" to listOf(Row("你好", 5)),
                "hso" to listOf(Row("和是哦", 3)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "nihso") engine.input(ch)
        assertEquals(listOf("你好", "你和是哦", "你"), engine.composing!!.candidates)

        // Pick raw prefix candidate "你" (index 2).
        val selection = engine.select(2)
        assertNotNull(selection)
        assertEquals("你", selection!!.committed)
        assertEquals("hso", selection.state!!.text)
        // Rime must have switched back to "nihso" before selecting raw index 1.
        assertEquals(listOf("nihso" to 1), bridge.selectedPairs)
    }

    @Test
    fun weakSandwichedAbbrevUsesSecondSlotOnlyWithStrongEdgeBiasAndDoesNotHijackSpace() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "xianzsi" to listOf(Row("先自私", 7), Row("先", 4)),
                "xianzai" to listOf(Row("现在", 7), Row("先载", 7)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        val input = "xianzsi"
        input.forEachIndexed { idx, ch ->
            val hint = if (idx == 5) {
                PinyinTapHint(primaryChar = 's', secondaryChar = 'a', edgeBias = 0.72f)
            } else {
                PinyinTapHint(primaryChar = ch)
            }
            engine.input(ch, hint)
        }

        // Slot 0 remains raw "先自私"; Slot 1 gets corrected "现在".
        assertEquals("xianzsi", engine.composing!!.text)
        assertEquals(listOf("先自私", "现在", "先"), engine.composing!!.candidates)

        // Picking Slot 1 commits "现在" and learns under "xianzai".
        val selection = engine.select(1)
        assertEquals("现在", selection!!.committed)
        assertNull(selection.state)
        assertEquals(listOf("xianzai" to 0), bridge.selectedPairs)
    }

    @Test
    fun doubleTapDedupConsumesEntireRawBufferOnSelect() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "niihao" to listOf(Row("你", 2)),
                "nihao" to listOf(Row("你好", 5)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "niihao") engine.input(ch)
        assertEquals("niihao", engine.composing!!.text)
        assertEquals(listOf("你好", "你"), engine.composing!!.candidates)

        val selection = engine.select(0)
        assertEquals("你好", selection!!.committed)
        assertNull(selection.state)
        assertEquals(listOf("nihao" to 0), bridge.selectedPairs)
    }

    @Test
    fun togglingPinyinCorrectionIsPureKotlinWithoutSchemaSwitchAndNoOpsInT9() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "nihso" to listOf(Row("你和是哦", 5), Row("你", 2)),
                "nihao" to listOf(Row("你好", 5)),
                "64" to listOf(Row("你", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialFuzzyPinyin = true,
            initialPinyinCorrection = false,
            bridge = bridge,
        )

        for (ch in "nihso") engine.input(ch)
        assertEquals(listOf("你和是哦", "你"), engine.composing!!.candidates)
        assertTrue("nihao" !in bridge.setInputCalls)

        // Enabling correction resets active QWERTY composition without switching native Rime schema.
        engine.setPinyinCorrectionEnabled(true)
        assertNull(engine.composing)
        assertTrue(bridge.selectedSchemas.isEmpty())
        for (ch in "nihso") engine.input(ch)
        assertEquals(listOf("你好", "你和是哦", "你"), engine.composing!!.candidates)

        // Disabling correction resets composition and suppresses shadow queries without switching schema.
        engine.setPinyinCorrectionEnabled(false)
        assertNull(engine.composing)
        assertTrue(bridge.selectedSchemas.isEmpty())
        for (ch in "nihso") engine.input(ch)
        assertEquals(listOf("你和是哦", "你"), engine.composing!!.candidates)

        // Toggling fuzzy pinyin switches between the 2 clean QWERTY schemas (`rime_ice_exact` / `rime_ice`).
        engine.setFuzzyPinyinEnabled(false)
        engine.setFuzzyPinyinEnabled(true)
        assertEquals(listOf("rime_ice_exact", "rime_ice"), bridge.selectedSchemas)

        // In T9 mode, toggling pinyin correction is a no-op that neither switches schema nor resets composing.
        engine.setSchema(ChineseSchema.T9)
        val beforeT9Toggle = bridge.selectedSchemas.size
        for (ch in "64") engine.input(ch)
        assertNotNull(engine.composing)
        engine.setPinyinCorrectionEnabled(false)
        engine.setPinyinCorrectionEnabled(true)
        assertEquals(beforeT9Toggle, bridge.selectedSchemas.size)
        assertEquals("64", engine.composing!!.rawBuffer)
    }

    @Test
    fun normalValidPinyinTriggersZeroShadowQueriesInAsyncMode() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = RecordingBridge(
            mutableMapOf(
                "n" to listOf(Row("你", 1)),
                "ni" to listOf(Row("你", 2)),
                "nih" to listOf(Row("你好", 3)),
                "niha" to listOf(Row("你哈", 4)),
                "nihao" to listOf(Row("你好", 5)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "nihao") {
            engine.input(ch)
            worker.drainAll()
            main.drainAll()
        }

        assertEquals(listOf("n", "ni", "nih", "niha", "nihao"), bridge.setInputCalls)
        assertEquals(listOf("你好"), engine.composing!!.candidates)
    }

    @Test
    fun longSentenceTwoEditPromotesWholePhraseAndLearnsUnderCorrectedQuery() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "wpmenjintisn" to listOf(Row("我", 1)),
                "womenjintian" to listOf(Row("我们今天", 12), Row("我们", 5)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "wpmenjintisn") engine.input(ch)

        assertEquals("wpmenjintisn", engine.composing!!.text)
        assertEquals("wpmenjintisn", engine.literalText())
        assertEquals(listOf("我们今天", "我"), engine.composing!!.candidates)
        assertEquals("我们今天", engine.commit())
        assertNull(engine.composing)
        assertEquals(listOf("womenjintian" to 0), bridge.selectedPairs)
    }

    @Test
    fun trailingInProgressPrefixKeepsPrefixCorrectedCandidateSteadyAndConsumesCleanly() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "wusonhzhon" to listOf(Row("无", 2)),
                // Multi-char unfinished tail (`zhon`, len 4) queries clean complete prefix `wusong`
                // rather than `wusongzhon` so Rime cannot inject `zh+o+n` gibberish ahead of `雾凇`.
                "wusong" to listOf(Row("雾凇", 6)),
                "wusongzhon" to listOf(Row("雾凇这哦你", 10), Row("雾凇", 6)),
                "zhon" to listOf(Row("中", 4)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "wusonhzhon") engine.input(ch)
        assertEquals("wusonhzhon", engine.composing!!.text)
        assertEquals(listOf("雾凇", "无"), engine.composing!!.candidates)
        assertTrue("wusongzhon" !in bridge.setInputCalls)

        // Selecting prefix "雾凇" consumes raw "wusonh" (6), learns under "wusong", and leaves "zhon".
        val selection = engine.select(0)
        assertNotNull(selection)
        assertEquals("雾凇", selection!!.committed)
        assertEquals("zhon", selection.state!!.text)
        assertEquals(listOf("中"), selection.state!!.candidates)
        assertEquals(listOf("wusong" to 0), bridge.selectedPairs)
    }

    @Test
    fun singleCharTrailingPrefixKeepsFullShadowQueryForAbbrevCompletion() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "nihsom" to listOf(Row("你", 2)),
                "nihaom" to listOf(Row("你好吗", 6), Row("你好", 5)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "nihsom") engine.input(ch)
        assertEquals("nihsom", engine.composing!!.text)
        assertEquals(listOf("你好吗", "你好", "你"), engine.composing!!.candidates)
        assertEquals("你好吗", engine.commit())
        assertEquals(listOf("nihaom" to 0), bridge.selectedPairs)
    }

    @Test
    fun doubleDedupTwoEditMapsPrefixConsumptionToRawBuffer() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "niihaozhonggguo" to listOf(Row("你", 2)),
                "nihaozhongguo" to listOf(Row("你好中国", 13), Row("你好", 5)),
                "zhonggguo" to listOf(Row("中", 5)),
                "zhongguo" to listOf(Row("中国", 8)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            bridge = bridge,
        )

        for (ch in "niihaozhonggguo") engine.input(ch)
        assertEquals(listOf("你好中国", "你"), engine.composing!!.candidates)
        assertEquals("你好中国", engine.commit())
        assertNull(engine.composing)
        assertEquals(listOf("nihaozhongguo" to 0), bridge.selectedPairs)
    }
}
