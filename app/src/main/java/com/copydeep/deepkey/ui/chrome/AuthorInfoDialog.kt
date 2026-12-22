package com.copydeep.deepkey.ui.chrome

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import io.github.wiselyleo.softui.SoftUi

/**
 * SoftUi 风格作者信息弹层：作者、邮箱、GitHub、B 站、个人说明等。
 * 各行仅展示（不可点击），长按复制对应值。
 */
internal object AuthorInfoDialog {

    private data class AuthorRowSpec(
        @param:IdRes val rowId: Int,
        @param:IdRes val valueId: Int,
        @param:StringRes val labelRes: Int,
        @param:StringRes val valueRes: Int,
    )

    private val ROWS = listOf(
        AuthorRowSpec(
            rowId = R.id.author_row_name,
            valueId = R.id.author_value_name,
            labelRes = R.string.author_info_name_label,
            valueRes = R.string.author_info_name_value,
        ),
        AuthorRowSpec(
            rowId = R.id.author_row_email,
            valueId = R.id.author_value_email,
            labelRes = R.string.author_info_email_label,
            valueRes = R.string.author_info_email_value,
        ),
        AuthorRowSpec(
            rowId = R.id.author_row_github,
            valueId = R.id.author_value_github,
            labelRes = R.string.author_info_github_label,
            valueRes = R.string.author_info_github_value,
        ),
        AuthorRowSpec(
            rowId = R.id.author_row_fork_name,
            valueId = R.id.author_value_fork_name,
            labelRes = R.string.author_info_fork_name_label,
            valueRes = R.string.author_info_fork_name_value,
        ),
        AuthorRowSpec(
            rowId = R.id.author_row_fork_repo,
            valueId = R.id.author_value_fork_repo,
            labelRes = R.string.author_info_fork_repo_label,
            valueRes = R.string.author_info_fork_repo_value,
        ),
        AuthorRowSpec(
            rowId = R.id.author_row_bilibili,
            valueId = R.id.author_value_bilibili,
            labelRes = R.string.author_info_bilibili_label,
            valueRes = R.string.author_info_bilibili_value,
        ),
        AuthorRowSpec(
            rowId = R.id.author_row_note,
            valueId = R.id.author_value_note,
            labelRes = R.string.author_info_note_label,
            valueRes = R.string.author_info_note_value,
        ),
    )

    fun show(context: Context): SoftUiDialogs.Panel = SoftUiDialogs.sheet(
        context = context,
        title = context.getString(R.string.author_info_title),
        subtitle = context.getString(R.string.author_info_subtitle),
        titleId = R.id.sheet_dialog_title,
        maxHeightFraction = 0.70f,
    ) { body, _, _ ->
        ROWS.forEachIndexed { index, spec ->
            if (index > 0) {
                body.addView(
                    divider(context),
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1,
                    ),
                )
            }
            body.addView(createRow(context, spec))
        }
    }

    private fun divider(context: Context): View = View(context).apply {
        setBackgroundColor(SoftUi.DIVIDER)
    }

    private fun createRow(context: Context, spec: AuthorRowSpec): LinearLayout {
        val density = context.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * density).toInt()
        val label = SoftUi.text(
            context,
            context.getString(spec.labelRes),
            SoftUi.SUB_SIZE - 1f,
            SoftUi.TEXT_SECONDARY,
        )
        val value = SoftUi.text(
            context,
            context.getString(spec.valueRes),
            SoftUi.BODY_SIZE - 1f,
            SoftUi.TEXT_PRIMARY,
        ).apply {
            id = spec.valueId
            typeface = android.graphics.Typeface.create(
                "sans-serif-medium",
                android.graphics.Typeface.NORMAL,
            )
            setLineSpacing(dp(3f).toFloat(), 1f)
        }
        return LinearLayout(context).apply {
            id = spec.rowId
            orientation = LinearLayout.VERTICAL
            isClickable = false
            isFocusable = true
            isLongClickable = true
            setPadding(dp(4f), dp(10f), dp(4f), dp(10f))
            addView(label)
            addView(
                value,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2f) },
            )
            setOnLongClickListener {
                copyValue(it.context, spec.labelRes, spec.valueRes)
                true
            }
        }
    }

    private fun copyValue(
        context: Context,
        @StringRes labelRes: Int,
        @StringRes valueRes: Int,
    ) {
        val label = context.getString(labelRes)
        val value = context.getString(valueRes)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        val copied = runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        }.isSuccess
        if (copied && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(
                context,
                context.getString(R.string.author_info_copied, label),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
}
