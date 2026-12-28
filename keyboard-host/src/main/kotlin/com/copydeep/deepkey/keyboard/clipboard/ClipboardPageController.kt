package com.copydeep.deepkey.keyboard.clipboard

import android.os.Handler
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.DelayedTapFeedback
import com.copydeep.deepkey.keyboard.core.DelayedTimer
import com.copydeep.deepkey.keyboard.core.DragAxis
import com.copydeep.deepkey.keyboard.core.FlingScroller
import com.copydeep.deepkey.keyboard.core.FullPageMetrics
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.core.FloatValueAnimator
import com.copydeep.deepkey.keyboard.core.LatchingControlPress
import com.copydeep.deepkey.keyboard.core.resolveDragAxis
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.abs
import kotlin.math.max

/**
 * Coordinator for the two-page clipboard picker ([ClipboardTab.FAVORITES] on
 * the left, [ClipboardTab.RECENT] on the right). Owns the 2x3 grid, two-page
 * horizontal swipe, and bottom tab bar, while delegating modal sub-flows to
 * [ClipboardConfirmSession], [ClipboardViewerSession], and
 * [ClipboardMenuSession].
 */
class ClipboardPageController(private val host: Host) {

    interface Host {
        val hostView: View
        val overlayHost: SharedOverlayHost
        val handler: Handler
        val tuning: KeyboardTuning
        val metrics: KeyboardMetrics
        val theme: KeyboardTheme
        val moveSlopPx: Float
        val chromeLanguageTag: String
        val layout: ClipboardPageLayout?

        fun viewerMaxScrollPx(text: String, layout: ClipboardPageLayout): Float
        fun feedback(event: FeedbackEvent)
        fun invalidate()
        fun onEntrySelected(text: String)
        fun onClearTab(tab: ClipboardTab)
        fun onDeleteItem(tab: ClipboardTab, text: String)
        fun onFavoriteItem(text: String)
        fun onMoveFavoriteItem(text: String, delta: Int)
        fun onCloseRequested()
    }

    private enum class GridControl { RETURN, CLEAR }

    var activeTab: ClipboardTab = ClipboardTab.RECENT
        private set

    private var dragOffsetPx = 0f
    private var pressedIndex = -1
    private val controlPress = LatchingControlPress<GridControl>()

    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var dragOriginX = 0f
    private var isTabDragging = false
    private var downIndex = -1
    private var isPageDragging = false
    private var isGridScrolling = false
    private val scrollByTab = FloatArray(ClipboardTab.entries.size)
    private val longPressTimer = DelayedTimer(host.handler)
    private val tapFeedback = DelayedTapFeedback(
        handler = host.handler,
        delayMs = host.tuning.gestures.fullPagePressFeedbackDelayMs,
        onTrigger = { host.feedback(FeedbackEvent.HAPTIC_TAP) },
    )
    private val settleAnimator = FloatValueAnimator()
    private val gridFling = FlingScroller(
        view = host.hostView,
        handler = host.handler,
        axis = FlingScroller.Axis.VERTICAL,
        fallbackFrameMs = host.tuning.animation.flingFrameMs,
        gestures = host.tuning.gestures,
        onScrollUpdate = { scroll ->
            scrollByTab[activeTab.ordinal] = scroll
            host.invalidate()
        },
    )

    private var pageTracker: VelocityTracker? = null
    private val minFlingVelocity: Float
    private val maxFlingVelocity: Float

    init {
        val vc = ViewConfiguration.get(host.hostView.context)
        minFlingVelocity = vc.scaledMinimumFlingVelocity.toFloat()
        maxFlingVelocity = vc.scaledMaximumFlingVelocity.toFloat()
    }

    private val confirm = ClipboardConfirmSession(host)
    private val viewer = ClipboardViewerSession(host)
    private val menu = ClipboardMenuSession(
        host = host,
        onReleaseHoldPointer = ::resetGridTouch,
        onAction = ::executeMenuAction,
    )

