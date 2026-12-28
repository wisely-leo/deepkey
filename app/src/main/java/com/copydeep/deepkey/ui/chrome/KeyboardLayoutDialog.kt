package com.copydeep.deepkey.ui.chrome

import android.view.View
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.KeyboardLayoutMode
import io.github.wiselyleo.softui.SoftUi

/**
 * Single-select sheet for the 26-key keyboard layout style. [STANDARD] keeps
 * the existing keys; [FULLSCREEN] mirrors the iOS fullscreen layout (emoji
 * key plus bare globe / dismiss icons in the bottom accessory strip) and is
 * ignored by the T9 pack.
 *
 * <p>DeepKey: 弹层改为 SoftUi 单选面板（软 UI 版本），业务逻辑不变。
 */
internal object KeyboardLayoutDialog {
    private class Option(
        val mode: KeyboardLayoutMode,
        @param:StringRes val titleRes: Int,
        @param:StringRes val subtitleRes: Int,
    )

    private val STANDARD_OPTION = Option(
        mode = KeyboardLayoutMode.STANDARD,
        titleRes = R.string.keyboard_layout_standard,
        subtitleRes = R.string.keyboard_layout_standard_sub,
    )
    private val FULLSCREEN_OPTION = Option(
        mode = KeyboardLayoutMode.FULLSCREEN,
        titleRes = R.string.keyboard_layout_fullscreen,
        subtitleRes = R.string.keyboard_layout_fullscreen_sub,
    )
    private val OPTIONS = listOf(STANDARD_OPTION, FULLSCREEN_OPTION)

    /** Label of [mode] as shown on the settings row. */
    @StringRes
    fun titleResOf(mode: KeyboardLayoutMode): Int = optionFor(mode).titleRes

    /** SoftUi 单选面板；选中一项即保存并关闭。 */
    fun showSoftUi(
        anchor: View,
        onChanged: (() -> Unit)? = null,
    ) {
        val context = anchor.context
        val store = KeyboardSettingsStore(context)
        val current = store.load().keyboardLayoutMode
        val checked = OPTIONS.indexOfFirst { it.mode == current }
        SoftUi.singleChoiceDialog(
            anchor,
            context.getString(R.string.keyboard_layout_title),
            context.getString(R.string.keyboard_layout_dialog_sub),
            OPTIONS.map { option ->
                SoftUi.ChoiceOption(
                    context.getString(option.titleRes),
                    context.getString(option.subtitleRes),
                )
            }.toTypedArray(),
            checked,
            SoftUi.IntCb { index ->
                store.saveKeyboardLayoutMode(OPTIONS[index].mode)
                onChanged?.invoke()
            },
        )
    }

    /** Exhaustive so a new [KeyboardLayoutMode] cannot silently miss its row label. */
    private fun optionFor(mode: KeyboardLayoutMode): Option = when (mode) {
        KeyboardLayoutMode.STANDARD -> STANDARD_OPTION
        KeyboardLayoutMode.FULLSCREEN -> FULLSCREEN_OPTION
    }
}