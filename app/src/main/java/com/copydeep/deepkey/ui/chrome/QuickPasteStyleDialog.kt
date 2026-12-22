package com.copydeep.deepkey.ui.chrome

import android.view.View
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.QuickPasteStyle

/**
 * Single-select sheet for how a fresh copy is offered. Both styles share the
 * same upstream freshness/paste logic; only the presentation differs.
 *
 * <p>DeepKey: 弹层改为 SoftUi 单选面板（软 UI 版本），业务逻辑不变。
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

    /** SoftUi 单选面板；选中一项即保存并关闭。 */
    fun showSoftUi(
        anchor: View,
        onChanged: (() -> Unit)? = null,
    ) {
        val context = anchor.context
        val store = KeyboardSettingsStore(context)
        val current = store.load().quickPasteStyle
        SoftUiChoicePanel.show(
            anchor = anchor,
            title = context.getString(R.string.quick_paste_style_title),
            subtitle = context.getString(R.string.quick_paste_style_dialog_sub),
            options = OPTIONS.map { option ->
                SoftUiChoiceOption(
                    title = context.getString(option.titleRes),
                    subtitle = context.getString(option.subtitleRes),
                    checked = option.style == current,
                )
            },
            onPick = { index ->
                store.saveQuickPasteStyle(OPTIONS[index].style)
                onChanged?.invoke()
            },
        )
    }

    private fun optionFor(style: QuickPasteStyle): Option = when (style) {
        QuickPasteStyle.CANDIDATE_STRIP -> OPTIONS[0]
        QuickPasteStyle.CAPSULE -> OPTIONS[1]
    }
}
