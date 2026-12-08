package com.copydeep.deepkey.keyboard

/**
 * iOS auto-return rules for keys on the numbers and symbols planes.
 *
 * Any character key that returns to the letters page on tap also returns when
 * one of its long-press variants is chosen (matched by the source base key).
 * Space returns only in Chinese mode (and never after a trackpad cursor drag).
 */
object PlaneJumpRules {

    /** Characters that return to the Chinese letters page after a tap or accent selection. */
    private val CHINESE_JUMP_CHARS = setOf(
        // Numbers page.
        "；", "（", "）", "@", "“", "”", "。", "，", "、", "？", "！",
        // Symbols page.
        "【", "】", "｛", "｝", "#", "%", "^", "*", "+", "=", "_", "\\",
        "｜", "《", "》", "&", "·", "'",
    )

    /** The apostrophe key's raw value and long-press base key (both EN and ZH). */
    const val APOSTROPHE_KEY = "'"

    fun charReturnsToLetters(mode: InputMode, baseKey: String): Boolean = when (mode) {
        InputMode.CHINESE_PINYIN -> baseKey in CHINESE_JUMP_CHARS
        InputMode.ENGLISH -> baseKey == APOSTROPHE_KEY
    }

    fun spaceReturnsToLetters(mode: InputMode): Boolean =
        mode == InputMode.CHINESE_PINYIN
}
