package com.copydeep.deepkey.ime.clipboard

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
    fun keepsOnlySixRecentEntriesAndNeverAffectsFavorites() {
        val store = newStore()
        assertEquals(FavoriteAddResult.ADDED, store.addFavorite("saved email", now = 1L))
        for (index in 0 until 9) store.record("entry $index", now = (index + 2).toLong())
        assertEquals(
            listOf("entry 8", "entry 7", "entry 6", "entry 5", "entry 4", "entry 3"),
            store.recentEntries().map { it.text },
        )
        assertEquals(ClipboardHistoryStore.MAX_ENTRIES, store.recentEntries().size)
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
                for (i in 0 until 8) {
                    val encoded = encoder.encodeToString("item $i".toByteArray(Charsets.UTF_8))
                    val pinned = if (i == 1 || i == 3) 1 else 0
                    writer.appendLine("$encoded\t${100 - i}\t$pinned")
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

    private fun newStore(): ClipboardHistoryStore {
        val file = File.createTempFile("clipboard-history", ".tsv").apply { delete() }
        return ClipboardHistoryStore.load(file)
    }
}
