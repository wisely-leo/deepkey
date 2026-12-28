package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.keyboard.theme.KeyboardTheme

/**
 * Palette owned by `:packs:zh-t9` for the landscape split-pane candidate grid
 * and vertical pinyin column, derived cleanly from [KeyboardTheme.isDark]
 * without polluting core [KeyboardTheme] with pack-specific tokens.
 */
internal data class T9ThemeColors(
    val landscapeFirstCandidate: Int,
    val landscapePinyinSelected: Int,
    val landscapePinyinUnselected: Int,
    val landscapeVerticalDivider: Int,
    val landscapeHorizontalDivider: Int,
) {
    companion object {
        val Light = T9ThemeColors(
            landscapeFirstCandidate = 0xFFE1E3E8.toInt(),
            landscapePinyinSelected = 0xFF007AFF.toInt(),
            landscapePinyinUnselected = 0xFF707A8C.toInt(),
            landscapeVerticalDivider = 0xFF8C8C8C.toInt(),
            landscapeHorizontalDivider = 0xFF8C8C8C.toInt(),
        )

        val Dark = T9ThemeColors(
            landscapeFirstCandidate = 0xFF3C3C41.toInt(),
            landscapePinyinSelected = 0xFFFFFFFF.toInt(),
            landscapePinyinUnselected = 0xFFC3C3C3.toInt(),
            landscapeVerticalDivider = 0xFF202020.toInt(),
            landscapeHorizontalDivider = 0xFF121213.toInt(),
        )

        fun from(theme: KeyboardTheme): T9ThemeColors =
            if (theme.isDark) Dark else Light
    }
}
