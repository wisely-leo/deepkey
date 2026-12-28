package com.copydeep.deepkey

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.ime.chinese.RimeChineseEngine
import com.copydeep.deepkey.ime.chinese.RimeNative
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Loads the shipped prebuilt tree in a temporary directory and queries it
 * through librime. This is the end-to-end guard that the APK no longer needs
 * an on-device deploy and that all runtime files are packaged.
 */
@RunWith(AndroidJUnit4::class)
class PrebuiltEngineTest {

    private lateinit var context: Context
    private lateinit var root: File
    private var session = 0L

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        RimeNative.nativeStop()
        root = File(context.cacheDir, "prebuilt-engine-test").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        if (session != 0L) {
            RimeNative.nativeDestroySession(session)
            session = 0L
        }
        RimeNative.nativeStop()
        root.deleteRecursively()
    }

    @Test
    fun prebuiltTreeLoadsAndProducesCandidates() {
        assertTrue("librime native library did not load", RimeNative.available)
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }

        assertTrue(
            "prebuilt tree must not contain a user/build that shadows it",
            !File(user, "build").exists(),
        )
        assertTrue("shared/build must contain the compiled table", File(shared, "build/rime_ice.table.bin").isFile)

        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        session = RimeNative.nativeCreateSession()
        assertTrue("librime did not create a session", session != 0L)
        assertTrue(
            "rime_ice did not load from the prebuilt tree",
            RimeNative.nativeSelectSchema(session, "rime_ice"),
        )

        assertCandidates("nihao", "你好")
        assertCandidates("xiexie", "谢谢")
        assertNullCommentsMenu("nihao", "你好")

        // Mixed Chinese-English phrases from en_dicts/cn_en.txt remain intact,
        // while pruned melt_eng no longer emits pure-English completions.
        assertCandidates("adgainai", "AD钙奶")
        assertCandidates("macosban", "macOS版")
        assertCandidates("docklan", "Dock栏")
        assertCandidatesAbsent("hello", "hello", limit = 20)

        // Bidirectional zh/z, ch/c, sh/s fuzzy pinyin (via fuzz algebra rules).
        assertCandidates("zongguo", "中国")
        assertCandidates("cifan", "吃饭")
        assertCandidates("sijie", "世界")
        assertCandidates("zhiji", "自己")
        assertCandidates("chongming", "聪明")
        assertCandidates("shiji", "司机")
        assertCandidates("zi", "字", "只", limit = 20)
        assertCandidates("zhi", "知", "字", limit = 20)
        assertCandidates("ci", "次", "吃", limit = 20)
        assertCandidates("chi", "吃", "次", limit = 20)
        assertCandidates("si", "四", "是", limit = 20)
        assertCandidates("shi", "是", "四", limit = 20)

        // Bidirectional en/eng and in/ing fuzzy pinyin (exact spellings stay preferred).
        assertCandidates("penyou", "朋友")
        assertCandidates("chengong", "成功")
        assertCandidates("renzheng", "认真")
        assertCandidates("minzi", "名字")
        assertCandidates("mintian", "明天")
        assertCandidates("xingqing", "心情")
        assertCandidatesOrdered("ren", "人", "仍", limit = 20)
        assertCandidatesOrdered("zhen", "真", "正", limit = 20)
        assertCandidatesOrdered("zheng", "正", "真", limit = 20)
        assertCandidatesOrdered("jin", "进", "经", limit = 20)
        assertCandidatesOrdered("jing", "经", "进", limit = 20)
        assertCandidates("min", "民", "明", limit = 20)
        assertCandidatesOrdered("min", "民", "名", limit = 20)
        assertCandidatesOrdered("ming", "明", "民", limit = 20)

        // Other fuzzy pairs (l/n, an/ang) must remain disabled.
        assertCandidatesAbsent("lai", "奶", limit = 20)
        assertCandidatesAbsent("fan", "方", limit = 20)

        // Full-pinyin abbreviation edge cases guarded against syllabifier over-pruning.
        assertCandidates("shurfa", "输入法", limit = 20)
        assertCandidates("zg", "中国", limit = 20)

        // Unpaired UTF-16 surrogates must not crash or corrupt the JNI boundary.
        RimeNative.nativeSetInput(session, "ni\uD800hao\uDC00")
        RimeNative.nativeClear(session)
    }

    @Test
    fun t9SchemaProducesCandidatesSupportsPinyinLockingAndFuzzyPinyin() {
        assertTrue("librime native library did not load", RimeNative.available)
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }

        assertTrue("shared/build must contain t9.prism.bin", File(shared, "build/t9.prism.bin").isFile)
        assertTrue("shared/build must contain t9.schema.yaml", File(shared, "build/t9.schema.yaml").isFile)

        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        session = RimeNative.nativeCreateSession()
        assertTrue("librime did not create a session", session != 0L)
        assertTrue(
            "t9 did not load from the prebuilt tree",
            RimeNative.nativeSelectSchema(session, ChineseSchema.T9.schemaId),
        )
        RimeNative.nativeSetOption(session, "ascii_mode", false)

        // Direct native T9 queries: digits, locked pinyin, flicked letters, mixed same-key, fuzzy.
        assertCandidates("64426", "你好")
        assertCandidates("644", "你好", limit = 20)         // normal syllable + trailing abbrev (ni'h)
        assertCandidates("946644", "中国", limit = 20)      // normal syllable + trailing abbrev (zhong'g)
        assertCandidates("mi'426", "米糕", "蜜柑")
        assertCandidates("cabz", "擦杯子", "擦鼻子")
        // Same-key flick initial + tapped digits (via clean single-pass xform rules).
        assertCandidates("c2", "擦", limit = 20)
        assertCandidates("d3", "的", limit = 20)
        assertCandidates("f36", "分", limit = 20)
        assertCandidates("b264", "帮", limit = 20)
        assertCandidates("s48264", "双", limit = 20)
        assertCandidates("sh8264", "双", limit = 20)
        // Bidirectional zh/z, ch/c, sh/s fuzzy pinyin on T9.
        assertCandidates("9664486", "中国", limit = 20)   // zongguo -> 中国
        assertCandidates("24326", "吃饭", limit = 20)     // cifan -> 吃饭
        assertCandidates("74543", "世界", limit = 20)     // sijie -> 世界
        assertCandidates("94454", "自己", limit = 20)     // zhiji -> 自己
        assertCandidates("c4", "吃", "次", limit = 20)    // ci <-> chi
        assertCandidates("s4", "是", "四", limit = 20)    // si <-> shi
        assertCandidates("z4", "知", "字", limit = 20)    // zi <-> zhi
        // Bidirectional en/eng and in/ing fuzzy pinyin on T9.
        assertCandidates("736968", "朋友", limit = 20)    // penyou -> 朋友
        assertCandidates("24364664", "成功", limit = 20)  // chengong -> 成功
        assertCandidates("73694364", "认真", limit = 20)  // renzheng -> 认真
        assertCandidates("64694", "名字", limit = 20)     // minzi -> 名字
        assertCandidates("6468426", "明天", limit = 20)   // mintian -> 明天
        assertCandidates("94647464", "心情", limit = 20)  // xingqing -> 心情
        assertCandidates("m46", "民", "明", limit = 20)   // min <-> ming
        assertCandidates("m464", "明", "民", limit = 20)  // ming <-> min

        // End-to-end RimeChineseEngine in T9 mode + schema switching on the same session.
        val engine = RimeChineseEngine(session, ChineseSchema.T9)
        session = 0L // owned by engine now; tearDown closes via nativeStop
        try {
            var state = typeAll(engine, "64426")
            assertNotNull(state)
            assertTrue("64426 candidates should include 你好: ${state!!.candidates}", "你好" in state.candidates)
            assertEquals("ni hao", state.text)
            assertEquals(listOf("mi", "ni", "m", "n", "o"), state.pinyinOptions)
            assertEquals(-1, state.selectedPinyinIndex)

            // Cycle pinyin -> index 0 ("mi") -> mi'426 -> 米糕/蜜柑, display text "mi' ..."
            state = engine.cyclePinyin()
            assertNotNull(state)
            assertEquals("~mi", state!!.lockedPinyin)
            assertEquals(0, state.selectedPinyinIndex)
            assertTrue("mi'426 candidates should include 米糕: ${state.candidates}", "米糕" in state.candidates)
            assertTrue("display text should start with mi': ${state.text}", state.text.startsWith("mi' "))

            // Rotation restore preserves both the cycled highlight and Rime candidates losslessly.
            val restored = engine.restore(state.rawBuffer, state.lockedPinyin)
            assertNotNull(restored)
            assertEquals("~mi", restored!!.lockedPinyin)
            assertEquals(0, restored.selectedPinyinIndex)
            assertTrue("restored mi'426 should include 米糕: ${restored.candidates}", "米糕" in restored.candidates)
            state = restored

            // Prefix selection from locked "mi'426": pick "米", remaining "426" should produce "高"/"好".
            val miIndex = state.candidates.indexOf("米")
            assertTrue("mi'426 candidates should include single-char prefix 米: ${state.candidates}", miIndex >= 0)
            val prefixSel = engine.select(miIndex)
            assertNotNull(prefixSel)
            assertEquals("米", prefixSel!!.committed)
            assertNotNull("remaining 426 should keep composing", prefixSel.state)
            assertEquals("426", prefixSel.state!!.rawBuffer)
            assertNull(prefixSel.state!!.lockedPinyin)
            assertTrue(
                "remaining 426 should offer 高 or 好: ${prefixSel.state!!.candidates}",
                "高" in prefixSel.state!!.candidates || "好" in prefixSel.state!!.candidates,
            )

            // Flicked exact letters cabz -> 擦杯子 / 擦鼻子
            engine.reset()
            state = typeAll(engine, "cabz")
            assertNotNull(state)
            assertTrue("cabz should include 擦杯子: ${state!!.candidates}", "擦杯子" in state.candidates)

            // Long T9 sentence (>8 syllables) must keep readable pinyin preview
            // rather than falling back to raw digits (guards spelling_hints=100).
            engine.reset()
            val longT9 = "64426".repeat(5) // 10 syllables: ni hao x 5
            state = typeAll(engine, longT9)
            assertNotNull(state)
            assertFalse(
                "10-syllable T9 preview must stay readable pinyin, got: ${state!!.text}",
                state.text.any { it in '2'..'9' },
            )
            assertTrue("10-syllable T9 preview should contain spaces: ${state.text}", ' ' in state.text)

            // Switch schema back to QWERTY on the same session and verify full pinyin works.
            assertTrue(engine.setSchema(ChineseSchema.QWERTY))
            assertEquals(ChineseSchema.QWERTY, engine.schema)
            state = typeAll(engine, "nihao")
            assertNotNull(state)
            assertTrue("QWERTY nihao should include 你好: ${state!!.candidates}", "你好" in state.candidates)
            assertEquals("nihao", state.text)
            assertTrue(state.pinyinOptions.isEmpty())
        } finally {
            engine.close()
        }
    }

    @Test
    fun asyncQueryModeDeliversCandidatesAndCommitsWithBarrier() {
        assertTrue("librime native library did not load", RimeNative.available)
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }
        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        val rawSession = RimeNative.nativeCreateSession()
        assertTrue(rawSession != 0L)
        assertTrue(RimeNative.nativeSelectSchema(rawSession, ChineseSchema.T9.schemaId))
        RimeNative.nativeSetOption(rawSession, "ascii_mode", false)

        val worker = Executors.newSingleThreadExecutor { Thread(it, "rime-async-test") }
        val mainHandler = Handler(Looper.getMainLooper())
        val inst = InstrumentationRegistry.getInstrumentation()
        val latchRef = AtomicReference<CountDownLatch?>()
        val deliveredRef = AtomicReference<ComposingState?>()
        val engine = RimeChineseEngine(
            session = rawSession,
            initialSchema = ChineseSchema.T9,
            queryExecutor = worker,
            mainExecutor = mainHandler::post,
            onAsyncStateUpdated = { updated ->
                deliveredRef.set(updated)
                latchRef.get()?.countDown()
            },
        )
        try {
            val latch = CountDownLatch(1)
            latchRef.set(latch)
            inst.runOnMainSync {
                for (ch in "64426") engine.input(ch)
            }
            assertTrue("async T9 query timed out", latch.await(3, TimeUnit.SECONDS))
            val delivered = deliveredRef.get()
            assertNotNull(delivered)
            assertEquals("ni hao", delivered!!.text)
            assertTrue("expected 你好 in ${delivered.candidates}", "你好" in delivered.candidates)

            // Immediate commit barrier while a fresh async query is still queued.
            val committed = AtomicReference<String?>()
            inst.runOnMainSync {
                engine.reset()
                for (ch in "5468426") engine.input(ch)
                committed.set(engine.commit())
            }
            assertEquals("今天", committed.get())
            assertNull(engine.composing)

            // iOS 18 two-update delete-repeat: freeze candidates during repeat, refresh on release.
            val afterFirstDeleteLatch = CountDownLatch(1)
            latchRef.set(afterFirstDeleteLatch)
            inst.runOnMainSync {
                for (ch in "5468426") engine.input(ch)
            }
            assertTrue("initial query timed out", afterFirstDeleteLatch.await(3, TimeUnit.SECONDS))

            val press1Latch = CountDownLatch(1)
            latchRef.set(press1Latch)
            inst.runOnMainSync { engine.backspace(deferQuery = false) }
            assertTrue("first delete update timed out", press1Latch.await(3, TimeUnit.SECONDS))
            val frozenCandidates = deliveredRef.get()!!.candidates

            val releaseLatch = CountDownLatch(1)
            latchRef.set(releaseLatch)
            inst.runOnMainSync {
                // Repeat ticks delete down to "546" while keeping candidates frozen.
                repeat(3) {
                    val repeatState = engine.backspace(deferQuery = true)
                    assertNotNull(repeatState)
                    assertEquals(frozenCandidates, repeatState!!.candidates)
                }
                engine.flushDeferredQuery()
            }
            assertTrue("post-repeat flush timed out", releaseLatch.await(3, TimeUnit.SECONDS))
            val afterRelease = deliveredRef.get()
            assertNotNull(afterRelease)
            assertEquals("546", afterRelease!!.rawBuffer)
            assertTrue("expected 金 or 今 in ${afterRelease.candidates}", "金" in afterRelease.candidates || "今" in afterRelease.candidates)
        } finally {
            engine.markClosing()
            worker.submit { engine.close() }.get(2, TimeUnit.SECONDS)
            worker.shutdownNow()
        }
    }

    @Test
    fun t9LongAlternatingSequenceIncrementalLatency() {
        assertTrue("librime native library did not load", RimeNative.available)
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }
        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        val rawSession = RimeNative.nativeCreateSession()
        assertTrue(rawSession != 0L)
        assertTrue(RimeNative.nativeSelectSchema(rawSession, ChineseSchema.T9.schemaId))
        RimeNative.nativeSetOption(rawSession, "ascii_mode", false)

        val prismBytes = File(shared, "build/t9.prism.bin").length()
        val engine = RimeChineseEngine(rawSession, ChineseSchema.T9)
        try {
            val patterns = listOf(
                "23".repeat(32), // 64 alternating keys (vowel keys)
                "64".repeat(32),
                "74".repeat(32), // non-vowel trailing key (7/4 -> previously 8,568ms / 555ms spike)
                "94".repeat(32), // non-vowel trailing key (9/4)
                "58".repeat(32), // non-vowel trailing key (5/8)
            )
            for (seq in patterns) {
                engine.reset()
                var maxStepMs = 0L
                var step20Ms = 0L
                var step40Ms = 0L
                var step64Ms = 0L
                val totalStart = SystemClock.elapsedRealtime()
                val slowSteps = StringBuilder()
                for (i in seq.indices) {
                    val t0 = SystemClock.elapsedRealtime()
                    val state = engine.input(seq[i])
                    val dt = SystemClock.elapsedRealtime() - t0
                    assertNotNull("null composing at step ${i + 1} for ${seq.take(4)}", state)
                    if (dt > maxStepMs) maxStepMs = dt
                    if (dt >= 20L) slowSteps.append("${i + 1}:${dt}ms ")
                    when (i + 1) {
                        20 -> step20Ms = dt
                        40 -> step40Ms = dt
                        64 -> step64Ms = dt
                    }
                }
                val totalMs = SystemClock.elapsedRealtime() - totalStart
                Log.i(
                    "T9Bench",
                    "prism=${prismBytes}B seq=${seq.take(4)}x32 total=${totalMs}ms maxStep=${maxStepMs}ms s20=${step20Ms}ms s40=${step40Ms}ms s64=${step64Ms}ms slow=[$slowSteps]",
                )
                assertTrue(
                    "64-key T9 sequence ${seq.take(4)}x32 took ${totalMs}ms (maxStep=${maxStepMs}ms)",
                    totalMs < 1500L && maxStepMs < 150L,
                )
            }
        } finally {
            engine.close()
        }
    }

    private fun typeAll(engine: RimeChineseEngine, sequence: String) =
        sequence.fold(engine.composing) { _, ch -> engine.input(ch) }

    private fun assertCandidates(input: String, vararg expected: String, limit: Int = 12) {
        assertTrue(RimeNative.nativeSetInput(session, input))
        val spans = IntArray(limit + 1)
        val comments = arrayOfNulls<String>(limit)
        val menu = RimeNative.nativeMenu(session, limit, spans, comments)
        assertNotNull("no menu for $input", menu)
        val list = menu!!.toList()
        for (candidate in expected) {
            assertTrue(
                "candidates for $input did not contain $candidate: $list",
                candidate in list,
            )
        }
        RimeNative.nativeClear(session)
    }

    private fun assertCandidatesOrdered(input: String, first: String, second: String, limit: Int = 20) {
        assertTrue(RimeNative.nativeSetInput(session, input))
        val spans = IntArray(limit + 1)
        val menu = RimeNative.nativeMenu(session, limit, spans, null)
        assertNotNull("no menu for $input", menu)
        val list = menu!!.toList()
        val firstIndex = list.indexOf(first)
        val secondIndex = list.indexOf(second)
        assertTrue("candidates for $input did not contain $first: $list", firstIndex >= 0)
        assertTrue("candidates for $input did not contain $second: $list", secondIndex >= 0)
        assertTrue(
            "expected $first (idx=$firstIndex) before $second (idx=$secondIndex) for $input: $list",
            firstIndex < secondIndex,
        )
        RimeNative.nativeClear(session)
    }

    private fun assertCandidatesAbsent(input: String, vararg unexpected: String, limit: Int = 12) {
        assertTrue(RimeNative.nativeSetInput(session, input))
        val spans = IntArray(limit + 1)
        val menu = RimeNative.nativeMenu(session, limit, spans, null)
        assertNotNull("no menu for $input", menu)
        val list = menu!!.toList()
        for (candidate in unexpected) {
            assertFalse(
                "candidates for $input unexpectedly contained $candidate: $list",
                candidate in list,
            )
        }
        RimeNative.nativeClear(session)
    }

    private fun assertNullCommentsMenu(input: String, expected: String) {
        assertTrue(RimeNative.nativeSetInput(session, input))
        val limit = 12
        val spans = IntArray(limit + 1)
        val menu = RimeNative.nativeMenu(session, limit, spans, null)
        assertNotNull("no menu (null comments) for $input", menu)
        assertTrue(
            "candidates (null comments) for $input did not contain $expected: ${menu?.toList()}",
            menu!!.contains(expected),
        )
        RimeNative.nativeClear(session)
    }

    @Test
    fun exactAndFuzzySchemasStayCleanWithoutUpstreamTranspositionOrShorthandLeaks() {
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }

        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        session = RimeNative.nativeCreateSession()
        assertTrue(session != 0L)

        // 1. QWERTY fuzzy (`rime_ice`): fuzzy pinyin (`zongguo`, `len`) is ON,
        //    while pruned upstream transposition/shorthand rules (`zih`, `wusogn`, `png`->平) are OFF.
        assertTrue(RimeNative.nativeSelectSchema(session, ChineseSchema.QWERTY.schemaId))
        assertCandidates("nihao", "你好")
        assertCandidates("zongguo", "中国")
        assertCandidates("len", "冷", limit = 20)
        assertCandidatesAbsent("zih", "知", limit = 20)
        assertCandidatesAbsent("wusogn", "雾凇", limit = 20)
        assertCandidatesAbsent("png", "平", limit = 20)

        // 2. QWERTY exact (`rime_ice_exact`): canonical pinyin + u<->v stay ON,
        //    while fuzzy pinyin (`zongguo`, `penyou`, `mintian`, `len`) and upstream rules are OFF.
        assertTrue(RimeNative.nativeSelectSchema(session, ChineseSchema.QWERTY.exactSchemaId))
        assertCandidates("nihao", "你好")
        assertCandidates("zhongguo", "中国")
        assertCandidates("qvzi", "曲子", limit = 20)
        assertCandidatesAbsent("zongguo", "中国", limit = 20)
        assertCandidatesAbsent("penyou", "朋友", limit = 20)
        assertCandidatesAbsent("mintian", "明天", limit = 20)
        assertCandidatesAbsent("len", "冷", limit = 20)
        assertCandidatesAbsent("zih", "知", limit = 20)

        // T9 exact schema: exact T9 matches stay, while fuzzy T9 combinations do not.
        assertTrue(RimeNative.nativeSelectSchema(session, ChineseSchema.T9.exactSchemaId))
        assertCandidates("64426", "你好")
        assertCandidates("94664486", "中国")
        assertCandidatesAbsent("9664486", "中国", limit = 20) // zongguo on T9

        // Switching fuzzy & correction toggles via RimeChineseEngine keeps them fully orthogonal.
        val engine = RimeChineseEngine(
            session = session,
            initialSchema = ChineseSchema.QWERTY,
            initialFuzzyPinyin = false,
            initialPinyinCorrection = true,
        )
        assertTrue(engine.setSchema(ChineseSchema.QWERTY))
        assertTrue(engine.setFuzzyPinyinEnabled(true))
        assertCandidates("zongguo", "中国")

        // Real rime-ice QWERTY correction regressions:
        // 1. Multi-char unfinished tail (`wusonhzhon`) queries clean prefix `wusong` -> `雾凇` at Slot 0.
        engine.reset()
        val wusonhzhon = typeAll(engine, "wusonhzhon")
        assertNotNull(wusonhzhon)
        assertTrue(
            "wusonhzhon top candidates should promote 雾凇/武松: ${wusonhzhon!!.candidates.take(5)}",
            wusonhzhon.candidates.take(3).any { it == "雾凇" || it == "武松" },
        )
        // 2. 4-char mixed abbreviation (`msde` = 陌生的/没事的) must stay a 3-char phrase, not `made` (妈的).
        engine.reset()
        val msde = typeAll(engine, "msde")
        assertNotNull(msde)
        val msdeTop = msde!!.candidates.firstOrNull()
        assertTrue(
            "msde Slot 0 should stay a 3-char m-s-de phrase, got: ${msde.candidates.take(5)}",
            msdeTop != null && msdeTop.length == 3 && msdeTop.endsWith("的"),
        )
        assertTrue("msde must not promote 妈的 to Slot 0", msdeTop != "妈的")

        // 3. Disabling Pinyin Correction turns off Kotlin fallback (`nihso`),
        //    while preserving fuzzy pinyin (`zongguo`) without switching native schema.
        engine.reset()
        assertTrue(engine.setPinyinCorrectionEnabled(false))
        assertCandidates("zongguo", "中国")
        val nihsoNoCorr = typeAll(engine, "nihso")
        assertNotNull(nihsoNoCorr)
        assertFalse(
            "nihso must not promote 你好 when pinyinCorrection=false: ${nihsoNoCorr!!.candidates.take(5)}",
            nihsoNoCorr.candidates.take(3).contains("你好"),
        )

        engine.reset()
        assertTrue(engine.setPinyinCorrectionEnabled(true))
        assertTrue(engine.setFuzzyPinyinEnabled(false))
        assertCandidatesAbsent("zongguo", "中国", limit = 20)
        assertEquals("你好", typeAll(engine, "nihso")?.candidates?.firstOrNull())
        // Engine shares our test session; clear session ref after tearDown destroys it.
        engine.markClosedLocally()
    }

    @Test
    fun mixedEnglishTieredCandidatesAndToggleWorkWithRealRime() {
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }

        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        session = RimeNative.nativeCreateSession()
        assertTrue(session != 0L)
        assertTrue(RimeNative.nativeSelectSchema(session, ChineseSchema.QWERTY.schemaId))
        RimeNative.nativeSetOption(session, "ascii_mode", false)

        val fallbackLexicon = AssetLexicon.load(context)
        val engine = RimeChineseEngine(
            session = session,
            initialSchema = ChineseSchema.QWERTY,
            initialFuzzyPinyin = true,
            initialPinyinCorrection = true,
            initialMixedEnglish = true,
            initialFallbackEnglishLexicon = fallbackLexicon,
        )
        try {
            // 1. TOP tier (Layer 1 curated dead strings, 3+ syllable words, Layer 2 high-freq
            //    English words, and apostrophe-stripped contractions): Slot 0.
            for ((input, expected) in listOf(
                "the" to "the",
                "in" to "in",
                "is" to "is",
                "wifi" to "WiFi",
                "ios" to "iOS",
                "apple" to "Apple",
                "github" to "GitHub",
                "python" to "Python",
                "json" to "JSON",
                "typec" to "Type-C",
                "antigravity" to "Antigravity",
                "facebook" to "Facebook",
                "youtube" to "YouTube",
                "openai" to "OpenAI",
                "email" to "email",
                "linux" to "Linux",
                "nintendo" to "Nintendo",
                "done" to "done",
                "quit" to "quit",
                "power" to "power",
                "shell" to "shell",
                "have" to "have",
                "could" to "could",
                "children" to "children",
                "family" to "family",
                "because" to "because",
                "hiding" to "hiding",
                "english" to "English",
                "camera" to "camera",
                "money" to "money",
                "water" to "water",
                "london" to "London",
                "continue" to "continue",
                "gravity" to "gravity",
                "weather" to "weather",
                "monday" to "Monday",
                "friday" to "Friday",
                "dont" to "don't",
                "didnt" to "didn't",
                "im" to "I'm",
            )) {
                engine.reset()
                val st = typeAll(engine, input)
                assertNotNull("null composing for $input", st)
                assertEquals(
                    "expected $expected at Slot 0 for '$input', got ${st!!.candidates.take(5)}",
                    expected,
                    st.candidates.firstOrNull(),
                )
                assertEquals(input, engine.literalText())
            }

            // 1b. Layer 2 yields Slot 0 to ultra-high-frequency Chinese 1-edit typos ("wide" -> "我的").
            engine.reset()
            val wideState = typeAll(engine, "wide")
            assertNotNull(wideState)
            assertEquals("我的", wideState!!.candidates.firstOrNull())
            assertEquals("wide", wideState.candidates.getOrNull(1))

            // 1c. Strict non-pinyin dead-string prefix completions (`iph`, `gith`, `wech`, `deepse`, `weathe`)
            //     take Slot 0, while real 1-edit Chinese typo `disn` keeps Chinese correction ahead of `Disney`.
            for ((prefix, expected) in listOf(
                "iph" to "iPhone",
                "gith" to "GitHub",
                "wech" to "WeChat",
                "deepse" to "DeepSeek",
                "weathe" to "weather",
            )) {
                engine.reset()
                val st = typeAll(engine, prefix)
                assertNotNull("null composing for prefix '$prefix'", st)
                assertEquals(
                    "expected prefix completion '$expected' at Slot 0 for '$prefix', got ${st!!.candidates.take(5)}",
                    expected,
                    st.candidates.firstOrNull(),
                )
            }
            engine.reset()
            val disnState = typeAll(engine, "disn")
            assertNotNull(disnState)
            assertFalse(
                "disn must stay Chinese typo correction (dian), not Disney: ${disnState!!.candidates.take(5)}",
                "Disney" in disnState.candidates.take(3),
            )

            // 2. SECOND tier (1-2 syllable canonical pinyin/prefixes & short <= 3 char abbrevs):
            //    Chinese stays at Slot 0, English sits cleanly at Slot 1.
            for ((input, expected) in listOf(
                "ok" to "OK",
                "bug" to "bug",
                "app" to "App",
                "pdf" to "PDF",
                "ai" to "AI",
                "demo" to "demo",
                "go" to "go",
                "make" to "make",
                "women" to "women",
            )) {
                engine.reset()
                val st = typeAll(engine, input)
                assertNotNull("null composing for $input", st)
                assertTrue(
                    "expected >= 2 candidates for '$input', got ${st!!.candidates}",
                    st.candidates.size >= 2,
                )
                assertFalse(
                    "Slot 0 for '$input' must stay Chinese (not English), got ${st.candidates.take(5)}",
                    st.candidates[0].equals(input, ignoreCase = true) || st.candidates[0] == expected,
                )
                assertEquals(
                    "expected $expected at Slot 1 for '$input', got ${st.candidates.take(5)}",
                    expected,
                    st.candidates[1],
                )
            }

            // 3. Mixed Chinese+English phrase protection & confirmed prefix reuse:
            //    type "lianjiewifi" -> clean Chinese prefix "连接" promoted to Slot 0,
            //    picking it leaves "wifi" -> Slot 0 "WiFi".
            engine.reset()
            val mixedPhrase = typeAll(engine, "lianjiewifi")
            assertNotNull(mixedPhrase)
            assertEquals(
                "expected clean Chinese prefix '连接' promoted to Slot 0: ${mixedPhrase!!.candidates.take(5)}",
                "连接",
                mixedPhrase.candidates.firstOrNull(),
            )
            val afterPrefix = engine.select(0)
            assertNotNull(afterPrefix)
            assertEquals("连接", afterPrefix!!.committed)
            assertEquals("wifi", afterPrefix.state!!.text)
            assertEquals("WiFi", afterPrefix.state!!.candidates.firstOrNull())
            assertEquals("WiFi", engine.commit())
            assertNull(engine.composing)

            engine.reset()
            val wodeIphone = typeAll(engine, "wodeiphone")
            assertNotNull(wodeIphone)
            assertEquals("我的", wodeIphone!!.candidates.firstOrNull())
            assertEquals("我的iPhone", engine.commit())
            assertNull(engine.composing)

            // 3b. Real Chinese words whose tail overlaps Layer 1 acronyms (`henda`, `geini`, `huide`,
            //     `haimei`, `shangpu`, `woaini`) and strong 1-edit typos (`shidau`, `xiandau`, `muwin`, `fuwin`)
            //     stay protected from MixedPhraseSplit.
            for ((input, expected) in listOf(
                "henda" to "很大",
                "geini" to "给你",
                "huide" to "会的",
                "haimei" to "还没",
                "shangpu" to "商铺",
                "woaini" to "我爱你",
                "shidau" to "时代",
                "xiandau" to "现代",
                "muwin" to "母亲",
                "fuwin" to "父亲",
            )) {
                engine.reset()
                val st = typeAll(engine, input)
                assertNotNull("null composing for '$input'", st)
                assertEquals(
                    "expected '$expected' at Slot 0 for '$input', got ${st!!.candidates.take(5)}",
                    expected,
                    st.candidates.firstOrNull(),
                )
            }

            // 3c. Confirmed-prefix reuse followed by boundary-swallowing mixed phrase (`jintianwodeiphone`).
            engine.reset()
            val longMixed = typeAll(engine, "jintianwodeiphone")
            assertNotNull(longMixed)
            val jintianIdx = longMixed!!.candidates.indexOf("今天")
            assertTrue("expected '今天' in candidates for jintianwodeiphone: ${longMixed.candidates.take(10)}", jintianIdx >= 0)
            val afterJintian = engine.select(jintianIdx)
            assertNotNull(afterJintian)
            assertEquals("今天", afterJintian!!.committed)
            assertEquals("wodeiphone", afterJintian.state!!.text)
            assertEquals("我的", afterJintian.state!!.candidates.firstOrNull())
            assertEquals("我的iPhone", engine.commit())
            assertNull(engine.composing)

            // 4. Disabling mixed English hides English candidates immediately (including custom_phrase "go").
            assertTrue(engine.setMixedEnglishEnabled(false))
            val wifiOff = typeAll(engine, "wifi")
            assertNotNull(wifiOff)
            assertFalse("WiFi must be absent when disabled: ${wifiOff!!.candidates}", "WiFi" in wifiOff.candidates)
            engine.reset()
            val okOff = typeAll(engine, "ok")
            assertNotNull(okOff)
            assertFalse("OK must be absent when disabled: ${okOff!!.candidates}", "OK" in okOff.candidates)
            engine.reset()
            val goOff = typeAll(engine, "go")
            assertNotNull(goOff)
            assertFalse("go must not leak from custom_phrase when disabled: ${goOff!!.candidates}", "go" in goOff.candidates)

            // 5. Re-enabling mixed English restores behavior, while T9 remains unaffected.
            assertTrue(engine.setMixedEnglishEnabled(true))
            engine.reset()
            assertEquals("WiFi", typeAll(engine, "wifi")!!.candidates.firstOrNull())
            assertTrue(engine.setSchema(ChineseSchema.T9))
            val t9Ok = typeAll(engine, "65")
            assertNotNull(t9Ok)
            assertFalse("T9 must never inject OK", "OK" in t9Ok!!.candidates)
        } finally {
            engine.markClosedLocally()
        }
    }

    @Test
    fun t9TrailingDelimiterSelectLearnsCleanlyAndNativeMenuClearsTrailingComments() {
        assertTrue("librime native library did not load", RimeNative.available)
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }

        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        session = RimeNative.nativeCreateSession()
        assertTrue("librime did not create a session", session != 0L)
        assertTrue(RimeNative.nativeSelectSchema(session, ChineseSchema.T9.schemaId))
        RimeNative.nativeSetOption(session, "ascii_mode", false)

        // 1. nativeMenu populates at most kMaxMenuComments (2) comments and clears trailing slots.
        assertTrue(RimeNative.nativeSetInput(session, "64"))
        val spans = IntArray(5)
        val comments = arrayOf<String?>("stale0", "stale1", "stale2", "stale3")
        val menu = RimeNative.nativeMenu(session, 4, spans, comments)
        assertNotNull(menu)
        assertTrue("expected >= 3 candidates for T9 '64'", menu!!.size >= 3)
        assertNotNull("slot 0 comment should be populated", comments[0])
        assertNotNull("slot 1 comment should be populated", comments[1])
        assertNull("slot 2 beyond kMaxMenuComments must be cleared", comments[2])
        assertNull("slot 3 beyond kMaxMenuComments must be cleared", comments[3])

        // Reusing a dirty comments buffer on an empty composition must clear every slot.
        RimeNative.nativeClear(session)
        comments[0] = "dirty0"
        comments[1] = "dirty1"
        val emptyMenu = RimeNative.nativeMenu(session, 4, spans, comments)
        assertNotNull(emptyMenu)
        assertEquals(0, emptyMenu!!.size)
        assertNull("slot 0 must be cleared on empty menu", comments[0])
        assertNull("slot 1 must be cleared on empty menu", comments[1])

        // 2. Selecting a candidate on T9 input with trailing delimiter ("64'") must trim
        //    the delimiter, commit clean text (no stray "'"), and record userdb learning.
        assertTrue(RimeNative.nativeSetInput(session, "64'"))
        val trailingMenu = RimeNative.nativeMenu(session, 8, IntArray(9), null)
        assertNotNull(trailingMenu)
        assertTrue("expected >= 3 candidates for T9 \"64'\"", trailingMenu!!.size >= 3)
        val pickIndex = 2
        val chosen = trailingMenu[pickIndex]
        val committed = RimeNative.nativeSelect(session, pickIndex)
        assertEquals("trailing delimiter must not leak into commit_text", chosen, committed)
        assertFalse("committed text must not contain stray apostrophe", committed!!.contains('\''))

        // Re-querying "64" should reflect userdb learning by promoting the chosen candidate.
        assertTrue(RimeNative.nativeSetInput(session, "64"))
        val afterLearn = RimeNative.nativeMenu(session, 8, IntArray(9), null)
        assertNotNull(afterLearn)
        val learnedIndex = afterLearn!!.indexOf(chosen)
        assertTrue(
            "expected '$chosen' to be promoted after trailing-delimiter select (before=$pickIndex, after=$learnedIndex, menu=${afterLearn.toList()})",
            learnedIndex in 0 until pickIndex,
        )
        RimeNative.nativeClear(session)
    }
}
