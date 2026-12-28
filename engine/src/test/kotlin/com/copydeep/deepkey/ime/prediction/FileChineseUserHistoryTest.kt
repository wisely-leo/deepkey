package com.copydeep.deepkey.ime.prediction

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileChineseUserHistoryTest {

    @Test
    fun persistsStartersAndPairsWithFrequencyAndRecencyOrdering() {
        val dir = Files.createTempDirectory("zh-history-test").toFile()
        try {
            val file = File(dir, "zh_history.tsv")
            var now = 1_000L
            val history = FileChineseUserHistory.load(file) { now }

            history.recordStarter("报价")
            now += 10
            history.recordStarter("在吗")
            now += 10
            history.recordStarter("报价")
            now += 10
            // Non-CJK or overlong strings are silently ignored.
            history.recordStarter("hello")
            history.recordStarter("一二三四五")

            history.recordPair("今天", "爬山")
            now += 10
            history.recordPair("今天", "加班")
            now += 10
            history.recordPair("今天", "加班")
            history.recordPair("一二三四", "超长前词")
            history.close()

            assertTrue(file.isFile)
            val reloaded = FileChineseUserHistory.load(file) { now }
            assertEquals(
                listOf(ChineseHistoryEntry("报价", 2), ChineseHistoryEntry("在吗", 1)),
                reloaded.starters(10),
            )
            assertEquals(
                listOf(ChineseHistoryEntry("加班", 2), ChineseHistoryEntry("爬山", 1)),
                reloaded.continuations("今天", 10),
            )

            val snap = FileChineseUserHistory.readSnapshot(file)
            assertEquals(listOf("报价" to 2, "在吗" to 1), snap.starters)
            assertEquals(
                listOf(Triple("今天", "加班", 2), Triple("今天", "爬山", 1)),
                snap.bigrams,
            )

            assertTrue(reloaded.clearAndConfirm())
            assertFalse(file.exists())
            assertTrue(reloaded.snapshot().isEmpty)
            reloaded.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun clearBeforeAsyncHydrationPreventsStaleDiskResurrection() {
        val dir = Files.createTempDirectory("zh-history-race").toFile()
        try {
            val file = File(dir, "zh_history.tsv")
            val seed = FileChineseUserHistory.load(file) { 100L }
            seed.recordStarter("报价")
            seed.recordPair("今天", "加班")
            seed.close()

            val pending = mutableListOf<Runnable>()
            val history = FileChineseUserHistory.loadAsync(file, executor = { pending += it })
            // User clears before background hydration runs.
            assertTrue(history.clearAndConfirm())
            pending.forEach(Runnable::run)

            assertTrue(history.snapshot().isEmpty)
            assertFalse(file.exists())
            history.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun learningTrackerCapturesConsecutiveCommitsAndRejectsCursorJumps() {
        val recordedStarters = mutableListOf<String>()
        val recordedPairs = mutableListOf<Pair<String, String>>()
        val fakeHistory = object : ChineseUserHistory {
            override fun recordStarter(word: String) {
                recordedStarters += word
            }

            override fun recordPair(previous: String, next: String) {
                recordedPairs += previous to next
            }
        }
        val tracker = ChineseLearningTracker(
            history = fakeHistory,
            matchedHeadProvider = { before ->
                if (before?.endsWith("手机") == true) "手机" else null
            },
        )

        // 1. Empty field -> records starter "报价".
        tracker.onChineseCommitted("报价", "", fromPrediction = false, learningAllowed = true)
        assertEquals(listOf("报价"), recordedStarters)
        assertTrue(recordedPairs.isEmpty())

        // 2. Consecutive pinyin commit -> records ("报价" -> "单").
        tracker.onChineseCommitted("单", "报价", fromPrediction = false, learningAllowed = true)
        assertEquals(listOf("报价" to "单"), recordedPairs)

        // 3. Cursor jumped elsewhere (context does not end with "单") -> normal pinyin commit
        // must NOT guess a broken pair.
        tracker.onChineseCommitted("早", "今", fromPrediction = false, learningAllowed = true)
        assertEquals(listOf("报价" to "单"), recordedPairs)

        // 4. Prediction tap after cursor jump uses matchedHeadProvider cleanly.
        tracker.reset()
        tracker.onChineseCommitted("屏幕", "买手机", fromPrediction = true, learningAllowed = true)
        assertEquals(listOf("报价" to "单", "手机" to "屏幕"), recordedPairs)

        // 5. Privacy-restricted field records nothing.
        tracker.onChineseCommitted("密码", "", fromPrediction = false, learningAllowed = false)
        assertEquals(listOf("报价"), recordedStarters)

        // 6. Suffix stripping sanity checks.
        assertEquals("", ChineseLearningTracker.stripCommittedSuffix("报价", "报价")?.toString())
        assertEquals("今天", ChineseLearningTracker.stripCommittedSuffix("今天加班", "加班")?.toString())
        assertNull(ChineseLearningTracker.stripCommittedSuffix("今天", "加班"))
    }

    @Test
    fun chineseHistorySaturatesCountsAtIntMax() {
        val file = File.createTempFile("zh-history", ".tsv").apply { delete() }
        try {
            file.writeText(
                "v1\nS\t你好\t${Int.MAX_VALUE}\t100\nB\t你好\t世界\t${Int.MAX_VALUE}\t100\n",
                Charsets.UTF_8,
            )
            val history = FileChineseUserHistory.load(file, clockSeconds = { 200L })
            history.recordStarter("你好")
            history.recordPair("你好", "世界")
            assertEquals(Int.MAX_VALUE, history.starters(1).single().count)
            assertEquals(Int.MAX_VALUE, history.continuations("你好", 1).single().count)
            history.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun hasContinuationsAndTopKOrderingMatchFullSort() {
        val file = File.createTempFile("zh-history-topk", ".tsv").apply { delete() }
        try {
            var now = 100L
            val history = FileChineseUserHistory.load(file, clockSeconds = { now })
            val words = listOf(
                "一", "二", "三", "四", "五", "六", "七", "八", "九", "十",
                "甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸",
                "子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉",
            )
            // Record varying counts and recencies across 30 entries (> limit 5).
            for ((index, word) in words.withIndex()) {
                val repeats = (index % 7) + 1
                repeat(repeats) {
                    now += 5
                    history.recordStarter(word)
                    history.recordPair("今天", word)
                }
            }

            assertTrue(history.hasContinuations("今天"))
            assertFalse(history.hasContinuations("未知"))

            val top5 = history.starters(5)
            val all30 = history.starters(30)
            assertEquals(all30.take(5), top5)
            assertEquals(history.continuations("今天", 30).take(5), history.continuations("今天", 5))
            history.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun loadStripsUtf8BomAccumulatesDuplicateKeysAndPrunesOnHydrate() {
        val file = File.createTempFile("zh-history-bom", ".tsv").apply { delete() }
        try {
            val sb = StringBuilder("\uFEFFv1\n")
            sb.append("S\t你好\t3\t100\n")
            sb.append("S\t你好\t5\t250\n")
            sb.append("B\t你好\t世界\t2\t120\n")
            sb.append("B\t你好\t世界\t4\t300\n")
            // Exceed MAX_STARTERS (500) to verify synchronous load prunes excess entries.
            for (i in 1..520) {
                sb.append("S\t词$i\t1\t${10 + i}\n")
            }
            file.writeText(sb.toString(), Charsets.UTF_8)

            val history = FileChineseUserHistory.load(file, clockSeconds = { 400L })
            val starter = history.starters(10).first { it.text == "你好" }
            assertEquals(8, starter.count)
            val pair = history.continuations("你好", 10).single()
            assertEquals("世界", pair.text)
            assertEquals(6, pair.count)
            assertTrue(history.snapshot().starters.size <= 500)
            history.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun fullCapacityProtectsNewChineseEntriesAndTimeDecayReordersRecall() {
        val file = File.createTempFile("zh-history-decay", ".tsv").apply { delete() }
        try {
            val day = 86_400L
            var now = 1_700_000_000L
            val history = FileChineseUserHistory.load(file, clockSeconds = { now })

            // Fill all 500 starter slots with pure-Han count >= 2 entries.
            for (i in 0 until 500) {
                val c1 = (0x4E00 + i).toChar()
                val word = "${c1}好"
                repeat(2) {
                    history.recordStarter(word)
                }
            }
            // Record a high-count pair at t=0, then advance 180 days.
            repeat(20) { history.recordPair("毕业", "论文") }
            history.close()

            now += 180 * day
            val reloaded = FileChineseUserHistory.load(file, clockSeconds = { now })
            // Brand-new count=1 starter must survive disk-flush prune via the probation pool.
            reloaded.recordStarter("新词")
            // Recent count=3 pair must outrank 180-day-old count=20 pair in continuations().
            repeat(3) { reloaded.recordPair("毕业", "快乐") }
            assertEquals("快乐", reloaded.continuations("毕业", 2).first().text)
            reloaded.close()

            val afterReload = FileChineseUserHistory.load(file, clockSeconds = { now })
            assertTrue(
                "brand-new count=1 starter must survive full-capacity eviction",
                afterReload.starters(500).any { it.text == "新词" && it.count == 1 },
            )
            assertEquals(500, afterReload.snapshot().starters.size)
            assertEquals("快乐", afterReload.continuations("毕业", 2).first().text)
            afterReload.close()
        } finally {
            file.delete()
        }
    }
}
