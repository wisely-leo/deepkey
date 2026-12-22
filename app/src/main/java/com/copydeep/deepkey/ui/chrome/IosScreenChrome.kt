package com.copydeep.deepkey.ui.chrome

import android.content.Context
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings

/**
 * Remaining app-level helpers after the SoftUi migration. All iOS-style view constructors
 * and dialogs were replaced by `SoftUi` / [SoftUiDialogs].
 */
internal object IosScreenChrome {
    /** Returns usable `(widthPx, heightPx)` excluding system bars and display cutouts. */
    fun usableWindowSizePx(context: Context): Pair<Int, Int> {
        val fallback = context.resources.displayMetrics
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = context.getSystemService(WindowManager::class.java)
            val metrics = runCatching { wm?.currentWindowMetrics }.getOrNull()
            if (metrics != null) {
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                val usableW = metrics.bounds.width() - insets.left - insets.right
                val usableH = metrics.bounds.height() - insets.top - insets.bottom
                if (usableW > 0 && usableH > 0) return usableW to usableH
            }
        }
        return fallback.widthPixels to fallback.heightPixels
    }

    fun hasCustomizedKeyboardSettings(
        context: Context,
        settings: KeyboardSettings,
        isButtonNavigation: Boolean = KeyboardEnvironment.isButtonNavigation(context),
    ): Boolean = settings.hasCustomizedSettings(isButtonNavigation = isButtonNavigation)

    fun appVersionName(context: Context): String =
        StoragePaths.appVersionName(context, fallback = "1.0.0")
}