    private val layout: ClipboardPageLayout? get() = host.layout

    private fun scrollFor(tab: ClipboardTab): Float = scrollByTab[tab.ordinal]

    private fun clampAllScrolls() {
        val currentLayout = layout ?: return
        for (tab in ClipboardTab.entries) {
            scrollByTab[tab.ordinal] = currentLayout.clampScroll(tab, scrollByTab[tab.ordinal])
        }
    }

    fun resetForEntry(tab: ClipboardTab = ClipboardTab.RECENT) {
        activeTab = tab
        scrollByTab.fill(0f)
        cancel()
    }

    fun selectTab(tab: ClipboardTab) {
        if (viewer.isOpen) return
        gridFling.stop()
        menu.dismiss()
        confirm.dismiss()
        settleAnimator.cancel()
        activeTab = tab
        dragOffsetPx = 0f
        pressedIndex = -1
        host.invalidate()
    }

    fun cancel() {
        longPressTimer.cancel()
        tapFeedback.cancel()
        settleAnimator.cancel()
        gridFling.reset()
        clampAllScrolls()
        menu.dismiss()
        confirm.dismiss()
        viewer.cancel()
        resetGridTouch()
        dragOffsetPx = 0f
        host.invalidate()
    }

    /** Cancels active touch/long-press/fling gestures while preserving open viewer and confirm state. */
    fun cancelTouch() {
        longPressTimer.cancel()
        tapFeedback.cancel()
        settleAnimator.cancel()
        gridFling.stop()
        clampAllScrolls()
        menu.dismiss()
        confirm.cancelTouch()
        viewer.cancelTouch()
        resetGridTouch()
        dragOffsetPx = 0f
        host.invalidate()
    }

    fun onMetricsChanged() {
        longPressTimer.cancel()
        tapFeedback.cancel()
        settleAnimator.cancel()
        gridFling.reset()
        clampAllScrolls()
        menu.dismiss()
        confirm.cancelTouch()
        viewer.onMetricsChanged()
        dragOffsetPx = 0f
        resetGridTouch()
        host.invalidate()
    }

    fun onEntriesChanged(
        recent: List<String> = layout?.itemsFor(ClipboardTab.RECENT).orEmpty(),
        favorites: List<String> = layout?.itemsFor(ClipboardTab.FAVORITES).orEmpty(),
    ) {
        longPressTimer.cancel()
        tapFeedback.cancel()
        menu.dismiss()
        confirm.dismiss()
        pressedIndex = -1
        downIndex = -1
        val currentViewing = viewer.viewingText
        if (currentViewing == null) {
            settleAnimator.cancel()
            resetGridTouch()
            dragOffsetPx = 0f
        } else if (currentViewing !in recent && currentViewing !in favorites) {
            viewer.cancel()
            settleAnimator.cancel()
            gridFling.stop()
            clampAllScrolls()
            resetGridTouch()
            dragOffsetPx = 0f
        } else {
            viewer.onMetricsChanged()
        }
        host.invalidate()
    }

