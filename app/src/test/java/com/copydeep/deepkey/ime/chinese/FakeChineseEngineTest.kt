package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeChineseEngineTest {

    private fun input(engine: FakeChineseEngine, text: String): ComposingState? {
        var state: ComposingState? = null
        for (letter in text) state = engine.input(letter)
        return state
    }

    @Test
    fun inputBuildsPinyinAndCandidates() {
        val engine = FakeChineseEngine()
        val state = input(engine, "ni")!!
        assertEquals("ni", state.text)
        assertEquals("你", state.candidates.first())
        assertTrue(state.candidates.contains("呢"))
        assertEquals(state, engine.composing)
    }

    @Test
    fun fullPinyinExactMatchComesFirst() {
        val engine = FakeChineseEngine()
        val state = input(engine, "nihao")!!
        assertEquals("nihao", state.text)
        assertEquals("你好", state.candidates.first())
    }

    @Test
    fun incompleteWordShowsPrefixCandidate() {
        val engine = FakeChineseEngine()
        val state = input(engine, "niha")!!
        assertEquals("你好", state.candidates.first())
    }

    @Test
    fun backspaceShrinksUntilEmpty() {
        val engine = FakeChineseEngine()
        input(engine, "nihao")

        val shorter = engine.backspace()!!
        assertEquals("niha", shorter.text)

        for (letter in "niha") engine.backspace()
        assertNull(engine.backspace())
        assertNull(engine.composing)
    }

    @Test
    fun selectingCandidateCommitsItAndClearsComposing() {
        val engine = FakeChineseEngine()
        input(engine, "ni")
        val selection = engine.select(0)!!
        assertEquals("你", selection.committed)
        assertNull(selection.state)
        assertNull(engine.composing)
        assertNull(engine.commit())
    }

    @Test
    fun restoreRebuildsTheSameComposition() {
        val engine = FakeChineseEngine()
        val expected = input(engine, "nihao")!!

        val restored = engine.restore("nihao")!!

        assertEquals(expected, restored)
        assertEquals(expected, engine.composing)
    }

    @Test
    fun restoreReplacesAnExistingBuffer() {
        val engine = FakeChineseEngine()
        input(engine, "ni")

        val restored = engine.restore("hao")!!

        assertEquals("hao", restored.text)
        assertEquals("好", restored.candidates.first())
    }

    @Test
    fun commitUsesTopCandidate() {
        val engine = FakeChineseEngine()
        input(engine, "hao")
        assertEquals("好", engine.commit())
        assertNull(engine.composing)
    }

    @Test
    fun commitFallsBackToRawPinyinWhenNothingMatches() {
        val engine = FakeChineseEngine()
        val state = input(engine, "zzz")!!
        assertTrue(state.candidates.isEmpty())
        assertEquals("zzz", engine.commit())
    }

    @Test
    fun resetClearsEverything() {
        val engine = FakeChineseEngine()
        input(engine, "nihao")
        engine.reset()
        assertNull(engine.composing)
        assertNull(engine.commit())
    }

    @Test
    fun ignoresNonLettersAndLowercasesInput() {
        val engine = FakeChineseEngine()
        assertNull(engine.input('1'))
        assertEquals("n", engine.input('N')!!.text)
        assertEquals("n", engine.input('1')!!.text)
    }
}
