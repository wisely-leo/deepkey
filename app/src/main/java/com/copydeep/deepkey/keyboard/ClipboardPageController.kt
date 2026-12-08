package com.copydeep.deepkey.keyboard

import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.render.ClipboardRenderState
import kotlin.math.abs
import kotlin.math.max

/**
 * Coordinator for the two-page clipboard picker ([ClipboardTab.FAVORITES] on
 * the left, [ClipboardTab.RECENT] on the right). Owns the 2x3 grid, two-page
 * horizontal swipe, and bottom tab bar, while delegating modal sub-flows to
 * [ClipboardConfirmSession], [ClipboardViewerSession], and
 * [ClipboardMenuSession].
 */
internal class ClipboardPageController(private val view: KeyboardView) {

    var activeTab: ClipboardTab = ClipboardTab.RECENT
        private set

    private var dragOffsetPx = 0f
    private var pressedIndex = -1
    private var returnPressed = false
    private var clearPressed = false

    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var dragOriginX = 0f
    private var startedOnReturn = false
    private var startedOnClear = false
    private var isTabDragging = false
    private var downIndex = -1
    private var isPageDragging = false
    private var verticalDrag = false
    private val longPressTimer = DelayedTimer(view.handler)
    private val pressFeedbackTimer = DelayedTimer(view.handler)
    private var pressFeedbackFired = false
    private val settleAnimator = FloatSettleAnimator()

    private var pageTracker: VelocityTracker? = null
    private val maxFlingVelocity: Float =
        ViewConfiguration.get(view.context).scaledMaximumFlingVelocity.toFloat()

    private val confirm = ClipboardConfirmSession(view)
    private val viewer = ClipboardViewerSession(view)
    private val menu = ClipboardMenuSession(
        view = view,
        onReleaseHoldPointer = {
            pointerId = -1
            downIndex = -1
            pressedIndex = -1
        },
        onAction = ::executeMenuAction,
    )

    private val layout: ClipboardPageLayout? get() = view.clipboardPageLayout

    val isMenuOpen: Boolean get() = menu.isOpen

    val isViewerOpen: Boolean get() = viewer.isOpen

    fun resetForEntry(tab: ClipboardTab = ClipboardTab.RECENT) {
        activeTab = tab
        cancel()
    }

    fun selectTab(tab: ClipboardTab) {
        if (viewer.isOpen) return
        menu.dismiss()
        confirm.dismiss()
        settleAnimator.cancel()
        activeTab = tab
        dragOffsetPx = 0f
        pressedIndex = -1
        view.invalidate()
    }

    fun closeViewer() {
        viewer.close()
    }

    fun cancel() {
        longPressTimer.cancel()
        pressFeedbackTimer.cancel()
        settleAnimator.cancel()
        menu.dismiss()
        confirm.dismiss()
        viewer.cancel()
        resetGridTouch()
        dragOffsetPx = 0f
        view.invalidate()
    }

    fun onEntriesChanged() {
        // Underlying list changed (e.g. a new copy arrived while open); cancel
        // any live press, open context menu, or stale confirmation bar while
        // preserving an active full-text viewer session.
        longPressTimer.cancel()
        pressFeedbackTimer.cancel()
        menu.dismiss()
        confirm.dismiss()
        pressedIndex = -1
        downIndex = -1
        pressFeedbackFired = false
        if (!viewer.isOpen) {
            settleAnimator.cancel()
            resetGridTouch()
            dragOffsetPx = 0f
        }
        view.invalidate()
    }

