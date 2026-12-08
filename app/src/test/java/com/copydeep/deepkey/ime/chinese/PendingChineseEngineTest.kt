package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingChineseEngineTest {

    @Test
    fun buffersPinyinWithoutProducingFakeCandidates() {
        val engine = PendingChineseEngine()
        assertEquals(ComposingState("n", emptyList()), engine.input('N'))
        assertEquals(ComposingState("ni", emptyList()), engine.input('i'))
        assertNull(engine.select(0))
        assertEquals(ComposingState("n", emptyList()), engine.backspace())
        assertNull(engine.backspace())
        assertNull(engine.composing)
    }

    @Test
    fun commitReturnsRawBufferAndResets() {
        val engine = PendingChineseEngine()
        "nihao".forEach { engine.input(it) }
        assertEquals("nihao", engine.commit())
        assertNull(engine.composing)
        assertNull(engine.commit())
    }

    @Test
    fun restoreSanitizesNonLettersAndRespectsCap() {
        val engine = PendingChineseEngine()
        val state = engine.restore("Ni123 Hao!")
        assertEquals("nihao", state?.text)
        assertTrue(state?.candidates?.isEmpty() == true)

        val capped = engine.restore("a".repeat(100))
        assertEquals(64, capped?.text?.length)
    }
}
