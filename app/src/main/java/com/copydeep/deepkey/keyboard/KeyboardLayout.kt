package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.style.KeyboardStyles
import com.copydeep.deepkey.keyboard.style.LayoutSpec

enum class Plane { LETTERS, NUMBERS, SYMBOLS }

enum class KeyType {
    CHAR,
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
    ): List<List<KeySpec>> = when (plane) {
        Plane.LETTERS -> letterRows(layout, mode)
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
        row3 += charKey("…", spec.middleSixX, spec.middleSixWidth, 2, mode)
        row3 += charKey(
            "，",
            spec.middleSixX + spec.middleSixPitch,
            spec.middleSixWidth,
            2,
            mode,
        )
        row3 += KeySpec(
            id = "kaomoji",
            type = KeyType.KAOMOJI,
            label = "^_^",
            xRef = spec.middleSixX + 2 * spec.middleSixPitch,
            widthRef = spec.middleSixWidth,
            row = 2,
        )
        row3 += charKey(
            "？",
            spec.middleSixX + 3 * spec.middleSixPitch,
            spec.middleSixWidth,
            2,
            mode,
        )
        row3 += charKey(
            "！",
            spec.middleSixX + 4 * spec.middleSixPitch,
            spec.middleSixWidth,
            2,
            mode,
        )
        row3 += charKey(
            "'",
            spec.middleSixX + 5 * spec.middleSixPitch,
            spec.middleSixWidth,
            2,
            mode,
        )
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
        val chinese = mode == InputMode.CHINESE_PINYIN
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
