package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.style.KeyboardStyles
import com.copydeep.deepkey.keyboard.style.LayoutSpec

enum class Plane { LETTERS, NUMBERS, SYMBOLS }

enum class KeyType {
    CHAR,
    /**
     * Key of the simple nine-key grid. A single tap commits the first entry of
     * [KeySpec.chars]; repeated taps inside the multi-tap window cycle through
     * the rest (a -> b -> c), like a phone keypad.
     */
    NINE_KEY,
    SHIFT,
    DELETE,
    SPACE,
    RETURN,
    SWITCH_NUMBERS,
    SWITCH_SYMBOLS,
    SWITCH_ALPHA,
    /** Toggles English and Chinese; occupies the iOS emoji-key slot. */
    LANGUAGE,
    /** Chinese symbols-page kaomoji key; opens the candidate strip. */
    KAOMOJI,
}

/**
 * A key before layout. xRef/widthRef are in reference points at 440pt width,
 * measured from the iOS 18 reference screenshots.
 */
data class KeySpec(
    val id: String,
    val type: KeyType,
    /**
     * Display label. Required for keys without [chars]. CHAR keys normally
     * derive their face from [chars]; a non-empty label can still override it
     * for display without changing the committed value.
     */
    val label: String = "",
    val chars: List<String> = emptyList(),
    val xRef: Float,
    val widthRef: Float,
    val row: Int,
    /** Fixed candidate rows keyed by the exact base character (case-sensitive). */
    val accentRows: Map<String, AccentRow> = emptyMap(),
)

object KeyboardLayout {


    /**
     * Builds the keys in the style's reference space. Portrait uses 440pt
     * directly; landscape values are the measured 715pt content block mapped
     * into the same space so KeyboardView's scaleX math stays unchanged.
     */
    fun rows(
        plane: Plane,
        mode: InputMode = InputMode.ENGLISH,
        layout: LayoutSpec,
        nineKey: Boolean = false,
    ): List<List<KeySpec>> = when (plane) {
        Plane.LETTERS -> if (nineKey) nineKeyRows(layout, mode) else letterRows(layout, mode)
        Plane.NUMBERS -> if (mode == InputMode.ENGLISH) {
            englishNumberRows(layout)
        } else {
            chineseNumberRows(layout)
        }
        Plane.SYMBOLS -> if (mode == InputMode.ENGLISH) {
            englishSymbolRows(layout)
        } else {
            chineseSymbolRows(layout)
        }
    }

    /** Compatibility overload for callers that only know the orientation. */
    fun rows(
        plane: Plane,
        mode: InputMode = InputMode.ENGLISH,
        landscape: Boolean = false,
    ): List<List<KeySpec>> =
        rows(plane, mode, KeyboardStyles.forLandscape(landscape).layout)

    /** Letters carried by each nine-key digit, in multi-tap order. */
    private val NINE_KEY_LETTERS: Map<String, List<String>> = mapOf(
        "1" to listOf("1"),
        "2" to listOf("a", "b", "c"),
        "3" to listOf("d", "e", "f"),
        "4" to listOf("g", "h", "i"),
        "5" to listOf("j", "k", "l"),
        "6" to listOf("m", "n", "o"),
        "7" to listOf("p", "q", "r", "s"),
        "8" to listOf("t", "u", "v"),
        "9" to listOf("w", "x", "y", "z"),
    )

    /**
     * Simple nine-key (phone keypad) grid: three wide digit columns over a
     * five-slot function row (123 / globe / space / return / delete). Every key
     * is positioned in the same reference space as the QWERTY rows, so the
     * existing scaleX math and row pitches stay untouched.
     */
    private fun nineKeyRows(spec: LayoutSpec, mode: InputMode): List<List<KeySpec>> {
        val gap = (spec.keyPitch - spec.keyWidth).coerceAtLeast(6f)
        val margin = spec.outerMargin
        val digitWidth = (spec.referenceWidth - margin * 2 - gap * 2) / 3f
        val functionWidth = (spec.referenceWidth - margin * 2 - gap * 4) / 5f

        fun digitX(column: Int) = margin + column * (digitWidth + gap)
        fun functionX(slot: Int) = margin + slot * (functionWidth + gap)

        fun digitKey(digit: String, row: Int, column: Int): KeySpec {
            val letters = NINE_KEY_LETTERS.getValue(digit)
            return KeySpec(
                id = "nine:$digit",
                type = KeyType.NINE_KEY,
                label = "$digit ${letters.joinToString("")}",
                chars = letters,
                xRef = digitX(column),
                widthRef = digitWidth,
                row = row,
            )
        }

        val digitRows = listOf("123", "456", "789").mapIndexed { row, digits ->
            digits.mapIndexed { column, digit -> digitKey(digit.toString(), row, column) }
        }

        val functionRow = listOf(
            KeySpec(
                id = "switch_numbers",
                type = KeyType.SWITCH_NUMBERS,
                label = "123",
                xRef = functionX(0),
                widthRef = functionWidth,
                row = 3,
            ),
            KeySpec(
                id = "language",
                type = KeyType.LANGUAGE,
                xRef = functionX(1),
                widthRef = functionWidth,
                row = 3,
            ),
            KeySpec(
                id = "space",
                type = KeyType.SPACE,
                label = if (mode.isChinese) "空格" else "space",
                xRef = functionX(2),
                widthRef = functionWidth,
                row = 3,
            ),
            KeySpec(
                id = "return",
                type = KeyType.RETURN,
                label = if (mode.isChinese) "换行" else "return",
                xRef = functionX(3),
                widthRef = functionWidth,
                row = 3,
            ),
            KeySpec(
                id = "delete",
                type = KeyType.DELETE,
                xRef = functionX(4),
                widthRef = functionWidth,
                row = 3,
            ),
        )

        return digitRows + listOf(functionRow)
    }

