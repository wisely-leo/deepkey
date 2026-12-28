package com.copydeep.deepkey.ime.emoji

import com.copydeep.deepkey.core.model.EmojiCategory
import com.copydeep.deepkey.core.model.EmojiData
import com.copydeep.deepkey.core.model.EmojiSection
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiRepositoryCacheTest {

    @Test
    fun cacheRoundTripsPreservingCategoryOrderAndInvalidatesOnKeyChangeOrCorruption() {
        val dir = Files.createTempDirectory("emoji-cache-test").toFile()
        try {
            val file = File(dir, "filtered_v1.tsv")
            val data = EmojiData(
                listOf(
                    EmojiSection(EmojiCategory.SMILEYS_PEOPLE, listOf("😀", "😂")),
                    EmojiSection(EmojiCategory.FLAGS, listOf("🇨🇳", "🇯🇵")),
                ),
            )
            val key = "#v1\tfingerprint-a\t13:1.4.1\t100:1,0:0,200:2"

            assertTrue(EmojiRepository.writeCache(file, key, data))
            val loaded = EmojiRepository.readCache(file, key)
            assertNotNull(loaded)
            assertEquals(data, loaded)

            // Key mismatch (e.g. OTA fingerprint or font mtime changed) invalidates cache.
            assertNull(EmojiRepository.readCache(file, "#v1\tfingerprint-b\t13:1.4.1\t100:1,0:0,200:2"))
            assertNull(EmojiRepository.readCache(file, "#v1\tfingerprint-a\t14:1.4.2\t100:1,0:0,200:2"))
            assertNull(EmojiRepository.readCache(file, "#v1\tfingerprint-a\t13:1.4.1\t100:99,0:0,200:2"))

            // Corrupted body falls back cleanly to null.
            file.writeText("$key\nNOT_A_CATEGORY\t😀\n", Charsets.UTF_8)
            assertNull(EmojiRepository.readCache(file, key))

            // Empty body falls back cleanly to null.
            file.writeText("$key\n", Charsets.UTF_8)
            assertNull(EmojiRepository.readCache(file, key))
        } finally {
            dir.deleteRecursively()
        }
    }
}