    /** Populates a reusable [ClipboardRenderState] with zero per-frame allocations. */
    internal fun fillRenderState(
        state: ClipboardRenderState,
        layout: ClipboardPageLayout,
        languageTag: String,
    ) {
        val pending = confirm.pending
        val strings = KeyboardStrings.locale(languageTag)
        state.activeTab = activeTab
        state.dragOffsetPx = dragOffsetPx
        state.gridScrollFavoritesPx = scrollFor(ClipboardTab.FAVORITES)
        state.gridScrollRecentPx = scrollFor(ClipboardTab.RECENT)
        state.pressedIndex = pressedIndex
        state.viewingText = viewer.viewingText
        state.viewerScrollPx = viewer.scrollPx
        state.returnPressed = if (viewer.isOpen) {
            viewer.returnPressed
        } else {
            controlPress.pressedTarget == GridControl.RETURN
        }
        state.clearPressed = controlPress.pressedTarget == GridControl.CLEAR
        state.viewerPastePressed = viewer.pastePressed
        state.emptyRecentLabel = strings.clipboardEmptyRecent
        state.emptyFavoritesLabel = strings.clipboardEmptyFavorites
        state.confirmPrompt = when (pending) {
            is ClipboardConfirm.DeleteItem -> strings.clipboardConfirmDeleteItem
            is ClipboardConfirm.ClearTab -> strings.clipboardConfirmDeleteAll
            null -> null
        }
        state.confirmCancelLabel = if (pending != null) strings.clipboardCancel else ""
        state.confirmActionLabel = if (pending != null) strings.clipboardConfirm else ""
        state.confirmPressedButton = confirm.pressedButton
        state.confirmTargetIndex = when (pending) {
            is ClipboardConfirm.DeleteItem ->
                if (pending.tab == activeTab) layout.indexOfItem(pending.tab, pending.text) else -1
            is ClipboardConfirm.ClearTab,
            null,
            -> -1
        }
        state.confirmHighlightAll = pending is ClipboardConfirm.ClearTab && pending.tab == activeTab
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        if (confirm.isActive) return confirm.onTouchEvent(event)
        if (viewer.isOpen) return viewer.onTouchEvent(event)
        if (menu.isOpen) return menu.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleGridDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> Unit // one finger owns the page
            MotionEvent.ACTION_MOVE -> handleGridMove(event)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> if (event.getPointerId(event.actionIndex) == pointerId) handleGridUp(event)
            MotionEvent.ACTION_CANCEL -> cancelTouch()
        }
        return true
    }

    private fun executeMenuAction(action: ClipboardMenuAction, tab: ClipboardTab, text: String) {
        when (action) {
            ClipboardMenuAction.VIEW -> viewer.open(text)
            ClipboardMenuAction.FAVORITE -> host.onFavoriteItem(text)
            ClipboardMenuAction.MOVE_PREV -> host.onMoveFavoriteItem(text, -1)
            ClipboardMenuAction.MOVE_NEXT -> host.onMoveFavoriteItem(text, 1)
            ClipboardMenuAction.DELETE -> confirm.open(ClipboardConfirm.DeleteItem(tab, text))
        }
    }

    private fun handleGridDown(event: MotionEvent) {
        if (pointerId >= 0) {
            cancelTouch()
        }
        settleAnimator.cancel()
        gridFling.stop()
        clampAllScrolls()
        val idx = event.actionIndex
        pointerId = event.getPointerId(idx)
        val x = event.getX(idx)
        val y = event.getY(idx)
        downX = x
        downY = y
        isPageDragging = false
        isGridScrolling = false
        tapFeedback.cancel()
        dragOffsetPx = 0f

        val pageMetrics = host.metrics.fullPage
        val currentLayout = layout
        val clearEnabled = currentLayout?.hasItems(activeTab) == true
        controlPress.reset()
        val hitControl = gridControlAt(pageMetrics, x, y, clearEnabled)
        if (hitControl != null) {
            controlPress.start(hitControl)
        }
        val hitTab = if (controlPress.isActive) {
            -1
        } else {
            currentLayout?.tabIndexAt(x, y) ?: -1
        }
        if (hitTab >= 0 && currentLayout != null) {
            isTabDragging = true
            downIndex = -1
            pressedIndex = -1
            val targetTab = currentLayout.tabs[hitTab]
            if (targetTab != activeTab) {
                activeTab = targetTab
                dragOffsetPx = 0f
            }
            host.feedback(FeedbackEvent.SELECTION_TICK)
            recyclePageTracker()
            host.invalidate()
            return
        }
        isTabDragging = false
        downIndex = if (controlPress.isActive) {
            -1
        } else {
            currentLayout?.indexAt(activeTab, x, y, scrollFor(activeTab)) ?: -1
        }
        pressedIndex = downIndex
        when {
            controlPress.isActive -> {
                host.feedback(FeedbackEvent.HAPTIC_TAP)
                recyclePageTracker()
            }
            else -> {
                if (pressedIndex >= 0) {
                    schedulePressFeedback(activeTab, pressedIndex)
                    scheduleLongPress(activeTab, pressedIndex)
                }
                startPageTracking(event)
            }
        }
        host.invalidate()
    }

    private fun handleGridMove(event: MotionEvent) {
        val idx = event.findPointerIndex(pointerId)
        if (idx < 0) return
        val x = event.getX(idx)
        val y = event.getY(idx)
        val pageMetrics = host.metrics.fullPage
        if (isTabDragging) {
            val currentLayout = layout ?: return
            val tabIdx = currentLayout.tabIndexForX(x)
            val targetTab = currentLayout.tabs.getOrNull(tabIdx) ?: return
            if (targetTab != activeTab) {
                activeTab = targetTab
                dragOffsetPx = 0f
                pressedIndex = -1
                host.feedback(FeedbackEvent.SELECTION_TICK)
                host.invalidate()
            }
            return
        }
        if (controlPress.isActive) {
            val clearEnabled = layout?.hasItems(activeTab) == true
            if (controlPress.update(gridControlAt(pageMetrics, x, y, clearEnabled))) {
                host.invalidate()
            }
            return
        }

        pageTracker?.addMovement(event)
        gridFling.addMovement(event)
        if (isGridScrolling) {
            val currentLayout = layout
            if (currentLayout != null) {
                val viewport = pageMetrics.gridHeightPx
                val next = gridFling.dragTo(
                    coordPx = y,
                    maxScrollPx = currentLayout.maxScrollPx(activeTab),
                    viewportSpanPx = viewport,
                )
                if (next != scrollFor(activeTab)) {
                    scrollByTab[activeTab.ordinal] = next
                    host.invalidate()
                }
            }
            return
        }
        val dx = x - downX
        val dy = y - downY
        val slop = host.moveSlopPx
        if (!isPageDragging) {
            when (resolveDragAxis(dx, dy, slop)) {
                DragAxis.VERTICAL -> {
                    isGridScrolling = true
                    pressedIndex = -1
                    downIndex = -1
                    tapFeedback.cancel()
                    longPressTimer.cancel()
                    val currentLayout = layout
                    if (currentLayout != null) {
                        val viewport = pageMetrics.gridHeightPx
                        val maxScroll = currentLayout.maxScrollPx(activeTab)
                        gridFling.beginDrag(
                            currentScrollPx = scrollFor(activeTab),
                            downCoordPx = downY,
                            currentCoordPx = y,
                            slopPx = slop,
                            maxScrollPx = maxScroll,
                            viewportSpanPx = viewport,
                        )
                        val next = gridFling.dragTo(y, maxScroll, viewport)
                        if (next != scrollFor(activeTab)) {
                            scrollByTab[activeTab.ordinal] = next
                        }
                    }
                    host.invalidate()
                    return
                }
                DragAxis.HORIZONTAL -> {
                    isPageDragging = true
                    dragOriginX = x
                    pressedIndex = -1
                    downIndex = -1
                    tapFeedback.cancel()
                    longPressTimer.cancel()
                }
                DragAxis.NONE -> Unit
            }
        }
        if (isPageDragging) {
            val next = applyOverscroll(x - dragOriginX)
            if (next != dragOffsetPx) {
                dragOffsetPx = next
                host.invalidate()
            }
            return
        }

        if (downIndex < 0) return
        val cell = layout?.indexAt(activeTab, x, y, scrollFor(activeTab)) ?: -1
        val nextPressed = if (pressedIndex >= 0 && cell == downIndex) downIndex else -1
        if (nextPressed != pressedIndex) {
            pressedIndex = nextPressed
            if (nextPressed < 0) {
                tapFeedback.cancel()
                longPressTimer.cancel()
            }
            host.invalidate()
        }
    }

    private fun handleGridUp(event: MotionEvent) {
        val idx = event.findPointerIndex(pointerId)
        val id = pointerId
        if (idx < 0) {
            cancel()
            return
        }
        val x = event.getX(idx)
        val y = event.getY(idx)
        val pageMetrics = host.metrics.fullPage
        val currentLayout = layout
        val clearEnabled = currentLayout?.hasItems(activeTab) == true
        val wasControl = controlPress.isActive
        val committedControl = if (wasControl) {
            controlPress.finish(gridControlAt(pageMetrics, x, y, clearEnabled))
        } else {
            null
        }
        val wasTabDragging = isTabDragging
        val wasDragging = isPageDragging
        val wasGridScrolling = isGridScrolling
        val commitIndex = if (pressedIndex == downIndex) downIndex else -1
        if (!wasControl && !wasTabDragging) {
            pageTracker?.addMovement(event)
            gridFling.addMovement(event)
        }
        val vx = if (wasDragging) computePageVelocityX(id) else 0f
        val vy = if (wasGridScrolling) gridFling.dominantAxisVelocity(id) else 0f

        longPressTimer.cancel()
        val shouldTapCommit = !wasControl && !wasTabDragging && !wasDragging &&
            !wasGridScrolling && commitIndex >= 0
        val tappedEntry = if (shouldTapCommit &&
            currentLayout != null &&
            currentLayout.indexAt(activeTab, x, y, scrollFor(activeTab)) == commitIndex
        ) {
            currentLayout.itemsFor(activeTab).getOrNull(commitIndex)
        } else {
            null
        }
        if (tappedEntry != null) {
            tapFeedback.triggerIfNeeded()
        } else {
            tapFeedback.cancel()
        }
        resetGridTouch()

        when {
            wasControl -> when (committedControl) {
                GridControl.RETURN -> host.onCloseRequested()
                GridControl.CLEAR -> confirm.open(ClipboardConfirm.ClearTab(activeTab))
                null -> Unit
            }
            wasTabDragging -> Unit
            wasDragging -> settlePageDrag(dragOffsetPx, vx)
            wasGridScrolling -> if (currentLayout != null) {
                gridFling.endDrag(
                    currentScrollPx = scrollFor(activeTab),
                    velocityPxPerSec = vy,
                    maxScrollPx = currentLayout.maxScrollPx(activeTab),
                    viewportSpanPx = pageMetrics.gridHeightPx,
                )
            }
            tappedEntry != null -> host.onEntrySelected(tappedEntry)
            currentLayout != null -> gridFling.springBackIfOverscrolled(
                scrollFor(activeTab),
                currentLayout.maxScrollPx(activeTab),
            )
        }
        host.invalidate()
    }

    private fun gridControlAt(
        pageMetrics: FullPageMetrics,
        x: Float,
        y: Float,
        clearEnabled: Boolean,
    ): GridControl? = when {
        pageMetrics.hitReturnControl(x, y) -> GridControl.RETURN
        clearEnabled && pageMetrics.hitClearControl(x, y) -> GridControl.CLEAR
        else -> null
    }

    private fun resetGridTouch() {
        recyclePageTracker()
        gridFling.recycleTracker()
        pointerId = -1
        controlPress.reset()
        isTabDragging = false
        downIndex = -1
        pressedIndex = -1
        isPageDragging = false
        isGridScrolling = false
        tapFeedback.cancel()
    }

    private fun schedulePressFeedback(tab: ClipboardTab, index: Int) {
        tapFeedback.schedule {
            pointerId >= 0 &&
                activeTab == tab &&
                downIndex == index &&
                pressedIndex == index &&
                !isPageDragging &&
                !isGridScrolling &&
                !isTabDragging &&
                !controlPress.isActive &&
                !menu.isOpen &&
                !confirm.isActive
        }
    }

    private fun scheduleLongPress(tab: ClipboardTab, index: Int) {
        longPressTimer.schedule(host.tuning.gestures.longPressMs) {
            if (pointerId < 0 || activeTab != tab || downIndex != index || isPageDragging ||
                isGridScrolling
            ) {
                return@schedule
            }
            if (controlPress.isActive || isTabDragging || pressedIndex != index) {
                return@schedule
            }
            val activePointer = pointerId
            if (!menu.open(tab, index, activePointer, scrollFor(tab))) return@schedule
            tapFeedback.markHandled()
            pressedIndex = -1
            recyclePageTracker()
            gridFling.recycleTracker()
        }
    }

    private fun startPageTracking(event: MotionEvent) {
        recyclePageTracker()
        pageTracker = VelocityTracker.obtain().also { it.addMovement(event) }
        gridFling.startTracking(event)
    }

    private fun computePageVelocityX(id: Int): Float {
        val current = pageTracker ?: return 0f
        current.computeCurrentVelocity(1000, maxFlingVelocity)
        return current.getXVelocity(id)
    }

    private fun recyclePageTracker() {
        pageTracker?.recycle()
        pageTracker = null
    }

    private fun applyOverscroll(dx: Float): Float {
        val currentLayout = layout ?: return 0f
        val pageIndex = currentLayout.tabs.indexOf(activeTab).coerceAtLeast(0)
        val lastIndex = currentLayout.tabs.lastIndex
        val width = host.metrics.fullPage.gridWidthPx
        val resist = host.tuning.gestures.clipboardOverscrollResistance
        return when {
            pageIndex <= 0 && dx > 0f -> dx * resist
            pageIndex >= lastIndex && dx < 0f -> dx * resist
            else -> dx.coerceIn(-width, width)
        }
    }

    private fun settlePageDrag(offset: Float, velocityX: Float) {
        val currentLayout = layout ?: run {
            dragOffsetPx = 0f
            return
        }
        val pageIndex = currentLayout.tabs.indexOf(activeTab).coerceAtLeast(0)
        val lastIndex = currentLayout.tabs.lastIndex
        val width = max(1f, host.metrics.fullPage.gridWidthPx)
        val travel = -offset / width
        val snapThreshold = host.tuning.gestures.clipboardPageSnapThreshold
        val targetIndex = when {
            velocityX <= -minFlingVelocity -> pageIndex + 1
            velocityX >= minFlingVelocity -> pageIndex - 1
            travel >= snapThreshold -> pageIndex + 1
            travel <= -snapThreshold -> pageIndex - 1
            else -> pageIndex
        }.coerceIn(0, lastIndex)
        val targetTab = currentLayout.tabs[targetIndex]
        val endOffset = (pageIndex - targetIndex) * width
        if (targetTab != activeTab) {
            activeTab = targetTab
        }
        val startOffset = offset - endOffset
        if (abs(startOffset) < 1f) {
            dragOffsetPx = 0f
            host.invalidate()
            return
        }
        settleAnimator.animate(
            from = startOffset,
            to = 0f,
            durationMs = host.tuning.animation.clipboardPageSettleMs,
            onUpdate = { value ->
                dragOffsetPx = value
                host.invalidate()
            },
            onEnd = {
                dragOffsetPx = 0f
                host.invalidate()
            },
        )
    }

    fun pressedIndexForTest(): Int = pressedIndex

    fun activeTabForTest(): ClipboardTab = activeTab

    fun menuOpenForTest(): Boolean = menu.isOpen

    fun menuPlacementContainsForTest(x: Float, y: Float): Boolean =
        menu.containsForTest(x, y)

    fun menuItemIndexAtForTest(x: Float, y: Float): Int =
        menu.indexAtForTest(x, y)

    fun viewingTextForTest(): String? = viewer.viewingText

    fun viewerScrollPxForTest(): Float = viewer.scrollPx

    fun gridScrollPxForTest(tab: ClipboardTab = activeTab): Float = scrollFor(tab)
}
