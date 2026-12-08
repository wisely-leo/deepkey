package com.copydeep.deepkey.ime.emoji

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiHistoryStoreTest {

    @Test
    fun historySortsByFrequencyThenRecencyAndSurvivesReload() {
        val file = File.createTempFile("emoji-history", ".tsv").apply { delete() }
        val store = EmojiHistoryStore.load(file)
        store.record("😀", now = 1_000L)
        store.record("😂", now = 2_000L)
        store.record("😀", now = 3_000L)
        store.record("😀", now = 4_000L)
        store.record("🥰", now = 5_000L)
        assertEquals(listOf("😀", "🥰", "😂"), store.sorted())
        store.close()

        val reloaded = EmojiHistoryStore.load(file)
        assertEquals(listOf("😀", "🥰", "😂"), reloaded.sorted())
        reloaded.close()
        file.delete()
    }

    @Test
    fun snapshotAndClearRemoveEmojiHistoryOnDisk() {
        val file = File.createTempFile("emoji-history", ".tsv").apply { delete() }
        try {
            val store = EmojiHistoryStore.load(file)
            store.record("😂", now = 1_000L)
            store.record("😂", now = 2_000L)
            store.record("👍", now = 3_000L)
            store.close()

            assertEquals(listOf("😂" to 2, "👍" to 1), EmojiHistoryStore.readSnapshot(file))

            val live = EmojiHistoryStore.load(file)
            live.clear()
            assertTrue(live.snapshot().isEmpty())
            assertFalse(file.exists())
            live.close()
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun versionHeaderRequiresExactMatchAndRejectsEmptyTokens() {
        val file = File.createTempFile("emoji-history", ".tsv").apply { delete() }
        try {
            file.writeText("v1\nv\t2\t1000\n\t5\t2000\n😀\t1\t500\n")
            assertEquals(listOf("v" to 2, "😀" to 1), EmojiHistoryStore.readSnapshot(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun capsHistoryAtOnePageAndAdmitsNewlyUsedEmoji() {
        val file = File.createTempFile("emoji-history", ".tsv").apply { delete() }
        try {
            val store = EmojiHistoryStore.load(file)
            // Fill all 40 slots with high-frequency emoji.
            for (i in 0 until EmojiHistoryStore.MAX_ENTRIES) {
                repeat(3) { step ->
                    store.record("e$i", now = 1_000L + i * 10L + step)
                }
            }
            assertEquals(EmojiHistoryStore.MAX_ENTRIES, store.sorted().size)

            // Recording a 41st new emoji evicts the oldest lowest-count item
            // rather than immediately dropping the newly tapped emoji.
            store.record("new_emoji", now = 9_999L)
            val sorted = store.sorted()
            assertEquals(EmojiHistoryStore.MAX_ENTRIES, sorted.size)
            assertTrue(sorted.contains("new_emoji"))
            assertFalse(sorted.contains("e0"))
            store.close()

            val reloaded = EmojiHistoryStore.load(file)
            assertEquals(EmojiHistoryStore.MAX_ENTRIES, reloaded.sorted().size)
            assertTrue(reloaded.sorted().contains("new_emoji"))
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun trimsLegacyOversizedHistoryFilesToMaxEntries() {
        val file = File.createTempFile("emoji-history", ".tsv").apply { delete() }
        try {
            val lines = buildString {
                appendLine("v1")
                for (i in 0 until 80) {
                    appendLine("e$i\t${i + 1}\t${1_000L + i}")
                }
            }
            file.writeText(lines)
            val snapshot = EmojiHistoryStore.readSnapshot(file)
            assertEquals(EmojiHistoryStore.MAX_ENTRIES, snapshot.size)
            assertEquals("e79", snapshot.first().first)
            assertEquals("e40", snapshot.last().first)

            val store = EmojiHistoryStore.load(file)
            assertEquals(EmojiHistoryStore.MAX_ENTRIES, store.sorted().size)
            assertEquals("e79", store.sorted().first())
            store.close()
        } finally {
            file.delete()
        }
    }
}
