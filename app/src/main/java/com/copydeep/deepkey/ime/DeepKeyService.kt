package com.copydeep.deepkey.ime

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme

/**
 * Thin Android [InputMethodService] shell delegating all dependency wiring to
 * [ImeRuntime] and all focus/rotation/selection lifecycle to
 * [ImeLifecycleCoordinator]. Class name and package stay locked for Android
 * IME manifest registration.
 */
class DeepKeyService : InputMethodService() {

    private var runtime: ImeRuntime? = null

    override fun onCreate() {
        super.onCreate()
        runtime = ImeRuntime(this).apply { start() }
    }

    override fun onCreateInputView(): View {
        configureWindow()
        val rt = runtime ?: ImeRuntime(this).also {
            runtime = it
            it.start()
        }
        return rt.createInputView()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        runtime?.lifecycle?.onStartInput(attribute)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        val lifecycle = runtime?.lifecycle
        if (lifecycle != null) {
            lifecycle.onStartInputView(info, restarting) {
                super.onStartInputView(info, restarting)
            }
        } else {
            super.onStartInputView(info, restarting)
        }
        // The user can switch between gesture and 3-button navigation (or flip
        // night mode) while the IME window is hidden. Re-apply the window
        // configuration and ask for fresh insets so the navigation bar strip,
        // its icon contrast and the key geometry never stick to a stale value.
        configureWindow()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        runtime?.lifecycle?.onUpdateSelection(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        runtime?.lifecycle?.onFinishInputView()
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo?) {
        super.onUpdateCursorAnchorInfo(cursorAnchorInfo)
        runtime?.onCursorAnchorInfo(cursorAnchorInfo)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        runtime?.computeInsets(outInsets)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        runtime?.lifecycle?.onBeforeConfigurationChanged()
        super.onConfigurationChanged(newConfig)
        configureWindow()
        runtime?.lifecycle?.onAfterConfigurationChanged()
    }

    override fun onFinishInput() {
        runtime?.lifecycle?.onFinishInput()
        super.onFinishInput()
    }

    override fun onDestroy() {
        runtime?.destroy()
        runtime = null
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /**
     * Lets the IME window paint the keyboard background under the camera
     * cutout and behind the system navigation bar.
     *
     * Bottom contract: the window stops reserving the navigation bar inset, so
     * the keyboard canvas covers the bar strip and the system bar icons draw
     * transparently on top of it. The keyboard view reports the strip height
     * to the geometry layer (`KeyboardEnvironment.navigationBarBottomInsetPx`),
     * where 3-button navigation appends it as a background-only strip and
     * gesture navigation absorbs it into its regular bottom blank area.
     *
     * Called on input view creation, rotation and on every input view show so
     * a navigation-mode or night-mode change made while the IME was hidden is
     * picked up (fresh insets are requested at the end).
     */
    private fun configureWindow() {
        val wmWindow = window?.window ?: return
        wmWindow.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val attrs = wmWindow.attributes
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (attrs.layoutInDisplayCutoutMode != mode) {
            attrs.layoutInDisplayCutoutMode = mode
            wmWindow.attributes = attrs
        }
        applyEdgeToEdgeBottom(wmWindow)
        applyNavigationBarIconContrast(wmWindow)
        wmWindow.decorView.requestApplyInsets()
    }

    /** Stops DecorView from reserving (and painting) the navigation bar strip. */
    private fun applyEdgeToEdgeBottom(wmWindow: Window) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            wmWindow.setDecorFitsSystemWindows(false)
        } else {
            // Legacy path: replace only the layout flags; the light-icon bit
            // is written afterwards by applyNavigationBarIconContrast.
            val decor = wmWindow.decorView
            @Suppress("DEPRECATION")
            val current = decor.systemUiVisibility
            @Suppress("DEPRECATION")
            decor.systemUiVisibility =
                (current and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()) or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        @Suppress("DEPRECATION")
        wmWindow.setNavigationBarColor(Color.TRANSPARENT)
        @Suppress("DEPRECATION")
        wmWindow.setNavigationBarDividerColor(Color.TRANSPARENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Avoid the system scrim behind a transparent bar in 3-button mode.
            wmWindow.setNavigationBarContrastEnforced(false)
        }
    }

    /**
     * Keeps the system navigation bar icons readable on the keyboard
     * background: dark icons on the light theme, light icons on the dark one.
     * The system-drawn gesture handle ('∨' on Android 15+) follows the same
     * appearance, so a light keyboard no longer shows a white arrow on its
     * light grey bottom strip.
     */
    private fun applyNavigationBarIconContrast(wmWindow: Window) {
        // Light navigation bar = dark icons, used by the light keyboard theme.
        val lightBar = !KeyboardTheme.from(this).isDark
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = wmWindow.insetsController ?: return
            val mask = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            controller.setSystemBarsAppearance(if (lightBar) mask else 0, mask)
        } else {
            val decor = wmWindow.decorView
            @Suppress("DEPRECATION")
            val current = decor.systemUiVisibility
            @Suppress("DEPRECATION")
            val lightFlag = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = if (lightBar) {
                current or lightFlag
            } else {
                current and lightFlag.inv()
            }
        }
    }
}
