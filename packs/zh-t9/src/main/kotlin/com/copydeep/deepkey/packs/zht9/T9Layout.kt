package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.core.model.T9Page

import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.tuning.KeyboardStrings

/**
 * Pure-Kotlin key specification builder for the Chinese 9-key (T9) grid pages
 * (`LETTERS`, `NUMBERS`, `NUMBERS_MORE`) in both portrait (`440pt`) and
 * landscape (`715pt`, with the `309pt` candidate+pinyin panel between col 0
 * and col 1) reference coordinate spaces.
 *
 * Left column (col 0): `123`/`拼音`, `#@¥`, double-height Globe.
 * Middle columns (cols 1..3): 3×3 primary grid + row 3 controls/Space.
 * Right column (col 4): Delete, `^_^`/`分隔`/`更多`, double-height Return/`确认`.
 */
object T9Layout {

    const val KEY_ID_SELECT_PINYIN = "t9:select_pinyin"

    private class Columns(
        val width: Float,
        val doubleWidth: Float,
        private val colX: (Int) -> Float,
    ) {
        fun x(col: Int): Float = colX(col)
    }

    private val PORTRAIT_COLUMNS = Columns(
        width = T9Metrics.COL_WIDTH_PT,
        doubleWidth = T9Metrics.DOUBLE_COL_WIDTH_PT,
        colX = { col -> T9Metrics.OUTER_MARGIN_PT + col * T9Metrics.COL_PITCH_PT },
    )

    private val LANDSCAPE_COLUMNS = Columns(
        width = T9Metrics.LANDSCAPE_COL_WIDTH_PT,
        doubleWidth = T9Metrics.LANDSCAPE_DOUBLE_COL_WIDTH_PT,
        colX = { col ->
            if (col == 0) {
                0f
            } else {
                T9Metrics.LANDSCAPE_RIGHT_GRID_X_PT + (col - 1) * T9Metrics.LANDSCAPE_COL_PITCH_PT
            }
        },
    )

    // Verified on iOS 18.7.8 Chinese T9: Celsius emits single char U+2103 ("℃"), not two-char "°C".
    private val MORE_SYMBOLS = listOf(
        "¥", "℃", "%",
        ",", "+", "-",
        ":", "/", "=",
        ".", "_",
    )

    // Fixed 12-slot cache: 3 grid pages × 2 composing states × 2 orientations.
    private val keySpecCache = arrayOfNulls<List<KeySpec>>(12)

    /** Builds the key specs for a T9 grid page (`LETTERS`, `NUMBERS`, or `NUMBERS_MORE`). */
    fun keys(page: T9Page, composing: Boolean, landscape: Boolean = false): List<KeySpec> {
        val pageIndex = when (page) {
            T9Page.LETTERS -> 0
            T9Page.NUMBERS -> 1
            T9Page.NUMBERS_MORE -> 2
            T9Page.SYMBOLS_PRIMARY, T9Page.SYMBOLS_SECONDARY -> return emptyList()
        }
        val slot = (pageIndex shl 2) or (if (composing) 2 else 0) or (if (landscape) 1 else 0)
        keySpecCache[slot]?.let { return it }
        val cols = if (landscape) LANDSCAPE_COLUMNS else PORTRAIT_COLUMNS
        val built = when (page) {
            T9Page.LETTERS -> letterKeys(composing, cols)
            T9Page.NUMBERS -> numberKeys(composing, more = false, cols = cols)
            T9Page.NUMBERS_MORE -> numberKeys(composing, more = true, cols = cols)
            T9Page.SYMBOLS_PRIMARY, T9Page.SYMBOLS_SECONDARY -> emptyList()
        }
        keySpecCache[slot] = built
        return built
    }

    private fun letterKeys(composing: Boolean, cols: Columns): List<KeySpec> = buildList(17) {
        // Left function column (col 0)
        add(
            KeySpec(
                id = "t9:switch_numbers",
                type = KeyType.SWITCH_NUMBERS,
                label = KeyboardStrings.NUMBERS,
                xRef = cols.x(0),
                widthRef = cols.width,
                row = 0,
            ),
        )
        add(
            KeySpec(
                id = "t9:switch_symbols",
                type = KeyType.SWITCH_SYMBOLS,
                label = T9Strings.SYMBOLS,
                xRef = cols.x(0),
                widthRef = cols.width,
                row = 1,
            ),
        )
        add(
            KeySpec(
                id = "language",
                type = KeyType.LANGUAGE,
                xRef = cols.x(0),
                widthRef = cols.width,
                row = 2,
                rowSpan = 2,
            ),
        )

        // Middle 3x3: ,。?! + 8 letter keys (ABC..WXYZ)
        add(
            KeySpec(
                id = T9FlickSpec.KEY_PUNCT_ZH,
                type = KeyType.T9_PUNCT_CYCLE,
                label = ",。?!",
                chars = listOf(T9FlickSpec.ZH_PUNCT_CYCLE.first()),
                xRef = cols.x(1),
                widthRef = cols.width,
                row = 0,
            ),
        )
        add(t9LetterKey(2, "ABC", col = 2, row = 0, cols = cols))
        add(t9LetterKey(3, "DEF", col = 3, row = 0, cols = cols))
        add(t9LetterKey(4, "GHI", col = 1, row = 1, cols = cols))
        add(t9LetterKey(5, "JKL", col = 2, row = 1, cols = cols))
        add(t9LetterKey(6, "MNO", col = 3, row = 1, cols = cols))
        add(t9LetterKey(7, "PQRS", col = 1, row = 2, cols = cols))
        add(t9LetterKey(8, "TUV", col = 2, row = 2, cols = cols))
        add(t9LetterKey(9, "WXYZ", col = 3, row = 2, cols = cols))

        // Row 3 middle: 选拼音 (1 col) + 空格/选定 (2 cols)
        add(
            KeySpec(
                id = KEY_ID_SELECT_PINYIN,
                type = KeyType.T9_PINYIN_SELECT,
                label = T9Strings.PINYIN_SELECT,
                xRef = cols.x(1),
                widthRef = cols.width,
                row = 3,
            ),
        )
        add(
            KeySpec(
                id = "space",
                type = KeyType.SPACE,
                label = KeyboardStrings.CHINESE.spaceLabel(composing),
                xRef = cols.x(2),
                widthRef = cols.doubleWidth,
                row = 3,
            ),
        )

        // Right function column (col 4)
        add(
            KeySpec(
                id = "delete",
                type = KeyType.DELETE,
                xRef = cols.x(4),
                widthRef = cols.width,
                row = 0,
            ),
        )
        add(
            if (composing) {
                KeySpec(
                    id = "t9:delimiter",
                    type = KeyType.T9_DELIMITER,
                    label = T9Strings.DELIMITER,
                    xRef = cols.x(4),
                    widthRef = cols.width,
                    row = 1,
                )
            } else {
                KeySpec(
                    id = "kaomoji",
                    type = KeyType.KAOMOJI,
                    label = KeyboardStrings.KAOMOJI,
                    xRef = cols.x(4),
                    widthRef = cols.width,
                    row = 1,
                    modifierCap = true,
                )
            },
        )
        add(
            KeySpec(
                id = "return",
                type = KeyType.RETURN,
                label = KeyboardStrings.RETURN_ZH,
                xRef = cols.x(4),
                widthRef = cols.width,
                row = 2,
                rowSpan = 2,
            ),
        )
    }

