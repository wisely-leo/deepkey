package com.copydeep.deepkey.keyboard

import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.PopupWindow
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Pixel-aligned window frame and residual canvas draw offset for floating
 * non-touchable popups. Using `floor` for the window origin and `ceil` for its
 * far edge eliminates sub-pixel truncation drift between the popup and
 * [KeyboardView] while guaranteeing shadow padding is never clipped.
 */
internal data class OverlayWindowFrame(
    val windowLeft: Int,
    val windowTop: Int,
    val windowWidth: Int,
    val windowHeight: Int,
    val drawOffsetX: Float,
    val drawOffsetY: Float,
)

/**
 * Shared non-touchable `TYPE_APPLICATION_PANEL` [PopupWindow] wrapper used by
 * [KeyboardPopup], [LanguageMenuPopup], and [ClipboardMenuPopup].
 *
 * `TYPE_INPUT_METHOD_DIALOG` is rejected by ColorOS for this IME; attaching a
 * non-clipping application panel to the IME host view works reliably across
 * OEMs and draws above the keyboard window.
 */
internal class OverlayPopupWindow(
    private val host: View,
    contentView: View,
    private val logTag: String,
) {
    private val window = PopupWindow(contentView, 0, 0, false).apply {
        isFocusable = false
        isOutsideTouchable = false
        isTouchable = false
        isClippingEnabled = false
        setBackgroundDrawable(null)
        windowLayoutType = WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
    }

    private var shown = false
    private var shownScreenX = 0
    private var shownScreenY = 0
    private var shownWidth = 0
    private var shownHeight = 0
    private val hostLocation = IntArray(2)

    val isShowing: Boolean get() = shown && window.isShowing

    fun canReuse(frame: OverlayWindowFrame): Boolean {
        if (!isShowing) return false
        if (frame.windowWidth <= 0 || frame.windowHeight <= 0 ||
            !host.isAttachedToWindow || host.windowToken == null
        ) {
            return false
        }
        host.getLocationInWindow(hostLocation)
        return hostLocation[0] + frame.windowLeft == shownScreenX &&
            hostLocation[1] + frame.windowTop == shownScreenY &&
            frame.windowWidth == shownWidth &&
            frame.windowHeight == shownHeight
    }

    fun show(frame: OverlayWindowFrame) {
        dismiss()
        if (frame.windowWidth <= 0 || frame.windowHeight <= 0 ||
            !host.isAttachedToWindow || host.windowToken == null
        ) {
            return
        }
        host.getLocationInWindow(hostLocation)
        val screenX = hostLocation[0] + frame.windowLeft
        val screenY = hostLocation[1] + frame.windowTop
        window.width = frame.windowWidth
        window.height = frame.windowHeight
        try {
            window.showAtLocation(
                host,
                Gravity.TOP or Gravity.START,
                screenX,
                screenY,
            )
            shown = true
            shownScreenX = screenX
            shownScreenY = screenY
            shownWidth = frame.windowWidth
            shownHeight = frame.windowHeight
        } catch (e: RuntimeException) {
            Log.w(logTag, "showAt failed", e)
            shown = false
        }
    }

    fun dismiss() {
        if (shown || window.isShowing) {
            try {
                window.dismiss()
            } catch (_: IllegalArgumentException) {
                // Host window was already torn down by WindowManager.
            }
        }
        shown = false
        shownWidth = 0
        shownHeight = 0
    }

    companion object {
        fun computeFrame(
            contentLeft: Float,
            contentTop: Float,
            contentWidth: Float,
            contentHeight: Float,
            paddingPx: Float,
        ): OverlayWindowFrame {
            val windowLeft = floor(contentLeft - paddingPx).toInt()
            val windowTop = floor(contentTop - paddingPx).toInt()
            val windowRight = ceil(contentLeft + contentWidth + paddingPx).toInt()
            val windowBottom = ceil(contentTop + contentHeight + paddingPx).toInt()
            return OverlayWindowFrame(
                windowLeft = windowLeft,
                windowTop = windowTop,
                windowWidth = (windowRight - windowLeft).coerceAtLeast(0),
                windowHeight = (windowBottom - windowTop).coerceAtLeast(0),
                drawOffsetX = contentLeft - windowLeft,
                drawOffsetY = contentTop - windowTop,
            )
        }
    }
}
