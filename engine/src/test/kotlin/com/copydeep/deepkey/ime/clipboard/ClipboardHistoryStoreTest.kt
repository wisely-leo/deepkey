package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.core.model.FavoriteAddResult

import java.io.File
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardHistoryStoreTest {

    @Test
    fun newestFirstAndRepeatedTextMovesToTheTop() {
        val store = newStore()
        store.record("one", now = 1L)
        store.record("two", now = 2L)
        store.record("three", now = 3L)
        assertEquals(listOf("three", "two", "one"), store.recentEntries().map { it.text })

        store.record("one", now = 4L)
        assertEquals(listOf("one", "three", "two"), store.recentEntries().map { it.text })
        assertEquals(1, store.recentEntries().count { it.text == "one" })
        store.close()
    }

    @Test
    fun keepsAtMostMaxRecentEntriesAndNeverAffectsFavorites() {
        val store = newStore()
        assertEquals(FavoriteAddResult.ADDED, store.addFavorite("saved email", now = 1L))
        val total = ClipboardHistoryStore.MAX_ENTRIES + 3
        for (index in 0 until total) store.record("entry $index", now = (index + 2).toLong())
        val recent = store.recentEntries().map { it.text }
        assertEquals(ClipboardHistoryStore.MAX_ENTRIES, recent.size)
        assertEquals((total - 1 downTo 3).map { "entry $it" }, recent)
        assertEquals(listOf("saved email"), store.favoriteEntries().map { it.text })
        store.close()
    }

    @Test
    fun favoritesAppendInOrderCapAtSixAndRejectDuplicates() {
        val store = newStore()
        val names = listOf("f0", "f1", "f2", "f3", "f4", "f5")
        names.forEachIndexed { i, name ->
            assertEquals(FavoriteAddResult.ADDED, store.addFavorite(name, now = i.toLong()))
        }
        assertEquals(FavoriteAddResult.ALREADY_EXISTS, store.addFavorite("f2"))
        assertEquals(FavoriteAddResult.LIMIT_REACHED, store.addFavorite("f6"))
        assertEquals(names, store.favoriteEntries().map { it.text })

        assertTrue(store.deleteFavorite("f1"))
        assertEquals(FavoriteAddResult.ADDED, store.addFavorite("f6"))
        assertEquals(listOf("f0", "f2", "f3", "f4", "f5", "f6"), store.favoriteEntries().map { it.text })
        store.close()
    }

    @Test
    fun moveFavoriteSwapsAdjacentItemsWithinBounds() {
        val store = newStore()
        listOf("a", "b", "c").forEach { store.addFavorite(it) }

        assertFalse(store.moveFavorite("a", -1))
        assertFalse(store.moveFavorite("c", +1))
        assertTrue(store.moveFavorite("b", -1))
        assertEquals(listOf("b", "a", "c"), store.favoriteEntries().map { it.text })

        assertTrue(store.moveFavorite("b", +1))
        assertEquals(listOf("a", "b", "c"), store.favoriteEntries().map { it.text })
        store.close()
    }

    @Test
    fun clearingAndDeletingRecentAreIndependentOfFavorites() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val store = ClipboardHistoryStore.load(file)
            store.record("one", now = 1L)
            store.record("two", now = 2L)
            store.addFavorite("two", now = 3L)
            store.addFavorite("keep", now = 4L)

            assertTrue(store.deleteRecent("two"))
            assertEquals(listOf("one"), store.recentEntries().map { it.text })
            assertEquals(listOf("two", "keep"), store.favoriteEntries().map { it.text })

            assertEquals(1, store.clearRecent())
            assertTrue(store.recentEntries().isEmpty())
            assertEquals(listOf("two", "keep"), store.favoriteEntries().map { it.text })

            assertEquals(2, store.clearFavorites())
            assertTrue(store.favoriteEntries().isEmpty())
            store.close()
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun ignoresBlankCopiesAndOversizedEntries() {
        val store = newStore()
        store.record("")
        store.record("   \n\t ")
        val atLimit = "a".repeat(ClipboardHistoryStore.MAX_TEXT_LENGTH)
        val overLimit = "b".repeat(ClipboardHistoryStore.MAX_TEXT_LENGTH + 1)
        store.record(atLimit, now = 1L)
        store.record(overLimit, now = 2L)
        assertEquals(listOf(atLimit), store.recentEntries().map { it.text })
        assertEquals(FavoriteAddResult.IGNORED, store.addFavorite(""))
        assertEquals(FavoriteAddResult.IGNORED, store.addFavorite("   \n\t "))
        assertEquals(FavoriteAddResult.IGNORED, store.addFavorite(overLimit))
        assertEquals(FavoriteAddResult.ADDED, store.addFavorite(atLimit))
        store.close()
    }

    @Test
    fun v2FormatPersistsRecentAndFavoritesWithNewlinesAndUnicode() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val store = ClipboardHistoryStore.load(file)
            val multiline = "第一行\n第二行\t带制表符 😀"
            store.record("plain", now = 1L)
            store.record(multiline, now = 2L)
            store.addFavorite("fav 1\nline 2", now = 10L)
            store.addFavorite("fav 2", now = 20L)
            store.close()

            val reloaded = ClipboardHistoryStore.load(file)
            assertEquals(listOf(multiline, "plain"), reloaded.recentEntries().map { it.text })
            assertEquals(listOf("fav 1\nline 2", "fav 2"), reloaded.favoriteEntries().map { it.text })
            assertEquals(multiline, reloaded.mostRecentText())
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun legacyV1FileMigratesPinnedItemsIntoFavoritesAndEnforcesLimits() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val encoder = Base64.getEncoder()
            val oversized = "x".repeat(ClipboardHistoryStore.MAX_TEXT_LENGTH + 1)
            file.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.appendLine("v1")
                writer.appendLine("${encoder.encodeToString(oversized.toByteArray(Charsets.UTF_8))}\t999\t0")
                for (i in 0 until ClipboardHistoryStore.MAX_ENTRIES + 4) {
                    val encoded = encoder.encodeToString("item $i".toByteArray(Charsets.UTF_8))
                    val pinned = if (i == 1 || i == 3) 1 else 0
                    writer.appendLine("$encoded\t${200 - i}\t$pinned")
                }
            }

            val reloaded = ClipboardHistoryStore.load(file)
            assertEquals(ClipboardHistoryStore.MAX_ENTRIES, reloaded.recentEntries().size)
            assertEquals(
                (0 until ClipboardHistoryStore.MAX_ENTRIES).map { "item $it" },
                reloaded.recentEntries().map { it.text },
            )
            assertEquals(listOf("item 1", "item 3"), reloaded.favoriteEntries().map { it.text })
            reloaded.close()

            // Legacy v1 file is automatically rewritten in canonical v2 format on flush.
            assertEquals("v2", file.readLines(Charsets.UTF_8).firstOrNull())
        } finally {
            file.delete()
        }
    }

    @Test
    fun loadAsyncAutoUpgradesLegacyV1FileToV2WhileReadEntriesStaysReadOnly() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val encoder = Base64.getEncoder()
            file.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.appendLine("v1")
                writer.appendLine("${encoder.encodeToString("alpha".toByteArray(Charsets.UTF_8))}\t200\t1")
                writer.appendLine("${encoder.encodeToString("beta".toByteArray(Charsets.UTF_8))}\t100\t0")
            }

            // Read-only Settings inspection must not mutate disk format.
            assertEquals(listOf("alpha", "alpha", "beta"), ClipboardHistoryStore.readEntries(file).map { it.text })
            assertEquals("v1", file.readLines(Charsets.UTF_8).firstOrNull())

            var deferredLoad: Runnable? = null
            val live = ClipboardHistoryStore.loadAsync(
                file = file,
                executor = { runnable -> deferredLoad = runnable },
            )
            live.close()
            deferredLoad?.run()

            assertEquals("v2", file.readLines(Charsets.UTF_8).firstOrNull())
            val reopened = ClipboardHistoryStore.load(file)
            assertEquals(listOf("alpha", "beta"), reopened.recentEntries().map { it.text })
            assertEquals(listOf("alpha"), reopened.favoriteEntries().map { it.text })
            reopened.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun clearAllRemovesBothRecentAndFavoritesAndDiskFile() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val store = ClipboardHistoryStore.load(file)
            store.record("recent", now = 1L)
            store.addFavorite("fav", now = 2L)
            store.close()

            assertEquals(2, ClipboardHistoryStore.readEntries(file).size)

            val live = ClipboardHistoryStore.load(file)
            assertTrue(live.clearAll())
            assertTrue(live.recentEntries().isEmpty())
            assertTrue(live.favoriteEntries().isEmpty())
            assertFalse(file.exists())
            live.close()
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun closeBeforeAsyncHydrationPreservesDiskHistoryAndMergesNewRecord() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val seed = ClipboardHistoryStore.load(file)
            seed.record("old-recent", now = 1L)
            seed.addFavorite("old-fav", now = 2L)
            seed.close()

            var deferredLoad: Runnable? = null
            val live = ClipboardHistoryStore.loadAsync(
                file = file,
                executor = { runnable -> deferredLoad = runnable },
            )
            // Record a new clip and close BEFORE async load finishes.
            live.record("new-recent", now = 3L)
            live.close()

            // Disk must NOT be overwritten with only the single pre-hydration record.
            val beforeHydrate = ClipboardHistoryStore.readEntries(file)
            assertEquals(listOf("old-fav", "old-recent"), beforeHydrate.map { it.text })

            // Once the queued async load completes, it merges disk + new record and flushes.
            deferredLoad?.run()
            val afterHydrate = ClipboardHistoryStore.load(file)
            assertEquals(listOf("new-recent", "old-recent"), afterHydrate.recentEntries().map { it.text })
            assertEquals(listOf("old-fav"), afterHydrate.favoriteEntries().map { it.text })
            afterHydrate.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun preHydrationDeleteAndTabClearAreNotResurrectedOnLoad() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val seed = ClipboardHistoryStore.load(file)
            seed.record("keep-me", now = 1L)
            seed.record("delete-me", now = 2L)
            seed.addFavorite("fav-1", now = 3L)
            seed.close()

            var deferredLoad: Runnable? = null
            val live = ClipboardHistoryStore.loadAsync(
                file = file,
                executor = { runnable -> deferredLoad = runnable },
            )
            live.deleteRecent("delete-me")
            live.clearFavorites()
            deferredLoad?.run()

            assertEquals(listOf("keep-me"), live.recentEntries().map { it.text })
            assertTrue(live.favoriteEntries().isEmpty())
            live.close()

            val reloaded = ClipboardHistoryStore.load(file)
            assertEquals(listOf("keep-me"), reloaded.recentEntries().map { it.text })
            assertTrue(reloaded.favoriteEntries().isEmpty())
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun readIntoHandlesUtf8BomAndLeadingBlankLinesForV2() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val encoder = Base64.getEncoder()
            val fav = encoder.encodeToString("fav-bom".toByteArray(Charsets.UTF_8))
            val rec = encoder.encodeToString("rec-bom".toByteArray(Charsets.UTF_8))
            file.writeText(
                "\uFEFF\n\nv2\nF\t$fav\t200\nR\t$rec\t100\n",
                Charsets.UTF_8,
            )

            val reloaded = ClipboardHistoryStore.load(file)
            assertEquals(listOf("fav-bom"), reloaded.favoriteEntries().map { it.text })
            assertEquals(listOf("rec-bom"), reloaded.recentEntries().map { it.text })
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun unknownOrFutureVersionHeaderIsNotTreatedAsLegacyMigrationOrOverwritten() {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        try {
            val encoder = Base64.getEncoder()
            val payload = encoder.encodeToString("future-item".toByteArray(Charsets.UTF_8))
            val futureContent = "v3\nF\t$payload\t200\n"
            file.writeText(futureContent, Charsets.UTF_8)

            val store = ClipboardHistoryStore.load(file)
            assertTrue(store.recentEntries().isEmpty())
            assertTrue(store.favoriteEntries().isEmpty())
            store.close()

            // Must NOT mark dirty and overwrite or delete the future-version file.
            assertTrue(file.exists())
            assertEquals(futureContent, file.readText(Charsets.UTF_8))
        } finally {
            file.delete()
        }
    }

    @Test
    fun mergeLoadedPreservesPreHydrationFavoriteAppendOrderAndRejectsOversizedBase64() {
        val file = File.createTempFile("clipboard-merge-fav", ".tsv").apply { delete() }
        try {
            val seed = ClipboardHistoryStore.load(file)
            seed.addFavorite("disk-fav-1", now = 10L)
            seed.addFavorite("disk-fav-2", now = 20L)
            seed.close()

            var deferredLoad: Runnable? = null
            val live = ClipboardHistoryStore.loadAsync(
                file = file,
                executor = { runnable -> deferredLoad = runnable },
            )
            live.addFavorite("new-fav-1", now = 30L)
            live.addFavorite("new-fav-2", now = 40L)
            deferredLoad?.run()

            assertEquals(
                listOf("disk-fav-1", "disk-fav-2", "new-fav-1", "new-fav-2"),
                live.favoriteEntries().map { it.text },
            )
            live.close()

            // Oversized Base64 payload exceeding decoded byte ceiling is skipped cleanly.
            val hugeBase64 = "A".repeat(400_000)
            file.writeText("v2\nR\t$hugeBase64\t100\n", Charsets.UTF_8)
            val guarded = ClipboardHistoryStore.load(file)
            assertTrue(guarded.recentEntries().isEmpty())
            guarded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun trimsOldestRecentWhenTotalCharsExceedBudget() {
        val store = newStore()
        val perEntry = ClipboardHistoryStore.MAX_TEXT_LENGTH
        val fits = ClipboardHistoryStore.MAX_TOTAL_CHARS / perEntry
        val total = fits + 2
        for (i in 0 until total) {
            // Exactly at the per-entry ceiling, distinct content per entry.
            store.record(i.toString().padEnd(perEntry, 'a'), now = i.toLong())
        }
        val texts = store.recentEntries().map { it.text }
        assertEquals(fits, texts.size)
        assertEquals((total - 1 downTo total - fits).map { it.toString().padEnd(perEntry, 'a') }, texts)
        assertTrue(texts.sumOf { it.length } <= ClipboardHistoryStore.MAX_TOTAL_CHARS)
        store.close()
    }
    @Test
    fun streamingV2WriteRoundTripsMaxLengthUnicodeAndSurrogateBoundaryCleanly() {
        val file = File.createTempFile("clipboard-stream-max", ".tsv").apply { delete() }
        try {
            // Build a max-length payload crossing multi-KB chunk boundaries with CJK + 4-byte emoji.
            val unit = "你好世界😀\n\t"
            val large = buildString(ClipboardHistoryStore.MAX_TEXT_LENGTH) {
                while (length + unit.length <= ClipboardHistoryStore.MAX_TEXT_LENGTH) {
                    append(unit)
                }
            }
            val store = ClipboardHistoryStore.load(file)
            store.addFavorite(large, now = 111L)
            store.record(large, now = 222L)
            store.close()

            assertEquals("v2", file.bufferedReader(Charsets.UTF_8).use { it.readLine() })
            val reloaded = ClipboardHistoryStore.load(file)
            assertEquals(listOf(large), reloaded.favoriteEntries().map { it.text })
            assertEquals(listOf(large), reloaded.recentEntries().map { it.text })
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    private fun newStore(): ClipboardHistoryStore {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        return ClipboardHistoryStore.load(file)
    }
}
