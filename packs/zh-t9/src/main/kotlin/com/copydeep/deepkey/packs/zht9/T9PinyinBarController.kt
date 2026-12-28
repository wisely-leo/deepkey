package com.copydeep.deepkey.packs.zht9

import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.keyboard.core.FlingScroller
import com.copydeep.deepkey.keyboard.core.ScrollableStripTouchHelper
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/**
 * Owns state, layout caching, tap selection, and inertial horizontal scroll
 * for the portrait T9 top pinyin bar via [ScrollableStripTouchHelper].
 */
internal class T9PinyinBarController(
    view: View,
    handler: Handler,
    tuning: KeyboardTuning,
    private val paints: KeyboardPaints,
    private val invalidate: () -> Unit,
) {
    private val stripTouch = ScrollableStripTouchHelper(
        view = view,
        handler = handler,
        axis = FlingScroller.Axis.HORIZONTAL,
        tuning = tuning,
        onScrollChanged = { invalidate() },
    )

    var options: List<String> = emptyList()
        private set

    var selectedIndex: Int = -1
        private set

    val pressedIndex: Int get() = stripTouch.pressedIndex

    val scrollPx: Float get() = stripTouch.scrollPx

    var cachedLayout: T9PinyinBarLayout? = null
        private set

    val activePointerId: Int get() = stripTouch.pointerId

    private var lastViewportWidthPx: Float = 0f

    fun setOptions(newOptions: List<String>, newSelectedIndex: Int, t9Metrics: T9Metrics?) {
        val optionsChanged = options != newOptions
        val selectionChanged = selectedIndex != newSelectedIndex
        if (!optionsChanged && !selectionChanged) return
        options = newOptions
        selectedIndex = newSelectedIndex
        if (optionsChanged) {
            cachedLayout = null
            stripTouch.resetFling()
            stripTouch.setScrollPx(0f)
            stripTouch.resetTouch()
        }
        if (t9Metrics != null && newOptions.isNotEmpty()) {
            val layout = layoutFor(t9Metrics)
            lastViewportWidthPx = t9Metrics.contentWidthPx
            if (newSelectedIndex in newOptions.indices) {
                stripTouch.stopFling()
                stripTouch.setScrollPx(layout.scrollToEnsureVisible(newSelectedIndex, scrollPx))
            }
        }
        invalidate()
    }

    fun onMetricsChanged(t9Metrics: T9Metrics?, resetScroll: Boolean = false) {
        cachedLayout = null
        stripTouch.resetFling()
        if (resetScroll) {
            stripTouch.setScrollPx(0f)
            stripTouch.resetTouch()
        }
        if (t9Metrics == null || options.isEmpty()) {
            stripTouch.setScrollPx(0f)
            return
        }
        lastViewportWidthPx = t9Metrics.contentWidthPx
        val layout = layoutFor(t9Metrics)
        if (resetScroll && selectedIndex in options.indices) {
            stripTouch.setScrollPx(layout.scrollToEnsureVisible(selectedIndex, 0f))
        } else {
            stripTouch.clampScroll(layout.maxScrollPx)
        }
    }

    fun cancel() {
        stripTouch.resetFling()
        val scrollClamped = stripTouch.clampScroll(cachedLayout?.maxScrollPx ?: 0f)
        val dirty = scrollClamped || pressedIndex != -1 || activePointerId != -1
        stripTouch.resetTouch()
        if (dirty) invalidate()
    }

    fun onDetached() {
        stripTouch.resetFling()
        stripTouch.clampScroll(cachedLayout?.maxScrollPx ?: 0f)
        stripTouch.resetTouch()
    }

    fun layoutFor(t9Metrics: T9Metrics): T9PinyinBarLayout {
        cachedLayout?.let { return it }
        paints.text.typeface = paints.typefaceCandidate
        paints.text.textSize = t9Metrics.pinyinBarFontSizePx
        return T9PinyinBarLayout(
            options = options,
            contentLeftPx = t9Metrics.contentLeftPx,
            viewportWidthPx = t9Metrics.contentWidthPx,
            leftInsetPx = t9Metrics.pinyinBarLeftInsetPx,
            cellPaddingPx = t9Metrics.pinyinBarCellPaddingPx,
            minCellWidthPx = t9Metrics.pinyinBarMinCellWidthPx,
            gapPx = t9Metrics.pinyinBarGapPx,
            measurer = { paints.text.measureText(it) },
            inkOffsetMeasurer = paints.textMeasurer::inkCenterOffsetX,
        ).also { cachedLayout = it }
    }

    /**
     * Handles ACTION_DOWN / ACTION_POINTER_DOWN in the top pinyin bar
     * (`y < t9Metrics.pinyinBarHeightPx`). Returns true when the touch lands
     * inside the bar and is consumed by this controller.
     */
    fun onDown(event: MotionEvent, t9Metrics: T9Metrics): Boolean {
        val barHeight = t9Metrics.pinyinBarHeightPx
        if (barHeight <= 0f) return false
        val idx = event.actionIndex
        val y = event.getY(idx)
        if (y < 0f || y >= barHeight) return false
        val x = event.getX(idx)
        if (x < t9Metrics.contentLeftPx || x > t9Metrics.contentLeftPx + t9Metrics.contentWidthPx) {
            return false
        }
        if (options.isEmpty() || stripTouch.isActive) return true
        lastViewportWidthPx = t9Metrics.contentWidthPx
        val layout = layoutFor(t9Metrics)
        val hit = layout.indexAt(x, scrollPx)
        stripTouch.beginPress(event, event.getPointerId(idx), x, y, hit)
        invalidate()
        return true
    }

    /**
     * Updates horizontal scroll / press state for the pointer owned by the
     * pinyin bar without swallowing concurrent moves from other fingers.
     */
    fun onMove(event: MotionEvent, t9Metrics: T9Metrics, moveSlopPx: Float) {
        if (!stripTouch.isActive) return
        val barHeight = t9Metrics.pinyinBarHeightPx
        if (barHeight <= 0f) return
        val idx = event.findPointerIndex(stripTouch.pointerId)
        if (idx < 0) return
        val x = event.getX(idx)
        val y = event.getY(idx)
        lastViewportWidthPx = t9Metrics.contentWidthPx
        val layout = layoutFor(t9Metrics)
        val inVerticalBounds = y >= 0f && y < barHeight
        val dirty = stripTouch.onMove(
            event = event,
            x = x,
            y = y,
            moveSlopPx = moveSlopPx,
            maxScrollPx = { layout.maxScrollPx },
            viewportSpanPx = { t9Metrics.contentWidthPx },
            inBounds = inVerticalBounds,
            cancelOnLeaveBounds = true,
            hitAt = { layout.indexAt(x, scrollPx) },
        )
        if (dirty) invalidate()
    }

    /**
     * Handles ACTION_UP / ACTION_POINTER_UP for the pointer owned by the pinyin
     * bar. Returns true when this controller consumed the release.
     */
    fun onUp(event: MotionEvent, onSelected: (Int) -> Unit): Boolean {
        if (!stripTouch.isActive) return false
        val upId = event.getPointerId(event.actionIndex)
        if (upId != stripTouch.pointerId) return false
        val maxScroll = cachedLayout?.maxScrollPx ?: 0f
        val release = stripTouch.finishPress(event, upId)
        invalidate()
        if (release.tappedIndex in options.indices) {
            stripTouch.springBackIfOverscrolled(maxScroll)
            onSelected(release.tappedIndex)
        } else if (release.wasScrolled) {
            stripTouch.endDrag(
                velocityPxPerSec = release.velocityPxPerSec,
                maxScrollPx = maxScroll,
                viewportSpanPx = lastViewportWidthPx,
            )
        } else {
            stripTouch.springBackIfOverscrolled(maxScroll)
        }
        return true
    }
}
