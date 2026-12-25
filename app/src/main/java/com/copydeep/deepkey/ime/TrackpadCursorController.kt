package com.copydeep.deepkey.ime
import android.annotation.SuppressLint
import android.graphics.RectF
import android.os.Build
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.TextBoundsInfoResult
import com.copydeep.deepkey.keyboard.popup.PreviewCursorPopup
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode
import java.util.concurrent.Executor
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Owns one space-trackpad cursor gesture from long press to release: the drag
 * mode picked for this gesture, the API34 text bounds the drag resolves
 * against, the preview overlay, and the edge auto-scroll.
 *
 * The drag cursor only runs on editors that answer API34's
 * `requestTextBoundsInfo`. When the focused editor does not support it (or
 * stops answering), the gesture is dropped and [Host.onBoundsUnsupported]
 * hands the trackpad back to the built-in step-by-step cursor movement.
 */
internal class TrackpadCursorController(
    private val host: Host,
) {
    interface Host {
        /** Drag style chosen in settings; read once when the gesture starts. */
        val dragMode: TrackpadDragMode
        val connection: InputConnection?
        /** True while the pinyin buffer owns a composing span in the editor. */
        val chineseComposing: Boolean
        /** Whether the focused editor runs the IME's drag cursor at all. */
        val trackpadCursorEnabled: Boolean
        /** Editor caret offset, or -1 when unknown. */
        val cursorIndex: Int
        /** True while the editor reports a non-collapsed selection. */
        val hasSelection: Boolean
        /** View that hosts the preview overlay, or null before the keyboard exists. */
        val overlayHost: View?
        /** Accent colour for the preview cursor. */
        val accentColor: Int
        fun post(runnable: Runnable)
        fun postDelayed(runnable: Runnable, delayMs: Long)
        fun removeCallbacks(runnable: Runnable)
        /** Applies [offset] to the editor (or to the pinyin caret). */
        fun applyOffset(anchor: PreviewCursorAnchor, offset: Int, refresh: Boolean)
        /**
         * One edge-scroll step: moves the editor caret to [offset]. Vertical
         * steps land on the first character outside the visible range so the
         * editor scrolls exactly one line into view; horizontal steps then
         * move one grapheme toward [direction]. Returns false at the text's
         * boundary.
         */
        fun scrollCaretTo(offset: Int, direction: CursorEdgeDirection): Boolean
        /**
         * The focused editor does not support API34 text bounds: the drag is
         * dropped and trackpad drags fall back to the built-in step movement
         * until the editor changes.
         */
        fun onBoundsUnsupported()
    }

    private class Session(
        val mode: TrackpadDragMode,
        val density: Float,
    ) {
        var anchor: PreviewCursorAnchor? = null
        /** API34 character boxes for this drag. */
        var bounds: TextBoundsAnchor? = null
        var popup: PreviewCursorPopup? = null
        var hasGeometry = false
        var startX = 0f
        var startCenterY = 0f
        var markerTop = 0f
        var markerBottom = 0f
        /** Virtual finger position in screen pixels (start marker + drag delta). */
        var dragX = 0f
        var dragCenterY = 0f
        /** Last meaningful drag direction on the moving axis: -1 / 1 / 0 none. */
        var trendX = 0
        var trendY = 0
        var hasReference = false
        var referenceX = 0f
        var referenceY = 0f
        var moved = false
        /**
         * True while a selection the editor held when the gesture started has
         * not been collapsed yet. Any movement of the preview cursor ends the
         * selection immediately.
         */
        var selectionPending = false
        /** Last offset the direct (non-overlay) drag already applied. */
        var lastAppliedOffset = -1
        /** Pending API34 answer timeout for this drag. */
        var fallback: Runnable? = null
        /** Latest requestTextBoundsInfo token, so stale answers are ignored. */
        var boundsRequest = 0
        // Edge auto-scroll state.
        var scrollDirection: CursorEdgeDirection? = null
        var scrollRunnable: Runnable? = null
        /** True once a scroll step has moved the caret. */
        var scrolled = false
        /** True when the scroll loop stopped because the text boundary was reached. */
        var stoppedAtBoundary = false
        /** True while a scroll step waits for fresh API34 boxes around the new caret. */
        var scrollAwaitingBounds = false
        /** Ticks spent waiting for those boxes before the scroll gives up. */
        var scrollPendingTicks = 0
        /** Direction that already hit the text boundary; the same edge stays idle. */
        var blockedDirection: CursorEdgeDirection? = null
        /** Visible range the last vertical scroll step was issued against. */
        var scrollRangeStart = -1
        var scrollRangeEnd = -1

        /** Text box the drag stays inside: the editor's bounds, then the reported text. */
        fun textBox(): CursorBox? =
            anchor?.editorBox?.takeIf { it.isValid }
                ?: bounds?.contentBox?.takeIf { it.isValid }

        /** Nearest insertion to the dragged point, clamped inside the text box. */
        fun locateInsertion(): PreviewCursorLocator.Insertion? {
            val b = bounds ?: return null
            val box = textBox()
            val x = box?.clampX(dragX) ?: dragX
            val y = box?.clampY(dragCenterY) ?: dragCenterY
            return b.locateInsertion(x, y)
        }

        fun locateAtDrag(): Int? = locateInsertion()?.offset
    }

    /** Latest anchor reported while idle, so a new gesture starts from it. */
    private var lastAnchor: CursorAnchorInfo? = null
    private var session: Session? = null
    private val hostLocation = IntArray(2)
    private val resultExecutor = Executor { command -> host.post(command) }

    /** Space is held; fetch a fresh anchor before the long press fires. */
    fun onPending() {
        if (!host.dragMode.isActive || !host.trackpadCursorEnabled) return
        requestCursorAnchor()
    }

    fun onStarted() {
        val mode = host.dragMode
        if (!mode.isActive || !host.trackpadCursorEnabled) return
        endSession()
        val density = host.overlayHost?.resources?.displayMetrics?.density ?: 1f
        val current = Session(mode, density)
        session = current
        current.selectionPending = host.hasSelection
        lastAnchor?.let { attachAnchor(current, PreviewCursorAnchor(it)) }
        if (!requestTextBounds(current)) {
            fallbackToNative(current)
            return
        }
        // Editors that ignore the request never answer; hand the trackpad
        // back to the built-in stepping instead of waiting forever.
        val fallback = Runnable {
            current.fallback = null
            if (session !== current) return@Runnable
            if (current.bounds == null || !current.hasGeometry) fallbackToNative(current)
        }
        current.fallback = fallback
        host.postDelayed(fallback, TEXT_BOUNDS_FALLBACK_DELAY_MS)
    }

    fun onCursorAnchor(info: CursorAnchorInfo?) {
        if (info == null) return
        lastAnchor = info
        val current = session ?: return
        val anchor = PreviewCursorAnchor(info)
        val firstGeometry = !current.hasGeometry && attachAnchor(current, anchor)
        if (!firstGeometry) current.anchor = anchor
        if (current.bounds != null) {
            if (current.mode == TrackpadDragMode.PREVIEW && current.popup == null) showOverlay(current)
            updatePreviewPosition(current)
        }
    }

    /**
     * Called with every drag sample while the trackpad is active. Returns
     * true for the whole gesture of an active mode so the step controller
     * never moves the caret alongside the drag.
     */
    fun onDrag(x: Float, y: Float): Boolean {
        val current = session ?: return false
        if (!current.hasGeometry) return true
        if (!current.hasReference) {
            current.hasReference = true
            current.referenceX = x
            current.referenceY = y
            return true
        }
        val dx = x - current.referenceX
        val dy = y - current.referenceY
        val flat = CURSOR_ACCEL_FLAT_DP * current.density
        val ramp = CURSOR_ACCEL_RAMP_DP * current.density
        val previousX = current.dragX
        val previousY = current.dragCenterY
        current.dragX = current.startX + PreviewCursorAcceleration.travel(dx, flat, ramp, CURSOR_ACCEL_MAX_GAIN)
        current.dragCenterY = current.startCenterY +
            PreviewCursorAcceleration.travel(dy, flat, ramp, CURSOR_ACCEL_MAX_GAIN)
        val epsilon = EDGE_SCROLL_TREND_EPSILON_DP * current.density
        val stepX = current.dragX - previousX
        val stepY = current.dragCenterY - previousY
        val absStepX = abs(stepX)
        val absStepY = abs(stepY)
        // Only the axis the drag is moving along keeps a live trend, so a
        // stale perpendicular trend (moving sideways along the top edge, say)
        // cannot keep scrolling the wrong edge.
        if (absStepX >= epsilon && absStepX >= absStepY) {
            current.trendX = if (stepX > 0f) 1 else -1
            current.trendY = 0
        } else if (absStepY >= epsilon) {
            current.trendY = if (stepY > 0f) 1 else -1
            current.trendX = 0
        }
        if (dx != 0f || dy != 0f) current.moved = true
        if (current.moved) dropSelectionOnMove(current)
        if (current.mode == TrackpadDragMode.PREVIEW) {
            updatePreviewPosition(current)
        } else {
            dropAtCurrent(current)
        }
        updateEdgeScroll(current)
        return true
    }

    /**
     * Moving the preview cursor ends a selection the editor held when the
     * gesture started: the selection collapses into a caret at the offset the
     * cursor currently points at, so the editor stops selecting as soon as the
     * cursor moves instead of keeping the selection until release.
     *
     * Only the overlay mode needs this extra write: [TrackpadDragMode.DIRECT]
     * already feeds every sample through [Host.applyOffset], whose drop
     * collapses the selection on the way to the new caret.
     */
    private fun dropSelectionOnMove(current: Session) {
        if (!current.selectionPending || current.mode != TrackpadDragMode.PREVIEW) return
        val offset = current.locateAtDrag() ?: return
        val anchor = current.anchor ?: return
        current.selectionPending = false
        host.applyOffset(anchor, offset, refresh = false)
    }

    fun onStopped() {
        val current = session ?: return
        val useActualCaret = !host.chineseComposing &&
            current.scrolled &&
            (current.scrollDirection != null || current.stoppedAtBoundary)
        cancelScrollRunnable(current)
        current.scrollDirection = null
        session = null
        cancelFallback(current)
        val insertion = if (useActualCaret) null else current.locateInsertion()
        val offset = when {
            useActualCaret -> host.cursorIndex.takeIf { it >= 0 } ?: current.locateAtDrag()
            current.moved -> insertion?.offset
            else -> null
        }
        val popup = current.popup
        current.popup = null
        val anchor = current.anchor
        if (offset == null || anchor == null) {
            popup?.hide()
            return
        }
        host.applyOffset(anchor, offset, refresh = true)
        // The overlay cursor glides onto the caret slot it lands on, so the
        // hand-off to the editor's own caret reads as one continuous move.
        if (insertion != null && insertion.offset == offset) {
            popup?.settleTo(insertion.x, insertion.top, insertion.bottom)
        } else {
            popup?.hide()
        }
    }

    /** Drops the gesture without landing it (input view or session change). */
    fun discard() {
        endSession()
        lastAnchor = null
    }

    /**
     * [TrackpadDragMode.DIRECT]: moves the editor's real caret while the
     * finger drags, using the same geometry the preview cursor would have
     * been dropped at.
     */
    private fun dropAtCurrent(current: Session) {
        if (current.scrollDirection != null) return
        if (current.bounds == null) return
        val offset = current.locateAtDrag() ?: return
        if (offset == current.lastAppliedOffset) return
        val anchor = current.anchor ?: return
        current.lastAppliedOffset = offset
        host.applyOffset(anchor, offset, refresh = false)
    }

    private fun attachAnchor(current: Session, anchor: PreviewCursorAnchor): Boolean {
        val marker = anchor.insertionMarker ?: return false
        current.anchor = anchor
        current.startX = marker.centerX()
        current.startCenterY = (marker.top + marker.bottom) / 2f
        current.markerTop = marker.top
        current.markerBottom = marker.bottom
        // Editors put the insertion marker at `selectionStart`, so a live
        // selection (select-all especially) can report it far outside the
        // visible text box. Starting the drag from inside the box keeps the
        // cursor movable instead of pinned to the clamped box edge until the
        // finger has travelled the whole off-screen gap.
        anchor.editorBox?.takeIf { it.isValid }?.let { box ->
            current.startX = box.clampX(current.startX)
            current.startCenterY = box.clampY(current.startCenterY)
        }
        current.dragX = current.startX
        current.dragCenterY = current.startCenterY
        current.hasGeometry = true
        return true
    }

    private fun showOverlay(current: Session) {
        val view = host.overlayHost ?: return
        val popup = PreviewCursorPopup(view)
        val height = (current.markerBottom - current.markerTop).coerceAtLeast(1f)
        val box = current.textBox()
        val x = box?.clampX(current.dragX) ?: current.dragX
        val top = box?.clampBarTop(current.dragCenterY, height)
            ?: (current.dragCenterY - height / 2f)
        popup.show(x, top, top + height, host.accentColor)
        current.popup = popup
    }

    /**
     * Follows the finger freely inside the editor's text box: the preview bar
     * may sit anywhere inside it (including blank space), but its position is
     * clamped so it never leaves the box. Only the dropped offset snaps to
     * the nearest insertion point.
     */
    private fun updatePreviewPosition(current: Session) {
        if (current.mode != TrackpadDragMode.PREVIEW) return
        val box = current.textBox()
        val height = (current.markerBottom - current.markerTop).coerceAtLeast(1f)
        if (box != null) {
            val x = box.clampX(current.dragX)
            val top = box.clampBarTop(current.dragCenterY, height)
            current.popup?.move(x, top, top + height)
            return
        }
        val half = height / 2f
        current.popup?.move(current.dragX, current.dragCenterY - half, current.dragCenterY + half)
    }

    private fun updateEdgeScroll(current: Session) {
        // The pinyin composing caret owns the editor selection; scrolling it
        // here would move the composed text out from under the drop.
        if (host.chineseComposing) {
            setScrollDirection(current, null)
            return
        }
        val margin = EDGE_SCROLL_MARGIN_DP * current.density
        val direction = if (current.moved) {
            PreviewCursorScroll.direction(
                dragX = current.dragX,
                dragY = current.dragCenterY,
                trendX = current.trendX,
                trendY = current.trendY,
                box = current.textBox(),
                edgeMarginX = margin,
                edgeMarginY = margin,
            )
        } else {
            null
        }
        // A direction that already reached the text boundary stays idle until
        // the finger leaves that edge or changes direction.
        if (direction != null && direction == current.blockedDirection) {
            setScrollDirection(current, null)
            return
        }
        if (direction == null) current.blockedDirection = null
        setScrollDirection(current, direction)
    }

    private fun setScrollDirection(current: Session, direction: CursorEdgeDirection?) {
        if (current.scrollDirection == direction) return
        cancelScrollRunnable(current)
        current.scrollDirection = direction
        current.scrolled = false
        current.scrollAwaitingBounds = false
        current.scrollPendingTicks = 0
        if (direction == null) return
        current.scrollRangeStart = -1
        current.scrollRangeEnd = -1
        scheduleScroll(current)
    }

    private fun scheduleScroll(current: Session) {
        cancelScrollRunnable(current)
        val runnable = Runnable {
            current.scrollRunnable = null
            if (session !== current) return@Runnable
            if (current.scrollDirection == null) return@Runnable
            scrollStep(current)
            if (session === current && current.scrollDirection != null) scheduleScroll(current)
        }
        current.scrollRunnable = runnable
        host.postDelayed(runnable, EDGE_SCROLL_INTERVAL_MS)
    }

    private fun cancelScrollRunnable(current: Session) {
        current.scrollRunnable?.let(host::removeCallbacks)
        current.scrollRunnable = null
    }

    /**
     * One edge-scroll tick, driven entirely by API34 text bounds: each tick
     * moves the caret using the currently visible range, then waits for the
     * refreshed boxes before stepping again so the scroll tracks visible text.
     */
    private fun scrollStep(current: Session) {
        val direction = current.scrollDirection ?: return
        if (current.scrollAwaitingBounds) {
            current.scrollPendingTicks++
            if (current.scrollPendingTicks <= MAX_PENDING_BOUNDS_TICKS) return
            // The bounds request stopped being answered: stop scrolling this
            // direction rather than stepping blindly.
            stopScrollAtBoundary(current, direction)
            return
        }
        val bounds = current.bounds
        if (bounds == null) {
            stopScrollAtBoundary(current, direction)
            return
        }
        val moved = scrollStepWithBounds(current, bounds, direction)
        if (!moved) {
            stopScrollAtBoundary(current, direction)
            return
        }
        current.scrolled = true
        refreshGeometry(current)
        updatePreviewPosition(current)
    }

    private fun scrollStepWithBounds(
        current: Session,
        bounds: TextBoundsAnchor,
        direction: CursorEdgeDirection,
    ): Boolean {
        val target = if (direction.isVertical) {
            PreviewCursorLineScroll.target(
                visibleStart = bounds.startIndex,
                visibleEnd = bounds.endIndex,
                previousStart = current.scrollRangeStart,
                previousEnd = current.scrollRangeEnd,
                down = direction == CursorEdgeDirection.DOWN,
            ) ?: return false
        } else {
            current.locateInsertion()?.offset ?: return false
        }
        val moved = host.scrollCaretTo(target, direction)
        if (moved) {
            if (direction.isVertical) {
                current.scrollRangeStart = bounds.startIndex
                current.scrollRangeEnd = bounds.endIndex
            }
            current.scrollAwaitingBounds = true
            current.scrollPendingTicks = 0
        }
        return moved
    }

    private fun stopScrollAtBoundary(current: Session, direction: CursorEdgeDirection) {
        cancelScrollRunnable(current)
        current.scrollDirection = null
        current.scrollAwaitingBounds = false
        current.scrollPendingTicks = 0
        current.blockedDirection = direction
        current.stoppedAtBoundary = current.scrolled
    }

    /** Asks the editor for a one-shot CursorAnchorInfo while Space is held. */
    private fun requestCursorAnchor() {
        val connection = host.connection ?: return
        runCatching { connection.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE) }
    }

    /**
     * Asks for the visible character boxes through API34's
     * requestTextBoundsInfo. Returns false when the call cannot be used at all
     * and the gesture should fall back to the built-in cursor stepping.
     */
    private fun requestTextBounds(current: Session): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val connection = host.connection ?: return false
        val rect = textQueryArea(current) ?: return false
        val request = ++current.boundsRequest
        val consumer = Consumer<TextBoundsInfoResult> { result ->
            onTextBoundsResult(current, request, result)
        }
        return runCatching {
            connection.requestTextBoundsInfo(rect, resultExecutor, consumer)
        }.isSuccess
    }

    // TextBoundsInfoResult 为 API 34+ 类型：只有 requestTextBounds() 的 SDK_INT 守卫
    // 通过后注册的回调才会调用本方法。
    @SuppressLint("NewApi")
    private fun onTextBoundsResult(
        current: Session,
        request: Int,
        result: TextBoundsInfoResult,
    ) {
        if (session !== current || request != current.boundsRequest) return
        val info = result.textBoundsInfo
        val success = result.resultCode == TextBoundsInfoResult.CODE_SUCCESS &&
            info != null &&
            info.endIndex > info.startIndex
        if (!success) {
            // A refresh that fails mid-drag keeps the boxes we already have;
            // only an editor that never answered falls back to native steps.
            if (current.bounds == null) fallbackToNative(current)
            return
        }
        current.bounds = TextBoundsAnchor(info)
        current.scrollAwaitingBounds = false
        current.scrollPendingTicks = 0
        cancelFallback(current)
        if (current.hasGeometry) {
            if (current.mode == TrackpadDragMode.PREVIEW && current.popup == null) showOverlay(current)
            updatePreviewPosition(current)
        }
    }

    /** Refreshes character boxes after an edge-scroll caret move. */
    private fun refreshGeometry(current: Session) {
        requestTextBounds(current)
    }

    /**
     * Screen area a text bounds request covers: the editor's visible box when
     * the editor reported one, clipped to the area above our window, so the
     * answer holds exactly the visible lines and stays cheap on long text.
     * Without an editor box the whole area above our window is used.
     */
    private fun textQueryArea(current: Session): RectF? {
        val area = textAreaOnScreen() ?: return null
        val editor = current.anchor?.editorBox ?: return area
        if (!editor.isValid) return area
        val left = max(area.left, editor.left)
        val top = max(area.top, editor.top)
        val right = min(area.right, editor.right)
        val bottom = min(area.bottom, editor.bottom)
        if (right <= left || bottom <= top) return area
        return RectF(left, top, right, bottom)
    }

    /** Screen-space area the text field can occupy: everything above our window. */
    private fun textAreaOnScreen(): RectF? {
        val view = host.overlayHost ?: return null
        val metrics = view.resources.displayMetrics
        view.getLocationOnScreen(hostLocation)
        val bottom = if (hostLocation[1] > 0) {
            hostLocation[1].toFloat()
        } else {
            metrics.heightPixels.toFloat()
        }
        return RectF(0f, 0f, metrics.widthPixels.toFloat(), bottom)
    }

    private fun cancelFallback(current: Session) {
        current.fallback?.let(host::removeCallbacks)
        current.fallback = null
    }

    /**
     * The focused editor cannot run the drag cursor: drop the gesture and
     * tell the IME to let the built-in step movement handle trackpad drags.
     */
    private fun fallbackToNative(current: Session) {
        if (session !== current) return
        cancelFallback(current)
        cancelScrollRunnable(current)
        current.scrollDirection = null
        session = null
        current.popup?.hide()
        current.popup = null
        host.onBoundsUnsupported()
    }

    /** Tears the gesture down without landing it. */
    private fun endSession() {
        val current = session ?: return
        cancelScrollRunnable(current)
        current.scrollDirection = null
        session = null
        cancelFallback(current)
        current.popup?.hide()
        current.popup = null
    }

    private companion object {
        /** How long to wait for the API34 answer before falling back to the built-in cursor stepping. */
        const val TEXT_BOUNDS_FALLBACK_DELAY_MS = 120L
        /** How close to a text-box edge starts the auto-scroll. */
        const val EDGE_SCROLL_MARGIN_DP = 16f
        /** Movement below this per drag sample is jitter and keeps the last trend. */
        const val EDGE_SCROLL_TREND_EPSILON_DP = 0.5f
        /** Drag distance (dp) the cursor follows the finger 1:1 before speeding up. */
        const val CURSOR_ACCEL_FLAT_DP = 24f
        /** Distance (dp) over which the cursor gain ramps from 1x to the maximum. */
        const val CURSOR_ACCEL_RAMP_DP = 160f
        /** Fastest cursor travel relative to the finger once the ramp is done. */
        const val CURSOR_ACCEL_MAX_GAIN = 4f
        /** Delay between two edge-scroll caret steps. */
        const val EDGE_SCROLL_INTERVAL_MS = 50L
        /** Ticks an API34 scroll waits for refreshed boxes before giving up. */
        const val MAX_PENDING_BOUNDS_TICKS = 6
    }
}