    private fun accentRow(mode: InputMode, base: String): AccentRow? = when (mode) {
        InputMode.ENGLISH -> AccentRows.forBase(base)
        InputMode.CHINESE_PINYIN -> ChineseAccentRows.forBase(base)
    }

    private fun letterKey(
        c: Char,
        x: Float,
        width: Float,
        row: Int,
        mode: InputMode,
    ): KeySpec {
        val lower = c.toString()
        val upper = c.uppercase()
        return KeySpec(
            id = "letter:$lower",
            type = KeyType.CHAR,
            chars = listOf(lower, upper),
            xRef = x,
            widthRef = width,
            row = row,
            accentRows = buildMap {
                accentRow(mode, lower)?.let { put(lower, it) }
                accentRow(mode, upper)?.let { put(upper, it) }
            },
        )
    }

    private fun charKey(
        base: String,
        x: Float,
        width: Float,
        row: Int,
        mode: InputMode,
    ): KeySpec = KeySpec(
        id = "char:$base:$row:$x",
        type = KeyType.CHAR,
        chars = listOf(base),
        xRef = x,
        widthRef = width,
        row = row,
        accentRows = accentRow(mode, base)?.let { mapOf(base to it) }.orEmpty(),
    )

    private fun letterRows(spec: LayoutSpec, mode: InputMode): List<List<KeySpec>> {
        val row1 = "qwertyuiop".mapIndexed { i, c ->
            letterKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 0, mode)
        }

        val row2 = "asdfghjkl".mapIndexed { i, c ->
            letterKey(c, spec.row2Side + i * spec.keyPitch, spec.keyWidth, 1, mode)
        }

        val row3 = mutableListOf<KeySpec>()
        row3 += KeySpec(
            id = "shift",
            type = KeyType.SHIFT,
            xRef = spec.outerMargin,
            widthRef = spec.wideModifier,
            row = 2,
        )
        "zxcvbnm".forEachIndexed { i, c ->
            row3 += letterKey(c, spec.row3LetterX + i * spec.row3LetterPitch, spec.keyWidth, 2, mode)
        }
        row3 += deleteKey(spec)

