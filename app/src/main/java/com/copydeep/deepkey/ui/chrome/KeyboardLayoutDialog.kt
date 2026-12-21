package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import android.app.Dialog
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.KeyboardLayoutMode

/**
 * Single-select sheet for the 26-key keyboard layout style. [STANDARD] keeps
 * the existing keys; [FULLSCREEN] mirrors the iOS fullscreen layout (emoji
 * key plus bare globe / dismiss icons in the bottom accessory strip) and is
 * ignored by the T9 pack.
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

    fun show(
        activity: Activity,
        onChanged: (() -> Unit)? = null,
    ): Dialog {
        val store = KeyboardSettingsStore(activity)
        val current = store.load().keyboardLayoutMode
        return IosOptionSheetDialog.show(
            activity = activity,
            titleRes = R.string.keyboard_layout_title,
            subtitleRes = R.string.keyboard_layout_dialog_sub,
            mode = IosOptionSheetDialog.SelectionMode.SINGLE,
            options = OPTIONS.map { option ->
                IosOptionSheetDialog.OptionSpec(
                    titleRes = option.titleRes,
                    isChecked = { option.mode == current },
                    subtitleRes = option.subtitleRes,
                    onClick = { dialog, sync ->
                        store.saveKeyboardLayoutMode(option.mode)
                        sync()
                        onChanged?.invoke()
                        dialog.dismiss()
                    },
                )
            },
        )
    }

    /** Exhaustive so a new [KeyboardLayoutMode] cannot silently miss its row label. */
    private fun optionFor(mode: KeyboardLayoutMode): Option = when (mode) {
        KeyboardLayoutMode.STANDARD -> STANDARD_OPTION
        KeyboardLayoutMode.FULLSCREEN -> FULLSCREEN_OPTION
    }
}
