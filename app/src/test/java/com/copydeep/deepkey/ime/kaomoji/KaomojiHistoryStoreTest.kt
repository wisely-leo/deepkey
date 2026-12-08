package com.copydeep.deepkey.ime.kaomoji

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaomojiHistoryStoreTest {

    @Test
    fun orderCatalogBubblesFrequentThenRecentAndPreservesUnusedOrder() {
        val file = File.createTempFile("kaomoji-history", ".tsv").apply { delete() }
        try {
            val catalog = listOf("^_^", "O(∩_∩)O", "(T . T)", "ʕ •ᴥ•ʔ", "(°_°)")
            val store = KaomojiHistoryStore.load(file)
            assertEquals(catalog, store.orderCatalog(catalog))

            store.record("ʕ •ᴥ•ʔ", now = 1_000L)
            store.record("(°_°)", now = 2_000L)
            store.record("ʕ •ᴥ•ʔ", now = 3_000L)
            store.record("O(∩_∩)O", now = 4_000L)
            store.record("removed_entry", now = 5_000L)

            assertEquals(
                listOf("ʕ •ᴥ•ʔ", "O(∩_∩)O", "(°_°)", "^_^", "(T . T)"),
                store.orderCatalog(catalog),
            )
            store.close()

            val reloaded = KaomojiHistoryStore.load(file)
            assertEquals(
                listOf("ʕ •ᴥ•ʔ", "O(∩_∩)O", "(°_°)", "^_^", "(T . T)"),
                reloaded.orderCatalog(catalog),
            )
            reloaded.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun snapshotAndClearRemoveKaomojiHistoryOnDisk() {
        val file = File.createTempFile("kaomoji-history", ".tsv").apply { delete() }
        try {
            val store = KaomojiHistoryStore.load(file)
            store.record("(=^x^=)", now = 1_000L)
            store.record("(=^x^=)", now = 2_000L)
            store.record("^_^", now = 3_000L)
            store.close()

            assertEquals(
                listOf("(=^x^=)" to 2, "^_^" to 1),
                KaomojiHistoryStore.readSnapshot(file),
            )

            val live = KaomojiHistoryStore.load(file)
            assertTrue(live.clear())
            assertTrue(live.snapshot().isEmpty())
            assertFalse(file.exists())
            live.close()
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }
}
