package com.copydeep.deepkey.keyboard.candidate

import android.view.MotionEvent
import com.copydeep.deepkey.keyboard.core.FlingScroller
import com.copydeep.deepkey.keyboard.core.ScrollableStripTouchHelper
import kotlin.math.max

/**
 * Owns touch, vertical scroll/fling, and reveal/collapse animation state for
 * the expanded Chinese / kaomoji candidate grid panel.
 */
internal class ExpandedPanelController(
    private val host: CandidateHost,
    private val onSyncStripScrollOnCollapse: (Float) -> Unit,
    private val onClearExpandTouch: () -> Unit,
) {
    private val panelTouch = ScrollableStripTouchHelper(
        view = host.hostView,
        handler = host.handler,
        axis = FlingScroller.Axis.VERTICAL,
        tuning = host.tuning,
        onScrollChanged = { host.invalidate() },
    )

    var expanded = false
        private set
    val scrollPx: Float get() = panelTouch.scrollPx
    val pressedIndex: Int get() = panelTouch.pressedIndex

    private var chevronPointer = -1
    var chevronPressed = false
        private set

    private val animation = PanelAnimationController(
        durationMs = host.tuning.animation.chinesePanelRevealMs,
        invalidate = host::invalidate,
    )

    val progress: Float get() = animation.progress
    val closing: Boolean get() = animation.closing

    private val layouts: CandidateLayoutStore get() = host.candidateLayouts

    fun forEachActivePointer(action: (Int) -> Boolean): Boolean {
        if (chevronPointer >= 0 && action(chevronPointer)) return true
        if (panelTouch.pointerId >= 0 && action(panelTouch.pointerId)) return true
        return false
    }

    fun handleDown(event: MotionEvent, index: Int, pointerId: Int) {
        if (animation.progress < 1f) animation.finishReveal()
        if (chevronPointer >= 0 || panelTouch.isActive) return

        val x = event.getX(index)
        val localY = event.getY(index) - host.candidateStripTopPx
        val contentLeft = host.metrics.contentLeftPx
        val contentRight = contentLeft + host.metrics.contentWidthPx
        if (localY < 0f || event.getY(index) > host.candidatePanelBottomPx ||
            x < contentLeft || x > contentRight
        ) {
            return
        }
        panelTouch.stopFling()

        if (chevronHit(x, localY)) {
            chevronPointer = pointerId
            chevronPressed = true
            host.invalidate()
            return
        }
        val hit = panelIndexAt(x, localY)
        if (hit < 0 &&
            (localY < host.candidateStripHeightPx || (layouts.panelLayout?.gridRows ?: 0) <= 0)
        ) {
            panelTouch.springBackIfOverscrolled(layouts.maxPanelScroll())
            return
        }

        panelTouch.beginPress(
            event = event,
            pointerId = pointerId,
            x = x,
            y = localY,
            hitIndex = hit,
        )
        host.invalidate()
    }

    fun handleMove(event: MotionEvent) {
        if (chevronPointer >= 0) {
            val idx = event.findPointerIndex(chevronPointer)
            if (idx >= 0) {
                val x = event.getX(idx)
                val y = event.getY(idx) - host.candidateStripTopPx
                val pressed = chevronHit(x, y)
                if (pressed != chevronPressed) {
                    chevronPressed = pressed
                    host.invalidate()
                }
            }
            return
        }
        if (!panelTouch.isActive) return
        val idx = event.findPointerIndex(panelTouch.pointerId)
        if (idx < 0) return

        val x = event.getX(idx)
        val y = event.getY(idx) - host.candidateStripTopPx
        val dirty = panelTouch.onMove(
            event = event,
            x = x,
            y = y,
            moveSlopPx = host.moveSlopPx,
            maxScrollPx = layouts::maxPanelScroll,
            viewportSpanPx = ::viewportHeightPx,
            inBounds = true,
            cancelOnLeaveBounds = false,
            hitAt = { panelIndexAt(x, y) },
        )
        if (dirty) host.invalidate()
    }

    fun handleUp(event: MotionEvent, pointerId: Int) {
        if (pointerId == chevronPointer) {
            val chevron = chevronPressed
            clearChevronTouch()
            host.invalidate()
            if (chevron) {
                collapse(animated = true, syncStripScroll = true)
            } else if (expanded && !animation.closing) {
                panelTouch.springBackIfOverscrolled(layouts.maxPanelScroll())
            }
            return
        }
        if (pointerId != panelTouch.pointerId) return

        val release = panelTouch.finishPress(event, pointerId)
        host.invalidate()

        if (release.tappedIndex in host.suggestions.indices) {
            val mode = host.stripMode
            val text = host.suggestions[release.tappedIndex]
            collapse(animated = false, syncStripScroll = true)
            host.dispatchStripItemSelected(mode, release.tappedIndex, text)
            return
        }
        if (release.wasScrolled) {
            panelTouch.endDrag(
                velocityPxPerSec = release.velocityPxPerSec,
                maxScrollPx = layouts.maxPanelScroll(),
                viewportSpanPx = viewportHeightPx(),
            )
        } else if (expanded && !animation.closing) {
            panelTouch.springBackIfOverscrolled(layouts.maxPanelScroll())
        }
    }

    fun expand() {
        panelTouch.setScrollPx(0f)
        expanded = true
        rebuildLayout()
        onClearExpandTouch()
        resetTouch()
        host.onCandidatePanelExpandedChanged(true)
        if (host.stripMode == StripMode.CHINESE) {
            host.requestMoreCandidates()
        }
        animation.reveal()
        host.invalidate()
    }

    fun collapse(animated: Boolean, syncStripScroll: Boolean) {
        if (!expanded) return
        panelTouch.stopFling()
        if (animated) {
            animation.collapse(animation.progress) { finishCollapse(syncStripScroll = syncStripScroll) }
            return
        }
        finishCollapse(syncStripScroll = syncStripScroll)
    }

    fun finishCollapse(syncStripScroll: Boolean = true) {
        animation.reset()
        expanded = false
        val layout = layouts.panelLayout
        if (syncStripScroll && host.suggestions.isNotEmpty()) {
            val gridRows = layout?.gridRows ?: 0
            if (scrollPx > 0f && gridRows > 0 && layout != null) {
                val topRow = (1 + (scrollPx / host.candidatePanelRowHeightPx).toInt())
                    .coerceIn(1, gridRows)
                val index = layout.rowCells(topRow).firstOrNull()?.index
                if (index != null) {
                    val strip = layouts.stripLayout(host.metrics, host.stripMode, host.suggestions)
                    onSyncStripScrollOnCollapse(
                        strip.scrollForCandidate(index).coerceIn(0f, strip.maxScrollPx),
                    )
                }
            } else {
                onSyncStripScrollOnCollapse(0f)
            }
        } else if (!syncStripScroll) {
            onSyncStripScrollOnCollapse(0f)
        }
        panelTouch.setScrollPx(0f)
        layouts.clearPanel()
        onClearExpandTouch()
        resetTouch()
        host.onCandidatePanelExpandedChanged(false)
        host.invalidate()
    }

    fun refreshInPlaceForUpdatedItems(preserveScroll: Boolean = false) {
        if (animation.closing) animation.finishReveal()
        if (preserveScroll) {
            rebuildLayout()
            panelTouch.clampScroll(layouts.maxPanelScroll())
            return
        }
        panelTouch.resetFling()
        clearChevronTouch()
        panelTouch.resetTouch()
        panelTouch.setScrollPx(0f)
        rebuildLayout()
    }

    fun onMetricsChanged() {
        if (!expanded) return
        rebuildLayout()
        panelTouch.clampScroll(layouts.maxPanelScroll())
    }

    fun onDetached() {
        panelTouch.stopFling()
        animation.reset()
        layouts.clearPanel()
        expanded = false
        panelTouch.setScrollPx(0f)
        resetTouch()
    }

    fun stopFling() {
        panelTouch.stopFling()
    }

    private fun clearChevronTouch() {
        chevronPointer = -1
        chevronPressed = false
    }

    private fun resetTouch() {
        clearChevronTouch()
        panelTouch.resetTouch()
    }

    private fun rebuildLayout() {
        layouts.rebuildPanel(
            metrics = host.metrics,
            suggestionBarVisible = host.suggestionBarVisible,
            stripMode = host.stripMode,
            suggestions = host.suggestions,
            headerHeightPx = host.candidateStripHeightPx,
            rowHeightPx = host.candidatePanelRowHeightPx,
            panelHeightPx = max(0f, host.candidatePanelBottomPx - host.candidateStripTopPx),
        )
    }

    private fun viewportHeightPx(): Float =
        max(0f, host.candidatePanelBottomPx - host.candidateStripTopPx - host.candidateStripHeightPx)

    private fun panelIndexAt(x: Float, y: Float): Int =
        layouts.panelIndexAt(
            x = x,
            y = y,
            scrollPx = scrollPx,
            suggestionBarVisible = host.suggestionBarVisible,
            stripMode = host.stripMode,
            suggestions = host.suggestions,
        )

    private fun chevronHit(x: Float, y: Float): Boolean =
        layouts.chevronHit(
            x = x,
            y = y,
            expanded = true,
            metrics = host.metrics,
            suggestionBarVisible = host.suggestionBarVisible,
            stripMode = host.stripMode,
            suggestions = host.suggestions,
            barHeightPx = host.candidateStripHeightPx,
        )
}
