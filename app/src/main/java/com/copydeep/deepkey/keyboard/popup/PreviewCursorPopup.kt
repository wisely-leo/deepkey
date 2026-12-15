package com.copydeep.deepkey.keyboard.popup

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import kotlin.math.floor

/**
 * Draws the input method's own preview cursor in a full-screen, non-touchable
 * overlay while the space-bar trackpad is active. The window is shown once per
 * trackpad session and only partial invalidations follow the finger, so the
 * PopupWindow itself never moves or resizes (which causes surface glitches).
 *
 * Coordinates passed to [show] and [move] are screen pixels: the overlay frame
 * starts at screen origin so the view's canvas shares that space.
 */
internal class PreviewCursorPopup(private val host: View) {

    private val contentView = PreviewCursorView(host.context)
    private val overlay = OverlayPopupWindow(host, contentView, TAG)
    private val hostLocation = IntArray(2)
    private var showing = false
    private var color = 0

    fun show(x: Float, top: Float, bottom: Float, color: Int) {
        this.color = color
        contentView.updateCursor(x, top, bottom, cursorWidthPx(), color)
        if (overlay.isShowing) return
        val frame = screenFrame() ?: return
        contentView.setFrame(frame)
        overlay.show(frame)
        showing = true
    }

    fun move(x: Float, top: Float, bottom: Float) {
        contentView.updateCursor(x, top, bottom, cursorWidthPx(), color)
    }

    fun hide() {
        if (!showing && !overlay.isShowing) return
        contentView.clearCursor()
        overlay.dismiss()
        showing = false
    }

    private fun cursorWidthPx(): Float = CURSOR_WIDTH_DP * host.resources.displayMetrics.density

    /**
     * A frame covering the whole screen in the host view's coordinate space.
     * [OverlayPopupWindow.show] adds the host's in-window location, so
     * negating the host's on-screen location puts the window at screen (0, 0).
     */
    private fun screenFrame(): OverlayWindowFrame? {
        if (!host.isAttachedToWindow || host.windowToken == null) return null
        host.getLocationOnScreen(hostLocation)
        val metrics = host.resources.displayMetrics
        return OverlayPopupWindow.computeFrame(
            contentLeft = -hostLocation[0].toFloat(),
            contentTop = -hostLocation[1].toFloat(),
            contentWidth = metrics.widthPixels.toFloat(),
            contentHeight = metrics.heightPixels.toFloat(),
            paddingPx = 0f,
        )
    }

    private companion object {
        const val TAG = "PreviewCursorPopup"
        const val CURSOR_WIDTH_DP = 2.5f
    }
}

private class PreviewCursorView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var frame: OverlayWindowFrame? = null
    private var cursorX = 0f
    private var top = 0f
    private var bottom = 0f
    private var halfWidth = 0f
    private var visible = false

    fun setFrame(frame: OverlayWindowFrame) {
        this.frame = frame
        requestLayout()
    }

    fun updateCursor(x: Float, top: Float, bottom: Float, widthPx: Float, color: Int) {
        val nextHalf = widthPx / 2f
        if (visible &&
            x == cursorX &&
            top == this.top &&
            bottom == this.bottom &&
            nextHalf == halfWidth &&
            color == paint.color
        ) {
            return
        }
        val previous = currentBounds()
        cursorX = x
        this.top = top
        this.bottom = bottom
        halfWidth = nextHalf
        paint.color = color
        visible = bottom > top
        invalidateAround(previous)
    }

    fun clearCursor() {
        val previous = currentBounds()
        visible = false
        invalidateAround(previous)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val current = frame
        setMeasuredDimension(current?.windowWidth ?: 0, current?.windowHeight ?: 0)
    }

    override fun onDraw(canvas: Canvas) {
        if (!visible) return
        canvas.drawRoundRect(
            cursorX - halfWidth,
            top,
            cursorX + halfWidth,
            bottom,
            halfWidth,
            halfWidth,
            paint,
        )
    }

    private fun currentBounds(): RectF? {
        if (!visible || bottom <= top) return null
        return RectF(cursorX - halfWidth, top, cursorX + halfWidth, bottom)
    }

    private fun invalidateAround(previous: RectF?) {
        val dirty = RectF()
        var any = false
        if (previous != null) {
            dirty.set(previous)
            any = true
        }
        val current = currentBounds()
        if (current != null) {
            if (any) dirty.union(current) else dirty.set(current)
            any = true
        }
        if (!any) return
        dirty.set(
            floor(dirty.left - INVALIDATE_PAD),
            floor(dirty.top - INVALIDATE_PAD),
            floor(dirty.right + INVALIDATE_PAD) + 1f,
            floor(dirty.bottom + INVALIDATE_PAD) + 1f,
        )
        val dirtyRect = Rect()
        dirty.roundOut(dirtyRect)
        invalidate(dirtyRect)
    }

    private companion object {
        const val INVALIDATE_PAD = 2f
    }
}