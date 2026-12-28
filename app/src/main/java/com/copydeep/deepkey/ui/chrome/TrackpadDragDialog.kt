package com.copydeep.deepkey.ui.chrome

import android.view.View
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode
import io.github.wiselyleo.softui.SoftUi

/**
 * Single-select sheet for the space-bar trackpad drag style. The two drag
 * styles are mutually exclusive and [TrackpadDragMode.NONE] (the default)
 * keeps the original character-by-character caret movement.
 *
 * <p>DeepKey: 弹层改为 SoftUi 单选面板（软 UI 版本），业务逻辑不变。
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

    /** SoftUi 单选面板；选中一项即保存并关闭。 */
    fun showSoftUi(
        anchor: View,
        onChanged: (() -> Unit)? = null,
    ) {
        val context = anchor.context
        val store = KeyboardSettingsStore(context)
        val current = store.load().trackpadDragMode
        val checked = OPTIONS.indexOfFirst { it.mode == current }
        SoftUi.singleChoiceDialog(
            anchor,
            context.getString(R.string.trackpad_drag_title),
            context.getString(R.string.trackpad_drag_dialog_sub),
            OPTIONS.map { option ->
                SoftUi.ChoiceOption(
                    context.getString(option.titleRes),
                    context.getString(option.subtitleRes),
                )
            }.toTypedArray(),
            checked,
            SoftUi.IntCb { index ->
                store.saveTrackpadDragMode(OPTIONS[index].mode)
                onChanged?.invoke()
            },
        )
    }

    private fun optionFor(mode: TrackpadDragMode): Option = when (mode) {
        TrackpadDragMode.NONE -> NONE_OPTION
        TrackpadDragMode.DIRECT -> DIRECT_OPTION
        TrackpadDragMode.PREVIEW -> PREVIEW_OPTION
    }
}