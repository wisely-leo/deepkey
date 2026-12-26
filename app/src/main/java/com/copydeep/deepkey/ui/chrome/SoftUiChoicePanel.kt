package com.copydeep.deepkey.ui.chrome

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.wiselyleo.softui.Row
import io.github.wiselyleo.softui.SoftUi

/**
 * SoftUi 风格的单选面板：标题 + 说明 + 逐项（标题 + 副标题 + ✓）。
 *
 * <p>替代旧的 IosOptionSheetDialog 底部弹层；仅用于 KeyboardSettingsActivity 的三个选项行。
 * 交互与旧实现一致：点一项即保存并关闭（点空白处关闭，不选中任何项）。
 */
internal data class SoftUiChoiceOption(
    val title: String,
    val subtitle: String?,
    val checked: Boolean,
    /** Disabled options are dimmed and ignore taps. */
    val enabled: Boolean = true,
)

private const val DISABLED_ALPHA = 0.38f

internal object SoftUiChoicePanel {

    fun show(
        anchor: View,
        title: String,
        subtitle: String?,
        options: List<SoftUiChoiceOption>,
        onPick: (Int) -> Unit,
    ) {
        SoftUi.showPanel(anchor, title, 10f) { _, ctx, inner, _, dismiss ->
            if (!subtitle.isNullOrEmpty()) {
                val sub = SoftUi.text(ctx, subtitle, SoftUi.SUB_SIZE, SoftUi.TEXT_SECONDARY).apply {
                    gravity = Gravity.CENTER
                }
                val slp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                slp.bottomMargin = SoftUi.dp(ctx, 10f)
                inner.addView(sub, slp)
            }
            options.forEachIndexed { index, option ->
                val mark = SoftUi.text(
                    ctx,
                    if (option.checked) "✓" else "",
                    SoftUi.BODY_SIZE + 2f,
                    SoftUi.ACCENT,
                )
                val row = Row(ctx, option.title, mark, false)
                row.subtitle(option.subtitle)
                if (option.enabled) {
                    SoftUi.markPressable(row)
                    row.setOnClickListener {
                        dismiss.run()
                        onPick(index)
                    }
                } else {
                    row.alpha = DISABLED_ALPHA
                }
                inner.addView(
                    row,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        }
    }
}
