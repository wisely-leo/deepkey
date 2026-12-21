package com.copydeep.deepkey.ime

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo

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
        extendWindowIntoCutout()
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

    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo?) {
        super.onUpdateCursorAnchorInfo(cursorAnchorInfo)
        runtime?.onCursorAnchorInfo(cursorAnchorInfo)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        runtime?.lifecycle?.onFinishInputView()
        super.onFinishInputView(finishingInput)
    }


    override fun onConfigurationChanged(newConfig: Configuration) {
        runtime?.lifecycle?.onBeforeConfigurationChanged()
        super.onConfigurationChanged(newConfig)
        extendWindowIntoCutout()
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
     * Let the IME window paint the keyboard background under the camera
     * cutout. The key content stays in its safe centered area; this only
     * removes the app-colored strip beside it in full-screen apps.
     */
    private fun extendWindowIntoCutout() {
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
    }
}
