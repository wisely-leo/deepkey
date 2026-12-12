package com.copydeep.deepkey.keyboard

import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.max

/**
 * Touch, scroll and fling state for the QuickType/Chinese candidate strip and
 * the expanded Chinese candidate panel. The view owns key gestures and drawing;
 * this controller owns the single-pointer candidate UI.
 */
class CandidateTouchController(private val view: KeyboardView) {

    private var suggestionPointer = -1
    var pressedSuggestion = -1
        private set
    var selectedChineseCandidate = -1
        private set
    private var stripScrolled = false
    private var stripCancelledByVerticalDrag = false
    private var stripDownX = 0f
    private var stripDownY = 0f
    /** Pointer that pressed the nine-key pinyin readings row, or -1. */
    private var pinyinPointer = -1
    private var pinyinPressedIndex = -1
    private var pinyinScrolled = false
    private var pinyinDownX = 0f
    private var pinyinDownY = 0f

    var stripScrollPx = 0f
        private set

    /** Same fling/overscroll behaviour as the candidate strip, for the readings. */
    private val pinyinFling = FlingScroller(
        view = view,
        handler = view.handler,
        axis = FlingScroller.Axis.HORIZONTAL,
        fallbackFrameMs = view.tuning.animation.flingFrameMs,
        gestures = view.tuning.gestures,
        onScrollUpdate = { scroll -> view.setPinyinRowScroll(scroll) },
    )

    private val stripFling = FlingScroller(
        view = view,
        handler = view.handler,
        axis = FlingScroller.Axis.HORIZONTAL,
        fallbackFrameMs = view.tuning.animation.flingFrameMs,
        gestures = view.tuning.gestures,
        onScrollUpdate = { scroll ->
            stripScrollPx = scroll
            view.invalidate()
        },
    )

    var chinesePanelExpanded = false
        private set
    var chinesePanelScrollPx = 0f
        private set
    private var chinesePanelPointer = -1
    var chinesePanelPressedIndex = -1
        private set
    var chinesePanelChevronPressed = false
        private set
    private var chinesePanelStartedOnChevron = false
    private var chinesePanelDownX = 0f
    private var chinesePanelDownY = 0f
    private var chinesePanelScrolled = false
    private var chinesePanelVertical = false
    private var chineseExpandPointer = -1
    var chineseExpandPressed = false
        private set
    private var chineseExpandDownX = 0f
    private var chineseExpandDownY = 0f

    private val panelFling = FlingScroller(
        view = view,
        handler = view.handler,
        axis = FlingScroller.Axis.VERTICAL,
        fallbackFrameMs = view.tuning.animation.flingFrameMs,
        gestures = view.tuning.gestures,
        onScrollUpdate = { scroll ->
            chinesePanelScrollPx = scroll
            view.invalidate()
        },
    )

    private val animation = PanelAnimationController(
        durationMs = view.tuning.animation.chinesePanelRevealMs,
        invalidate = view::invalidate,
    )

    val chinesePanelProgress: Float get() = animation.progress

    val chinesePanelClosing: Boolean get() = animation.closing

