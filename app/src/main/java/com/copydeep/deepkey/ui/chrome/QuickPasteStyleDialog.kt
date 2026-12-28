package com.copydeep.deepkey.ui.chrome

import android.view.View
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.QuickPasteStyle
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import io.github.wiselyleo.softui.SoftUi

/**
 * Single-select sheet for how a fresh copy is offered. Both styles share the
 * same upstream freshness/paste logic; only the presentation differs.
 *
 * The AOSP window blur paints the whole IME window, so it cannot expose the
 * transparent header band the floating capsule needs. While that backend is
 * in force the sheet locks to the candidate strip and the capsule option is
 * shown disabled ([KeyboardBackdrop.forcesCandidateStrip]).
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
        val settings = store.load()
        val current = KeyboardBackdrop.effectiveQuickPasteStyle(settings)
        val stripForced = KeyboardBackdrop.forcesCandidateStrip(settings)
        val checked = OPTIONS.indexOfFirst { it.style == current }
        SoftUi.singleChoiceDialog(
            anchor,
            context.getString(R.string.quick_paste_style_title),
            context.getString(
                if (stripForced) {
                    R.string.quick_paste_style_dialog_sub_native
                } else {
                    R.string.quick_paste_style_dialog_sub
                },
            ),
            OPTIONS.map { option ->
                val enabled = !(stripForced && option.style == QuickPasteStyle.CAPSULE)
                SoftUi.ChoiceOption(
                    context.getString(option.titleRes),
                    context.getString(
                        if (enabled) {
                            option.subtitleRes
                        } else {
                            R.string.quick_paste_style_capsule_disabled_sub
                        },
                    ),
                    enabled,
                )
            }.toTypedArray(),
            checked,
            SoftUi.IntCb { index ->
                val style = OPTIONS[index].style
                // While the strip is forced the stored preference stays untouched,
                // so switching back to the ColorOS blur can restore a capsule.
                if (!stripForced && store.load().quickPasteStyle != style) {
                    store.saveQuickPasteStyle(style)
                }
                onChanged?.invoke()
            },
        )
    }

    private fun optionFor(style: QuickPasteStyle): Option = when (style) {
        QuickPasteStyle.CANDIDATE_STRIP -> OPTIONS[0]
        QuickPasteStyle.CAPSULE -> OPTIONS[1]
    }
}
