package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chinese mode keeps Chinese/emoji/mixed cn_en/raw pinyin and hides pure English completions. */
class ChineseCandidateFilterTest {

    @Test
    fun identifiesEnglishCompletions() {
        assertTrue(RimeChineseEngine.isEnglishCandidate("platform"))
        assertTrue(RimeChineseEngine.isEnglishCandidate("PaaS"))
        assertTrue(RimeChineseEngine.isEnglishCandidate("isn't"))
        assertTrue(RimeChineseEngine.isEnglishCandidate("iOS"))
        assertTrue(RimeChineseEngine.isEnglishCandidate("go"))
    }

    @Test
    fun keepsChineseEmojiMixedPhrasesAndShortPinyin() {
        assertFalse(RimeChineseEngine.isEnglishCandidate("pa"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("p o"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("你好"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("🎉"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("P"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("P图"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("Dock栏"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("macOS版"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("Windows版"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("Cinity厅"))
        assertFalse(RimeChineseEngine.isEnglishCandidate("Eul的神圣法杖"))
    }
}
