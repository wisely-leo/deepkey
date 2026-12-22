package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import com.copydeep.deepkey.R

/**
 * 首页壁纸选择弹层（SoftUi 单选选项表）：从相册选择 / 移除壁纸。
 * 壁纸只作用于 [com.copydeep.deepkey.SetupActivity] 的页面壳（仅主页生效）。
 */
internal object WallpaperDialog {

    fun show(
        activity: Activity,
        onPick: () -> Unit,
        onRemove: () -> Unit,
    ): SoftUiDialogs.Panel {
        val custom = Wallpapers.has(activity)
        return SoftUiOptionSheet.show(
            activity = activity,
            titleRes = R.string.wallpaper_dialog_title,
            subtitleRes = R.string.wallpaper_dialog_subtitle,
            mode = SoftUiOptionSheet.SelectionMode.SINGLE,
            options = listOf(
                SoftUiOptionSheet.OptionSpec(
                    titleRes = R.string.wallpaper_option_pick,
                    isChecked = { custom },
                    onClick = { dialog, _ ->
                        dialog.dismiss()
                        onPick()
                    },
                ),
                SoftUiOptionSheet.OptionSpec(
                    titleRes = R.string.wallpaper_option_reset,
                    isChecked = { !custom },
                    onClick = { dialog, _ ->
                        dialog.dismiss()
                        onRemove()
                    },
                ),
            ),
        )
    }
}