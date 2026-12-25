package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.ime.InputSession
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import com.copydeep.deepkey.ime.prediction.ChineseLearningTracker
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.WordEntry
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixedEnglishCandidateTest {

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
    fun catalogKeysAndDisplaysSatisfyHygieneAndAvoidSingleSyllableNoise() {
        val entries = MixedEnglishCatalog.ENTRIES
        assertTrue("catalog should contain >= 1,100 curated entries", entries.size >= 1100)
        // Verify recent concepts & compound roots are covered in Layer 1.
        assertEquals("Antigravity", MixedEnglishCatalog.lookup("antigravity"))
        assertEquals("power", MixedEnglishCatalog.lookup("power"))
        assertEquals("shell", MixedEnglishCatalog.lookup("shell"))
        assertEquals("DeepKey", MixedEnglishCatalog.lookup("deepkey"))
        assertEquals("Ollama", MixedEnglishCatalog.lookup("ollama"))
        assertEquals("Obsidian", MixedEnglishCatalog.lookup("obsidian"))
        assertEquals("Kubernetes", MixedEnglishCatalog.lookup("kubernetes"))
        assertEquals("Next.js", MixedEnglishCatalog.lookup("nextjs"))
        assertEquals("the", MixedEnglishCatalog.lookup("the"))
        assertEquals("in", MixedEnglishCatalog.lookup("in"))
        assertEquals("is", MixedEnglishCatalog.lookup("is"))
        assertEquals("who", MixedEnglishCatalog.lookup("who"))
        assertEquals("go", MixedEnglishCatalog.lookup("go"))
        assertEquals("rest", MixedEnglishCatalog.lookup("rest"))
        assertEquals("canvas", MixedEnglishCatalog.lookup("canvas"))
        assertEquals("BTW", MixedEnglishCatalog.lookup("btw"))
        assertEquals("One UI", MixedEnglishCatalog.lookup("oneui"))
        val syllables = T9SyllableTable.SYLLABLES.toHashSet()
        for ((key, display) in entries) {
            assertTrue(
                "invalid key length for '$key'",
                key.length in MixedEnglishCatalog.MIN_KEY_LENGTH..MixedEnglishCatalog.MAX_KEY_LENGTH,
            )
            assertTrue("key '$key' must be lowercase ASCII a-z", key.all { it in 'a'..'z' })
            assertTrue("display for '$key' must be non-blank and trimmed", display.isNotBlank() && display == display.trim())
            assertTrue("display '$display' for '$key' must be pure ASCII", display.all { it.code in 0x20..0x7E })
            if (key in syllables) {
                assertEquals(
                    "only 'ai' may collide with a single Mandarin syllable, found '$key' -> '$display'",
                    "ai",
                    key,
                )
            }
        }
        assertNull(MixedEnglishCatalog.lookup("a"))
        assertNull(MixedEnglishCatalog.lookup("nihao"))
    }

    @Test
    fun tieredPlacementProtectsValidPinyinPrefixesAndShortAbbrevs() {
        val expectedSecond = listOf(
            // Single syllable & 2-syllable canonical full pinyin
            "ai" to "AI",
            "api" to "API",
            "demo" to "demo",
            "data" to "data",
            "menu" to "menu",
            "mini" to "Mini",
            "name" to "name",
            "time" to "time",
            "like" to "like",
            "hugo" to "Hugo",
            // 1–2 syllable canonical in-progress trailing prefixes
            "ok" to "OK",
            "no" to "no",
            "yes" to "yes",
            "bug" to "bug",
            "key" to "key",
            "mac" to "Mac",
            "max" to "Max",
            "zip" to "ZIP",
            "sim" to "SIM",
            "go" to "go",
            "push" to "push",
            "send" to "send",
            "link" to "link",
            // Short (<= 3 char) pure initial abbreviations
            "js" to "JS",
            "ts" to "TS",
            "pm" to "PM",
            "cp" to "CP",
            "qq" to "QQ",
            "app" to "App",
            "pdf" to "PDF",
            "ppt" to "PPT",
            "kfc" to "KFC",
            "bgm" to "BGM",
            "sql" to "SQL",
            "ssh" to "SSH",
            "llm" to "LLM",
            "hdr" to "HDR",
            "dns" to "DNS",
            "xml" to "XML",
            "rmb" to "RMB",
            "byd" to "BYD",
            "wsl" to "WSL",
            "zsh" to "Zsh",
            "who" to "who",
        )
        for ((query, expectedDisplay) in expectedSecond) {
            val match = MixedEnglishCatalog.resolve(query, fuzzyPinyin = true)
            assertNotNull("expected catalog match for '$query'", match)
            assertEquals("canonical display mismatch for '$query'", expectedDisplay, match!!.display)
            assertEquals(
                "'$query' must stay at SECOND slot to protect Chinese Space commit",
                MixedEnglishCatalog.Placement.SECOND,
                match.placement,
            )
        }
    }

    @Test
    fun tieredPlacementPromotesUnambiguousDeadStringsAndLongNonPinyinWordsToTop() {
        val expectedTop = listOf(
            "the" to "the",
            "in" to "in",
            "is" to "is",
            "if" to "if",
            "his" to "his",
            "him" to "him",
            "two" to "two",
            "its" to "its",
            "use" to "use",
            "win" to "win",
            "wifi" to "WiFi",
            "ios" to "iOS",
            "ipad" to "iPad",
            "iphone" to "iPhone",
            "macos" to "macOS",
            "apple" to "Apple",
            "android" to "Android",
            "windows" to "Windows",
            "github" to "GitHub",
            "wechat" to "WeChat",
            "deepseek" to "DeepSeek",
            "chatgpt" to "ChatGPT",
            "claude" to "Claude",
            "kimi" to "Kimi",
            "git" to "git",
            "usb" to "USB",
            "cpu" to "CPU",
            "gpu" to "GPU",
            "vpn" to "VPN",
            "vip" to "VIP",
            "mvp" to "MVP",
            "ui" to "UI",
            "ux" to "UX",
            "vs" to "VS",
            "id" to "ID",
            "ip" to "IP",
            "tv" to "TV",
            "hi" to "hi",
            "bye" to "bye",
            "file" to "file",
            "boss" to "boss",
            "pull" to "pull",
            "dev" to "dev",
            "fix" to "fix",
            "vue" to "Vue",
            "python" to "Python",
            "coffee" to "coffee",
            "photo" to "photo",
            "html" to "HTML",
            "http" to "HTTP",
            "https" to "HTTPS",
            "json" to "JSON",
            "good" to "good",
            "cool" to "cool",
            "sorry" to "sorry",
            "todo" to "TODO",
            "copy" to "copy",
            "stop" to "stop",
            "zoom" to "Zoom",
            "typec" to "Type-C",
            "mbti" to "MBTI",
            "ootd" to "OOTD",
            "webp" to "WebP",
            "docx" to "DOCX",
            "rest" to "rest",
            "oneui" to "One UI",
            "goto" to "goto",
            "dota" to "Dota",
            "soho" to "SOHO",
            "kubernetes" to "Kubernetes",
            // 3+ syllable accidental decompositions & algebra/shorthand/fuzzy coincidences -> TOP
            "facebook" to "Facebook",
            "youtube" to "YouTube",
            "amazon" to "Amazon",
            "openai" to "OpenAI",
            "gemini" to "Gemini",
            "email" to "email",
            "linux" to "Linux",
            "book" to "book",
            "deep" to "deep",
            "canvas" to "canvas",
            "nintendo" to "Nintendo",
            "done" to "done",
            "none" to "none",
            "quit" to "quit",
            "goal" to "goal",
            "conda" to "Conda",
            "honda" to "Honda",
        )
        for ((query, expectedDisplay) in expectedTop) {
            val match = MixedEnglishCatalog.resolve(query, fuzzyPinyin = true)
            assertNotNull("expected catalog match for '$query'", match)
            assertEquals("canonical display mismatch for '$query'", expectedDisplay, match!!.display)
            assertEquals(
                "'$query' should promote to TOP slot",
                MixedEnglishCatalog.Placement.TOP,
                match.placement,
            )
        }
    }

    @Test
    fun topTierEnglishSuppressesSpuriousCorrectionAndSkipsRimeLearning() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "apple" to listOf(Row("啊", 1)),
                "apole" to listOf(Row("阿婆了", 5)),
                "wifi" to listOf(Row("我", 1)),
                "qi" to listOf(Row("起", 2)),
                "nihso" to listOf(Row("你和是哦", 5), Row("你", 2)),
                "nihao" to listOf(Row("你好", 5)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            initialMixedEnglish = true,
            bridge = bridge,
        )

        for (ch in "apple") engine.input(ch)
        assertEquals("apple", engine.composing!!.text)
        assertEquals("apple", engine.literalText())
        assertEquals(listOf("Apple", "啊"), engine.composing!!.candidates)
        assertFalse("shadow correction 'apole' must be suppressed", "apole" in bridge.setInputCalls)

        // Space commits Slot 0 "Apple" without writing into Rime userdb.
        assertEquals("Apple", engine.commit())
        assertNull(engine.composing)
        assertTrue("mixed English must not call bridge.select()", bridge.selectedPairs.isEmpty())

        // Same for "wifi": no spurious "qi" shadow correction.
        for (ch in "wifi") engine.input(ch)
        assertEquals(listOf("WiFi", "我"), engine.composing!!.candidates)
        assertFalse("shadow correction 'qi' must be suppressed", "qi" in bridge.setInputCalls)
        assertEquals("WiFi", engine.select(0)!!.committed)
        assertTrue(bridge.selectedPairs.isEmpty())

        // Real Chinese 1-edit typo remains 100% intact.
        for (ch in "nihso") engine.input(ch)
        assertEquals(listOf("你好", "你和是哦", "你"), engine.composing!!.candidates)
    }

    @Test
    fun secondTierEnglishKeepsChineseAtSlot0AndDeduplicatesStrayCustomPhrase() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "ok" to listOf(Row("哦看", 2), Row("哦", 1)),
                "bug" to listOf(Row("不过", 3), Row("不", 2)),
                "app" to listOf(Row("阿婆", 3), Row("啊", 1)),
                "go" to listOf(Row("go", 2), Row("过", 2), Row("个", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialMixedEnglish = true,
            bridge = bridge,
        )

        // "ok" -> Slot 0 stays Chinese, Slot 1 gets "OK".
        for (ch in "ok") engine.input(ch)
        assertEquals(listOf("哦看", "OK", "哦"), engine.composing!!.candidates)
        // Picking Slot 1 commits "OK" with zero Rime userdb writes.
        val okSel = engine.select(1)
        assertEquals("OK", okSel!!.committed)
        assertNull(okSel.state)
        assertTrue(bridge.selectedPairs.isEmpty())

        // "bug" -> Space commits Slot 0 Chinese ("不过") and learns normally in Rime.
        for (ch in "bug") engine.input(ch)
        assertEquals(listOf("不过", "bug", "不"), engine.composing!!.candidates)
        assertEquals("不过", engine.commit())
        assertEquals(listOf("bug" to 0), bridge.selectedPairs)

        // "go" -> drops stray custom_phrase "go" duplicate so Chinese "过" stays Slot 0 and "go" is Slot 1.
        for (ch in "go") engine.input(ch)
        assertEquals(listOf("过", "go", "个"), engine.composing!!.candidates)

        // When mixed English is disabled, upstream custom_phrase "go" must NOT leak to Slot 0.
        assertTrue(engine.setMixedEnglishEnabled(false))
        for (ch in "go") engine.input(ch)
        assertEquals(listOf("过", "个"), engine.composing!!.candidates)
    }

    @Test
    fun confirmedPrefixReuseOffersMixedEnglishForRemainingTailWithoutMutatingSession() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "wodeiphone" to listOf(Row("我的", 4)),
                "iphone" to listOf(Row("爱", 1)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialMixedEnglish = true,
            bridge = bridge,
        )

        for (ch in "wodeiphone") engine.input(ch)
        bridge.setInputCalls.clear()

        // Pick prefix "我的" (RimeRaw); Rime session now holds confirmed prefix with remaining "iphone".
        val prefixSel = engine.select(0)
        assertNotNull(prefixSel)
        assertEquals("我的", prefixSel!!.committed)
        assertEquals("iphone", prefixSel.state!!.text)
        assertEquals(listOf("iPhone", "爱"), prefixSel.state!!.candidates)
        assertFalse(
            "reuseSession path must not call setInput('iphone') when injecting mixed English: ${bridge.setInputCalls}",
            "iphone" in bridge.setInputCalls,
        )

        // Picking "iPhone" finishes composing without writing mixed English into Rime userdb.
        val tailSel = engine.select(0)
        assertEquals("iPhone", tailSel!!.committed)
        assertNull(tailSel.state)
        assertEquals(listOf("wodeiphone" to 0), bridge.selectedPairs)
    }

    @Test
    fun togglingMixedEnglishAffectsQwertyImmediatelyAndBypassesT9() {
        val bridge = RecordingBridge(
            mutableMapOf(
                "wifi" to listOf(Row("我", 1)),
                "apple" to listOf(Row("啊", 1)),
                "apole" to listOf(Row("阿婆了", 5)),
                "64" to listOf(Row("你", 2)),
                "ok" to listOf(Row("哦看", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            initialMixedEnglish = true,
            bridge = bridge,
        )

        for (ch in "wifi") engine.input(ch)
        assertEquals(listOf("WiFi", "我"), engine.composing!!.candidates)

        // Disabling mixed English resets active QWERTY composing without switching Rime schema.
        assertTrue(engine.setMixedEnglishEnabled(false))
        assertNull(engine.composing)
        assertTrue("toggling mixed English must not switch Rime schema", bridge.selectedSchemas.isEmpty())

        for (ch in "wifi") engine.input(ch)
        assertEquals(listOf("我"), engine.composing!!.candidates)

        // With mixed English disabled, 1-edit correction resumes normally for "apple".
        engine.reset()
        for (ch in "apple") engine.input(ch)
        assertEquals(listOf("阿婆了", "啊"), engine.composing!!.candidates)

        // Re-enabling mixed English restores "Apple" at Slot 0.
        assertTrue(engine.setMixedEnglishEnabled(true))
        assertNull(engine.composing)
        for (ch in "apple") engine.input(ch)
        assertEquals(listOf("Apple", "啊"), engine.composing!!.candidates)

        // T9 bypasses mixed English completely, and toggling mixed English is a no-op in T9.
        assertTrue(engine.setSchema(ChineseSchema.T9))
        for (ch in "ok") engine.input(ch)
        assertNotNull(engine.composing)
        assertFalse("T9 must never inject OK", "OK" in engine.composing!!.candidates)
        assertTrue(engine.setMixedEnglishEnabled(false))
        assertTrue(engine.setMixedEnglishEnabled(true))
        assertEquals("ok", engine.composing!!.rawBuffer)
    }

    @Test
    fun asyncModeDeliversMixedEnglishAndRespectsSyncCommitBarrier() {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        val bridge = RecordingBridge(
            mutableMapOf(
                "w" to listOf(Row("我", 1)),
                "wi" to listOf(Row("我", 1)),
                "wif" to listOf(Row("我", 1)),
                "wifi" to listOf(Row("我", 1)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialMixedEnglish = true,
            queryExecutor = worker,
            mainExecutor = main,
            bridge = bridge,
        )

        for (ch in "wifi") engine.input(ch)
        worker.drainAll()
        main.drainAll()
        assertEquals(listOf("WiFi", "我"), engine.composing!!.candidates)

        // Sync commit barrier when an async query is still queued.
        engine.reset()
        for (ch in "wifi") engine.input(ch)
        assertEquals("WiFi", engine.commit())
        assertNull(engine.composing)
        assertTrue(bridge.selectedPairs.isEmpty())
    }

    @Test
    fun mixedEnglishCommitsNeverPolluteChinesePredictionHistory() {
        val dir = Files.createTempDirectory("mixed-en-history-test").toFile()
        try {
            val history = FileChineseUserHistory.load(File(dir, "zh.tsv"))
            val tracker = ChineseLearningTracker(history) { null }

            tracker.onChineseCommitted("我的", "", fromPrediction = false, learningAllowed = true)
            tracker.onChineseCommitted("WiFi", "我的", fromPrediction = false, learningAllowed = true)
            tracker.onChineseCommitted("OK", "", fromPrediction = false, learningAllowed = true)
            tracker.onChineseCommitted("Type-C", "我的", fromPrediction = false, learningAllowed = true)
            tracker.onChineseCommitted("很好", "我的WiFi", fromPrediction = false, learningAllowed = true)

            val snap = history.snapshot()
            assertEquals(listOf("我的" to 1), snap.starters)
            assertTrue("English words must not form Chinese bigrams: ${snap.bigrams}", snap.bigrams.isEmpty())
            history.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun layer2FallbackLexiconRespectsLengthFrequencyPinyinAndCorrectionGuardrails() {
        val lexicon = AssetLexicon.fromEntries(
            listOf(
                WordEntry("gravity", 1730L, "gravity"),
                WordEntry("browser", 1200L, "browser"),
                WordEntry("friday", 3618L, "Friday"),
                WordEntry("london", 8000L, "London"),     // `on` shorthand coincidence -> TOP
                WordEntry("continue", 9587L, "continue"), // `on` shorthand coincidence -> TOP
                WordEntry("wide", 10139L, "wide"),        // Chinese typo yield whitelist -> yields to 我的
                WordEntry("wing", 4805L, "wing"),         // Chinese typo yield whitelist -> yields to 请
                WordEntry("have", 516996L, "have"),       // must NOT be hijacked by spurious `hace`
                WordEntry("because", 68571L, "because"),  // must NOT be hijacked by 2-edit `necaise`
                WordEntry("hiding", 4711L, "hiding"),     // TOP without strong bias; yields with strong 'h'->'y' bias
                WordEntry("some", 140856L, "some"),       // weak string: must NOT yield to SECOND correction
                WordEntry("nave", 453L, "nave"),          // below 500 threshold
                WordEntry("ramen", 310L, "ramen"),        // below 500 threshold
                WordEntry("cat", 9000L, "cat"),           // below min length 4
                WordEntry("long", 77649L, "long"),        // single Mandarin syllable -> skipped
                WordEntry("song", 25000L, "song"),        // single Mandarin syllable -> skipped
                WordEntry("make", 100533L, "make"),       // 2-syllable collision -> SECOND
                WordEntry("women", 24177L, "women"),      // 2-syllable collision -> SECOND
                WordEntry("went", 79203L, "went"),        // 2-syllable prefix collision -> SECOND
                WordEntry("mobile", 4080L, "mobile"),     // 3-syllable accidental decomposition -> TOP
                WordEntry("camera", 6647L, "camera"),     // 3-syllable accidental decomposition -> TOP
                WordEntry("english", 20000L, "English"),  // 3-syllable accidental decomposition -> TOP
                WordEntry("telecommunications", 634L, "telecommunications"), // len 18 <= 24 -> TOP
            ),
        )

        // High-frequency len >= 4 dead strings & 3+ syllable decompositions resolve to TOP.
        for ((query, expected) in listOf(
            "gravity" to "gravity",
            "friday" to "Friday",
            "london" to "London",
            "continue" to "continue",
            "mobile" to "mobile",
            "camera" to "camera",
            "english" to "English",
            "telecommunications" to "telecommunications",
        )) {
            val match = MixedEnglishCatalog.resolve(query, fuzzyPinyin = true, fallbackLexicon = lexicon)
            assertNotNull("expected Layer 2 match for '$query'", match)
            assertEquals(expected, match!!.display)
            assertEquals("expected TOP placement for '$query'", MixedEnglishCatalog.Placement.TOP, match.placement)
            assertFalse(match.isCurated)
        }

        // 1–2 syllable Layer 2 collisions sit at SECOND (Chinese stays Slot 0, English 1-tap selectable).
        for (query in listOf("make", "women", "went")) {
            val match = MixedEnglishCatalog.resolve(query, fuzzyPinyin = true, fallbackLexicon = lexicon)
            assertNotNull("expected Layer 2 SECOND match for '$query'", match)
            assertEquals(MixedEnglishCatalog.Placement.SECOND, match!!.placement)
        }

        // Guardrails reject short words, low-frequency words, and single Mandarin syllables.
        assertNull(MixedEnglishCatalog.resolve("cat", fuzzyPinyin = true, fallbackLexicon = lexicon))
        assertNull(MixedEnglishCatalog.resolve("nave", fuzzyPinyin = true, fallbackLexicon = lexicon))
        assertNull(MixedEnglishCatalog.resolve("ramen", fuzzyPinyin = true, fallbackLexicon = lexicon))
        assertNull(MixedEnglishCatalog.resolve("long", fuzzyPinyin = true, fallbackLexicon = lexicon))
        assertNull(MixedEnglishCatalog.resolve("song", fuzzyPinyin = true, fallbackLexicon = lexicon))

        // End-to-end with RimeChineseEngine:
        val bridge = RecordingBridge(
            mutableMapOf(
                "gravity" to listOf(Row("个", 1)),
                "have" to listOf(Row("哈", 2)),
                "hace" to listOf(Row("哈测", 4)),
                "because" to listOf(Row("不", 1)),
                "necaise" to listOf(Row("呢彩色", 7)),
                "wide" to listOf(Row("我", 1)),
                "wode" to listOf(Row("我的", 4)),
                "wing" to listOf(Row("我", 1)),
                "qing" to listOf(Row("请", 4)),
                "hiding" to listOf(Row("和", 1)),
                "huding" to listOf(Row("护顶", 6)),
                "yiding" to listOf(Row("一定", 6)),
                "some" to listOf(Row("所", 1)),
                "sime" to listOf(Row("死么", 4)),
                "women" to listOf(Row("我们", 5), Row("我", 2)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            initialMixedEnglish = true,
            initialFallbackEnglishLexicon = lexicon,
            bridge = bridge,
        )

        // Unambiguous Layer 2 dead string ("gravity") -> Slot 0.
        for (ch in "gravity") engine.input(ch)
        assertEquals(listOf("gravity", "个"), engine.composing!!.candidates)
        assertEquals("gravity", engine.commit())
        assertTrue("Layer 2 commit must not write to Rime userdb", bridge.selectedPairs.isEmpty())

        // High-frequency English words ("have", "because", "hiding" without bias) are NEVER
        // hijacked by spurious 1-edit/2-edit Chinese corrections.
        for (ch in "have") engine.input(ch)
        assertEquals(listOf("have", "哈"), engine.composing!!.candidates)
        assertFalse("spurious shadow query 'hace' must be skipped", "hace" in bridge.setInputCalls)
        engine.reset()

        for (ch in "because") engine.input(ch)
        assertEquals(listOf("because", "不"), engine.composing!!.candidates)
        assertFalse("spurious 2-edit shadow query 'necaise' must be skipped", "necaise" in bridge.setInputCalls)
        engine.reset()

        for (ch in "hiding") engine.input(ch)
        assertEquals(listOf("hiding", "和"), engine.composing!!.candidates)
        engine.reset()

        // Strong spatial tap bias ('h' leaning toward 'y', edgeBias >= 0.65f) lets "一定" win Slot 0.
        "hiding".forEachIndexed { idx, ch ->
            val hint = if (idx == 0) {
                PinyinTapHint(primaryChar = 'h', secondaryChar = 'y', edgeBias = 0.72f)
            } else {
                PinyinTapHint(primaryChar = ch)
            }
            engine.input(ch, hint)
        }
        assertEquals(listOf("一定", "hiding", "和"), engine.composing!!.candidates)
        engine.reset()

        // Weak SECOND correction on "some" (edgeBias 0.55f leaning 'o'->'i') must NEVER demote
        // "some" behind broken single-char raw Rime candidate "所".
        "some".forEachIndexed { idx, ch ->
            val hint = if (idx == 1) {
                PinyinTapHint(primaryChar = 'o', secondaryChar = 'i', edgeBias = 0.55f)
            } else {
                PinyinTapHint(primaryChar = ch)
            }
            engine.input(ch, hint)
        }
        assertEquals(listOf("some", "所"), engine.composing!!.candidates)
        engine.reset()

        // Ultra-high-frequency typo whitelist ("wide" -> "我的", "wing" -> "请") still yields Slot 0.
        for (ch in "wide") engine.input(ch)
        assertEquals(listOf("我的", "wide", "我"), engine.composing!!.candidates)
        assertEquals("wide", engine.select(1)!!.committed)
        assertTrue(bridge.selectedPairs.isEmpty())

        for (ch in "wing") engine.input(ch)
        assertEquals(listOf("请", "wing", "我"), engine.composing!!.candidates)
        engine.reset()

        // 2-syllable Layer 2 collision ("women") keeps "我们" at Slot 0 and places "women" at Slot 1.
        for (ch in "women") engine.input(ch)
        assertEquals(listOf("我们", "women", "我"), engine.composing!!.candidates)
        engine.reset()

        // Disabling mixed English disables Layer 2 as well.
        assertTrue(engine.setMixedEnglishEnabled(false))
        for (ch in "gravity") engine.input(ch)
        assertEquals(listOf("个"), engine.composing!!.candidates)
    }

    @Test
    fun contractionsResolveCleanlyWithoutShadowingExactWords() {
        val lexicon = AssetLexicon.fromEntries(
            listOf(
                WordEntry("don't", 403141L, "don't"),
                WordEntry("didn't", 259195L, "didn't"),
                WordEntry("i'm", 218241L, "I'm"),
                WordEntry("i've", 86900L, "I've"),
                WordEntry("can't", 106753L, "can't"),
                WordEntry("won't", 74838L, "won't"),
                WordEntry("wont", 200L, "wont"),     // rare archaic exact word (< 500) -> won't wins
                WordEntry("we're", 43079L, "we're"),
                WordEntry("were", 303990L, "were"),  // common exact word (>= 500) -> were wins
                WordEntry("i'll", 89603L, "I'll"),
                WordEntry("ill", 6216L, "ill"),      // exact word (>= 500) -> never shadowed by I'll
                WordEntry("we'd", 4098L, "we'd"),    // len 3 below 50k short-contraction threshold
            ),
        )

        val dont = MixedEnglishCatalog.resolve("dont", fallbackLexicon = lexicon)
        assertNotNull(dont)
        assertEquals("don't", dont!!.display)
        assertEquals(MixedEnglishCatalog.Placement.TOP, dont.placement)
        assertEquals(MixedEnglishCatalog.MatchKind.CONTRACTION_EXACT, dont.kind)

        val im = MixedEnglishCatalog.resolve("im", fallbackLexicon = lexicon)
        assertNotNull(im)
        assertEquals("I'm", im!!.display)
        assertEquals(MixedEnglishCatalog.Placement.TOP, im.placement)

        val ive = MixedEnglishCatalog.resolve("ive", fallbackLexicon = lexicon)
        assertNotNull(ive)
        assertEquals("I've", ive!!.display)

        val wont = MixedEnglishCatalog.resolve("wont", fallbackLexicon = lexicon)
        assertNotNull(wont)
        assertEquals("won't", wont!!.display)

        // 2-syllable prefix contraction ("cant" = can+t) stays at SECOND to protect Chinese.
        val cant = MixedEnglishCatalog.resolve("cant", fallbackLexicon = lexicon)
        assertNotNull(cant)
        assertEquals("can't", cant!!.display)
        assertEquals(MixedEnglishCatalog.Placement.SECOND, cant.placement)

        // Exact high-frequency words are never shadowed by contractions.
        assertEquals("were", MixedEnglishCatalog.resolve("were", fallbackLexicon = lexicon)?.display)
        assertNull(MixedEnglishCatalog.resolve("ill", fallbackLexicon = lexicon))
        assertNull(MixedEnglishCatalog.resolve("wed", fallbackLexicon = lexicon))
    }

    @Test
    fun prefixCompletionFillsDeadStringsWithoutHijackingTyposOrChineseAbbrevs() {
        val lexicon = AssetLexicon.fromEntries(
            listOf(
                WordEntry("weather", 18000L, "weather"),
                WordEntry("tomorrow", 39704L, "tomorrow"),
                WordEntry("per", 6661L, "per"),
            ),
        )
        val bridge = RecordingBridge(
            mutableMapOf(
                "iph" to emptyList(),
                "gith" to listOf(Row("个", 1)),
                "wech" to listOf(Row("我额吃", 4)),
                "weathe" to listOf(Row("我", 1)),
                "disn" to listOf(Row("的", 1)),
                "dian" to listOf(Row("点", 4)),
                "wsmn" to listOf(Row("为什么呢", 4)),
                "per" to listOf(Row("怕", 1)),
                "iosb" to listOf(Row("iOS版", 4)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            initialMixedEnglish = true,
            initialFallbackEnglishLexicon = lexicon,
            bridge = bridge,
        )

        // Layer 1 prefix completions (`iph` -> iPhone, `gith` -> GitHub, `wech` -> WeChat) take Slot 0.
        for (ch in "iph") engine.input(ch)
        assertEquals(listOf("iPhone"), engine.composing!!.candidates)
        assertEquals("iPhone", engine.commit())
        assertTrue(bridge.selectedPairs.isEmpty())

        for (ch in "gith") engine.input(ch)
        assertEquals(listOf("GitHub", "个"), engine.composing!!.candidates)
        engine.reset()

        for (ch in "wech") engine.input(ch)
        assertEquals(listOf("WeChat", "我额吃"), engine.composing!!.candidates)
        engine.reset()

        // Layer 2 prefix completion (`weathe` -> weather).
        for (ch in "weathe") engine.input(ch)
        assertEquals(listOf("weather", "我"), engine.composing!!.candidates)
        engine.reset()

        // Real Chinese 1-edit typo (`disn` -> `dian` = 点) MUST NOT be hijacked by `Disney`.
        for (ch in "disn") engine.input(ch)
        assertEquals(listOf("点", "的"), engine.composing!!.candidates)
        engine.reset()

        // Pure consonant Chinese initial abbreviation (`wsmn`) MUST NOT trigger prefix completion.
        for (ch in "wsmn") engine.input(ch)
        assertEquals(listOf("为什么呢"), engine.composing!!.candidates)
        engine.reset()

        // 3-char exact lexicon word (`per`) MUST NOT jump to `Perl`.
        for (ch in "per") engine.input(ch)
        assertEquals(listOf("怕"), engine.composing!!.candidates)
        engine.reset()

        // Strong cn_en mixed phrase consuming the full buffer keeps Slot 0 over prefix completion.
        for (ch in "iosb") engine.input(ch)
        assertEquals("iOS版", engine.composing!!.candidates.firstOrNull())
    }

    @Test
    fun mixedChineseEnglishPhraseSuppressesSpuriousCorrectionAndPromotesCleanPrefix() {
        val bridge = RecordingBridge(
            mutableMapOf(
                // Rime greedily swallows 'w' into "连接我" (consumed=8), with clean "连接" (consumed=7) at index 1.
                "lianjiewifi" to listOf(Row("连接我", 8), Row("连接", 7), Row("连", 4)),
                "lianjiewo" to listOf(Row("连接我", 9)),
                "wifi" to listOf(Row("我", 1)),
                // Rime swallows 'i' into `wo + dei` -> "我得炮轰嗯" (no consumed=4 candidate in raw menu).
                "wodeiphone" to listOf(Row("我得炮轰嗯", 10), Row("我得", 5), Row("我", 2)),
                "wode" to listOf(Row("我的", 4), Row("我得", 4)),
                "iphone" to listOf(Row("爱", 1)),
                "wodeipuone" to listOf(Row("我得剖呢", 10)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            initialMixedEnglish = true,
            bridge = bridge,
        )

        for (ch in "lianjiewif") engine.input(ch)
        bridge.setInputCalls.clear()
        engine.input('i')
        assertFalse("spurious shadow correction 'lianjiewo' must be suppressed on 'lianjiewifi'", "lianjiewo" in bridge.setInputCalls)
        assertEquals(listOf("连接", "连接我", "连"), engine.composing!!.candidates)

        // Single Space commit() picks promoted "连接" (RimeRaw idx 1), reuses confirmed session for "wifi",
        // then picks "WiFi" -> commits "连接WiFi" in one shot!
        assertEquals("连接WiFi", engine.commit())
        assertNull(engine.composing)
        assertEquals(listOf("lianjiewifi" to 1), bridge.selectedPairs)

        // "wodeiphone" suppresses spurious "wodeipuone" AND recovers "我的" via shadow prefix query
        // when Rime's syllabifier greedily absorbs 'i' into `dei` ("我得炮轰嗯").
        for (ch in "wodeiphon") engine.input(ch)
        bridge.setInputCalls.clear()
        bridge.selectedPairs.clear()
        engine.input('e')
        assertFalse("wodeipuone" in bridge.setInputCalls)
        assertEquals("我的", engine.composing!!.candidates.firstOrNull())
        assertEquals("我的iPhone", engine.commit())
        assertNull(engine.composing)
        assertEquals(listOf("wode" to 0), bridge.selectedPairs)
    }

    @Test
    fun validChineseWordsAndThreeLetterTyposAreNeverHijackedByMixedPhraseSplit() {
        // Real Chinese words whose tail overlaps Layer 1 acronyms (`nda`, `ini`, `ide`, `imei`, `gpu`, `npu`, `ipa`, `nba`, `ice`).
        for (word in listOf(
            "henda",
            "geini",
            "huide",
            "haimei",
            "shangpu",
            "dianpu",
            "weilaide",
            "qinaide",
            "woaini",
            "meimei",
            "haipa",
            "xuanba",
            "duide",
            "duice",
            "sheide",
        )) {
            assertEquals(
                "valid Chinese word '$word' must never trigger MixedPhraseSplit",
                -1,
                MixedEnglishCatalog.findMixedPhraseSplit(word, fuzzyPinyin = true),
            )
            assertEquals(
                "valid Chinese word '$word' must never trigger MixedPhraseSplit (exact)",
                -1,
                MixedEnglishCatalog.findMixedPhraseSplit(word, fuzzyPinyin = false),
            )
        }

        // Strong 1-edit Chinese typos whose tail matches 3-letter Layer 1 acronyms (`dau`, `win`, `ide`, `pve`)
        // must stay rejected by MixedPhraseSplit (min suffix len = 4) so typo correction wins immediately.
        for ((typo, expected) in listOf(
            "shidau" to "shidai",
            "xiandau" to "xiandai",
            "muwin" to "muqin",
            "fuwin" to "fuqin",
            "yoide" to "youde",
            "zhanpve" to "zhanlve",
        )) {
            assertEquals(
                "1-edit typo '$typo' must not be intercepted by 3-letter mixed split",
                -1,
                MixedEnglishCatalog.findMixedPhraseSplit(typo, fuzzyPinyin = true),
            )
            assertEquals(
                "expected Chinese typo correction '$expected' for '$typo'",
                expected,
                PinyinCorrectionPlanner.plan(typo, fuzzyPinyin = true)?.correctedQuery,
            )
        }

        // Weak 1-edit sandwiched typo (`shougpu` -> `shougou` with tap bias 'p'->'o') is also
        // no longer hijacked by 3-letter `gpu`.
        assertEquals(-1, MixedEnglishCatalog.findMixedPhraseSplit("shougpu", fuzzyPinyin = true))
        val shougpuHints = "shougpu".mapIndexed { idx, ch ->
            if (idx == 5) PinyinTapHint(primaryChar = 'p', secondaryChar = 'o', edgeBias = 0.72f)
            else PinyinTapHint(primaryChar = ch)
        }
        assertEquals(
            "shougou",
            PinyinCorrectionPlanner.plan("shougpu", tapHints = shougpuHints, fuzzyPinyin = true)?.correctedQuery,
        )

        // Multi-segment reuseSession recovery: after selecting raw prefix "今天" from
        // "jintianwodeiphone", remaining "wodeiphone" still recovers "我的" + "iPhone".
        val bridge = RecordingBridge(
            mutableMapOf(
                "jintianwodeiphone" to listOf(Row("今天", 7), Row("今", 3)),
                "wodeiphone" to listOf(Row("我得炮轰嗯", 10), Row("我得", 5), Row("我", 2)),
                "wode" to listOf(Row("我的", 4)),
                "iphone" to listOf(Row("爱", 1)),
            ),
        )
        val engine = RimeChineseEngine(
            session = 1L,
            initialSchema = ChineseSchema.QWERTY,
            initialPinyinCorrection = true,
            initialMixedEnglish = true,
            bridge = bridge,
        )
        for (ch in "jintianwodeiphone") engine.input(ch)
        val firstPick = engine.select(0)
        assertNotNull(firstPick)
        assertEquals("今天", firstPick!!.committed)
        assertEquals("wodeiphone", firstPick.state!!.text)
        assertEquals("我的", firstPick.state!!.candidates.firstOrNull())
        assertEquals("我的iPhone", engine.commit())
        assertNull(engine.composing)
    }

    @Test
    fun shippedEnglishAssetsResolveRealLayer2ContractionsAndPrefixCompletions() {
        val dir = listOf(
            File("src/main/assets/prediction"),
            File("app/src/main/assets/prediction"),
            File("../app/src/main/assets/prediction"),
        ).first { it.isDirectory }
        val lexicon = File(dir, "en_words.tsv").bufferedReader(Charsets.UTF_8).use { wr ->
            File(dir, "en_bigrams.tsv").bufferedReader(Charsets.UTF_8).use { br ->
                AssetLexicon.parse(wr, br)
            }
        }

        // High-frequency words & 3+ syllable accidental decompositions resolve to TOP.
        for ((query, expected) in listOf(
            "have" to "have",
            "could" to "could",
            "should" to "should",
            "children" to "children",
            "family" to "family",
            "because" to "because",
            "thought" to "thought",
            "tomorrow" to "tomorrow",
            "english" to "English",
            "chinese" to "Chinese",
            "language" to "language",
            "camera" to "camera",
            "money" to "money",
            "water" to "water",
            "london" to "London",
            "continue" to "continue",
            "quite" to "quite",
            "road" to "road",
            "dinner" to "dinner",
            "sentence" to "sentence",
            "gravity" to "gravity",
            "weather" to "weather",
            "monday" to "Monday",
            "friday" to "Friday",
        )) {
            val match = MixedEnglishCatalog.resolve(query, fallbackLexicon = lexicon)
            assertNotNull("expected real-asset match for '$query'", match)
            assertEquals("display mismatch for '$query'", expected, match!!.display)
            assertEquals("expected TOP for '$query'", MixedEnglishCatalog.Placement.TOP, match.placement)
        }

        // Apostrophe-stripped contractions resolve via shipped contractionLookup.
        for ((query, expected) in listOf(
            "dont" to "don't",
            "didnt" to "didn't",
            "im" to "I'm",
            "ive" to "I've",
            "isnt" to "isn't",
            "doesnt" to "doesn't",
            "wont" to "won't",
            "thats" to "that's",
            "whats" to "what's",
            "wasnt" to "wasn't",
            "couldnt" to "couldn't",
            "wouldnt" to "wouldn't",
            "theyre" to "they're",
        )) {
            val match = MixedEnglishCatalog.resolve(query, fallbackLexicon = lexicon)
            assertNotNull("expected contraction match for '$query'", match)
            assertEquals(expected, match!!.display)
            assertEquals(MixedEnglishCatalog.Placement.TOP, match.placement)
        }

        // 1–2 syllable Layer 2 collisions sit at SECOND; single Mandarin syllables stay skipped.
        for (query in listOf("make", "made", "take", "women", "went", "your", "many", "cant")) {
            val match = MixedEnglishCatalog.resolve(query, fallbackLexicon = lexicon)
            assertNotNull("expected SECOND match for '$query'", match)
            assertEquals("expected SECOND for '$query'", MixedEnglishCatalog.Placement.SECOND, match!!.placement)
        }
        for (syl in listOf("long", "song", "hang", "gang", "bang", "yang")) {
            assertNull("single Mandarin syllable '$syl' must stay skipped in Layer 2", MixedEnglishCatalog.resolve(syl, fallbackLexicon = lexicon))
        }

        // Real-asset prefix completions on strict non-pinyin dead strings.
        assertEquals("iPhone", MixedEnglishCatalog.resolvePrefix("iph", fallbackLexicon = lexicon)?.display)
        assertEquals("GitHub", MixedEnglishCatalog.resolvePrefix("gith", fallbackLexicon = lexicon)?.display)
        assertEquals("WeChat", MixedEnglishCatalog.resolvePrefix("wech", fallbackLexicon = lexicon)?.display)
        assertEquals("DeepSeek", MixedEnglishCatalog.resolvePrefix("deepse", fallbackLexicon = lexicon)?.display)
        assertEquals("TypeScript", MixedEnglishCatalog.resolvePrefix("typesc", fallbackLexicon = lexicon)?.display)
        assertEquals("weather", MixedEnglishCatalog.resolvePrefix("weathe", fallbackLexicon = lexicon)?.display)
        assertEquals("tomorrow", MixedEnglishCatalog.resolvePrefix("tomo", fallbackLexicon = lexicon)?.display)
    }

    @Test
    fun inputSessionPropagatesSharedLexiconRegardlessOfInitOrderAndRefreshesActiveComposing() {
        val lexicon = AssetLexicon.fromEntries(listOf(WordEntry("gravity", 1730L, "gravity")))
        val predictor = EnglishPredictor(lexicon)
        val bridge = RecordingBridge(mutableMapOf("gravity" to listOf(Row("个", 1))))

        // Order A: engine attached first, predictor arrives later WHILE user is already composing "gravity".
        val engineA = RimeChineseEngine(session = 1L, bridge = bridge)
        val sessionA = InputSession(predictor = null, chinese = engineA)
        for (ch in "gravity") sessionA.inputChinese(ch)
        assertEquals(listOf("个"), sessionA.chineseComposing!!.candidates)

        // Attaching predictor immediately refreshes the active composing candidates without reset.
        sessionA.setPredictor(predictor)
        assertEquals(listOf("gravity", "个"), sessionA.chineseComposing!!.candidates)

        // Order B: predictor arrives first, real engine replaces placeholder later.
        val engineB = RimeChineseEngine(session = 2L, bridge = bridge)
        val sessionB = InputSession(predictor = predictor, chinese = FakeChineseEngine())
        sessionB.replaceChineseEngine(engineB)
        for (ch in "gravity") sessionB.inputChinese(ch)
        assertEquals(listOf("gravity", "个"), sessionB.chineseComposing!!.candidates)
    }
}
