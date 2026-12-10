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

    /** Nine-key `选拼音` key: cycles the pinyin reading of the digit buffer. */
    T9_PINYIN,

    /** Nine-key emoji key; opens the emoji full page. */
    EMOJI_PAGE,

    /** Nine-key `ABC` key; switches back to the ten-column QWERTY letters plane. */
    KEYBOARD_STYLE,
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
    /**
     * Extra chars a repeated tap on this key cycles through (the nine-key
     * punctuation key). Empty means the key commits once, like every other
     * CHAR key; the first entry doubles as the key's base character.
     */
    val tapChars: List<String> = emptyList(),
    val xRef: Float,
    val widthRef: Float,
    val row: Int,
    /** How many key rows this key covers (nine-key Return spans two). */
    val rowSpan: Int = 1,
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
        moreSymbols: Boolean = false,
    ): List<List<KeySpec>> = when (plane) {
        Plane.LETTERS -> if (nineKey && mode.isChinese) {
            nineKeyRows(layout, mode)
        } else {
            letterRows(layout, mode)
        }
        Plane.NUMBERS -> when {
            nineKey && mode.isChinese -> numericNineKeyRows(layout)
            mode == InputMode.ENGLISH -> englishNumberRows(layout)
            else -> chineseNumberRows(layout)
        }
        Plane.SYMBOLS -> when {
            // `更多` on the numeric keypad opens the extended symbol page.
            moreSymbols && mode.isChinese -> chineseMoreSymbolRows(layout)
            mode == InputMode.ENGLISH -> englishSymbolRows(layout)
            else -> chineseSymbolRows(layout)
        }
    }

    /** Compatibility overload for callers that only know the orientation. */
    fun rows(
        plane: Plane,
        mode: InputMode = InputMode.ENGLISH,
        landscape: Boolean = false,
        moreSymbols: Boolean = false,
    ): List<List<KeySpec>> =
        rows(plane, mode, KeyboardStyles.forLandscape(landscape).layout, moreSymbols = moreSymbols)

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
     * Shared geometry for the two nine-key grids (letters and numbers): one
     * narrow helper column on each side with three equal digit columns in
     * between. Keys use the same reference space as the QWERTY rows, so the
     * existing scaleX math and row pitches stay untouched.
     */
    private class NineGrid(private val spec: LayoutSpec) {
        val gap = (spec.keyPitch - spec.keyWidth).coerceAtLeast(6f)
        val margin = spec.outerMargin
        val sideWidth = (spec.referenceWidth - margin * 2 - gap * 4) * 0.165f
        val digitWidth =
            (spec.referenceWidth - margin * 2 - gap * 4 - sideWidth * 2) / 3f

        fun columnX(column: Int): Float = when (column) {
            0 -> margin
            // The right helper column starts after the third digit column:
            // x(4) + sideWidth must land exactly on (referenceWidth - margin).
            4 -> margin + sideWidth + digitWidth * 3 + gap * 4
            else -> margin + sideWidth + gap + (column - 1) * (digitWidth + gap)
        }

        fun key(
            id: String,
            type: KeyType,
            label: String,
            column: Int,
            row: Int,
            rowSpan: Int = 1,
            widthRef: Float = if (column == 0 || column == 4) sideWidth else digitWidth,
            chars: List<String> = emptyList(),
            tapChars: List<String> = emptyList(),
            accentRows: Map<String, AccentRow> = emptyMap(),
        ): KeySpec = KeySpec(
            id = id,
            type = type,
            label = label,
            chars = chars,
            tapChars = tapChars,
            accentRows = accentRows,
            xRef = columnX(column),
            widthRef = widthRef,
            row = row,
            rowSpan = rowSpan,
        )

        /** Emoji page key; both nine-key grids expose it where QWERTY has `ABC`. */
        fun emojiKey(row: Int): KeySpec =
            key("emoji_page", KeyType.EMOJI_PAGE, "\uD83D\uDE00", 0, row)

        /** Globe: tap switches language, long-press opens the keyboard menu. */
        fun languageKey(row: Int): KeySpec = key("language", KeyType.LANGUAGE, "", 0, row)

        fun digitKey(digit: String, column: Int, row: Int): KeySpec =
            key("num:$digit", KeyType.CHAR, digit, column, row, chars = listOf(digit))
    }

    /**
     * Simple nine-key (phone keypad) grid, Chinese only: three wide digit
     * columns with the letters on their faces, plus `123`, punctuation, delete,
     * kaomoji, emoji, `选拼音`, space, globe and the two-row Return.
     */
    private fun nineKeyRows(spec: LayoutSpec, mode: InputMode): List<List<KeySpec>> {
        val grid = NineGrid(spec)

        fun letterKey(digit: String, column: Int, row: Int): KeySpec {
            val letters = NINE_KEY_LETTERS.getValue(digit)
            return grid.key(
                id = "nine:$digit",
                type = KeyType.NINE_KEY,
                // Pinyin nine-key: the face carries only the letter group, the
                // way the numeric nine-key carries only its digits.
                label = letters.joinToString("").uppercase(),
                column = column,
                row = row,
                chars = letters,
            )
        }

        val chinese = mode.isChinese
        // One key, four marks: a repeated tap cycles them, the readings row
        // above the candidates lists them and a long press opens the bubble.
        val punctuation = if (chinese) {
            listOf("\uff0c", "\u3002", "\uff1f", "\uff01")
        } else {
            listOf(",", ".", "?", "!")
        }
        val punctuationAnchor = punctuation.first()

        return listOf(
            listOf(
                grid.key("switch_numbers", KeyType.SWITCH_NUMBERS, "123", 0, 0),
                grid.key(
                    "punct",
                    KeyType.CHAR,
                    ",。?!",
                    1,
                    0,
                    chars = listOf(punctuationAnchor),
                    tapChars = punctuation,
                    accentRows = mapOf(
                        punctuationAnchor to AccentRow(
                            anchor = punctuationAnchor,
                            right = punctuation.drop(1),
                        ),
                    ),
                ),
                letterKey("2", 2, 0),
                letterKey("3", 3, 0),
                grid.key("delete", KeyType.DELETE, "", 4, 0),
            ),
            listOf(
                grid.key("switch_symbols", KeyType.SWITCH_SYMBOLS, "#@¥", 0, 1),
                letterKey("4", 1, 1),
                letterKey("5", 2, 1),
                letterKey("6", 3, 1),
                grid.key("kaomoji", KeyType.KAOMOJI, "^_^", 4, 1),
            ),
            listOf(
                grid.emojiKey(2),
                letterKey("7", 1, 2),
                letterKey("8", 2, 2),
                letterKey("9", 3, 2),
                grid.key(
                    "return",
                    KeyType.RETURN,
                    if (chinese) "前往" else "return",
                    4,
                    2,
                    rowSpan = 2,
                ),
            ),
            listOf(
                grid.languageKey(3),
                grid.key(
                    "t9_pinyin",
                    KeyType.T9_PINYIN,
                    if (chinese) "选拼音" else "Pinyin",
                    1,
                    3,
                ),
                grid.key(
                    "space",
                    KeyType.SPACE,
                    if (chinese) "空格" else "space",
                    2,
                    3,
                    widthRef = grid.digitWidth * 2 + grid.gap,
                ),
            ),
        )
    }

    /**
     * Chinese nine-key numeric pad (the `123` page): a phone dialer that keeps
     * the helper columns, so typing a number never leaves the nine-key layout.
     * `更多` opens the symbols page.
     */
    private fun numericNineKeyRows(spec: LayoutSpec): List<List<KeySpec>> {
        val grid = NineGrid(spec)
        val returnLabel = "前往"

        return listOf(
            listOf(
                grid.key("switch_alpha", KeyType.SWITCH_ALPHA, "拼音", 0, 0),
                grid.digitKey("1", 1, 0),
                grid.digitKey("2", 2, 0),
                grid.digitKey("3", 3, 0),
                grid.key("delete", KeyType.DELETE, "", 4, 0),
            ),
            listOf(
                grid.key("switch_symbols", KeyType.SWITCH_SYMBOLS, "#@¥", 0, 1),
                grid.digitKey("4", 1, 1),
                grid.digitKey("5", 2, 1),
                grid.digitKey("6", 3, 1),
                grid.key("more_symbols", KeyType.SWITCH_SYMBOLS, "更多", 4, 1),
            ),
            listOf(
                grid.emojiKey(2),
                grid.digitKey("7", 1, 2),
                grid.digitKey("8", 2, 2),
                grid.digitKey("9", 3, 2),
                grid.key("return", KeyType.RETURN, returnLabel, 4, 2, rowSpan = 2),
            ),
            listOf(
                grid.languageKey(3),
                grid.key("punct", KeyType.CHAR, ",?!", 1, 3, chars = listOf("，")),
                grid.digitKey("0", 2, 3),
                grid.key("space", KeyType.SPACE, "空格", 3, 3),
            ),
        )
    }

    /**
     * `更多` on the numeric nine-key pad: the symbol page keeps the same 5x4
     * keypad frame as the digits. The helper columns stay put (`拼音` / `#@¥` /
     * `ABC` / emoji on the left, delete / `更多` / Return on the right) and the
     * twelve cells in between carry the symbols.
     */
    private fun chineseMoreSymbolRows(spec: LayoutSpec): List<List<KeySpec>> {
        val grid = NineGrid(spec)
        val mode = InputMode.CHINESE_PINYIN
        fun symbol(face: String, column: Int, row: Int): KeySpec =
            charKey(face, grid.columnX(column), grid.digitWidth, row, mode)

        return listOf(
            listOf(
                grid.key("switch_alpha", KeyType.SWITCH_ALPHA, "拼音", 0, 0),
                symbol("¥", 1, 0),
                symbol("°C", 2, 0),
                symbol("%", 3, 0),
                grid.key("delete", KeyType.DELETE, "", 4, 0),
            ),
            listOf(
                grid.key("switch_symbols", KeyType.SWITCH_SYMBOLS, "#@¥", 0, 1),
                symbol("!", 1, 1),
                symbol("+", 2, 1),
                symbol("-", 3, 1),
                grid.key("more_symbols", KeyType.SWITCH_SYMBOLS, "更多", 4, 1),
            ),
            listOf(
                grid.key("switch_alpha_abc", KeyType.SWITCH_ALPHA, "ABC", 0, 2),
                symbol(":", 1, 2),
                symbol("/", 2, 2),
                symbol("=", 3, 2),
                grid.key("return", KeyType.RETURN, "前往", 4, 2, rowSpan = 2),
            ),
            listOf(
                grid.emojiKey(3),
                symbol(".", 1, 3),
                symbol("—", 2, 3),
                grid.key("space", KeyType.SPACE, "空格", 3, 3),
            ),
        )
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
