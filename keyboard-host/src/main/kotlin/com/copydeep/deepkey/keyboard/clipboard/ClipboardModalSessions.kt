package com.copydeep.deepkey.keyboard.clipboard

import android.view.MotionEvent
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.core.FullPageMetrics
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.core.FlingScroller
import com.copydeep.deepkey.keyboard.core.LatchingControlPress
import kotlin.math.abs

/** Destructive clipboard action awaiting user confirmation. */
internal sealed interface ClipboardConfirm {
    data class DeleteItem(val tab: ClipboardTab, val text: String) : ClipboardConfirm
    data class ClearTab(val tab: ClipboardTab) : ClipboardConfirm
}

/**
 * Inline bottom-bar confirmation session for deleting a single clipboard card
 * or clearing an entire tab (`Cancel | prompt | Confirm`).
 */
internal class ClipboardConfirmSession(private val host: ClipboardPageController.Host) {

    var pending: ClipboardConfirm? = null
        private set

    private val buttonPress = LatchingControlPress<Int>()

    val pressedButton: Int get() = buttonPress.pressedTarget ?: -1

    val isActive: Boolean get() = pending != null

    private var pointerId = -1

    fun open(confirm: ClipboardConfirm) {
        pending = confirm
        resetTouch()
        host.invalidate()
    }

    fun dismiss() {
        pending = null
        resetTouch()
    }