    /** Populates a reusable [ClipboardRenderState] with zero per-frame allocations. */
    fun fillRenderState(
        state: ClipboardRenderState,
        layout: ClipboardPageLayout,
        chinese: Boolean,
    ) {
        val pending = confirm.pending
        state.activeTab = activeTab
        state.dragOffsetPx = dragOffsetPx
        state.pressedIndex = pressedIndex
        state.viewingText = viewer.viewingText
        state.viewerScrollPx = viewer.scrollPx
        state.returnPressed = if (viewer.isOpen) viewer.returnPressed else returnPressed
        state.clearPressed = clearPressed
        state.viewerPastePressed = viewer.pastePressed
        state.emptyRecentLabel = if (chinese) "无剪切板记录" else "No Clipboard Items"
        state.emptyFavoritesLabel = if (chinese) "暂无收藏记录" else "No Favorites"
        state.confirmPrompt = when (pending) {
            is ClipboardConfirm.DeleteItem -> if (chinese) "删除此条" else "Delete item"
            is ClipboardConfirm.ClearTab -> if (chinese) "删除全部" else "Delete all"
            null -> null
        }
        state.confirmCancelLabel = if (pending != null) {
            if (chinese) "取消" else "Cancel"
        } else {
            ""
        }
        state.confirmActionLabel = if (pending != null) {
            if (chinese) "确认" else "Confirm"
        } else {
            ""
        }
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
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    private fun executeMenuAction(action: ClipboardMenuAction, tab: ClipboardTab, text: String) {
        when (action) {
            ClipboardMenuAction.VIEW -> viewer.open(text)
            ClipboardMenuAction.FAVORITE -> view.listener?.onClipboardFavorite(text)
            ClipboardMenuAction.MOVE_PREV -> view.listener?.onClipboardMoveFavorite(text, -1)
            ClipboardMenuAction.MOVE_NEXT -> view.listener?.onClipboardMoveFavorite(text, 1)
            ClipboardMenuAction.DELETE -> confirm.open(ClipboardConfirm.DeleteItem(tab, text))
        }
    }

    private fun handleGridDown(event: MotionEvent) {
        if (pointerId >= 0) return
        settleAnimator.cancel()
        val idx = event.actionIndex
        pointerId = event.getPointerId(idx)
        val x = event.getX(idx)
        val y = event.getY(idx)
        downX = x
        downY = y
        isPageDragging = false
        verticalDrag = false
        pressFeedbackFired = false
        dragOffsetPx = 0f

        val pageMetrics = view.metrics.emojiPage
        val currentLayout = layout
        val clearEnabled = currentLayout?.hasItems(activeTab) == true
        startedOnReturn = pageMetrics.hitReturnControl(x, y)
        startedOnClear = !startedOnReturn && clearEnabled && pageMetrics.hitClearControl(x, y)
        returnPressed = startedOnReturn
        clearPressed = startedOnClear
        val hitTab = if (startedOnReturn || startedOnClear) {
            -1
        } else {
            currentLayout?.tabIndexAt(x, y) ?: -1
        }
        if (hitTab >= 0 && currentLayout != null) {
            // Immediate tab switch + scrubbing support, matching the emoji category bar.
            isTabDragging = true
            downIndex = -1
            pressedIndex = -1
            val targetTab = currentLayout.tabs[hitTab]
            if (targetTab != activeTab) {
                activeTab = targetTab
                dragOffsetPx = 0f
            }
            view.feedbackVibrate()
            recyclePageTracker()
            view.invalidate()
            return
        }
        isTabDragging = false
        downIndex = if (startedOnReturn || startedOnClear) {
            -1
        } else {
            currentLayout?.indexAt(activeTab, x, y) ?: -1
        }
        pressedIndex = downIndex
        when {
            startedOnReturn || startedOnClear -> {
                view.feedback()
                recyclePageTracker()
            }
            else -> {
                if (pressedIndex >= 0) {
                    // Delay the press haptic so a horizontal page swipe starting
                    // on a card does not buzz like a tap (matching EmojiPageController).
                    schedulePressFeedback(activeTab, pressedIndex)
                    scheduleLongPress(activeTab, pressedIndex)
                }
                startPageTracking(event)
            }
        }
        view.invalidate()
    }

    private fun handleGridMove(event: MotionEvent) {
        val idx = event.findPointerIndex(pointerId)
        if (idx < 0) return
        val x = event.getX(idx)
        val y = event.getY(idx)
        val pageMetrics = view.metrics.emojiPage
        if (isTabDragging) {
            val currentLayout = layout ?: return
            val tabIdx = currentLayout.tabIndexForX(x)
            val targetTab = currentLayout.tabs.getOrNull(tabIdx) ?: return
            if (targetTab != activeTab) {
                activeTab = targetTab
                dragOffsetPx = 0f
                pressedIndex = -1
                view.feedbackVibrate()
                view.invalidate()
            }
            return
        }
        if (startedOnReturn) {
            val pressed = pageMetrics.hitReturnControl(x, y)
            if (pressed != returnPressed) {
                returnPressed = pressed
                view.invalidate()
            }
            return
        }
        if (startedOnClear) {
            val pressed = pageMetrics.hitClearControl(x, y)
            if (pressed != clearPressed) {
                clearPressed = pressed
                view.invalidate()
            }
            return
        }

        pageTracker?.addMovement(event)
        if (verticalDrag) return
        val dx = x - downX
        val dy = y - downY
        val slop = view.moveSlopPx
        if (!isPageDragging) {
            if (abs(dy) >= slop && abs(dy) > abs(dx)) {
                verticalDrag = true
                pressedIndex = -1
                downIndex = -1
                pressFeedbackTimer.cancel()
                longPressTimer.cancel()
                view.invalidate()
                return
            }
            if (abs(dx) >= slop && abs(dx) >= abs(dy)) {
                isPageDragging = true
                dragOriginX = x
                pressedIndex = -1
                downIndex = -1
                pressFeedbackTimer.cancel()
                longPressTimer.cancel()
            }
        }
        if (isPageDragging) {
            val next = applyOverscroll(x - dragOriginX)
            if (next != dragOffsetPx) {
                dragOffsetPx = next
                view.invalidate()
            }
            return
        }

        if (downIndex < 0) return
        val cell = layout?.indexAt(activeTab, x, y) ?: -1
        val nextPressed = if (pressedIndex >= 0 && cell == downIndex) downIndex else -1
        if (nextPressed != pressedIndex) {
            pressedIndex = nextPressed
            if (nextPressed < 0) {
                pressFeedbackTimer.cancel()
                longPressTimer.cancel()
            }
            view.invalidate()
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
        val wasReturn = startedOnReturn
        val wasClear = startedOnClear
        val wasTabDragging = isTabDragging
        val wasDragging = isPageDragging
        val wasVerticalDrag = verticalDrag
        val feedbackFired = pressFeedbackFired
        val commitIndex = if (pressedIndex == downIndex) downIndex else -1
        if (!wasReturn && !wasClear && !wasTabDragging) pageTracker?.addMovement(event)
        val vx = if (wasDragging) computePageVelocityX(id) else 0f

        longPressTimer.cancel()
        pressFeedbackTimer.cancel()
        resetGridTouch()

        val pageMetrics = view.metrics.emojiPage
        val currentLayout = layout
        when {
            wasReturn -> if (pageMetrics.hitReturnControl(x, y)) view.closeClipboardPage()
            wasClear -> if (pageMetrics.hitClearControl(x, y) && currentLayout?.hasItems(activeTab) == true) {
                confirm.open(ClipboardConfirm.ClearTab(activeTab))
            }
            wasTabDragging -> Unit // already switched live on press/scrub
            wasDragging -> settlePageDrag(dragOffsetPx, vx)
            !wasVerticalDrag && commitIndex >= 0 -> {
                if (currentLayout != null && currentLayout.indexAt(activeTab, x, y) == commitIndex) {
                    currentLayout.itemsFor(activeTab).getOrNull(commitIndex)?.let {
                        if (!feedbackFired) view.feedbackVibrate()
                        view.listener?.onClipboardEntry(it)
                    }
                }
            }
        }
        view.invalidate()
    }

    private fun resetGridTouch() {
        recyclePageTracker()
        pointerId = -1
        startedOnReturn = false
        startedOnClear = false
        returnPressed = false
        clearPressed = false
        isTabDragging = false
        downIndex = -1
        pressedIndex = -1
        isPageDragging = false
        verticalDrag = false
        pressFeedbackFired = false
    }

    private fun schedulePressFeedback(tab: ClipboardTab, index: Int) {
        pressFeedbackFired = false
        pressFeedbackTimer.schedule(view.tuning.gestures.emojiPressFeedbackDelayMs) {
            if (pointerId >= 0 &&
                activeTab == tab &&
                downIndex == index &&
                pressedIndex == index &&
                !isPageDragging &&
                !verticalDrag &&
                !isTabDragging &&
                !startedOnReturn &&
                !startedOnClear &&
                !menu.isOpen &&
                !confirm.isActive
            ) {
                pressFeedbackFired = true
                view.feedbackVibrate()
            }
        }
    }

    private fun scheduleLongPress(tab: ClipboardTab, index: Int) {
        longPressTimer.schedule(view.tuning.gestures.longPressMs) {
            if (pointerId < 0 || activeTab != tab || downIndex != index || isPageDragging) {
                return@schedule
            }
            if (startedOnReturn || startedOnClear || isTabDragging || pressedIndex != index) {
                return@schedule
            }
            pressFeedbackTimer.cancel()
            pressFeedbackFired = true
            pressedIndex = -1
            menu.open(tab, index, pointerId)
        }
    }

    private fun startPageTracking(event: MotionEvent) {
        recyclePageTracker()
        pageTracker = VelocityTracker.obtain().also { it.addMovement(event) }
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
        val width = view.metrics.emojiPage.contentWidthPx
        val resist = view.tuning.gestures.emojiOverscrollResistance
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
        val width = max(1f, view.metrics.emojiPage.contentWidthPx)
        val travel = -offset / width
        val minFling = viewer.minimumFlingVelocity
        val targetIndex = when {
            velocityX <= -minFling -> pageIndex + 1
            velocityX >= minFling -> pageIndex - 1
            travel >= PAGE_SNAP_THRESHOLD -> pageIndex + 1
            travel <= -PAGE_SNAP_THRESHOLD -> pageIndex - 1
            else -> pageIndex
        }.coerceIn(0, lastIndex)
        val targetTab = currentLayout.tabs[targetIndex]
        val endOffset = (pageIndex - targetIndex) * width
        if (targetTab == activeTab && abs(offset) < 1f) {
            dragOffsetPx = 0f
            view.invalidate()
            return
        }
        settleAnimator.animate(
            from = offset,
            to = endOffset,
            durationMs = view.tuning.animation.emojiPageSettleMs,
            onUpdate = { value ->
                dragOffsetPx = value
                view.invalidate()
            },
            onEnd = {
                activeTab = targetTab
                dragOffsetPx = 0f
                view.invalidate()
            },
        )
    }

    internal fun pressedIndexForTest(): Int = pressedIndex

    internal fun activeTabForTest(): ClipboardTab = activeTab

    internal fun menuOpenForTest(): Boolean = menu.isOpen

    internal fun menuPlacementContainsForTest(x: Float, y: Float): Boolean =
        menu.containsForTest(x, y)

    internal fun menuItemIndexAtForTest(x: Float, y: Float): Int =
        menu.indexAtForTest(x, y)

    internal fun viewingTextForTest(): String? = viewer.viewingText

    private companion object {
        const val PAGE_SNAP_THRESHOLD = 0.35f
    }
}
