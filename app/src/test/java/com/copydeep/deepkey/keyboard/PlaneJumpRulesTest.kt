package com.copydeep.deepkey.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaneJumpRulesTest {

    @Test
    fun chineseNumbersPageReturnsForTheListedKeys() {
        listOf("；", "（", "）", "@", "“", "”", "。", "，", "、", "？", "！")
            .forEach { assertTrue(it, PlaneJumpRules.charReturnsToLetters(InputMode.CHINESE_PINYIN, it)) }
    }

    @Test
    fun chineseNumbersPageKeepsUnlistedKeys() {
        listOf("：", "¥", "-", "/", ".")
            .forEach { assertFalse(it, PlaneJumpRules.charReturnsToLetters(InputMode.CHINESE_PINYIN, it)) }
    }

    @Test
    fun chineseSymbolsPageReturnsForTheListedKeys() {
        listOf(
            "【", "】", "｛", "｝", "#", "%", "^", "*", "+", "=", "_", "\\",
            "｜", "《", "》", "&", "·", "，", "？", "！", "'",
        ).forEach { assertTrue(it, PlaneJumpRules.charReturnsToLetters(InputMode.CHINESE_PINYIN, it)) }
    }

    @Test
    fun chineseSymbolsPageKeepsUnlistedKeys() {
        listOf("—", "～", "$", "…")
            .forEach { assertFalse(it, PlaneJumpRules.charReturnsToLetters(InputMode.CHINESE_PINYIN, it)) }
    }

    @Test
    fun englishReturnsUnconditionallyOnlyForApostropheBaseKey() {
        assertTrue(PlaneJumpRules.charReturnsToLetters(InputMode.ENGLISH, "'"))
        assertFalse(PlaneJumpRules.charReturnsToLetters(InputMode.ENGLISH, "’"))
        assertFalse(PlaneJumpRules.charReturnsToLetters(InputMode.ENGLISH, "!"))
        assertFalse(PlaneJumpRules.charReturnsToLetters(InputMode.ENGLISH, "."))
    }

    @Test
    fun spaceReturnsOnlyInChineseMode() {
        assertTrue(PlaneJumpRules.spaceReturnsToLetters(InputMode.CHINESE_PINYIN))
        assertFalse(PlaneJumpRules.spaceReturnsToLetters(InputMode.ENGLISH))
    }
}
