package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import com.copydeep.deepkey.R

/**
 * Displays an iOS-styled modal selection sheet allowing the user to keep the
 * app UI aligned with the system language or override it explicitly.
 */
internal object AppLanguageDialog {

    fun show(
        activity: Activity,
        onLanguageApplied: (() -> Unit)? = null,
    ): SoftUiDialogs.Panel {
        val current = AppLanguageManager.getSelected(activity)
        return SoftUiOptionSheet.show(
            activity = activity,
            titleRes = R.string.app_language_dialog_title,
            subtitleRes = R.string.app_language_dialog_subtitle,
            mode = SoftUiOptionSheet.SelectionMode.SINGLE,
            options = AppLanguage.entries.map { option ->
                SoftUiOptionSheet.OptionSpec(
                    titleRes = option.titleRes,
                    isChecked = { option == current },
                    onClick = { dialog, _ ->
                        dialog.dismiss()
                        AppLanguageManager.setSelected(activity, option, onLanguageApplied)
                    },
                )
            },
        )
    }
}
