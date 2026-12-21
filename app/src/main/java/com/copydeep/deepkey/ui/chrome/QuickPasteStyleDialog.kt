package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import android.app.Dialog
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.QuickPasteStyle

/**
 * Single-select sheet for how a fresh copy is offered. Both styles share the
 * same upstream freshness/paste logic; only the presentation differs.
 */
internal object QuickPasteStyleDialog {

    private class Option(
        val style: QuickPasteStyle,
        @param:StringRes val titleRes: Int,
        @param:StringRes val subtitleRes: Int,
    )

    private val OPTIONS = listOf(
        Option(
            style = QuickPasteStyle.CANDIDATE_STRIP,
            titleRes = R.string.quick_paste_style_strip,
            subtitleRes = R.string.quick_paste_style_strip_sub,
        ),
        Option(
            style = QuickPasteStyle.CAPSULE,
            titleRes = R.string.quick_paste_style_capsule,
            subtitleRes = R.string.quick_paste_style_capsule_sub,
        ),
    )

    /** Label of [style] as shown on the settings row. */
    @StringRes
    fun titleResOf(style: QuickPasteStyle): Int = optionFor(style).titleRes

    fun show(
        activity: Activity,
        onChanged: (() -> Unit)? = null,
    ): Dialog {
        val store = KeyboardSettingsStore(activity)
        val current = store.load().quickPasteStyle
        return IosOptionSheetDialog.show(
            activity = activity,
            titleRes = R.string.quick_paste_style_title,
            subtitleRes = R.string.quick_paste_style_dialog_sub,
            mode = IosOptionSheetDialog.SelectionMode.SINGLE,
            options = OPTIONS.map { option ->
                IosOptionSheetDialog.OptionSpec(
                    titleRes = option.titleRes,
                    isChecked = { option.style == current },
                    subtitleRes = option.subtitleRes,
                    onClick = { dialog, sync ->
                        store.saveQuickPasteStyle(option.style)
                        sync()
                        onChanged?.invoke()
                        dialog.dismiss()
                    },
                )
            },
        )
    }

    private fun optionFor(style: QuickPasteStyle): Option = when (style) {
        QuickPasteStyle.CANDIDATE_STRIP -> OPTIONS[0]
        QuickPasteStyle.CAPSULE -> OPTIONS[1]
    }
}
