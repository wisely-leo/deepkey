package com.copydeep.deepkey.ui.chrome

import android.view.View
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.BlurBackend
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import io.github.wiselyleo.softui.SoftUi

/**
 * Single-select sheet for the blur implementation behind the keyboard.
 * Only implementations actually available on this device are offered, plus
 * [BlurBackend.AUTO] which resolves to one of them at runtime.
 *
 * <p>DeepKey: 弹层改为 SoftUi 单选面板（软 UI 版本）。
 */
internal object BlurBackendDialog {
    private class Option(
        val backend: BlurBackend,
        @param:StringRes val titleRes: Int,
        @param:StringRes val subtitleRes: Int,
    )

    private val AUTO_OPTION = Option(
        backend = BlurBackend.AUTO,
        titleRes = R.string.blur_backend_auto,
        subtitleRes = R.string.blur_backend_auto_sub,
    )
    private val COLOROS_OPTION = Option(
        backend = BlurBackend.COLOROS,
        titleRes = R.string.blur_backend_coloros,
        subtitleRes = R.string.blur_backend_coloros_sub,
    )
    private val NATIVE_OPTION = Option(
        backend = BlurBackend.NATIVE_WINDOW,
        titleRes = R.string.blur_backend_native,
        subtitleRes = R.string.blur_backend_native_sub,
    )

    /** AUTO plus every explicit backend this device can actually run. */
    private fun options(): List<Option> = buildList {
        add(AUTO_OPTION)
        if (KeyboardBackdrop.isColorOSSupported()) add(COLOROS_OPTION)
        if (KeyboardBackdrop.isNativeSupported()) add(NATIVE_OPTION)
    }

    /** True when the device offers more than one backend, so the picker is meaningful. */
    fun hasChoice(): Boolean = options().size > 1

    /** Label of [backend] as shown on the settings row. */
    @StringRes
    fun titleResOf(backend: BlurBackend): Int = when (backend) {
        BlurBackend.AUTO -> AUTO_OPTION.titleRes
        BlurBackend.COLOROS -> COLOROS_OPTION.titleRes
        BlurBackend.NATIVE_WINDOW -> NATIVE_OPTION.titleRes
    }

    /** SoftUi 单选面板；选中一项即保存并关闭。 */
    fun showSoftUi(
        anchor: View,
        onChanged: (() -> Unit)? = null,
    ) {
        val context = anchor.context
        val store = KeyboardSettingsStore(context)
        val current = store.load().blurBackend
        val choices = options()
        val checked = choices.indexOfFirst { it.backend == current }
        SoftUi.singleChoiceDialog(
            anchor,
            context.getString(R.string.blur_backend_title),
            context.getString(R.string.blur_backend_dialog_sub),
            choices.map { option ->
                SoftUi.ChoiceOption(
                    context.getString(option.titleRes),
                    context.getString(option.subtitleRes),
                )
            }.toTypedArray(),
            checked,
            SoftUi.IntCb { index ->
                store.saveBlurBackend(choices[index].backend)
                onChanged?.invoke()
            },
        )
    }
}