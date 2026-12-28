package com.copydeep.deepkey.keyboard.candidate

import android.view.MotionEvent
import com.copydeep.deepkey.keyboard.core.FlingScroller
import com.copydeep.deepkey.keyboard.core.ScrollableStripTouchHelper
import com.copydeep.deepkey.keyboard.gesture.GesturePolicy
import kotlin.math.abs

/**
 * Owns touch, horizontal scroll/fling, and expand-chevron interaction state for
 * the collapsed QuickType / Chinese candidate strip.
 */
internal class CollapsedStripController(
    private val host: CandidateHost,
    private val onExpandRequested: () -> Unit,
) {
    private val stripTouch = ScrollableStripTouchHelper(
        view = host.hostView,
        handler = host.handler,
        axis = FlingScroller.Axis.HORIZONTAL,
        tuning = host.tuning,
        onScrollChanged = {
            maybeRequestMoreCandidates()
            host.invalidate()
        },
    )

    val pressedSuggestion: Int get() = stripTouch.pressedIndex
    var selectedChineseCandidate = -1
        private set
    val scrollPx: Float get() = stripTouch.scrollPx

    private var expandPointer = -1
    var expandPressed = false
        private set
    private var expandDownX = 0f
    private var expandDownY = 0f

    private val layouts: CandidateLayoutStore get() = host.candidateLayouts

    fun forEachActivePointer(action: (Int) -> Boolean): Boolean {
        if (stripTouch.pointerId >= 0 && action(stripTouch.pointerId)) return true
        if (expandPointer >= 0 && action(expandPointer)) return true
        return false
    }

    fun handleDown(event: MotionEvent, index: Int, pointerId: Int): Boolean {
        if (host.hasExclusiveModalGesture() ||
            !GesturePolicy.allowsCandidateStrip(host.planeSwitchMode)
        ) {
            return false
        }
        val stripTop = host.candidateStripTopPx
        val stripHeight = host.candidateStripHeightPx
        val localY = event.getY(index) - stripTop
        if (!host.suggestionBarVisible || localY < 0f || localY >= stripHeight) {
            return false
        }
        val x = event.getX(index)
        val contentLeft = host.metrics.contentLeftPx
        val contentRight = contentLeft + host.metrics.contentWidthPx
        if (x < contentLeft || x > contentRight) {
            return false
        }
        if (stripTouch.isActive || expandPointer >= 0) return true
        stripTouch.stopFling()
        host.clearQuickTypeFadeArm()

        val y = localY
        // No chevron while the chip owns the strip (there is nothing to expand),
        // but a snippet wider than the bar still scrolls.
        if (!host.hasClipboardPeek && host.suggestions.isNotEmpty() && chevronHit(x, y)) {
            if (!GesturePolicy.allowsCandidatePanelExpand(host.planeSwitchMode)) {
                if (host.stripMode.isScrollable) {
                    stripTouch.springBackIfOverscrolled(maxScroll())
                }
                return true
            }
            expandPointer = pointerId
            expandPressed = true
            expandDownX = x
            expandDownY = y
            host.invalidate()
            return true
        }
        if (host.suggestions.isNotEmpty() && host.isPlaneSwitchChordEligible(pointerId)) {
            host.onPlaneSwitchChordInteraction()
        }
        val scrollable = host.stripMode.isScrollable || host.hasClipboardPeek
        val cell = if (scrollable) stripIndexAt(x) else quickTypeIndexAt(x)
        val hit = if (cell in host.suggestions.indices) cell else -1
        stripTouch.beginPress(
            event = event,
            pointerId = pointerId,
            x = x,
            y = y,
            hitIndex = hit,
            trackVelocity = scrollable,
        )
        host.invalidate()
        return true
    }

    fun handleMove(event: MotionEvent): Boolean {
        if (expandPointer >= 0) {
            val idx = event.findPointerIndex(expandPointer)
            if (idx >= 0) {
                val x = event.getX(idx)
                val y = event.getY(idx) - host.candidateStripTopPx
                val dx = x - expandDownX
                val dy = y - expandDownY
                val slop = host.moveSlopPx
                if (dy >= slop && dy > abs(dx)) {
                    // Continuing downward from the chevron is a second way to
                    // open the expanded candidate grid.
                    clearExpandTouch()
                    host.invalidate()
                    onExpandRequested()
                    return true
                }
                val pressed = chevronHit(x, y)
                if (pressed != expandPressed) {
                    expandPressed = pressed
                    host.invalidate()
                }
            }
            return true
        }
        if (!stripTouch.isActive) return false

        val idx = event.findPointerIndex(stripTouch.pointerId)
        if (idx >= 0) {
            val x = event.getX(idx)
            val y = event.getY(idx) - host.candidateStripTopPx
            val inVerticalBounds = y >= 0f && y < host.candidateStripHeightPx
            val dirty = if (host.stripMode.isScrollable || host.hasClipboardPeek) {
                stripTouch.onMove(
                    event = event,
                    x = x,
                    y = y,
                    moveSlopPx = host.moveSlopPx,
                    maxScrollPx = ::maxScroll,
                    viewportSpanPx = { layouts.stripViewportWidth(host.metrics) },
                    inBounds = inVerticalBounds,
                    cancelOnLeaveBounds = false,
                    hitAt = {
                        val cell = stripIndexAt(x)
                        if (cell in host.suggestions.indices) cell else -1
                    },
                )
            } else {
                val cell = if (inVerticalBounds) quickTypeIndexAt(x) else -1
                val next = if (cell in host.suggestions.indices) cell else -1
                stripTouch.updatePressedIndex(next)
            }
            if (dirty) {
                if (stripTouch.isScrolling) maybeRequestMoreCandidates()
                host.invalidate()
            }
        }
        return true
    }

    fun handleUp(event: MotionEvent, pointerId: Int): Boolean {
        if (pointerId == expandPointer) {
            val expand = expandPressed
            clearExpandTouch()
            host.invalidate()
            if (expand) {
                onExpandRequested()
            } else if (host.stripMode.isScrollable) {
                stripTouch.springBackIfOverscrolled(maxScroll())
            }
            return true
        }
        if (pointerId != stripTouch.pointerId) return false

        val mode = host.stripMode
        val release = stripTouch.finishPress(event, pointerId)
        host.invalidate()
        if (release.tappedIndex in host.suggestions.indices) {
            if (host.hasClipboardPeek && release.tappedIndex == 0) {
                host.onClipboardPeekSelected()
                return true
            }
            host.dispatchStripItemSelected(mode, release.tappedIndex, host.suggestions[release.tappedIndex])
        }
        if (release.wasScrolled) {
            stripTouch.endDrag(
                velocityPxPerSec = release.velocityPxPerSec,
                maxScrollPx = maxScroll(),
                viewportSpanPx = layouts.stripViewportWidth(host.metrics),
            )
        } else if (host.stripMode.isScrollable) {
            stripTouch.springBackIfOverscrolled(maxScroll())
        }
        return true
    }

    fun onItemsChanged(
        selectFirst: Boolean,
        changed: Boolean,
        preserveScroll: Boolean = false,
    ): Boolean {
        var invalidateNeeded = false
        if (changed) {
            if (!preserveScroll) {
                clearExpandTouch()
                resetTouch()
                stripTouch.setScrollPx(0f)
            }
            selectedChineseCandidate =
                if (selectFirst && host.suggestions.isNotEmpty()) 0 else -1
            invalidateNeeded = true
        }
        if (host.stripMode.isScrollable) {
            val layout = layouts.stripLayout(host.metrics, host.stripMode, host.suggestions)
            if (preserveScroll) {
                stripTouch.clampScroll(layout.maxScrollPx)
            }
        }
        if (pressedSuggestion >= host.suggestions.size && stripTouch.clearPressedIndex()) {
            invalidateNeeded = true
        }
        return invalidateNeeded
    }

    private fun maybeRequestMoreCandidates() {
        if (host.stripMode != StripMode.CHINESE || host.suggestions.isEmpty()) return
        val max = maxScroll()
        if (max <= 0f) return
        val threshold = max - layouts.stripViewportWidth(host.metrics) * 0.75f
        if (scrollPx >= threshold) {
            host.requestMoreCandidates()
        }
    }

    fun clampScrollIfScrollable() {
        if (host.stripMode.isScrollable) {
            stripTouch.clampScroll(maxScroll())
        }
    }

    fun setScrollPx(next: Float) {
        stripTouch.setScrollPx(next)
    }

    fun stopFling() {
        stripTouch.stopFling()
    }

    fun clearExpandTouch() {
        expandPointer = -1
        expandPressed = false
    }

    fun resetTouch() {
        stripTouch.resetTouch()
    }

    private fun maxScroll(): Float =
        layouts.maxStripScroll(host.metrics, host.stripMode, host.suggestions)

    fun clearSelectedChineseCandidate() {
        selectedChineseCandidate = -1
    }
    private fun stripIndexAt(x: Float): Int {
        // The chip is a single cell that is either centered (fits) or
        // scrolled (too long); its bounds ignore the normal per-cell layout.
        if (host.hasClipboardPeek) {
            return layouts.clipboardChipIndexAt(
                x = x,
                metrics = host.metrics,
                stripMode = host.stripMode,
                suggestions = host.suggestions,
                scrollPx = scrollPx,
            )
        }
        return layouts.stripIndexAt(
            x = x,
            scrollPx = scrollPx,
            metrics = host.metrics,
            suggestionBarVisible = host.suggestionBarVisible,
            stripMode = host.stripMode,
            suggestions = host.suggestions,
        )
    }

    private fun quickTypeIndexAt(x: Float): Int =
        layouts.quickTypeIndexAt(
            x = x,
            viewWidth = host.viewWidthPx,
            metrics = host.metrics,
            suggestionBarVisible = host.suggestionBarVisible,
        )

    private fun chevronHit(x: Float, y: Float): Boolean =
        layouts.chevronHit(
            x = x,
            y = y,
            expanded = false,
            metrics = host.metrics,
            suggestionBarVisible = host.suggestionBarVisible,
            stripMode = host.stripMode,
            suggestions = host.suggestions,
            barHeightPx = host.candidateStripHeightPx,
        )
}
