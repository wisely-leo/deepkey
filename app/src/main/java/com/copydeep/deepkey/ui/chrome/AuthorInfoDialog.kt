package com.copydeep.deepkey.ui.chrome

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Toast
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import com.copydeep.deepkey.R

/**
 * Displays an iOS-styled modal sheet with author details and a personal note.
 * Entries are display-only on tap and copy their value on long press.
 */
internal object AuthorInfoDialog {

    @SuppressLint("InflateParams")
    fun show(context: Context): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_author_info, null)

        clipRoundedSurface(view.findViewById(R.id.author_info_card))

        bindLongPressCopy(
            view = view,
            rowId = R.id.author_row_name,
            labelRes = R.string.author_info_name_label,
            valueRes = R.string.author_info_name_value,
        )
        bindLongPressCopy(
            view = view,
            rowId = R.id.author_row_email,
            labelRes = R.string.author_info_email_label,
            valueRes = R.string.author_info_email_value,
        )
        bindLongPressCopy(
            view = view,
            rowId = R.id.author_row_github,
            labelRes = R.string.author_info_github_label,
            valueRes = R.string.author_info_github_value,
        )
        bindLongPressCopy(
            view = view,
            rowId = R.id.author_row_fork_name,
            labelRes = R.string.author_info_fork_name_label,
            valueRes = R.string.author_info_fork_name_value,
        )
        bindLongPressCopy(
            view = view,
            rowId = R.id.author_row_fork_repo,
            labelRes = R.string.author_info_fork_repo_label,
            valueRes = R.string.author_info_fork_repo_value,
        )
        bindLongPressCopy(
            view = view,
            rowId = R.id.author_row_bilibili,
            labelRes = R.string.author_info_bilibili_label,
            valueRes = R.string.author_info_bilibili_value,
        )
        bindLongPressCopy(
            view = view,
            rowId = R.id.author_row_note,
            labelRes = R.string.author_info_note_label,
            valueRes = R.string.author_info_note_value,
        )

        val dialog = IosScreenChrome.createIosCardDialog(
            context = context,
            contentView = view,
            maxWidthDp = 420,
            horizontalMarginDp = 20,
        )
        IosScreenChrome.bindSheetHeader(
            root = view,
            dialog = dialog,
            title = context.getString(R.string.author_info_title),
            subtitle = context.getString(R.string.author_info_subtitle),
        )
        dialog.show()
        return dialog
    }

    private fun clipRoundedSurface(surface: View) {
        surface.outlineProvider = ViewOutlineProvider.BACKGROUND
        surface.clipToOutline = true
    }

    private fun bindLongPressCopy(
        view: View,
        @IdRes rowId: Int,
        @StringRes labelRes: Int,
        @StringRes valueRes: Int,
    ) {
        val row = view.findViewById<View>(rowId)
        row.setOnLongClickListener {
            val ctx = it.context
            val label = ctx.getString(labelRes)
            val value = ctx.getString(valueRes)
            val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@setOnLongClickListener true
            val copied = runCatching {
                clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
            }.isSuccess
            if (copied && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(ctx, ctx.getString(R.string.author_info_copied, label), Toast.LENGTH_SHORT).show()
            }
            true
        }
    }
}
