package com.copydeep.deepkey

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.ime.emoji.EmojiRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Guards the packaged Unicode emoji list, iOS 18 grouping, and glyph filter. */
@RunWith(AndroidJUnit4::class)
class EmojiAssetsTest {

    @Test
    fun packagedEmojiListLoadsInIosCategoriesAndStartsWithASmiley() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val data = EmojiRepository.load(context)
        assertTrue("unexpected emoji count ${data.size}", data.size >= 1800)
        assertEquals(EmojiCategory.CATALOG, data.sections.map { it.category })
        assertEquals("😀", data.emoji.first())
        assertTrue(data.emoji.contains("😂"))
        assertTrue(data.emoji.contains("🏳️‍🌈"))
    }
}
