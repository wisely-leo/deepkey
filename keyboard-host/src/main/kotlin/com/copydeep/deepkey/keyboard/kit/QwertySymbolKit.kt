package com.copydeep.deepkey.keyboard.kit

import com.copydeep.deepkey.core.model.AccentRow
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.style.LayoutSpec

/**
 * Reusable QWERTY number & symbol page builders shared by English QWERTY,
 * Chinese QWERTY, and Chinese T9 symbol pages (including ASCII numeric-field
 * symbol fallback without any cross-pack dependency).
 */
object QwertySymbolKit {

    enum class MiddleRowStyle {
        FIVE_KEYS,
        SIX_KEYS,
    }

    val ASCII_DIGITS_ROW: List<String> = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    val ASCII_NUMBERS_ROW2: List<String> = listOf("-", "/", ":", ";", "(", ")", "$", "&", "@", "\"")
    val ASCII_NUMBERS_MIDDLE: List<String> = listOf(".", ",", "?", "!", "'")

    val ASCII_SYMBOLS_ROW1: List<String> = listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=")
    val ASCII_SYMBOLS_ROW2: List<String> = listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•")
    val ASCII_SYMBOLS_MIDDLE: List<String> = ASCII_NUMBERS_MIDDLE

    val CHINESE_NUMBERS_ROW2: List<String> = listOf("-", "/", "：", "；", "（", "）", "¥", "@", "“", "”")
    val CHINESE_NUMBERS_MIDDLE: List<String> = listOf("。", "，", "、", "？", "！", ".")

    val CHINESE_SYMBOLS_ROW1: List<String> = listOf("【", "】", "｛", "｝", "#", "%", "^", "*", "+", "=")
    val CHINESE_SYMBOLS_ROW2: List<String> = listOf("_", "—", "\\", "｜", "～", "《", "》", "$", "&", "·")
    val CHINESE_SYMBOLS_MIDDLE: List<String> = listOf("…", "，", KeyboardStrings.KAOMOJI, "？", "！", "'")

