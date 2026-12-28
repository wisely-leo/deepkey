package com.copydeep.deepkey.keyboard.core

import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.abs

/**
 * Unified 1D scrollable strip/column touch + inertial fling state machine
 * shared by the collapsed candidate strip, expanded candidate grid, T9
 * portrait pinyin bar, and T9 landscape candidate/pinyin columns.
 *
 * Guarantees consistent drag-axis arbitration, permanent cross-axis or
 * out-of-bounds tap cancellation (never re-entering scroll after cancel),
 * slop-compensated rubber-band dragging, and inertial fling / spring-back.
 */
class ScrollableStripTouchHelper(
    view: View,
    handler: Handler,
    val axis: FlingScroller.Axis,
    tuning: KeyboardTuning,
    private val onScrollChanged: (Float) -> Unit,
) {
    /** Outcome of releasing the active pointer. */
    data class ReleaseResult(
        val tappedIndex: Int,
        val wasScrolled: Boolean,
        val wasCancelled: Boolean,
        val velocityPxPerSec: Float,
    )

    var scrollPx: Float = 0f
        private set

    var pointerId: Int = -1
        private set

    var pressedIndex: Int = -1
        private set

    var isScrolling: Boolean = false
        private set

    var isCancelled: Boolean = false
        private set

    @PublishedApi
    internal var downX: Float = 0f

    @PublishedApi
    internal var downY: Float = 0f

    @PublishedApi
    internal val fling = FlingScroller(
        view = view,
        handler = handler,
        axis = axis,
        fallbackFrameMs = tuning.animation.flingFrameMs,
        gestures = tuning.gestures,
        onScrollUpdate = { next ->
            scrollPx = next
            onScrollChanged(next)
        },
    )

    val isActive: Boolean get() = pointerId >= 0

    fun beginPress(
        event: MotionEvent,
        pointerId: Int,
        x: Float,
        y: Float,
        hitIndex: Int,
        trackVelocity: Boolean = true,
    ) {
        fling.stop()
        this.pointerId = pointerId
        this.pressedIndex = hitIndex
        this.downX = x
        this.downY = y
        this.isScrolling = false
        this.isCancelled = false
        if (trackVelocity) {
            fling.startTracking(event)
        } else {
            fling.recycleTracker()
        }
    }

    /**
     * Updates drag/press state for the active pointer.
     *
     * @param inBounds When `false` before scrolling starts: if [cancelOnLeaveBounds]
     *   is true, permanently cancels the tap (never re-entering scroll); otherwise
     *   clears [pressedIndex] while staying eligible within slop.
     * @return `true` if visual state (`scrollPx` or `pressedIndex`) changed.
     */
    inline fun onMove(
        event: MotionEvent,
        x: Float,
        y: Float,
        moveSlopPx: Float,
        maxScrollPx: () -> Float,
        viewportSpanPx: () -> Float,
        inBounds: Boolean = true,
        cancelOnLeaveBounds: Boolean = false,
        hitAt: () -> Int,
    ): Boolean {
        if (pointerId < 0) return false
        fling.addMovement(event)
        if (isCancelled) return false

        val dx = x - downX
        val dy = y - downY
        var dirty = false

        if (!isScrolling) {
            val primaryDelta = if (axis == FlingScroller.Axis.HORIZONTAL) dx else dy
            val crossDelta = if (axis == FlingScroller.Axis.HORIZONTAL) dy else dx
            val absPrimary = abs(primaryDelta)
            val absCross = abs(crossDelta)
            val crossDrag = absCross >= moveSlopPx && absCross > absPrimary
            val leftBounds = !inBounds && cancelOnLeaveBounds
            if (crossDrag || leftBounds) {
                markCancelled()
                if (clearPressedIndex()) dirty = true
                return dirty
            }
            if (absPrimary >= moveSlopPx) {
                enterScroll(
                    currentCoord = if (axis == FlingScroller.Axis.HORIZONTAL) x else y,
                    slopPx = moveSlopPx,
                    maxScrollPx = maxScrollPx(),
                    viewportSpanPx = viewportSpanPx(),
                )
                if (clearPressedIndex()) dirty = true
            }
        }

        if (isScrolling) {
            val currentCoord = if (axis == FlingScroller.Axis.HORIZONTAL) x else y
            if (dragScrollTo(currentCoord, maxScrollPx(), viewportSpanPx())) {
                dirty = true
            }
        } else {
            val nextHit = if (inBounds) hitAt() else -1
            if (updatePressedIndex(nextHit)) dirty = true
        }
        return dirty
    }

    @PublishedApi
    internal fun markCancelled() {
        isCancelled = true
    }

    @PublishedApi
    internal fun enterScroll(
        currentCoord: Float,
        slopPx: Float,
        maxScrollPx: Float,
        viewportSpanPx: Float,
    ) {
        isScrolling = true
        val downCoord = if (axis == FlingScroller.Axis.HORIZONTAL) downX else downY
        fling.beginDrag(
            currentScrollPx = scrollPx,
            downCoordPx = downCoord,
            currentCoordPx = currentCoord,
            slopPx = slopPx,
            maxScrollPx = maxScrollPx,
            viewportSpanPx = viewportSpanPx,
        )
    }

    @PublishedApi
    internal fun dragScrollTo(
        currentCoord: Float,
        maxScrollPx: Float,
        viewportSpanPx: Float,
    ): Boolean {
        val next = fling.dragTo(
            coordPx = currentCoord,
            maxScrollPx = maxScrollPx,
            viewportSpanPx = viewportSpanPx,
        )
        if (next == scrollPx) return false
        scrollPx = next
        return true
    }

    @PublishedApi
    internal fun updatePressedIndex(nextHit: Int): Boolean {
        if (nextHit == pressedIndex) return false
        pressedIndex = nextHit
        return true
    }

    fun finishPress(event: MotionEvent, pointerId: Int): ReleaseResult {
        val hit = pressedIndex
        val wasScrolled = isScrolling
        val wasCancelled = isCancelled
        fling.addMovement(event)
        val velocity = fling.dominantAxisVelocity(pointerId)
        resetTouch()
        return ReleaseResult(
            tappedIndex = if (!wasScrolled && !wasCancelled) hit else -1,
            wasScrolled = wasScrolled,
            wasCancelled = wasCancelled,
            velocityPxPerSec = velocity,
        )
    }

    fun endDrag(velocityPxPerSec: Float, maxScrollPx: Float, viewportSpanPx: Float) {
        fling.endDrag(
            currentScrollPx = scrollPx,
            velocityPxPerSec = velocityPxPerSec,
            maxScrollPx = maxScrollPx,
            viewportSpanPx = viewportSpanPx,
        )
    }

    fun springBackIfOverscrolled(maxScrollPx: Float) {
        fling.springBackIfOverscrolled(scrollPx, maxScrollPx)
    }

    fun setScrollPx(next: Float) {
        scrollPx = next
    }

    fun clampScroll(maxScrollPx: Float): Boolean {
        val clamped = scrollPx.coerceIn(0f, maxScrollPx.coerceAtLeast(0f))
        val changed = clamped != scrollPx
        scrollPx = clamped
        return changed
    }

    fun clearPressedIndex(): Boolean {
        if (pressedIndex == -1) return false
        pressedIndex = -1
        return true
    }

    fun stopFling() {
        fling.stop()
    }

    fun resetFling() {
        fling.reset()
    }

    fun resetTouch() {
        pointerId = -1
        pressedIndex = -1
        isScrolling = false
        isCancelled = false
        downX = 0f
        downY = 0f
        fling.recycleTracker()
    }
}