    private fun numberKeys(composing: Boolean, more: Boolean, cols: Columns): List<KeySpec> = buildList(18) {
        // Left function column (col 0)
        add(
            KeySpec(
                id = "t9:switch_alpha",
                type = KeyType.SWITCH_ALPHA,
                label = KeyboardStrings.PINYIN_ZH,
                xRef = cols.x(0),
                widthRef = cols.width,
                row = 0,
            ),
        )
        add(
            KeySpec(
                id = "t9:switch_symbols",
                type = KeyType.SWITCH_SYMBOLS,
                label = T9Strings.SYMBOLS,
                xRef = cols.x(0),
                widthRef = cols.width,
                row = 1,
            ),
        )
        add(
            KeySpec(
                id = "language",
                type = KeyType.LANGUAGE,
                xRef = cols.x(0),
                widthRef = cols.width,
                row = 2,
                rowSpan = 2,
            ),
        )

        if (!more) {
            for (digit in 1..9) {
                val index = digit - 1
                val row = index / 3
                val col = 1 + (index % 3)
                val text = digit.toString()
                add(
                    KeySpec(
                        id = "t9:num:$text",
                        type = KeyType.CHAR,
                        chars = listOf(text),
                        xRef = cols.x(col),
                        widthRef = cols.width,
                        row = row,
                    ),
                )
            }
            add(
                KeySpec(
                    id = T9FlickSpec.KEY_PUNCT_NUM,
                    type = KeyType.T9_PUNCT_CYCLE,
                    label = ".,:",
                    chars = listOf(T9FlickSpec.NUM_PUNCT_CYCLE.first()),
                    xRef = cols.x(1),
                    widthRef = cols.width,
                    row = 3,
                ),
            )
            add(
                KeySpec(
                    id = "t9:num:0",
                    type = KeyType.CHAR,
                    chars = listOf("0"),
                    xRef = cols.x(2),
                    widthRef = cols.width,
                    row = 3,
                ),
            )
        } else {
            MORE_SYMBOLS.forEachIndexed { index, symbol ->
                val row = index / 3
                val col = 1 + (index % 3)
                add(
                    KeySpec(
                        id = "t9:more:$index:$symbol",
                        type = KeyType.CHAR,
                        chars = listOf(symbol),
                        xRef = cols.x(col),
                        widthRef = cols.width,
                        row = row,
                    ),
                )
            }
        }

        // Row 3 col 3: 空格 / 选定
        add(
            KeySpec(
                id = "space",
                type = KeyType.SPACE,
                label = KeyboardStrings.CHINESE.spaceLabel(composing),
                xRef = cols.x(3),
                widthRef = cols.width,
                row = 3,
            ),
        )

        // Right function column (col 4)
        add(
            KeySpec(
                id = "delete",
                type = KeyType.DELETE,
                xRef = cols.x(4),
                widthRef = cols.width,
                row = 0,
            ),
        )
        add(
            KeySpec(
                id = "t9:more",
                type = KeyType.T9_MORE,
                label = T9Strings.MORE,
                xRef = cols.x(4),
                widthRef = cols.width,
                row = 1,
            ),
        )
        add(
            KeySpec(
                id = "return",
                type = KeyType.RETURN,
                label = KeyboardStrings.RETURN_ZH,
                xRef = cols.x(4),
                widthRef = cols.width,
                row = 2,
                rowSpan = 2,
            ),
        )
    }

    private fun t9LetterKey(digit: Int, label: String, col: Int, row: Int, cols: Columns): KeySpec =
        KeySpec(
            id = T9FlickSpec.letterKeyId(digit),
            type = KeyType.T9_LETTER,
            label = label,
            chars = listOf(digit.toString()),
            xRef = cols.x(col),
            widthRef = cols.width,
            row = row,
        )
}
