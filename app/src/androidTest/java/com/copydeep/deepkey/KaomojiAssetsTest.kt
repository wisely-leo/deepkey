package com.copydeep.deepkey

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.kaomoji.KaomojiRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Guards the packaged curated kaomoji list. */
@RunWith(AndroidJUnit4::class)
class KaomojiAssetsTest {

    @Test
    fun packagedKaomojiListLoadsAsSingleLineEntries() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val list = KaomojiRepository.load(context)
        assertEquals("unexpected kaomoji count ${list.size}", 78, list.size)
        assertTrue(
            list.all {
                it.isNotBlank() &&
                    '\n' !in it &&
                    '\t' !in it &&
                    '\u200B' !in it &&
                    '\uFEFF' !in it
            },
        )
    }
}
