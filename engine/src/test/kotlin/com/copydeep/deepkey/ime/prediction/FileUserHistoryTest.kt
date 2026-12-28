package com.copydeep.deepkey.ime.prediction

import com.copydeep.deepkey.ime.FileHistoryPersistence
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileUserHistoryTest {

    @Test
    fun countsSurviveAReload() {
        val file = File.createTempFile("prediction-history", ".tsv").apply { delete() }
        try {
            val history = FileUserHistory.load(file)
            history.record("I", "Have")
            history.record(null, "hello")
            history.close()

            assertTrue("history file was not written", file.isFile)

            val reloaded = FileUserHistory.load(file)
            assertEquals(1, reloaded.wordCount("have"))
            assertEquals(1, reloaded.wordCount("hello"))
            assertEquals(1, reloaded.bigramCount("i", "have"))
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun snapshotReadsSortedCountsAndClearDeletesDiskFile() {
        val file = File.createTempFile("prediction-history", ".tsv").apply { delete() }
        try {
            val history = FileUserHistory.load(file)
            history.record("good", "morning")
            history.record("good", "morning")
            history.record(null, "hello")
            history.close()

            val fromDisk = FileUserHistory.readSnapshot(file)
            assertEquals(listOf("morning" to 2, "hello" to 1), fromDisk.words)
            assertEquals(listOf(Triple("good", "morning", 2)), fromDisk.bigrams)

            val live = FileUserHistory.load(file)
            live.clear()
            assertTrue(live.snapshot().isEmpty)
            assertFalse("cleared history file should be removed", file.exists())
            live.close()
            assertFalse("closing cleared history must not recreate the file", file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun clearBeforeAsyncHydrateDiscardsDiskEntries() {
        val file = File.createTempFile("prediction-history-async", ".tsv").apply { delete() }
        try {
            val seed = FileUserHistory.load(file)
            seed.record("good", "morning")
            seed.close()
            assertTrue(file.isFile)

            var deferredLoad: Runnable? = null
            val live = FileUserHistory.loadAsync(
                file = file,
                executor = { runnable -> deferredLoad = runnable },
            )
            assertTrue(live.clearAndConfirm())
            deferredLoad?.run()

            assertTrue(live.snapshot().isEmpty)
            assertEquals(0, live.wordCount("morning"))
            assertEquals(0, live.bigramCount("good", "morning"))
            live.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun closeBeforeAsyncHydrationMergesDiskAndNewRecordWithoutWiping() {
        val file = File.createTempFile("user-history", ".tsv").apply { delete() }
        try {
            val seed = FileUserHistory.load(file)
            seed.record("good", "morning")
            seed.close()

            var deferredLoad: Runnable? = null
            val live = FileUserHistory.loadAsync(
                file = file,
                executor = { runnable -> deferredLoad = runnable },
            )
            live.record("see", "you")
            live.close()

            // Pre-hydration close must not overwrite existing disk history.
            val beforeHydrate = FileUserHistory.readSnapshot(file)
            assertTrue(beforeHydrate.words.any { it.first == "morning" })

            // Completing the async load merges disk + new records and persists both.
            deferredLoad?.run()
            val reloaded = FileUserHistory.load(file)
            assertEquals(1, reloaded.wordCount("morning"))
            assertEquals(1, reloaded.wordCount("you"))
            assertEquals(1, reloaded.bigramCount("good", "morning"))
            assertEquals(1, reloaded.bigramCount("see", "you"))
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun sanitizesKeysLowercasesOnReadAndSaturatesCountsAtIntMax() {
        val file = File.createTempFile("user-history", ".tsv").apply { delete() }
        try {
            file.writeText(
                buildString {
                    appendLine("v1")
                    appendLine("W\tHello\t${Int.MAX_VALUE}")
                    appendLine("W\thello\t5")
                    appendLine("W\t\t3")
                    appendLine("B\tGood\tMorning\t${Int.MAX_VALUE}")
                    appendLine("B\tgood\tmorning\t10")
                },
                Charsets.UTF_8,
            )

            val history = FileUserHistory.load(file)
            assertEquals(Int.MAX_VALUE, history.wordCount("hello"))
            assertEquals(Int.MAX_VALUE, history.bigramCount("good", "morning"))

            history.record("good", "morning")
            assertEquals(Int.MAX_VALUE, history.bigramCount("good", "morning"))

            // Control-character keys are rejected without corrupting TSV output.
            history.record("bad\tprev", "clean")
            history.record("ok", "bad\nword")
            assertEquals(1, history.wordCount("clean"))
            assertEquals(0, history.bigramCount("bad\tprev", "clean"))
            assertEquals(0, history.wordCount("bad\nword"))
            history.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun migratesLegacyV1WithoutEpochCollapseAndRoundTripsV2DisplayCasing() {
        val file = File.createTempFile("user-history-v1", ".tsv").apply { delete() }
        try {
            file.writeText(
                buildString {
                    appendLine("v1")
                    appendLine("W\tlegacy\t5")
                    appendLine("B\tuse\tlegacy\t3")
                },
                Charsets.UTF_8,
            )

            var now = 1_700_000_000L
            val history = FileUserHistory.load(file, clockSeconds = { now })
            assertEquals(5, history.wordCount("legacy"))
            assertEquals(3, history.bigramCount("use", "legacy"))
            assertEquals(listOf("legacy"), history.completions("leg", 3).map { it.word })

            now += 60
            history.record("use", "deepkey", display = "DeepKey")
            history.record("use", "deepkey", display = "DeepKey")
            history.close()

            val diskText = file.readText(Charsets.UTF_8)
            assertTrue("should write v2 header", diskText.startsWith("v2"))
            assertTrue("should persist optional display column", "W\tdeepkey\t2\t$now\tDeepKey" in diskText)

            val reloaded = FileUserHistory.load(file, clockSeconds = { now + 10 })
            val recalled = reloaded.completions("deep", 3)
            assertEquals(1, recalled.size)
            assertEquals("DeepKey", recalled[0].display)
            assertEquals("DeepKey", reloaded.nextWords("use", 5).first { it.word == "deepkey" }.display)
            assertTrue(reloaded.snapshot().words.any { it.first == "DeepKey" && it.second == 2 })
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun fullCapacityProtectsRecentNewEntriesWithGraceWindowAndDecaysStaleEntries() {
        val file = File.createTempFile("user-history-evict", ".tsv").apply { delete() }
        try {
            val day = 86_400L
            var now = 1_700_000_000L
            val history = FileUserHistory.load(file, clockSeconds = { now })

            // Fill all 2000 word slots & 2000 bigram slots with count = 2 entries.
            for (i in 0 until 2000) {
                val w = "w${i.toString().padStart(4, '0')}"
                repeat(2) {
                    history.record("prev", w)
                }
            }
            // Add a high-count stale entry at t=0, then advance 180 days.
            repeat(15) { history.record("ctx", "staleword") }
            history.close()

            now += 180 * day
            val aged = FileUserHistory.load(file, clockSeconds = { now })
            // A brand-new count=1 entry must survive prune on close() via the probation pool.
            aged.record("prev", "brandnew")
            // Recent count=3 entry must outrank 180-day-old count=15 entry in recall ranking.
            repeat(3) { aged.record("ctx", "freshword") }
            assertEquals("freshword", aged.nextWords("ctx", 2).first().word)

            // Backward clock skew must not explode scores or crash.
            now -= 10 * day
            assertEquals("freshword", aged.nextWords("ctx", 2).first().word)

            now += 10 * day
            aged.close()

            val reloaded = FileUserHistory.load(file, clockSeconds = { now })
            assertEquals(1, reloaded.wordCount("brandnew"))
            assertEquals(1, reloaded.bigramCount("prev", "brandnew"))
            assertEquals(3, reloaded.wordCount("freshword"))
            assertTrue(reloaded.snapshot().words.size <= 2000)
            assertTrue(reloaded.snapshot().bigrams.size <= 2000)
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun asyncHydrationSurvivesNonIoExceptionAndAllowsSubsequentSaves() {
        val file = File.createTempFile("user-history-err", ".tsv").apply { delete() }
        try {
            var hydrated = false
            var flushed = false
            val lock = Any()
            val persistence = FileHistoryPersistence<String, String>(
                lock = lock,
                file = file,
                delaySeconds = 1L,
                initiallyHydrated = false,
                clearInMemoryLocked = {},
                pruneLocked = {},
                readLoadedFromDisk = { throw SecurityException("simulated non-IO read failure") },
                mergeLoadedLocked = {},
                snapshotLocked = { "ok" },
                writeSnapshot = {
                    flushed = true
                    true
                },
            )
            file.writeText("v2\n")
            synchronized(lock) { persistence.markDirtyLocked() }
            persistence.close(async = false)
            persistence.hydrateAsync(executor = { it.run() }, onLoaded = { hydrated = true })

            assertTrue("onLoaded must run even after non-IOException", hydrated)
            assertTrue("store must mark hydrated and flush pending dirty write", flushed)
        } finally {
            file.delete()
        }
    }
}