    /**
     * Builds a 4-row numbers or symbols QWERTY page from row character tables.
     * Supports 5-key (English) and 6-key (Chinese) row-3 layouts and optional
     * special-key overrides (e.g. `KAOMOJI` on Chinese symbols).
     */
    fun buildPageRows(
        plane: Plane,
        spec: LayoutSpec,
        row1Chars: List<String>,
        row2Chars: List<String>,
        row3MiddleChars: List<String>,
        middleStyle: MiddleRowStyle,
        alphaSwitchLabel: String,
        spaceLabel: String,
        returnLabel: String,
        accentLookup: (String) -> AccentRow? = { null },
        middleKeyOverride: ((index: Int, token: String, xRef: Float, widthRef: Float) -> KeySpec?)? = null,
        emojiBottomKey: Boolean = false,
    ): List<List<KeySpec>> {
        val row1 = row1Chars.mapIndexed { i, c ->
            QwertyGridKit.charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 0, accentLookup)
        }
        val row2 = row2Chars.mapIndexed { i, c ->
            QwertyGridKit.charKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 1, accentLookup)
        }

        val row3 = ArrayList<KeySpec>(row3MiddleChars.size + 2)
        row3 += when (plane) {
            Plane.SYMBOLS -> QwertyGridKit.switchNumbersKey(spec, row = 2, widthRef = spec.wideModifier)
            Plane.NUMBERS, Plane.LETTERS -> QwertyGridKit.switchSymbolsKey(spec)
        }
        val middleStartX: Float
        val middlePitch: Float
        val middleWidth: Float
        when (middleStyle) {
            MiddleRowStyle.FIVE_KEYS -> {
                middleStartX = spec.middleFiveX
                middlePitch = spec.middleFivePitch
                middleWidth = spec.middleFiveWidth
            }
            MiddleRowStyle.SIX_KEYS -> {
                middleStartX = spec.middleSixX
                middlePitch = spec.middleSixPitch
                middleWidth = spec.middleSixWidth
            }
        }
        row3MiddleChars.forEachIndexed { i, token ->
            val x = middleStartX + i * middlePitch
            val custom = middleKeyOverride?.invoke(i, token, x, middleWidth)
            row3 += custom ?: QwertyGridKit.charKey(token, x, middleWidth, 2, accentLookup)
        }
        row3 += QwertyGridKit.deleteKey(spec)

        return listOf(
            row1,
            row2,
            row3,
            QwertyGridKit.bottomRow(
                plane = plane,
                spec = spec,
                alphaSwitchLabel = alphaSwitchLabel,
                spaceLabel = spaceLabel,
                returnLabel = returnLabel,
                emojiBottomKey = emojiBottomKey,
            ),
        )
    }

    /** Standard ASCII English numbers page (`1..0`, `-/:;()$&@"`, `.,?!'`). */
    fun asciiNumberRows(
        spec: LayoutSpec,
        alphaSwitchLabel: String = KeyboardStrings.ABC,
        spaceLabel: String = KeyboardStrings.SPACE_EN,
        returnLabel: String = KeyboardStrings.RETURN_EN,
        accentLookup: (String) -> AccentRow? = { null },
        emojiBottomKey: Boolean = false,
    ): List<List<KeySpec>> = buildPageRows(
        plane = Plane.NUMBERS,
        spec = spec,
        row1Chars = ASCII_DIGITS_ROW,
        row2Chars = ASCII_NUMBERS_ROW2,
        row3MiddleChars = ASCII_NUMBERS_MIDDLE,
        middleStyle = MiddleRowStyle.FIVE_KEYS,
        alphaSwitchLabel = alphaSwitchLabel,
        spaceLabel = spaceLabel,
        returnLabel = returnLabel,
        accentLookup = accentLookup,
        emojiBottomKey = emojiBottomKey,
    )

    /** Standard ASCII English symbols page (`[]{}#%^*+=`, `_\|~<>€£¥•`, `.,?!'`). */
    fun asciiSymbolRows(
        spec: LayoutSpec,
        alphaSwitchLabel: String = KeyboardStrings.ABC,
        spaceLabel: String = KeyboardStrings.SPACE_EN,
        returnLabel: String = KeyboardStrings.RETURN_EN,
        accentLookup: (String) -> AccentRow? = { null },
        emojiBottomKey: Boolean = false,
    ): List<List<KeySpec>> = buildPageRows(
        plane = Plane.SYMBOLS,
        spec = spec,
        row1Chars = ASCII_SYMBOLS_ROW1,
        row2Chars = ASCII_SYMBOLS_ROW2,
        row3MiddleChars = ASCII_SYMBOLS_MIDDLE,
        middleStyle = MiddleRowStyle.FIVE_KEYS,
        alphaSwitchLabel = alphaSwitchLabel,
        spaceLabel = spaceLabel,
        returnLabel = returnLabel,
        accentLookup = accentLookup,
        emojiBottomKey = emojiBottomKey,
    )

    /** Standard iOS 18 Chinese 6-key numbers/punctuation page. */
    fun chineseNumberRows(
        spec: LayoutSpec,
        alphaSwitchLabel: String = KeyboardStrings.PINYIN_ZH,
        spaceLabel: String = KeyboardStrings.SPACE_ZH,
        returnLabel: String = KeyboardStrings.RETURN_ZH,
        accentLookup: (String) -> AccentRow? = StandardSymbolAccents::chineseForBase,
        emojiBottomKey: Boolean = false,
    ): List<List<KeySpec>> = buildPageRows(
        plane = Plane.NUMBERS,
        spec = spec,
        row1Chars = ASCII_DIGITS_ROW,
        row2Chars = CHINESE_NUMBERS_ROW2,
        row3MiddleChars = CHINESE_NUMBERS_MIDDLE,
        middleStyle = MiddleRowStyle.SIX_KEYS,
        alphaSwitchLabel = alphaSwitchLabel,
        spaceLabel = spaceLabel,
        returnLabel = returnLabel,
        accentLookup = accentLookup,
        emojiBottomKey = emojiBottomKey,
    )

    /** Standard iOS 18 Chinese 6-key symbols page (with kaomoji key). */
    fun chineseSymbolRows(
        spec: LayoutSpec,
        alphaSwitchLabel: String = KeyboardStrings.PINYIN_ZH,
        spaceLabel: String = KeyboardStrings.SPACE_ZH,
        returnLabel: String = KeyboardStrings.RETURN_ZH,
        accentLookup: (String) -> AccentRow? = StandardSymbolAccents::chineseForBase,
        emojiBottomKey: Boolean = false,
    ): List<List<KeySpec>> = buildPageRows(
        plane = Plane.SYMBOLS,
        spec = spec,
        row1Chars = CHINESE_SYMBOLS_ROW1,
        row2Chars = CHINESE_SYMBOLS_ROW2,
        row3MiddleChars = CHINESE_SYMBOLS_MIDDLE,
        middleStyle = MiddleRowStyle.SIX_KEYS,
        alphaSwitchLabel = alphaSwitchLabel,
        spaceLabel = spaceLabel,
        returnLabel = returnLabel,
        accentLookup = accentLookup,
        middleKeyOverride = { _, token, xRef, widthRef ->
            if (token == KeyboardStrings.KAOMOJI) {
                kaomojiKey(xRef = xRef, widthRef = widthRef)
            } else {
                null
            }
        },
        emojiBottomKey = emojiBottomKey,
    )

    /** Standard kaomoji key (`^_^`) helper used by Chinese symbol pages. */
    fun kaomojiKey(xRef: Float, widthRef: Float, row: Int = 2): KeySpec = KeySpec(
        id = "kaomoji",
        type = KeyType.KAOMOJI,
        label = KeyboardStrings.KAOMOJI,
        xRef = xRef,
        widthRef = widthRef,
        row = row,
    )
}
