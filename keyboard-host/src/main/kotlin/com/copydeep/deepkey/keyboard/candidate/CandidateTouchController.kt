package com.copydeep.deepkey.keyboard.candidate

import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/**
 * Narrow host contract decoupling [CandidateTouchController],
 * [CollapsedStripController], and [ExpandedPanelController] from `KeyboardView`.
 */
internal interface CandidateHost {
    val hostView: View
    val handler: Handler
    val tuning: KeyboardTuning
    val candidateLayouts: CandidateLayoutStore
    val metrics: KeyboardMetrics
    val viewWidthPx: Int
    val moveSlopPx: Float
    val suggestionBarVisible: Boolean
    val stripMode: StripMode
    val suggestions: List<String>
    val candidateStripTopPx: Float
    val candidateStripHeightPx: Float
    val candidatePanelRowHeightPx: Float
    val candidatePanelBottomPx: Float
    val planeSwitchMode: PlaneSwitchController.Mode?

    fun hasExclusiveModalGesture(): Boolean
    fun isPlaneSwitchChordEligible(pointerId: Int): Boolean
    fun onPlaneSwitchChordInteraction()
    fun cancelCompetingGesturesForCandidatePanel()
    fun clearQuickTypeFadeArm()
    fun onCandidatePanelExpandedChanged(expanded: Boolean)
    fun requestMoreCandidates() = Unit
    fun dispatchStripItemSelected(mode: StripMode, index: Int, text: String)
    fun invalidate()
    /** True while a clipboard chip owns the strip instead of the candidates. */
    val hasClipboardPeek: Boolean
    /** The parked clipboard chip was tapped. */
    fun onClipboardPeekSelected()
}

/**
 * Facade coordinating touch, scroll, fling, and expand/collapse transitions
 * between [CollapsedStripController] (horizontal collapsed candidate strip)
 * and [ExpandedPanelController] (vertical expanded candidate grid panel).
 */
class CandidateTouchController internal constructor(private val host: CandidateHost) {

    private val strip = CollapsedStripController(
        host = host,
        onExpandRequested = ::expandPanel,
    )

    private val panel = ExpandedPanelController(
        host = host,
        onSyncStripScrollOnCollapse = strip::setScrollPx,
        onClearExpandTouch = strip::clearExpandTouch,
    )

    val pressedSuggestion: Int get() = strip.pressedSuggestion
    val selectedChineseCandidate: Int get() = strip.selectedChineseCandidate
    val stripScrollPx: Float get() = strip.scrollPx
    val chineseExpandPressed: Boolean get() = strip.expandPressed

    val chinesePanelExpanded: Boolean get() = panel.expanded
    val chinesePanelScrollPx: Float get() = panel.scrollPx
    val chinesePanelPressedIndex: Int get() = panel.pressedIndex
    val chinesePanelChevronPressed: Boolean get() = panel.chevronPressed
    val chinesePanelProgress: Float get() = panel.progress
    val chinesePanelClosing: Boolean get() = panel.closing

    /** Invokes [action] for each active pointer ID owned by the strip or panel; returns true if [action] short-circuited. */
    fun forEachActivePointer(action: (Int) -> Boolean): Boolean =
        strip.forEachActivePointer(action) || panel.forEachActivePointer(action)

    /** Handles candidate-strip and expanded-panel touches; false means key territory. */
    fun onTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN,
        MotionEvent.ACTION_POINTER_DOWN,
        -> handleDown(event)
        MotionEvent.ACTION_MOVE -> handleMove(event)
        MotionEvent.ACTION_UP,
        MotionEvent.ACTION_POINTER_UP,
        -> handleUp(event)
        else -> false
    }

    private fun handleDown(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val pointerId = event.getPointerId(index)
        if (panel.expanded) {
            if (panel.closing) {
                panel.finishCollapse(syncStripScroll = true)
                return strip.handleDown(event, index, pointerId)
            }
            panel.handleDown(event, index, pointerId)
            return true
        }
        return strip.handleDown(event, index, pointerId)
    }

    private fun handleMove(event: MotionEvent): Boolean {
        if (panel.expanded) {
            panel.handleMove(event)
            return true
        }
        return strip.handleMove(event)
    }

    private fun handleUp(event: MotionEvent): Boolean {
        val pointerId = event.getPointerId(event.actionIndex)
        if (panel.expanded) {
            panel.handleUp(event, pointerId)
            return true
        }
        return strip.handleUp(event, pointerId)
    }

    /** Clears the highlighted candidate, e.g. while the clipboard chip owns the strip. */
    fun clearSelectedChineseCandidate() {
        if (strip.selectedChineseCandidate == -1) return
        strip.clearSelectedChineseCandidate()
        host.invalidate()
    }
    /** Called after the view updates strip mode/suggestions. */
    fun onItemsChanged(
        selectFirst: Boolean,
        changed: Boolean,
        keepPanelExpanded: Boolean = false,
        preserveScroll: Boolean = false,
    ) {
        if (panel.expanded && changed) {
            if (keepPanelExpanded && host.suggestions.isNotEmpty()) {
                if (!preserveScroll) stopScrollAnimations()
                panel.refreshInPlaceForUpdatedItems(preserveScroll = preserveScroll)
            } else {
                collapsePanel()
            }
        }
        if (changed && !preserveScroll) {
            stopScrollAnimations()
        }
        if (strip.onItemsChanged(
                selectFirst = selectFirst,
                changed = changed,
                preserveScroll = preserveScroll,
            )
        ) {
            host.invalidate()
        }
    }

    fun resetForEditor() {
        stopScrollAnimations()
        collapsePanel()
        strip.resetTouch()
        strip.setScrollPx(0f)
    }

    fun onMetricsChanged() {
        stopScrollAnimations()
        panel.onMetricsChanged()
        strip.clampScrollIfScrollable()
        host.invalidate()
    }

    fun cancelTouch() {
        stopScrollAnimations()
        collapsePanel()
        strip.clampScrollIfScrollable()
        strip.clearExpandTouch()
        strip.resetTouch()
        host.invalidate()
    }

    fun onDetached() {
        stopScrollAnimations()
        panel.onDetached()
        strip.setScrollPx(0f)
        strip.clearExpandTouch()
        strip.resetTouch()
    }

    fun expandPanel() {
        if (!host.stripMode.isScrollable ||
            !host.suggestionBarVisible ||
            host.suggestions.isEmpty()
        ) {
            return
        }
        stopScrollAnimations()
        host.cancelCompetingGesturesForCandidatePanel()
        panel.expand()
    }

    fun collapsePanel(animated: Boolean = false, syncStripScroll: Boolean = true) {
        if (!panel.expanded) return
        stopScrollAnimations()
        panel.collapse(animated = animated, syncStripScroll = syncStripScroll)
    }

    fun stopScrollAnimations() {
        strip.stopFling()
        panel.stopFling()
    }
}
