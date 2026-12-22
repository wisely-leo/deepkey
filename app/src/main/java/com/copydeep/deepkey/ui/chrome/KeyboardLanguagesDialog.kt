package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.ChineseLayout

/**
 * Grouped modal sheet for built-in keyboard options:
 * - English QWERTY is always enabled so passwords, URLs, and Latin input stay available.
 * - Simplified Chinese is 0–1 mutually exclusive between QWERTY and 9-Key (T9).
 */
internal object KeyboardLanguagesDialog {

    fun show(
        activity: Activity,
        settingsStore: KeyboardSettingsStore,
        onChanged: () -> Unit,
    ): SoftUiDialogs.Panel = SoftUiOptionSheet.show(
        activity = activity,
        titleRes = R.string.keyboards_dialog_title,
        subtitleRes = R.string.keyboards_dialog_subtitle,
        mode = SoftUiOptionSheet.SelectionMode.MULTI,
        options = listOf(
            SoftUiOptionSheet.OptionSpec(
                sectionTitleRes = R.string.keyboards_section_english,
                titleRes = R.string.english_keyboard_title,
                subtitleRes = R.string.english_keyboard_always_enabled,
                isChecked = { true },
                isEnabled = { false },
                onClick = { _, _ -> Unit },
            ),
            SoftUiOptionSheet.OptionSpec(
                sectionTitleRes = R.string.keyboards_section_chinese,
                titleRes = R.string.chinese_qwerty_keyboard_title,
                isChecked = { settingsStore.load().chineseLayout == ChineseLayout.QWERTY },
                onClick = { _, sync ->
                    val current = settingsStore.load().chineseLayout
                    settingsStore.saveChineseLayout(
                        if (current == ChineseLayout.QWERTY) null else ChineseLayout.QWERTY,
                    )
                    sync()
                    onChanged()
                },
            ),
            SoftUiOptionSheet.OptionSpec(
                titleRes = R.string.chinese_t9_keyboard_title,
                isChecked = { settingsStore.load().chineseLayout == ChineseLayout.T9 },
                onClick = { _, sync ->
                    val current = settingsStore.load().chineseLayout
                    settingsStore.saveChineseLayout(
                        if (current == ChineseLayout.T9) null else ChineseLayout.T9,
                    )
                    sync()
                    onChanged()
                },
            ),
        ),
    )
}
