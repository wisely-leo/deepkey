package com.copydeep.deepkey.keyboard.popup

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.animation.PathInterpolator
import com.copydeep.deepkey.keyboard.core.FloatValueAnimator
import com.copydeep.deepkey.keyboard.core.PreviewCursorSettle
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Draws the input method's own preview cursor in a full-screen, non-touchable
 * overlay while the space-bar trackpad is active. The window is shown once per
 * trackpad session and only partial invalidations follow the finger, so the
 * PopupWindow itself never moves or resizes (which causes surface glitches).
 *
 * Coordinates passed to [show] and [move] are screen pixels: the overlay frame
 * starts at screen origin so the view's canvas shares that space.
 */
class PreviewCursorPopup(private val host: View) {

    private val contentView = PreviewCursorView(host.context)
    private val overlay = OverlayPopupWindow(host, contentView, TAG)
    private val hostLocation = IntArray(2)
    private var showing = false
    private var color = 0
    private val cursorWidth = CURSOR_WIDTH_DP * host.resources.displayMetrics.density
    /** M3 emphasized decelerate: fast lift-off, long soft landing, no overshoot. */
    private val settleAnimator = FloatValueAnimator(
        interpolator = PathInterpolator(0.05f, 0.7f, 0.1f, 1f),
        snapEpsilon = FloatValueAnimator.NORMALIZED_EPSILON,
    )

    fun show(x: Float, top: Float, bottom: Float, color: Int) {
        settleAnimator.cancel()
        this.color = color
        contentView.updateCursor(x, top, bottom, cursorWidth, color)
        if (overlay.isShowing) return
        val frame = screenFrame() ?: return
        contentView.setFrame(frame)
        overlay.show(frame)
        showing = true
    }

    fun move(x: Float, top: Float, bottom: Float) {
        settleAnimator.cancel()
        contentView.updateCursor(x, top, bottom, cursorWidth, color)
    }

    fun hide() {
        settleAnimator.cancel()
        if (!showing && !overlay.isShowing) return
        contentView.clearCursor()
        overlay.dismiss()
        showing = false
    }

    /**
     * Hands the cursor back to the editor when the finger lifts: glides from
     * wherever the drag left the bar onto the caret slot the drop lands on,
     * easing out over a distance-aware duration and fading out while it docks,
     * then hides the overlay. [targetX] is the slot's centre, [targetTop] and
     * [targetBottom] are the target line's top and bottom in screen pixels.
     */
    fun settleTo(targetX: Float, targetTop: Float, targetBottom: Float) {
        val from = contentView.cursorSlot()
        if (from == null) {
            hide()
            return
        }
        val density = host.resources.displayMetrics.density
        val distance = hypot(
            targetX - from.x,
            (targetTop + targetBottom) / 2f - (from.top + from.bottom) / 2f,
        )
        settleAnimator.animate(
            from = 0f,
            to = 1f,
            durationMs = PreviewCursorSettle.durationMs(distance, density),
            onUpdate = { progress ->
                contentView.updateCursor(
                    x = PreviewCursorSettle.mix(from.x, targetX, progress),
                    top = PreviewCursorSettle.mix(from.top, targetTop, progress),
                    bottom = PreviewCursorSettle.mix(from.bottom, targetBottom, progress),
                    widthPx = cursorWidth,
                    color = color,
                    alpha = PreviewCursorSettle.alpha(progress),
                )
            },
            onEnd = { hide() },
        )
    }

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

/** Screen-space position and height of the bar, read once when a settle starts. */
private class CursorSlot(
    val x: Float,
    val top: Float,
    val bottom: Float,
)

private class PreviewCursorView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previousRect = RectF()
    private val currentRect = RectF()
    private val dirtyRect = RectF()
    private val dirtyIntRect = Rect()
    private var frame: OverlayWindowFrame? = null
    private var cursorX = 0f
    private var top = 0f
    private var bottom = 0f
    private var halfWidth = 0f
    private var color = 0
    private var alpha = PreviewCursorSettle.FULL_ALPHA
    private var visible = false

    fun setFrame(frame: OverlayWindowFrame) {
        this.frame = frame
        requestLayout()
    }

    /** Snapshot of the bar so a settle animation can start from where it sits. */
    fun cursorSlot(): CursorSlot? =
        if (visible && bottom > top) CursorSlot(cursorX, top, bottom) else null

    /** Updates the cursor with no per-frame allocation: drag samples arrive every frame. */
    fun updateCursor(
        x: Float,
        top: Float,
        bottom: Float,
        widthPx: Float,
        color: Int,
        alpha: Int = PreviewCursorSettle.FULL_ALPHA,
    ) {
        val nextHalf = widthPx / 2f
        if (visible &&
            x == cursorX &&
            top == this.top &&
            bottom == this.bottom &&
            nextHalf == halfWidth &&
            color == this.color &&
            alpha == this.alpha
        ) {
            return
        }
        val previous = capturePrevious()
        cursorX = x
        this.top = top
        this.bottom = bottom
        halfWidth = nextHalf
        this.color = color
        this.alpha = alpha
        paint.color = color
        paint.alpha = alpha
        visible = bottom > top
        invalidateAround(previous)
    }

    fun clearCursor() {
        val previous = capturePrevious()
        visible = false
        invalidateAround(previous)
    }

    private fun capturePrevious(): RectF? {
        if (!visible || bottom <= top) return null
        previousRect.set(cursorX - halfWidth, top, cursorX + halfWidth, bottom)
        return previousRect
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

    private fun invalidateAround(previous: RectF?) {
        var any = false
        if (previous != null) {
            dirtyRect.set(previous)
            any = true
        }
        if (visible && bottom > top) {
            currentRect.set(cursorX - halfWidth, top, cursorX + halfWidth, bottom)
            if (any) dirtyRect.union(currentRect) else dirtyRect.set(currentRect)
            any = true
        }
        if (!any) return
        dirtyIntRect.set(
            floor(dirtyRect.left - INVALIDATE_PAD).toInt(),
            floor(dirtyRect.top - INVALIDATE_PAD).toInt(),
            floor(dirtyRect.right + INVALIDATE_PAD).toInt() + 1,
            floor(dirtyRect.bottom + INVALIDATE_PAD).toInt() + 1,
        )
        invalidate(dirtyIntRect)
    }

    private companion object {
        const val INVALIDATE_PAD = 2f
    }
}
