package com.copydeep.deepkey.ui.chrome

import android.annotation.SuppressLint
import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.CheckBox
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.copydeep.deepkey.R
import io.github.wiselyleo.softui.Row
import io.github.wiselyleo.softui.SoftUi

/**
 * SoftUi 风格的模态选项弹层，支持单选（[SelectionMode.SINGLE]，RadioButton 语义）
 * 与多选（[SelectionMode.MULTI]，CheckBox 语义）。
 *
 * 用于 [AppLanguageDialog] 与 [KeyboardLanguagesDialog]，视觉与 [SoftUiDialogs] 一致。
 */
internal object SoftUiOptionSheet {

    enum class SelectionMode { SINGLE, MULTI }

    class OptionSpec(
        @param:StringRes val titleRes: Int,
        val isChecked: () -> Boolean,
        val isEnabled: () -> Boolean = { true },
        @param:StringRes val sectionTitleRes: Int? = null,
        @param:StringRes val subtitleRes: Int? = null,
        val onClick: (SoftUiDialogs.Panel, sync: () -> Unit) -> Unit,
    )

    private class OptionViews(
        val row: Row,
        val title: TextView,
        val mark: TextView,
        var checked: Boolean = false,
    )

    @SuppressLint("InflateParams")
    fun show(
        activity: Activity,
        @StringRes titleRes: Int,
        @StringRes subtitleRes: Int,
        mode: SelectionMode,
        options: List<OptionSpec>,
    ): SoftUiDialogs.Panel {
        val container = LinearLayout(activity).apply {
            id = R.id.option_sheet_options_container
            orientation = LinearLayout.VERTICAL
        }
        val dialog = SoftUiDialogs.sheet(
            context = activity,
            title = activity.getString(titleRes),
            subtitle = activity.getString(subtitleRes),
            maxHeightFraction = 0.70f,
        ) { body, _, _ ->
            body.addView(
                container,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val roleClassName = when (mode) {
            SelectionMode.SINGLE -> RadioButton::class.java.name
            SelectionMode.MULTI -> CheckBox::class.java.name
        }
        val rows = options.mapIndexed { index, spec ->
            spec.sectionTitleRes?.let { headerRes ->
                container.addView(createSectionHeader(activity, headerRes, index > 0))
            }
            createOptionRow(
                activity = activity,
                titleRes = spec.titleRes,
                subtitleRes = spec.subtitleRes,
                topGap = index > 0 && spec.sectionTitleRes == null,
                roleClassName = roleClassName,
            ).also { container.addView(it.row) }
        }
        fun sync() {
            for (i in options.indices) {
                applyOptionState(
                    option = rows[i],
                    checked = options[i].isChecked(),
                    enabled = options[i].isEnabled(),
                )
            }
        }
        for (i in options.indices) {
            val spec = options[i]
            rows[i].row.setOnClickListener { spec.onClick(dialog, ::sync) }
        }
        sync()
        return dialog
    }

    private fun createSectionHeader(
        activity: Activity,
        @StringRes titleRes: Int,
        topGap: Boolean,
    ): TextView {
        val dp = activity.resources.displayMetrics.density
        return TextView(activity).apply {
            setText(titleRes)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, SoftUi.SUB_SIZE)
            setTextColor(SoftUi.TEXT_SECONDARY)
            setPadding((4 * dp).toInt(), 0, (4 * dp).toInt(), (6 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (topGap) topMargin = (14 * dp).toInt()
            }
        }
    }

    private fun createOptionRow(
        activity: Activity,
        @StringRes titleRes: Int,
        @StringRes subtitleRes: Int?,
        topGap: Boolean,
        roleClassName: String,
    ): OptionViews {
        val dp = activity.resources.displayMetrics.density
        val mark = SoftUi.text(activity, "", SoftUi.BODY_SIZE + 2f, SoftUi.ACCENT).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            minWidth = (18 * dp).toInt()
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
        }
        val row = Row(activity, activity.getString(titleRes), mark, false).apply {
            if (subtitleRes != null) subtitle(activity.getString(subtitleRes))
            SoftUi.markPressable(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (topGap) topMargin = (8 * dp).toInt()
            }
        }
        val title = row.findViewById<TextView>(SoftUi.ROW_TITLE_ID)
        val option = OptionViews(row = row, title = title, mark = mark)
        ViewCompat.setAccessibilityDelegate(
            row,
            object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = roleClassName
                    info.isCheckable = true
                    info.setChecked(
                        if (option.checked) {
                            AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
                        } else {
                            AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
                        },
                    )
                }
            },
        )
        return option
    }

    private fun applyOptionState(
        option: OptionViews,
        checked: Boolean,
        enabled: Boolean,
    ) {
        option.checked = checked
        option.row.isSelected = checked
        option.row.isEnabled = enabled
        option.row.alpha = if (enabled) 1f else 0.5f
        option.title.setTextColor(if (checked) SoftUi.ACCENT else SoftUi.TEXT_PRIMARY)
        option.mark.text = if (checked) "✓" else ""
    }
}