        return listOf(row1, row2, row3, bottomRow(Plane.LETTERS, mode, spec))
    }

    private fun englishNumberRows(spec: LayoutSpec): List<List<KeySpec>> {
        val row1 = "1234567890".mapIndexed { i, c ->
            charKey(c.toString(), spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 0, InputMode.ENGLISH)
        }
        val row2Chars = listOf("-", "/", ":", ";", "(", ")", "$", "&", "@", "\"")
        val row2 = row2Chars.mapIndexed { i, c ->
            charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 1, InputMode.ENGLISH)
        }

        val row3 = mutableListOf<KeySpec>()
        row3 += KeySpec(
            id = "switch_symbols",
            type = KeyType.SWITCH_SYMBOLS,
            label = "#+=",
            xRef = spec.outerMargin,
            widthRef = spec.wideModifier,
            row = 2,
        )
        val middle = listOf(".", ",", "?", "!", "'")
        middle.forEachIndexed { i, c ->
            row3 += charKey(
                c,
                spec.middleFiveX + i * spec.middleFivePitch,
                spec.middleFiveWidth,
                2,
                InputMode.ENGLISH,
            )
        }
        row3 += deleteKey(spec)

        return listOf(row1, row2, row3, bottomRow(Plane.NUMBERS, InputMode.ENGLISH, spec))
    }

    private fun chineseNumberRows(spec: LayoutSpec): List<List<KeySpec>> {
        val mode = InputMode.CHINESE_PINYIN
        val row1 = "1234567890".mapIndexed { i, c ->
            charKey(c.toString(), spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 0, mode)
        }
        val row2Chars = listOf("-", "/", "：", "；", "（", "）", "¥", "@", "“", "”")
        val row2 = row2Chars.mapIndexed { i, c ->
            charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 1, mode)
        }

        val row3 = mutableListOf<KeySpec>()
        row3 += KeySpec(
            id = "switch_symbols",
            type = KeyType.SWITCH_SYMBOLS,
            label = "#+=",
            xRef = spec.outerMargin,
            widthRef = spec.wideModifier,
            row = 2,
        )
        val middle = listOf("。", "，", "、", "？", "！", ".")
        middle.forEachIndexed { i, c ->
            row3 += charKey(
                c,
                spec.middleSixX + i * spec.middleSixPitch,
                spec.middleSixWidth,
                2,
                mode,
            )
        }
        row3 += deleteKey(spec)

        return listOf(row1, row2, row3, bottomRow(Plane.NUMBERS, mode, spec))
    }

    private fun englishSymbolRows(spec: LayoutSpec): List<List<KeySpec>> {
        val row1Chars = listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=")
        val row1 = row1Chars.mapIndexed { i, c ->
            charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 0, InputMode.ENGLISH)
        }
        val row2Chars = listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•")
        val row2 = row2Chars.mapIndexed { i, c ->
            charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 1, InputMode.ENGLISH)
        }

        val row3 = mutableListOf<KeySpec>()
        row3 += KeySpec(
            id = "switch_numbers",
            type = KeyType.SWITCH_NUMBERS,
            label = "123",
            xRef = spec.outerMargin,
            widthRef = spec.wideModifier,
            row = 2,
        )
        val middle = listOf(".", ",", "?", "!", "'")
        middle.forEachIndexed { i, c ->
            row3 += charKey(
                c,
                spec.middleFiveX + i * spec.middleFivePitch,
                spec.middleFiveWidth,
                2,
                InputMode.ENGLISH,
            )
        }
        row3 += deleteKey(spec)

        return listOf(row1, row2, row3, bottomRow(Plane.SYMBOLS, InputMode.ENGLISH, spec))
    }

    private fun chineseSymbolRows(spec: LayoutSpec): List<List<KeySpec>> {
        val mode = InputMode.CHINESE_PINYIN
        val row1Chars = listOf("【", "】", "｛", "｝", "#", "%", "^", "*", "+", "=")
        val row1 = row1Chars.mapIndexed { i, c ->
            charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 0, mode)
        }
        val row2Chars = listOf("_", "—", "\\", "｜", "～", "《", "》", "$", "&", "·")
        val row2 = row2Chars.mapIndexed { i, c ->
            charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 1, mode)
        }

        val row3 = mutableListOf<KeySpec>()
        row3 += KeySpec(
            id = "switch_numbers",
            type = KeyType.SWITCH_NUMBERS,
            label = "123",
            xRef = spec.outerMargin,
            widthRef = spec.wideModifier,
            row = 2,
        )
        val middle = listOf("…", "，", "^_^", "？", "！", "'")
        middle.forEachIndexed { i, c ->
            val x = spec.middleSixX + i * spec.middleSixPitch
            row3 += if (c == "^_^") {
                KeySpec(
                    id = "kaomoji",
                    type = KeyType.KAOMOJI,
                    label = c,
                    xRef = x,
                    widthRef = spec.middleSixWidth,
                    row = 2,
                )
            } else {
                charKey(c, x, spec.middleSixWidth, 2, mode)
            }
        }
        row3 += deleteKey(spec)

        return listOf(row1, row2, row3, bottomRow(Plane.SYMBOLS, mode, spec))
    }

    private fun deleteKey(spec: LayoutSpec) = KeySpec(
        id = "delete",
        type = KeyType.DELETE,
        xRef = spec.row3DeleteX,
        widthRef = spec.row3DeleteWidth,
        row = 2,
    )

    private fun bottomRow(plane: Plane, mode: InputMode, spec: LayoutSpec): List<KeySpec> {
        val chinese = mode.isChinese
        val left = when (plane) {
            Plane.LETTERS -> KeySpec(
                id = "switch_numbers",
                type = KeyType.SWITCH_NUMBERS,
                label = "123",
                xRef = spec.outerMargin,
                widthRef = spec.bottomLeftWidth,
                row = 3,
            )
            Plane.NUMBERS, Plane.SYMBOLS -> KeySpec(
                id = "switch_alpha",
                type = KeyType.SWITCH_ALPHA,
                label = if (chinese) "拼音" else "ABC",
                xRef = spec.outerMargin,
                widthRef = spec.bottomLeftWidth,
                row = 3,
            )
        }
        return listOf(
            left,
            KeySpec(
                id = "language",
                type = KeyType.LANGUAGE,
                xRef = spec.bottomLanguageX,
                widthRef = spec.bottomLanguageWidth,
                row = 3,
            ),
            KeySpec(
                id = "space",
                type = KeyType.SPACE,
                label = if (chinese) "空格" else "space",
                xRef = spec.bottomSpaceX,
                widthRef = spec.bottomSpaceWidth,
                row = 3,
            ),
            KeySpec(
                id = "return",
                type = KeyType.RETURN,
                label = if (chinese) "换行" else "return",
                xRef = spec.bottomReturnX,
                widthRef = spec.bottomReturnWidth,
                row = 3,
            ),
        )
    }
}
