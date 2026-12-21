package com.copydeep.deepkey.keyboard.candidate

import android.view.MotionEvent
import com.copydeep.deepkey.keyboard.core.FlingScroller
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

    private var suggestionPointer = -1
    var pressedSuggestion = -1
        private set
    var selectedChineseCandidate = -1
        private set
    private var scrolled = false
    private var cancelledByVerticalDrag = false
    private var downX = 0f
    private var downY = 0f

    var scrollPx = 0f
        private set

    private var expandPointer = -1
    var expandPressed = false
        private set
    private var expandDownX = 0f
    private var expandDownY = 0f

    private val fling = FlingScroller(
        view = host.hostView,
        handler = host.handler,
        axis = FlingScroller.Axis.HORIZONTAL,
        fallbackFrameMs = host.tuning.animation.flingFrameMs,
        gestures = host.tuning.gestures,
        onScrollUpdate = { scroll ->
            scrollPx = scroll
            host.invalidate()
        },
    )

    private val layouts: CandidateLayoutStore get() = host.candidateLayouts

    fun forEachActivePointer(action: (Int) -> Boolean): Boolean {
        if (suggestionPointer >= 0 && action(suggestionPointer)) return true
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
        if (suggestionPointer >= 0 || expandPointer >= 0) return true
        fling.stop()
        host.clearQuickTypeFadeArm()

        val x = event.getX(index)
        val y = localY
        // No chevron while the chip owns the strip (there is nothing to expand),
        // but a snippet wider than the bar still scrolls.
        if (!host.hasClipboardPeek && host.suggestions.isNotEmpty() && chevronHit(x, y)) {
            if (!GesturePolicy.allowsCandidatePanelExpand(host.planeSwitchMode)) {
                if (host.stripMode.isScrollable) {
                    fling.springBackIfOverscrolled(scrollPx, maxScroll())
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
        suggestionPointer = pointerId
        scrolled = false
        cancelledByVerticalDrag = false
        downX = x
        downY = y
        if (host.stripMode.isScrollable || host.hasClipboardPeek) {
            fling.startTracking(event)
        } else {
            fling.recycleTracker()
        }
        val cell = if (host.stripMode.isScrollable || host.hasClipboardPeek) {
            stripIndexAt(x)
        } else {
            quickTypeIndexAt(x)
        }
        pressedSuggestion = if (cell in host.suggestions.indices) cell else -1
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
        if (suggestionPointer < 0) return false

        val idx = event.findPointerIndex(suggestionPointer)
        if (idx >= 0) {
            fling.addMovement(event)
            val x = event.getX(idx)
            var dirty = false
            if (host.stripMode.isScrollable || host.hasClipboardPeek) {
                if (cancelledByVerticalDrag) return true
                val y = event.getY(idx) - host.candidateStripTopPx
                val dx = x - downX
                val dy = y - downY
                val slop = host.moveSlopPx
                if (!scrolled) {
                    if (abs(dy) >= slop && abs(dy) > abs(dx)) {
                        cancelledByVerticalDrag = true
                        if (pressedSuggestion != -1) {
                            pressedSuggestion = -1
                            dirty = true
                        }
                    } else if (abs(dx) >= slop) {
                        scrolled = true
                        fling.beginDrag(
                            currentScrollPx = scrollPx,
                            downCoordPx = downX,
                            currentCoordPx = x,
                            slopPx = slop,
                            maxScrollPx = maxScroll(),
                            viewportSpanPx = layouts.stripViewportWidth(host.metrics),
                        )
                        if (pressedSuggestion != -1) {
                            pressedSuggestion = -1
                            dirty = true
                        }
                    }
                }
                if (scrolled) {
                    val nextScroll = fling.dragTo(
                        coordPx = x,
                        maxScrollPx = maxScroll(),
                        viewportSpanPx = layouts.stripViewportWidth(host.metrics),
                    )
                    if (nextScroll != scrollPx) {
                        scrollPx = nextScroll
                        dirty = true
                    }
                } else if (!cancelledByVerticalDrag) {
                    val cell = if (y >= 0f && y < host.candidateStripHeightPx) {
                        stripIndexAt(x)
                    } else {
                        -1
                    }
                    val next = if (cell in host.suggestions.indices) cell else -1
                    if (next != pressedSuggestion) {
                        pressedSuggestion = next
                        dirty = true
                    }
                }
            } else {
                val y = event.getY(idx) - host.candidateStripTopPx
                val cell = if (y >= 0f && y < host.candidateStripHeightPx) {
                    quickTypeIndexAt(x)
                } else {
                    -1
                }
                val next = if (cell in host.suggestions.indices) cell else -1
                if (next != pressedSuggestion) {
                    pressedSuggestion = next
                    dirty = true
                }
            }
            if (dirty) host.invalidate()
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
                fling.springBackIfOverscrolled(scrollPx, maxScroll())
            }
            return true
        }
        if (pointerId != suggestionPointer) return false

        val commitIndex = pressedSuggestion
        val mode = host.stripMode
        val wasScrolled = scrolled
        val wasCancelled = cancelledByVerticalDrag
        fling.addMovement(event)
        val velocity = fling.dominantAxisVelocity(pointerId)
        resetTouch()
        host.invalidate()
        if (!wasScrolled && !wasCancelled && commitIndex in host.suggestions.indices) {
            if (host.hasClipboardPeek && commitIndex == 0) {
                host.onClipboardPeekSelected()
                return true
            }
            host.dispatchStripItemSelected(mode, commitIndex, host.suggestions[commitIndex])
        }
        if (wasScrolled) {
            fling.endDrag(
                currentScrollPx = scrollPx,
                velocityPxPerSec = velocity,
                maxScrollPx = maxScroll(),
                viewportSpanPx = layouts.stripViewportWidth(host.metrics),
            )
        } else if (host.stripMode.isScrollable) {
            fling.springBackIfOverscrolled(scrollPx, maxScroll())
        }
        return true
    }

    fun onItemsChanged(selectFirst: Boolean, changed: Boolean): Boolean {
        var invalidateNeeded = false
        if (changed) {
            clearExpandTouch()
            resetTouch()
            scrollPx = 0f
            selectedChineseCandidate =
                if (selectFirst && host.suggestions.isNotEmpty()) 0 else -1
            invalidateNeeded = true
        }
        if (host.stripMode.isScrollable) {
            layouts.stripLayout(host.metrics, host.stripMode, host.suggestions)
        }
        if (pressedSuggestion >= host.suggestions.size) {
            pressedSuggestion = -1
            invalidateNeeded = true
        }
        return invalidateNeeded
    }

    fun clampScrollIfScrollable() {
        if (host.stripMode.isScrollable) {
            scrollPx = scrollPx.coerceIn(0f, maxScroll())
        }
    }

    fun setScrollPx(next: Float) {
        scrollPx = next
    }

    fun stopFling() {
        fling.stop()
    }

    fun clearExpandTouch() {
        expandPointer = -1
        expandPressed = false
    }

    fun resetTouch() {
        suggestionPointer = -1
        pressedSuggestion = -1
        scrolled = false
        cancelledByVerticalDrag = false
        downX = 0f
        downY = 0f
        fling.recycleTracker()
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
