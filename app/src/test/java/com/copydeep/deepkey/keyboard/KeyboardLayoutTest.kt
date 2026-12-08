package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.render.KeyLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutTest {

    private fun chars(row: List<KeySpec>): List<String> =
        row.mapNotNull { it.chars.firstOrNull() }

    @Test
    fun englishLayoutIsUnchanged() {
        val numbers = KeyboardLayout.rows(Plane.NUMBERS, InputMode.ENGLISH)
        assertEquals(
            listOf("-", "/", ":", ";", "(", ")", "$", "&", "@", "\""),
            chars(numbers[1]),
        )
        assertEquals(listOf(".", ",", "?", "!", "'"), chars(numbers[2]))
        val bottom = KeyboardLayout.rows(Plane.LETTERS, InputMode.ENGLISH)[3]
        assertEquals("123", bottom[0].label)
        assertEquals(KeyType.LANGUAGE, bottom[1].type)
        assertEquals("space", bottom[2].label)
        assertEquals("return", bottom[3].label)
    }

    @Test
    fun englishApostropheUsesTheStraightKeyFaceAndValue() {
        for (plane in listOf(Plane.NUMBERS, Plane.SYMBOLS)) {
            val key = KeyboardLayout.rows(plane, InputMode.ENGLISH)
                .flatten()
                .first { it.chars.firstOrNull() == "'" }

            assertEquals("'", key.chars.first())
            assertEquals("'", KeyLabels.labelOf(key, plane, ShiftState.OFF))
            assertEquals("'", KeyLabels.displayLabelOf(key, plane, ShiftState.OFF))
        }
    }

    @Test
    fun languageKeyOccupiesTheOldEmojiSlotOnEveryPlaneAndMode() {
        for (mode in InputMode.entries) {
            for (plane in Plane.entries) {
                val bottom = KeyboardLayout.rows(plane, mode)[3]
                assertEquals("bottom row size for $plane/$mode", 4, bottom.size)
                assertEquals(KeyType.LANGUAGE, bottom[1].type)
                assertEquals("language", bottom[1].id)
            }
        }
    }

    @Test
    fun chineseLettersReuseTheEnglishPositionsButLocalizeTheBottomRow() {
        val rows = KeyboardLayout.rows(Plane.LETTERS, InputMode.CHINESE_PINYIN)
        assertEquals(4, rows.size)
        val e = rows[0].first { it.id == "letter:e" }
        assertEquals("e", e.chars[0])
        assertEquals("ē", e.accentRows["e"]!!.anchor)
        assertEquals("Ē", e.accentRows["E"]!!.anchor)

        val bottom = rows[3]
        assertEquals("123", bottom[0].label)
        assertEquals(KeyType.LANGUAGE, bottom[1].type)
        assertEquals("空格", bottom[2].label)
        assertEquals("换行", bottom[3].label)
    }

    @Test
    fun chineseNumberPlaneHasSixMiddleKeysAndTheIdeographicComma() {
        val rows = KeyboardLayout.rows(Plane.NUMBERS, InputMode.CHINESE_PINYIN)
        assertEquals(
            listOf("-", "/", "：", "；", "（", "）", "¥", "@", "“", "”"),
            chars(rows[1]),
        )
        assertEquals(
            listOf("。", "，", "、", "？", "！", "."),
            chars(rows[2]),
        )
        val ideographicComma = rows[2].first { it.chars.firstOrNull() == "、" }
        assertTrue(ideographicComma.accentRows.isEmpty())
        assertTrue(rows[2].first { it.chars.firstOrNull() == "？" }.accentRows.isNotEmpty())
        assertEquals("拼音", rows[3][0].label)
        assertEquals("空格", rows[3][2].label)
        assertEquals("换行", rows[3][3].label)
    }

    @Test
    fun chineseApostropheUsesTheStraightKeyFaceAndValue() {
        val key = KeyboardLayout.rows(Plane.SYMBOLS, InputMode.CHINESE_PINYIN)
            .flatten()
            .first { it.chars.firstOrNull() == "'" }

        assertEquals("'", key.chars.first())
        assertEquals("'", KeyLabels.labelOf(key, Plane.SYMBOLS, ShiftState.OFF))
        assertEquals("'", KeyLabels.displayLabelOf(key, Plane.SYMBOLS, ShiftState.OFF))
        assertTrue(key.accentRows.containsKey("'"))
    }

    @Test
    fun chineseSymbolPlaneHasTheKaomojiKey() {
        val rows = KeyboardLayout.rows(Plane.SYMBOLS, InputMode.CHINESE_PINYIN)
        assertEquals(
            listOf("【", "】", "｛", "｝", "#", "%", "^", "*", "+", "="),
            chars(rows[0]),
        )
        assertEquals(
            listOf("_", "—", "\\", "｜", "～", "《", "》", "$", "&", "·"),
            chars(rows[1]),
        )
        assertEquals(
            listOf("…", "，", "？", "！", "'"),
            chars(rows[2]),
        )
        val kaomoji = rows[2].first { it.id == "kaomoji" }
        assertEquals(KeyType.KAOMOJI, kaomoji.type)
        assertEquals("^_^", kaomoji.label)
        assertTrue(rows[1].first { it.chars.firstOrNull() == "\$" }.accentRows.isEmpty())
        assertTrue(rows[1].first { it.chars.firstOrNull() == "—" }.accentRows.isEmpty())
        assertTrue(rows[2].first { it.chars.firstOrNull() == "'" }.accentRows.isNotEmpty())
    }

    @Test
    fun modeDefaultsToEnglish() {
        val default = KeyboardLayout.rows(Plane.NUMBERS)
        assertEquals(
            KeyboardLayout.rows(Plane.NUMBERS, InputMode.ENGLISH).map { chars(it) },
            default.map { chars(it) },
        )
    }

    @Test
    fun portraitChineseMiddleSixKeysSpanBetweenShiftAndDelete() {
        val rows = KeyboardLayout.rows(Plane.NUMBERS, InputMode.CHINESE_PINYIN)
        val middle = rows[2].filter { it.type == KeyType.CHAR }
        assertEquals(6, middle.size)
        assertEquals(62.8f, middle.first().xRef, 0.01f)
        assertEquals(47.4f, middle.first().widthRef, 0.01f)
        assertEquals(53.4f, middle[1].xRef - middle[0].xRef, 0.01f)

        val left = rows[2].first()
        val delete = rows[2].first { it.type == KeyType.DELETE }
        assertEquals(KeyType.SWITCH_SYMBOLS, left.type)
        assertTrue(middle.first().xRef > left.xRef + left.widthRef)
        assertTrue(middle.last().xRef + middle.last().widthRef < delete.xRef)
        assertEquals(
            "the six keys stay evenly centered between the page switch and Delete",
            middle.first().xRef - (left.xRef + left.widthRef),
            delete.xRef - (middle.last().xRef + middle.last().widthRef),
            0.1f,
        )
    }

    @Test
    fun landscapeUsesTheMeasuredReferenceGeometry() {
        val letters = KeyboardLayout.rows(Plane.LETTERS, InputMode.ENGLISH, landscape = true)
        val top = letters[0]
        assertEquals(10, top.size)
        assertEquals(0f, top.first().xRef, 0.001f)
        assertEquals(41.04f, top.first().widthRef, 0.001f)
        assertEquals(44.328f, top[1].xRef - top[0].xRef, 0.001f)
        assertTrue(top.last().xRef + top.last().widthRef <= 440f)

        val shift = letters[2].first { it.type == KeyType.SHIFT }
        val delete = letters[2].first { it.type == KeyType.DELETE }
        assertEquals(53.97f, shift.widthRef, 0.001f)
        assertEquals(54.58f, delete.widthRef, 0.001f)

        val englishNumbers = KeyboardLayout.rows(Plane.NUMBERS, InputMode.ENGLISH, landscape = true)
        val englishMiddle = englishNumbers[2].filter { it.type == KeyType.CHAR }
        assertEquals(5, englishMiddle.size)
        assertEquals(66.46f, englishMiddle.first().xRef, 0.001f)
        assertEquals(58.58f, englishMiddle.first().widthRef, 0.001f)

        val chineseNumbers = KeyboardLayout.rows(Plane.NUMBERS, InputMode.CHINESE_PINYIN, landscape = true)
        val chineseMiddle = chineseNumbers[2].filter { it.type == KeyType.CHAR }
        assertEquals(6, chineseMiddle.size)
        assertEquals(61.78f, chineseMiddle.first().xRef, 0.001f)
        assertEquals(49.91f, chineseMiddle.first().widthRef, 0.001f)

        val bottom = letters[3]
        assertEquals(39.81f, bottom[0].widthRef, 0.001f)
        assertEquals(39.81f, bottom[1].widthRef, 0.001f)
        assertEquals(262.77f, bottom[2].widthRef, 0.001f)
        assertEquals(84.3f, bottom[3].widthRef, 0.001f)
        assertTrue(bottom.last().xRef + bottom.last().widthRef <= 440f)
    }
}
