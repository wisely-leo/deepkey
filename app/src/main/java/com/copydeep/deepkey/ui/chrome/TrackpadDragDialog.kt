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

    private val NONE_OPTION = Option(
        mode = TrackpadDragMode.NONE,
        titleRes = R.string.trackpad_drag_mode_none,
        subtitleRes = R.string.trackpad_drag_mode_none_sub,
    )
    private val DIRECT_OPTION = Option(
        mode = TrackpadDragMode.DIRECT,
        titleRes = R.string.trackpad_drag_mode_direct,
        subtitleRes = R.string.trackpad_drag_mode_direct_sub,
    )
    private val PREVIEW_OPTION = Option(
        mode = TrackpadDragMode.PREVIEW,
        titleRes = R.string.trackpad_drag_mode_preview,
        subtitleRes = R.string.trackpad_drag_mode_preview_sub,
    )
    private val OPTIONS = listOf(NONE_OPTION, DIRECT_OPTION, PREVIEW_OPTION)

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

    private fun optionFor(mode: TrackpadDragMode): Option = when (mode) {
        TrackpadDragMode.NONE -> NONE_OPTION
        TrackpadDragMode.DIRECT -> DIRECT_OPTION
        TrackpadDragMode.PREVIEW -> PREVIEW_OPTION
    }
}
