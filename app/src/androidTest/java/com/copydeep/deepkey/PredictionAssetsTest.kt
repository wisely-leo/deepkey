package com.copydeep.deepkey

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Guards the packaged prediction assets and their plain-TSV format. */
@RunWith(AndroidJUnit4::class)
class PredictionAssetsTest {

    @Test
    fun packagedLexiconCompletesAndPredicts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lexicon = AssetLexicon.load(context)

        val completions = lexicon.completions("hel", 20).map { it.word }
        assertTrue("hello missing from $completions", completions.contains("hello"))

        val nextWords = lexicon.nextWords("i", 20).map { it.word }
        assertFalse("no bigrams for 'i'", nextWords.isEmpty())
        assertTrue("expected a common 'I ...' bigram in $nextWords", nextWords.contains("have"))
    }
}
