package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.render.KeyLabels
import com.copydeep.deepkey.keyboard.style.KeyboardStyles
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

    @Test
    fun nineKeyGridStaysInsideTheContentBox() {
        val layout = KeyboardStyles.forLandscape(false).layout
        val right = layout.referenceWidth - layout.outerMargin
        val rows = KeyboardLayout.rows(Plane.LETTERS, InputMode.CHINESE_PINYIN, layout, nineKey = true)
        assertEquals("row count", 4, rows.size)
        for (key in rows.flatten()) {
            assertTrue(
                "${key.id} starts before the margin: ${key.xRef}",
                key.xRef >= layout.outerMargin - 0.01f,
            )
            assertTrue(
                "${key.id} overflows the content box: ${key.xRef + key.widthRef} > $right",
                key.xRef + key.widthRef <= right + 0.01f,
            )
        }
        // The right helper column must really be on screen: delete, ^_^ and the
        // two-row Return live there.
        assertEquals(KeyType.DELETE, rows[0].last().type)
        assertEquals(KeyType.RETURN, rows[2].last().type)
        assertEquals("rowSpan", 2, rows[2].last().rowSpan)
        // The bottom row ends next to the spanned Return, never under it.
        assertTrue(rows[3].none { it.type == KeyType.RETURN })
        // Pinyin nine-key faces carry letters only: digits belong to the
        // numeric keypad.
        val digits = rows.flatten().filter { it.type == KeyType.NINE_KEY }
        assertEquals(8, digits.size)
        assertTrue(
            "digit key faces must not show numbers: ${digits.map { it.label }}",
            digits.all { key -> key.label.none { it.isDigit() } },
        )
    }

    @Test
    fun englishKeepsQwertyEvenWithNineKeyEnabled() {
        val layout = KeyboardStyles.forLandscape(false).layout
        for (plane in Plane.entries) {
            val nine = KeyboardLayout.rows(plane, InputMode.ENGLISH, layout, nineKey = true)
            val qwerty = KeyboardLayout.rows(plane, InputMode.ENGLISH, layout, nineKey = false)
            assertEquals("$plane rows", qwerty.size, nine.size)
            assertEquals(
                "$plane keys stay QWERTY",
                qwerty.flatten().map { it.id },
                nine.flatten().map { it.id },
            )
        }
    }

    @Test
    fun chineseNineKeyNumericPadIsAPhoneDialer() {
        val layout = KeyboardStyles.forLandscape(false).layout
        val rows = KeyboardLayout.rows(Plane.NUMBERS, InputMode.CHINESE_PINYIN, layout, nineKey = true)
        assertEquals("row count", 4, rows.size)
        val digits = rows.flatten()
            .filter { it.type == KeyType.CHAR }
            .mapNotNull { key -> key.chars.firstOrNull()?.takeIf { it.length == 1 && it[0].isDigit() } }
        assertEquals(listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9"), digits.sorted())
        // 拼音 goes back to the pinyin grid, 更多 opens the symbols page.
        assertEquals(KeyType.SWITCH_ALPHA, rows[0].first().type)
        assertEquals(KeyType.SWITCH_SYMBOLS, rows[1].last().type)
        assertEquals("更多", rows[1].last().label)
        // The emoji key takes the ABC slot on both nine-key grids.
        assertEquals(KeyType.EMOJI_PAGE, rows[2].first().type)
        // Every key stays inside the content box, like the letters grid.
        val right = layout.referenceWidth - layout.outerMargin
        for (key in rows.flatten()) {
            assertTrue(
                "${key.id} overflows the content box: ${key.xRef + key.widthRef} > $right",
                key.xRef + key.widthRef <= right + 0.01f,
            )
        }
    }

    @Test
    fun numericMoreKeyOpensTheExtendedSymbolPage() {
        val layout = KeyboardStyles.forLandscape(false).layout
        val rows = KeyboardLayout.rows(
            plane = Plane.SYMBOLS,
            mode = InputMode.CHINESE_PINYIN,
            layout = layout,
            moreSymbols = true,
        )
        // Same 5x4 keypad frame as the numeric grid.
        assertEquals(4, rows.size)
        assertEquals(5, rows[0].size)
        assertEquals(5, rows[1].size)
        assertEquals(5, rows[2].size)
        assertEquals(4, rows[3].size)

        // Helper columns stay where the numeric grid puts them.
        assertEquals(KeyType.SWITCH_ALPHA, rows[0][0].type)
        assertEquals("拼音", rows[0][0].label)
        assertEquals(KeyType.DELETE, rows[0][4].type)
        assertEquals("#@¥", rows[1][0].label)
        assertEquals("更多", rows[1][4].label)
        assertEquals("ABC", rows[2][0].label)
        assertEquals(KeyType.EMOJI_PAGE, rows[3][0].type)

        // The twelve middle cells: eleven symbols plus the space bar.
        val symbols = rows
            .flatMap { row -> row.filter { it.type == KeyType.CHAR } }
            .mapNotNull { it.chars.firstOrNull() }
        assertEquals(
            listOf("¥", "°C", "%", "!", "+", "-", ":", "/", "=", ".", "—"),
            symbols,
        )
        val space = rows[3].last()
        assertEquals(KeyType.SPACE, space.type)

        // Return spans the last two rows on the right helper column.
        val returnKey = rows[2].last()
        assertEquals(KeyType.RETURN, returnKey.type)
        assertEquals(2, returnKey.rowSpan)

        val right = layout.referenceWidth - layout.outerMargin
        for (key in rows.flatten()) {
            assertTrue(
                "${key.id} overflows the content box: ${key.xRef + key.widthRef} > $right",
                key.xRef + key.widthRef <= right + 0.01f,
            )
            assertTrue(
                "${key.id} starts before the left margin: ${key.xRef}",
                key.xRef >= layout.outerMargin - 0.01f,
            )
        }

        // Without `更多` the regular Chinese symbol page is untouched.
        val plain = KeyboardLayout.rows(Plane.SYMBOLS, InputMode.CHINESE_PINYIN, layout)
        assertEquals(4, plain.size)
        assertTrue(plain.flatten().any { it.chars.firstOrNull() == "【" })
    }

    /**
     * Every letter key on the pinyin nine-key grid must carry `nine:<digit>`;
     * the service reads the digit out of that id, so a typo here silently kills
     * one key on the device.
     */
    @Test
    fun everyNineKeyCarriesItsDigit() {
        val rows = KeyboardLayout.rows(
            plane = Plane.LETTERS,
            mode = InputMode.CHINESE_PINYIN,
            layout = KeyboardStyles.forLandscape(false).layout,
            nineKey = true,
        )
        val nine = rows.flatten().filter { it.type == KeyType.NINE_KEY }
        assertEquals(
            listOf("2", "3", "4", "5", "6", "7", "8", "9"),
            nine.map { it.id.substringAfter(':') }.sorted(),
        )
        for (key in nine) {
            assertTrue("${key.id} must be nine:<2..9>", Regex("nine:[2-9]").matches(key.id))
            assertTrue("${key.id} must carry its letters", key.chars.isNotEmpty())
        }
    }

    @Test
    fun thePunctuationKeyCyclesFourChineseMarks() {
        val rows = KeyboardLayout.rows(
            plane = Plane.LETTERS,
            mode = InputMode.CHINESE_PINYIN,
            layout = KeyboardStyles.forLandscape(false).layout,
            nineKey = true,
        )
        val punct = rows.flatten().first { it.id == "punct" }
        // The face stays ",。?!" while the key commits the first mark; the
        // other three are reachable by a repeated tap, by the readings row and
        // by the long-press bubble.
        assertEquals(",。?!", punct.label)
        assertEquals(KeyType.CHAR, punct.type)
        assertEquals(listOf("，"), punct.chars)
        assertEquals(listOf("，", "。", "？", "！"), punct.tapChars)
        val bubble = punct.accentRows.getValue("，")
        assertEquals(
            listOf("，", "。", "？", "！"),
            listOf(bubble.anchor) + bubble.left + bubble.right,
        )
        assertEquals(4, bubble.size)
    }

    @Test
    fun otherNineKeyLettersDoNotCycle() {
        val rows = KeyboardLayout.rows(
            plane = Plane.LETTERS,
            mode = InputMode.CHINESE_PINYIN,
            layout = KeyboardStyles.forLandscape(false).layout,
            nineKey = true,
        )
        for (key in rows.flatten()) {
            if (key.id == "punct") continue
            assertTrue(
                "${key.id} must commit once",
                key.tapChars.isEmpty(),
            )
        }
    }
}