    fun cancelTouch() {
        resetTouch()
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        val confirm = pending ?: return true
        val currentLayout = host.layout ?: run {
            dismiss()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hadPressed = buttonPress.isActive
                if (pointerId >= 0) resetTouch()
                val idx = event.actionIndex
                val hit = currentLayout.confirmBarButtonAt(event.getX(idx), event.getY(idx))
                if (hit >= 0) {
                    pointerId = event.getPointerId(idx)
                    buttonPress.start(hit)
                    host.feedback(FeedbackEvent.HAPTIC_TAP)
                    host.invalidate()
                } else if (hadPressed) {
                    host.invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (pointerId < 0 || !buttonPress.isActive) return true
                val idx = event.findPointerIndex(pointerId)
                if (idx < 0) return true
                val hit = currentLayout.confirmBarButtonAt(event.getX(idx), event.getY(idx))
                    .takeIf { it >= 0 }
                if (buttonPress.update(hit)) {
                    host.invalidate()
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> {
                if (pointerId < 0 || event.getPointerId(event.actionIndex) != pointerId) return true
                val idx = event.findPointerIndex(pointerId)
                val x = if (idx >= 0) event.getX(idx) else -1f
                val y = if (idx >= 0) event.getY(idx) else -1f
                val hit = currentLayout.confirmBarButtonAt(x, y).takeIf { it >= 0 }
                val committed = buttonPress.finish(hit)
                resetTouch()
                when (committed) {
                    ClipboardPageLayout.CONFIRM_BUTTON_CANCEL -> dismiss()
                    ClipboardPageLayout.CONFIRM_BUTTON_CONFIRM -> {
                        dismiss()
                        when (confirm) {
                            is ClipboardConfirm.DeleteItem ->
                                host.onDeleteItem(confirm.tab, confirm.text)
                            is ClipboardConfirm.ClearTab ->
                                host.onClearTab(confirm.tab)
                        }
                    }
                }
                host.invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                resetTouch()
                host.invalidate()
            }
        }
        return true
    }

    private fun resetTouch() {
        pointerId = -1
        buttonPress.reset()
    }
}

/**
 * Full-text read-only viewer session for inspecting long clipboard entries with
 * vertical inertial scrolling, bottom-left return, and bottom-right send/paste.
 */
internal class ClipboardViewerSession(private val host: ClipboardPageController.Host) {

    private enum class Control { RETURN, PASTE }

    var viewingText: String? = null
        private set

    var scrollPx: Float = 0f
        private set

    private val controlPress = LatchingControlPress<Control>()

    val returnPressed: Boolean get() = controlPress.pressedTarget == Control.RETURN

    val pastePressed: Boolean get() = controlPress.pressedTarget == Control.PASTE

    val isOpen: Boolean get() = viewingText != null

    private var pointerId = -1
    private var downY = 0f
    private var isScrolling = false

    private val fling = FlingScroller(
        view = host.hostView,
        handler = host.handler,
        axis = FlingScroller.Axis.VERTICAL,
        fallbackFrameMs = host.tuning.animation.flingFrameMs,
        gestures = host.tuning.gestures,
        onScrollUpdate = { scroll ->
            scrollPx = scroll
            host.invalidate()
        },
    )

    fun open(text: String) {
        fling.reset()
        viewingText = text
        scrollPx = 0f
        resetTouch()
        // Pre-build viewer StaticLayout outside onDraw() before first frame renders.
        currentMaxScroll()
        host.invalidate()
    }

    fun close() {
        if (viewingText == null) return
        cancel()
        host.invalidate()
    }

    fun cancel() {
        fling.reset()
        viewingText = null
        scrollPx = 0f
        resetTouch()
    }

    fun onMetricsChanged() {
        if (viewingText == null) return
        fling.reset()
        scrollPx = scrollPx.coerceIn(0f, currentMaxScroll())
        resetTouch()
    }

    fun cancelTouch() {
        if (viewingText == null) return
        fling.reset()
        scrollPx = scrollPx.coerceIn(0f, currentMaxScroll())
        resetTouch()
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        val metrics = host.metrics.fullPage
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (pointerId >= 0) cancelTouch()
                fling.stop()
                val idx = event.actionIndex
                pointerId = event.getPointerId(idx)
                val x = event.getX(idx)
                downY = event.getY(idx)
                controlPress.reset()
                controlAt(metrics, x, downY)?.let(controlPress::start)
                isScrolling = false
                if (controlPress.isActive) {
                    host.feedback(FeedbackEvent.HAPTIC_TAP)
                } else {
                    fling.startTracking(event)
                }
                host.invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(pointerId)
                if (idx < 0) return true
                val x = event.getX(idx)
                val y = event.getY(idx)
                if (controlPress.isActive) {
                    if (controlPress.update(controlAt(metrics, x, y))) {
                        host.invalidate()
                    }
                    return true
                }
                fling.addMovement(event)
                val dy = y - downY
                val slop = host.moveSlopPx
                if (!isScrolling && abs(dy) >= slop) {
                    isScrolling = true
                    fling.beginDrag(
                        currentScrollPx = scrollPx,
                        downCoordPx = downY,
                        currentCoordPx = y,
                        slopPx = slop,
                        maxScrollPx = currentMaxScroll(),
                        viewportSpanPx = viewerViewportHeightPx(),
                    )
                }
                if (isScrolling) {
                    val next = fling.dragTo(
                        coordPx = y,
                        maxScrollPx = currentMaxScroll(),
                        viewportSpanPx = viewerViewportHeightPx(),
                    )
                    if (next != scrollPx) {
                        scrollPx = next
                        host.invalidate()
                    }
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> {
                if (event.getPointerId(event.actionIndex) != pointerId) return true
                val idx = event.findPointerIndex(pointerId)
                val id = pointerId
                val x = if (idx >= 0) event.getX(idx) else -1f
                val y = if (idx >= 0) event.getY(idx) else -1f
                val wasControl = controlPress.isActive
                val committed = if (wasControl) {
                    controlPress.finish(controlAt(metrics, x, y))
                } else {
                    null
                }
                val wasScrolling = isScrolling
                if (!wasControl) fling.addMovement(event)
                val velocity = if (!wasControl) fling.dominantAxisVelocity(id) else 0f
                resetTouch()
                fling.recycleTracker()

                if (wasControl) {
                    when (committed) {
                        Control.RETURN -> close()
                        Control.PASTE -> {
                            viewingText?.let(host::onEntrySelected)
                            fling.springBackIfOverscrolled(scrollPx, currentMaxScroll())
                        }
                        null -> fling.springBackIfOverscrolled(scrollPx, currentMaxScroll())
                    }
                } else if (wasScrolling) {
                    fling.endDrag(
                        currentScrollPx = scrollPx,
                        velocityPxPerSec = velocity,
                        maxScrollPx = currentMaxScroll(),
                        viewportSpanPx = viewerViewportHeightPx(),
                    )
                } else {
                    fling.springBackIfOverscrolled(scrollPx, currentMaxScroll())
                }
                host.invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                fling.reset()
                scrollPx = scrollPx.coerceIn(0f, currentMaxScroll())
                resetTouch()
                host.invalidate()
            }
        }
        return true
    }

    private fun controlAt(metrics: FullPageMetrics, x: Float, y: Float): Control? = when {
        metrics.hitReturnControl(x, y) -> Control.RETURN
        metrics.hitClearControl(x, y) -> Control.PASTE
        else -> null
    }

    private fun resetTouch() {
        pointerId = -1
        controlPress.reset()
        isScrolling = false
    }

    private fun currentMaxScroll(): Float {
        val text = viewingText ?: return 0f
        val currentLayout = host.layout ?: return 0f
        return host.viewerMaxScrollPx(text, currentLayout)
    }

    private fun viewerViewportHeightPx(): Float {
        val bounds = host.layout?.viewerCardBounds() ?: return 0f
        return (bounds.bottom - bounds.top).coerceAtLeast(0f)
    }
}

/**
 * Horizontal capsule context menu session for long-pressed clipboard cards.
 * Opens with zero default selection, supports hold-and-slide selection, and
 * latches open on in-place lift for tap selection or outside-tap dismissal.
 */
internal class ClipboardMenuSession(
    private val host: ClipboardPageController.Host,
    private val onReleaseHoldPointer: () -> Unit,
    private val onAction: (ClipboardMenuAction, ClipboardTab, String) -> Unit,
) {
    private var popup: ClipboardMenuPopup? = null
    private var tab = ClipboardTab.RECENT
    private var text = ""
    private var items: List<ClipboardMenuItem> = emptyList()
    private var selectedIndex = -1
    private var holdPointerId = -1
    private var enteredDuringHold = false
    private var tapPointerId = -1

    var isOpen: Boolean = false
        private set

    fun open(
        tab: ClipboardTab,
        index: Int,
        pointerId: Int,
        scrollPx: Float = 0f,
    ): Boolean {
        val currentLayout = host.layout ?: return false
        val tabItems = currentLayout.itemsFor(tab)
        val itemText = tabItems.getOrNull(index) ?: return false
        val bounds = currentLayout.cellBounds(tab, index, scrollPx) ?: return false
        val strings = KeyboardStrings.locale(host.chromeLanguageTag)
        val actions = when (tab) {
            ClipboardTab.RECENT -> listOf(
                ClipboardMenuItem(ClipboardMenuAction.VIEW, strings.clipboardMenuView),
                ClipboardMenuItem(ClipboardMenuAction.FAVORITE, strings.clipboardMenuFavorite),
                ClipboardMenuItem(
                    ClipboardMenuAction.DELETE,
                    strings.clipboardMenuDelete,
                    destructive = true,
                ),
            )
            ClipboardTab.FAVORITES -> listOf(
                ClipboardMenuItem(ClipboardMenuAction.VIEW, strings.clipboardMenuView),
                ClipboardMenuItem(
                    ClipboardMenuAction.MOVE_PREV,
                    strings.clipboardMenuMovePrev,
                    enabled = index > 0,
                ),
                ClipboardMenuItem(
                    ClipboardMenuAction.MOVE_NEXT,
                    strings.clipboardMenuMoveNext,
                    enabled = index < tabItems.lastIndex,
                ),
                ClipboardMenuItem(
                    ClipboardMenuAction.DELETE,
                    strings.clipboardMenuDelete,
                    destructive = true,
                ),
            )
        }
        val menuPopup = popup ?: ClipboardMenuPopup(host.overlayHost).also { popup = it }
        val shown = menuPopup.show(
            cardBounds = bounds,
            row = currentLayout.rowOf(index) - currentLayout.firstVisibleRow(scrollPx),
            metrics = host.metrics,
            theme = host.theme,
            items = actions,
            areaLeftPx = currentLayout.cardsLeftPx,
            areaRightPx = currentLayout.cardsRightPx,
            onPreempted = ::clearStateWithoutDismissingWindow,
        )
        if (!shown) {
            dismiss()
            return false
        }
        isOpen = true
        this.tab = tab
        this.text = itemText
        this.items = actions
        selectedIndex = -1
        holdPointerId = pointerId
        enteredDuringHold = false
        tapPointerId = -1
        host.feedback(FeedbackEvent.LONG_PRESS_OPEN)
        host.invalidate()
        return true
    }

    fun dismiss() {
        popup?.dismiss()
        resetSessionFields()
    }

    private fun clearStateWithoutDismissingWindow() {
        val hadHold = holdPointerId >= 0
        popup?.clearStateWithoutDismissingWindow()
        resetSessionFields()
        if (hadHold) onReleaseHoldPointer()
        host.invalidate()
    }

    private fun resetSessionFields() {
        isOpen = false
        text = ""
        items = emptyList()
        selectedIndex = -1
        holdPointerId = -1
        enteredDuringHold = false
        tapPointerId = -1
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        val currentPopup = popup ?: run {
            val hadHold = holdPointerId >= 0
            dismiss()
            if (hadHold) onReleaseHoldPointer()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (holdPointerId >= 0) {
                    holdPointerId = -1
                    onReleaseHoldPointer()
                }
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                val hit = enabledIndexAt(currentPopup, event.getX(idx), event.getY(idx))
                if (hit >= 0) {
                    tapPointerId = id
                    selectedIndex = hit
                    currentPopup.updateSelection(hit)
                    host.feedback(FeedbackEvent.HAPTIC_TAP)
                } else {
                    dismiss()
                    host.invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val activeId = if (holdPointerId >= 0) holdPointerId else tapPointerId
                if (activeId < 0) return true
                val idx = event.findPointerIndex(activeId)
                if (idx < 0) return true
                val hit = enabledIndexAt(currentPopup, event.getX(idx), event.getY(idx))
                if (holdPointerId >= 0 && hit >= 0) {
                    enteredDuringHold = true
                }
                if (hit != selectedIndex) {
                    selectedIndex = hit
                    currentPopup.updateSelection(hit)
                    if (hit >= 0) host.feedback(FeedbackEvent.SELECTION_TICK)
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> {
                val liftedId = event.getPointerId(event.actionIndex)
                if (liftedId == holdPointerId) {
                    val selected = selectedIndex
                    val entered = enteredDuringHold
                    holdPointerId = -1
                    onReleaseHoldPointer()
                    if (selected in items.indices && items[selected].enabled) {
                        val action = items[selected].action
                        val targetTab = tab
                        val targetText = text
                        dismiss()
                        onAction(action, targetTab, targetText)
                    } else if (entered) {
                        dismiss()
                    } else {
                        selectedIndex = -1
                        currentPopup.updateSelection(-1)
                    }
                    host.invalidate()
                } else if (liftedId == tapPointerId) {
                    val action = items.getOrNull(selectedIndex)?.takeIf { it.enabled }?.action
                    val targetTab = tab
                    val targetText = text
                    tapPointerId = -1
                    dismiss()
                    if (action != null) onAction(action, targetTab, targetText)
                    host.invalidate()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                dismiss()
                onReleaseHoldPointer()
                host.invalidate()
            }
        }
        return true
    }

    fun containsForTest(x: Float, y: Float): Boolean = popup?.contains(x, y) == true

    fun indexAtForTest(x: Float, y: Float): Int = popup?.indexAt(x, y) ?: -1

    private fun enabledIndexAt(popup: ClipboardMenuPopup, x: Float, y: Float): Int {
        val index = popup.indexAt(x, y)
        return if (index in items.indices && items[index].enabled) index else -1
    }
}