    private val layouts: CandidateLayoutStore get() = view.candidateLayouts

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
        if (chinesePanelExpanded) {
            handlePanelDown(event, index, pointerId)
            return true
        }
        return handleStripDown(event, index, pointerId)
    }

    private fun handleMove(event: MotionEvent): Boolean {
        if (chinesePanelExpanded) {
            handlePanelMove(event)
            return true
        }
        return handleStripMove(event)
    }

    private fun handleUp(event: MotionEvent): Boolean {
        val pointerId = event.getPointerId(event.actionIndex)
        if (chinesePanelExpanded) {
            handlePanelUp(event, pointerId)
            return true
        }
        return handleStripUp(event, pointerId)
    }

    private fun handlePanelDown(event: MotionEvent, index: Int, pointerId: Int) {
        if (animation.closing) {
            finishCollapse()
            return
        }
        if (animation.progress < 1f) animation.finishReveal()
        if (chinesePanelPointer >= 0) return

        val x = event.getX(index)
        val y = event.getY(index)
        if (y > view.metrics.bottomAreaTopPx) return
        panelFling.stop()

        if (chevronHit(x, y, expanded = true)) {
            chinesePanelPointer = pointerId
            chinesePanelStartedOnChevron = true
            chinesePanelChevronPressed = true
            view.invalidate()
            return
        }
        val hit = panelIndexAt(x, y)
        if (hit < 0 &&
            (y < layouts.panelHeaderHeightPx(view.metrics) || (layouts.panelLayout?.gridRows ?: 0) <= 0)
        ) {
            return
        }

        chinesePanelPointer = pointerId
        chinesePanelPressedIndex = hit
        chinesePanelDownX = x
        chinesePanelDownY = y
        chinesePanelScrolled = false
        chinesePanelVertical = false
        panelFling.startTracking(event)
        view.invalidate()
    }

    private fun handlePanelMove(event: MotionEvent) {
        if (chinesePanelPointer < 0) return
        val idx = event.findPointerIndex(chinesePanelPointer)
        if (idx < 0) return

        panelFling.addMovement(event)
        val x = event.getX(idx)
        val y = event.getY(idx)
        if (chinesePanelStartedOnChevron) {
            val pressed = chevronHit(x, y, expanded = true)
            if (pressed != chinesePanelChevronPressed) {
                chinesePanelChevronPressed = pressed
                view.invalidate()
            }
            return
        }

        val dx = x - chinesePanelDownX
        val dy = y - chinesePanelDownY
        val slop = view.moveSlopPx
        var dirty = false
        if (!chinesePanelScrolled) {
            if (abs(dy) >= slop && abs(dy) > abs(dx)) {
                chinesePanelScrolled = true
                chinesePanelVertical = true
                panelFling.beginDrag(
                    currentScrollPx = chinesePanelScrollPx,
                    downCoordPx = chinesePanelDownY,
                    currentCoordPx = y,
                    slopPx = slop,
                    maxScrollPx = layouts.maxPanelScroll(),
                    viewportSpanPx = panelViewportHeightPx(),
                )
                if (chinesePanelPressedIndex != -1) {
                    chinesePanelPressedIndex = -1
                    dirty = true
                }
            } else if (abs(dx) >= slop) {
                chinesePanelScrolled = true
                chinesePanelVertical = false
                if (chinesePanelPressedIndex != -1) {
                    chinesePanelPressedIndex = -1
                    dirty = true
                }
            }
        }
        if (chinesePanelScrolled) {
            if (chinesePanelVertical) {
                val nextScroll = panelFling.dragTo(
                    coordPx = y,
                    maxScrollPx = layouts.maxPanelScroll(),
                    viewportSpanPx = panelViewportHeightPx(),
                )
                if (nextScroll != chinesePanelScrollPx) {
                    chinesePanelScrollPx = nextScroll
                    dirty = true
                }
            }
        } else {
            val hit = panelIndexAt(x, y)
            val next = if (hit >= 0) hit else -1
            if (next != chinesePanelPressedIndex) {
                chinesePanelPressedIndex = next
                dirty = true
            }
        }
        if (dirty) view.invalidate()
    }

    private fun handlePanelUp(event: MotionEvent, pointerId: Int) {
        if (pointerId != chinesePanelPointer) return
        val pressedIndex = chinesePanelPressedIndex
        val chevron = chinesePanelChevronPressed
        val scrolled = chinesePanelScrolled
        val vertical = chinesePanelVertical
        panelFling.addMovement(event)
        val velocity = panelFling.dominantAxisVelocity(pointerId)
        resetChinesePanelTouch()
        view.invalidate()

        if (chevron) {
            collapsePanel(animated = true)
            return
        } else if (!scrolled && pressedIndex in view.suggestions.indices) {
            if (view.punctCandidatesActive) {
                collapsePanel()
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.commitPunctCandidate(pressedIndex)
                return
            }
            if (view.hasClipboardPeek && pressedIndex == 0) {
                collapsePanel()
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onClipboardPeekSelected()
                return
            }
            val mode = view.stripMode
            val text = view.suggestions[pressedIndex]
            collapsePanel()
            view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
            when (mode) {
                KeyboardView.StripMode.KAOMOJI ->
                    view.listener?.onKaomojiSelected(text)
                KeyboardView.StripMode.CHINESE_PREDICTION ->
                    view.listener?.onChinesePredictionSelected(text)
                else ->
                    view.listener?.onCandidate(view.stripBaseIndex(pressedIndex))
            }
            return
        }
        if (scrolled && vertical) {
            panelFling.endDrag(
                currentScrollPx = chinesePanelScrollPx,
                velocityPxPerSec = velocity,
                maxScrollPx = layouts.maxPanelScroll(),
                viewportSpanPx = panelViewportHeightPx(),
            )
        } else if (chinesePanelExpanded && !animation.closing) {
            panelFling.springBackIfOverscrolled(chinesePanelScrollPx, layouts.maxPanelScroll())
        }
    }

    private fun handleStripDown(event: MotionEvent, index: Int, pointerId: Int): Boolean {
        if (view.hasExclusiveModalGesture() || view.planeSwitch.isActive) return false
        // The nine-key readings own the top slice of the bar.
        val pinyinIndex = view.pinyinRowIndexAt(event.getX(index), event.getY(index))
        if (pinyinIndex >= 0) {
            if (suggestionPointer >= 0 || chineseExpandPointer >= 0 || pinyinPointer >= 0) return true
            pinyinPointer = pointerId
            pinyinPressedIndex = pinyinIndex
            pinyinScrolled = false
            pinyinDownX = event.getX(index)
            pinyinDownY = event.getY(index)
            pinyinFling.startTracking(event)
            view.markPressedPinyinReading(pinyinIndex)
            return true
        }
        // A tap in the readings row that misses every chip must not fall
        // through and commit the candidate underneath it.
        if (event.getY(index) < view.pinyinRowHeightPx()) return true
        if (!view.suggestionBarVisible ||
            event.getY(index) >= view.metrics.suggestionBarHeightPx
        ) {
            return false
        }
        if (suggestionPointer >= 0 || chineseExpandPointer >= 0) return true
        stripFling.stop()
        view.quickTypeFade.clearArm()

        val x = event.getX(index)
        val y = event.getY(index)
        if (view.hasClipboardPeek) {
            // No chevron while the chip owns the strip (there is nothing to
            // expand), but a snippet wider than the bar still scrolls, so the
            // press goes straight into the normal drag tracking.
            suggestionPointer = pointerId
            stripScrolled = false
            stripCancelledByVerticalDrag = false
            stripDownX = x
            stripDownY = y
            stripFling.startTracking(event)
            val hit = stripIndexAt(x)
            pressedSuggestion = if (hit == 0) 0 else -1
            view.invalidate()
            return true
        }
        if (view.suggestions.isNotEmpty() && chevronHit(x, y, expanded = false)) {
            chineseExpandPointer = pointerId
            chineseExpandPressed = true
            chineseExpandDownX = x
            chineseExpandDownY = y
            view.invalidate()
            return true
        }
        suggestionPointer = pointerId
        stripScrolled = false
        stripCancelledByVerticalDrag = false
        stripDownX = x
        stripDownY = y
        if (view.stripMode.isScrollable) {
            stripFling.startTracking(event)
        } else {
            stripFling.recycleTracker()
        }
        val cell = if (view.stripMode.isScrollable) stripIndexAt(x) else quickTypeIndexAt(x)
        pressedSuggestion = if (cell in view.suggestions.indices) cell else -1
        view.invalidate()
        return true
    }

    private fun handleStripMove(event: MotionEvent): Boolean {
        if (pinyinPointer >= 0) {
            val idx = event.findPointerIndex(pinyinPointer)
            if (idx < 0) return true
            pinyinFling.addMovement(event)
            val x = event.getX(idx)
            val y = event.getY(idx)
            if (!pinyinScrolled) {
                val dx = x - pinyinDownX
                val dy = y - pinyinDownY
                val slop = view.moveSlopPx
                if (abs(dy) >= slop && abs(dy) > abs(dx)) {
                    // Leaving the row vertically cancels the press, like sliding
                    // off a candidate.
                    resetPinyinTouch()
                    pinyinFling.recycleTracker()
                    return true
                }
                if (abs(dx) >= slop) {
                    pinyinScrolled = true
                    pinyinFling.beginDrag(
                        currentScrollPx = view.pinyinRowScrollPx,
                        downCoordPx = pinyinDownX,
                        currentCoordPx = x,
                        slopPx = slop,
                        maxScrollPx = view.pinyinRowMaxScrollPx(),
                        viewportSpanPx = view.metrics.contentWidthPx,
                    )
                    pinyinPressedIndex = -1
                    view.markPressedPinyinReading(-1)
                }
            }
            if (pinyinScrolled) {
                view.setPinyinRowScroll(
                    pinyinFling.dragTo(
                        coordPx = x,
                        maxScrollPx = view.pinyinRowMaxScrollPx(),
                        viewportSpanPx = view.metrics.contentWidthPx,
                    ),
                )
            }
            return true
        }
        if (chineseExpandPointer >= 0) {
            val idx = event.findPointerIndex(chineseExpandPointer)
            if (idx >= 0) {
                val x = event.getX(idx)
                val y = event.getY(idx)
                val dx = x - chineseExpandDownX
                val dy = y - chineseExpandDownY
                val slop = view.moveSlopPx
                if (dy >= slop && dy > abs(dx)) {
                    // Continuing downward from the chevron is a second way to
                    // open the expanded candidate grid.
                    chineseExpandPointer = -1
                    chineseExpandPressed = false
                    view.invalidate()
                    expandPanel()
                    return true
                }
                val pressed = chevronHit(x, y, expanded = false)
                if (pressed != chineseExpandPressed) {
                    chineseExpandPressed = pressed
                    view.invalidate()
                }
            }
            return true
        }
        if (suggestionPointer < 0) return false

        val idx = event.findPointerIndex(suggestionPointer)
        if (idx >= 0) {
            stripFling.addMovement(event)
            val x = event.getX(idx)
            var dirty = false
            // The clipboard chip scrolls even on the QuickType bar: it is a
            // single, variable-width cell rather than three fixed slots.
            val scrollableStrip = view.stripMode.isScrollable || view.hasClipboardPeek
            if (scrollableStrip) {
                if (stripCancelledByVerticalDrag) return true
                val y = event.getY(idx)
                val dx = x - stripDownX
                val dy = y - stripDownY
                val slop = view.moveSlopPx
                if (!stripScrolled) {
                    if (abs(dy) >= slop && abs(dy) > abs(dx)) {
                        stripCancelledByVerticalDrag = true
                        if (pressedSuggestion != -1) {
                            pressedSuggestion = -1
                            dirty = true
                        }
                    } else if (abs(dx) >= slop) {
                        stripScrolled = true
                        stripFling.beginDrag(
                            currentScrollPx = stripScrollPx,
                            downCoordPx = stripDownX,
                            currentCoordPx = x,
                            slopPx = slop,
                            maxScrollPx = maxStripScroll(),
                            viewportSpanPx = layouts.stripViewportWidth(view.metrics),
                        )
                        if (pressedSuggestion != -1) {
                            pressedSuggestion = -1
                            dirty = true
                        }
                    }
                }
                if (stripScrolled) {
                    val nextScroll = stripFling.dragTo(
                        coordPx = x,
                        maxScrollPx = maxStripScroll(),
                        viewportSpanPx = layouts.stripViewportWidth(view.metrics),
                    )
                    if (nextScroll != stripScrollPx) {
                        stripScrollPx = nextScroll
                        dirty = true
                    }
                } else if (!stripCancelledByVerticalDrag) {
                    val cell = if (y < view.metrics.suggestionBarHeightPx) {
                        stripIndexAt(x)
                    } else {
                        -1
                    }
                    val next = if (cell in view.suggestions.indices) cell else -1
                    if (next != pressedSuggestion) {
                        pressedSuggestion = next
                        dirty = true
                    }
                }
            } else {
                val y = event.getY(idx)
                val cell = if (y < view.metrics.suggestionBarHeightPx) {
                    quickTypeIndexAt(x)
                } else {
                    -1
                }
                val next = if (cell in view.suggestions.indices) cell else -1
                if (next != pressedSuggestion) {
                    pressedSuggestion = next
                    dirty = true
                }
            }
            if (dirty) view.invalidate()
        }
        return true
    }

    private fun handleStripUp(event: MotionEvent, pointerId: Int): Boolean {
        if (pointerId == pinyinPointer) {
            if (pinyinScrolled) {
                val velocity = pinyinFling.dominantAxisVelocity(pointerId)
                pinyinFling.endDrag(
                    currentScrollPx = view.pinyinRowScrollPx,
                    velocityPxPerSec = velocity,
                    maxScrollPx = view.pinyinRowMaxScrollPx(),
                    viewportSpanPx = view.metrics.contentWidthPx,
                )
                resetPinyinTouch()
                return true
            }
            val index = event.findPointerIndex(pointerId)
            val hit = if (index >= 0) {
                view.pinyinRowIndexAt(event.getX(index), event.getY(index))
            } else {
                -1
            }
            val commitIndex = if (hit == pinyinPressedIndex) pinyinPressedIndex else -1
            resetPinyinTouch()
            if (commitIndex >= 0) {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onPinyinSelected(commitIndex)
            }
            return true
        }
        if (pointerId == chineseExpandPointer) {
            val expand = chineseExpandPressed
            chineseExpandPointer = -1
            chineseExpandPressed = false
            view.invalidate()
            if (expand) expandPanel()
            return true
        }
        if (pointerId != suggestionPointer) return false

        val commitIndex = pressedSuggestion
        val mode = view.stripMode
        val scrolled = stripScrolled
        val cancelled = stripCancelledByVerticalDrag
        stripFling.addMovement(event)
        val velocity = stripFling.dominantAxisVelocity(pointerId)
        resetSuggestionTouch()
        view.invalidate()
        if (!scrolled && !cancelled && commitIndex in view.suggestions.indices) {
            if (view.punctCandidatesActive) {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.commitPunctCandidate(commitIndex)
                return true
            }
            if (view.hasClipboardPeek && commitIndex == 0) {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onClipboardPeekSelected()
                return true
            }
            view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
            when (mode) {
                KeyboardView.StripMode.KAOMOJI ->
                    view.listener?.onKaomojiSelected(view.suggestions[commitIndex])
                KeyboardView.StripMode.CHINESE ->
                    view.listener?.onCandidate(view.stripBaseIndex(commitIndex))
                KeyboardView.StripMode.CHINESE_PREDICTION ->
                    view.listener?.onChinesePredictionSelected(view.suggestions[commitIndex])
                KeyboardView.StripMode.QUICKTYPE ->
                    view.dispatchQuickTypeSuggestion(commitIndex)
            }
        }
        if (scrolled) {
            stripFling.endDrag(
                currentScrollPx = stripScrollPx,
                velocityPxPerSec = velocity,
                maxScrollPx = maxStripScroll(),
                viewportSpanPx = layouts.stripViewportWidth(view.metrics),
            )
        } else if (view.stripMode.isScrollable || view.hasClipboardPeek) {
            stripFling.springBackIfOverscrolled(stripScrollPx, maxStripScroll())
        }
        return true
    }

    /** Called after the view updates strip mode/suggestions. */
    fun onItemsChanged(selectFirst: Boolean, changed: Boolean) {
        if (chinesePanelExpanded && changed) collapsePanel()
        var invalidateNeeded = false
        if (changed) {
            stopScrollAnimations()
            stripScrollPx = 0f
            selectedChineseCandidate =
                if (selectFirst && view.suggestions.isNotEmpty()) 0 else -1
            invalidateNeeded = true
        }
        if (pressedSuggestion >= view.suggestions.size) {
            pressedSuggestion = -1
            invalidateNeeded = true
        }
        if (invalidateNeeded) view.invalidate()
    }

    /**
     * Moves the strip highlight without a touch. The punctuation picker uses it
     * so the mark already in the editor is the one shown as selected.
     */
    fun selectChineseCandidate(index: Int) {
        if (selectedChineseCandidate == index) return
        selectedChineseCandidate = index
        view.invalidate()
    }
    fun resetForEditor() {
        stopScrollAnimations()
        collapsePanel()
        resetSuggestionTouch()
        stripScrollPx = 0f
    }

    fun onMetricsChanged() {
        stopScrollAnimations()
        if (chinesePanelExpanded) {
            rebuildPanel()
            chinesePanelScrollPx = chinesePanelScrollPx.coerceIn(0f, layouts.maxPanelScroll())
        }
        if (view.stripMode.isScrollable) {
            stripScrollPx = stripScrollPx.coerceIn(0f, maxStripScroll())
        }
        view.invalidate()
    }

    fun cancelTouch() {
        stopScrollAnimations()
        collapsePanel()
        resetPinyinTouch()
        if (view.stripMode.isScrollable) {
            stripScrollPx = stripScrollPx.coerceIn(0f, maxStripScroll())
        }
        chineseExpandPointer = -1
        chineseExpandPressed = false
        resetSuggestionTouch()
        view.invalidate()
    }

    fun onDetached() {
        stopScrollAnimations()
        animation.reset()
        layouts.clearPanel()
        chinesePanelExpanded = false
        chinesePanelScrollPx = 0f
        stripScrollPx = 0f
        chineseExpandPointer = -1
        chineseExpandPressed = false
        resetSuggestionTouch()
        resetChinesePanelTouch()
    }

    fun expandPanel() {
        if (!view.stripMode.isScrollable ||
            !view.suggestionBarVisible ||
            view.suggestions.isEmpty()
        ) {
            return
        }
        stopScrollAnimations()
        view.cancelCompetingGestures(KeyboardView.ModalGesture.CANDIDATE_PANEL)
        chinesePanelScrollPx = 0f
        chinesePanelExpanded = true
        rebuildPanel()
        chineseExpandPointer = -1
        chineseExpandPressed = false
        resetChinesePanelTouch()
        animation.reveal()
        view.invalidate()
    }

    fun collapsePanel(animated: Boolean = false) {
        if (!chinesePanelExpanded) return
        stopScrollAnimations()
        if (animated) {
            animation.collapse(animation.progress, ::finishCollapse)
            return
        }
        finishCollapse()
    }

    private fun finishCollapse() {
        animation.reset()
        chinesePanelExpanded = false
        val layout = layouts.panelLayout
        if (view.suggestions.isNotEmpty()) {
            val gridRows = layout?.gridRows ?: 0
            if (chinesePanelScrollPx > 0f && gridRows > 0 && layout != null) {
                val topRow = (1 + (chinesePanelScrollPx / layouts.panelRowHeightPx(view.metrics)).toInt())
                    .coerceIn(1, gridRows)
                val index = layout.rowCells(topRow).firstOrNull()?.index
                if (index != null) {
                    val strip = layouts.stripLayout(view.metrics, view.stripMode, view.suggestions)
                    stripScrollPx = strip.scrollForCandidate(index)
                        .coerceIn(0f, strip.maxScrollPx)
                }
            } else {
                stripScrollPx = 0f
            }
        }
        chinesePanelScrollPx = 0f
        layouts.clearPanel()
        chineseExpandPointer = -1
        chineseExpandPressed = false
        resetChinesePanelTouch()
        view.invalidate()
    }

    fun stopScrollAnimations() {
        stripFling.stop()
        pinyinFling.stop()
        panelFling.stop()
    }

    private fun resetSuggestionTouch() {
        suggestionPointer = -1
        pressedSuggestion = -1
        stripScrolled = false
        stripCancelledByVerticalDrag = false
        stripDownX = 0f
        stripDownY = 0f
        stripFling.recycleTracker()
        resetPinyinTouch()
    }
    private fun resetPinyinTouch() {
        pinyinPointer = -1
        pinyinPressedIndex = -1
        pinyinScrolled = false
        pinyinFling.recycleTracker()
        view.markPressedPinyinReading(-1)
    }

    private fun resetChinesePanelTouch() {
        chinesePanelPointer = -1
        chinesePanelPressedIndex = -1
        chinesePanelStartedOnChevron = false
        chinesePanelChevronPressed = false
        chinesePanelScrolled = false
        chinesePanelDownX = 0f
        chinesePanelDownY = 0f
        chinesePanelVertical = false
        panelFling.recycleTracker()
    }

    private fun rebuildPanel() {
        layouts.rebuildPanel(
            metrics = view.metrics,
            suggestionBarVisible = view.suggestionBarVisible,
            stripMode = view.stripMode,
            suggestions = view.suggestions,
        )
    }

    private fun maxStripScroll(): Float =
        layouts.maxStripScroll(view.metrics, view.stripMode, view.suggestions)

    private fun panelViewportHeightPx(): Float =
        max(0f, view.metrics.bottomAreaTopPx - layouts.panelHeaderHeightPx(view.metrics))

    private fun stripIndexAt(x: Float): Int {
        // The chip is a single cell that is either centered (fits) or
        // scrolled (too long); its bounds ignore the normal per-cell layout.
        if (view.hasClipboardPeek) {
            return view.clipboardChipIndexAt(x, stripScrollPx)
        }
        return layouts.stripIndexAt(
            x = x,
            scrollPx = stripScrollPx,
            metrics = view.metrics,
            suggestionBarVisible = view.suggestionBarVisible,
            stripMode = view.stripMode,
            suggestions = view.suggestions,
        )
    }

    private fun quickTypeIndexAt(x: Float): Int =
        layouts.quickTypeIndexAt(
            x = x,
            viewWidth = view.width,
            metrics = view.metrics,
            suggestionBarVisible = view.suggestionBarVisible,
        )

    private fun panelIndexAt(x: Float, y: Float): Int =
        layouts.panelIndexAt(
            x = x,
            y = y,
            scrollPx = chinesePanelScrollPx,
            suggestionBarVisible = view.suggestionBarVisible,
            stripMode = view.stripMode,
            suggestions = view.suggestions,
        )

    private fun chevronHit(x: Float, y: Float, expanded: Boolean): Boolean =
        layouts.chevronHit(
            x = x,
            y = y,
            expanded = expanded,
            metrics = view.metrics,
            suggestionBarVisible = view.suggestionBarVisible,
            stripMode = view.stripMode,
            suggestions = view.suggestions,
        )
}
