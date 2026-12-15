package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import android.app.Dialog
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode

/**
 * Single-select sheet for the space-bar trackpad drag style. The two drag
 * styles are mutually exclusive and [TrackpadDragMode.NONE] (the default)
 * keeps the original character-by-character caret movement.
 */
internal object TrackpadDragDialog {

    private class Option(
        val mode: TrackpadDragMode,
        @param:StringRes val titleRes: Int,
        @param:StringRes val subtitleRes: Int,
    )

    private val OPTIONS = listOf(
        Option(
            mode = TrackpadDragMode.NONE,
            titleRes = R.string.trackpad_drag_mode_none,
            subtitleRes = R.string.trackpad_drag_mode_none_sub,
        ),
        Option(
            mode = TrackpadDragMode.DIRECT,
            titleRes = R.string.trackpad_drag_mode_direct,
            subtitleRes = R.string.trackpad_drag_mode_direct_sub,
        ),
        Option(
            mode = TrackpadDragMode.PREVIEW,
            titleRes = R.string.trackpad_drag_mode_preview,
            subtitleRes = R.string.trackpad_drag_mode_preview_sub,
        ),
    )

    /** Label of [mode] as shown on the settings row. */
    @StringRes
    fun titleResOf(mode: TrackpadDragMode): Int = optionFor(mode).titleRes

    fun show(
        activity: Activity,
        onChanged: (() -> Unit)? = null,
    ): Dialog {
        val store = KeyboardSettingsStore(activity)
        val current = store.load().trackpadDragMode
        return IosOptionSheetDialog.show(
            activity = activity,
            titleRes = R.string.trackpad_drag_title,
            subtitleRes = R.string.trackpad_drag_dialog_sub,
            mode = IosOptionSheetDialog.SelectionMode.SINGLE,
            options = OPTIONS.map { option ->
                IosOptionSheetDialog.OptionSpec(
                    titleRes = option.titleRes,
                    isChecked = { option.mode == current },
                    subtitleRes = option.subtitleRes,
                    onClick = { dialog, sync ->
                        store.saveTrackpadDragMode(option.mode)
                        sync()
                        onChanged?.invoke()
                        dialog.dismiss()
                    },
                )
            },
        )
    }

    private fun optionFor(mode: TrackpadDragMode): Option =
        OPTIONS.first { it.mode == mode }
}
