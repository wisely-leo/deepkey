package com.copydeep.deepkey.keyboard.popup

import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.copydeep.deepkey.keyboard.AccentRow
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.Plane
import com.copydeep.deepkey.keyboard.core.DelayedTimer
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.t9.T9CrossPopupState
import com.copydeep.deepkey.keyboard.t9.T9FlickBubbleState
import com.copydeep.deepkey.keyboard.t9.T9Metrics
import com.copydeep.deepkey.keyboard.theme.KeyLabels
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import com.copydeep.deepkey.keyboard.tuning.ResolvedCancelThresholds
import kotlin.math.abs

/**
 * Owns the key callout and long-press accent menu, including their timers and
 * pointer ownership. The keyboard view supplies geometry and a pressed-state
 * lookup; this controller never touches the editor.
 */
class PopupController(
    private val hostView: View,
    private val tuning: KeyboardTuning,
    private val feedback: (FeedbackEvent) -> Unit,
    private val invalidate: () -> Unit,
    private val isKeyStillPressed: (pointerId: Int, key: KeyRect) -> Boolean,
    private val canOpenAccent: () -> Boolean = { true },
    private val onAccentOpened: (pointerId: Int) -> Unit = {},
    handler: Handler = Handler(Looper.getMainLooper()),
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {

    private data class QueuedCallout(
        val pointerId: Int,
        val key: KeyRect,
        val label: String,
        val metrics: KeyboardMetrics,
        val theme: KeyboardTheme,
        var released: Boolean = false,
    )

    private val popup by lazy { KeyboardPopup(hostView, tuning) }
    private val accentTimer = DelayedTimer(handler)
    private val calloutDismissTimer = DelayedTimer(handler)

    var calloutKey: KeyRect? = null
        private set

    private var calloutPointer = -1
    private var calloutShownAtMs = 0L
    private var queuedCallout: QueuedCallout? = null

    var accentActive = false
    /**
     * True while the callout on screen came from [showHintCallout]. A real key
     * press or a dismissal clears it, so the gesture that opened the hint never
     * tears down a key callout that another finger has taken over (chord typing
     * with Shift held).
     */
    var hintCalloutActive = false
        private set

    private var accentPointer = -1

    var accentKey: KeyRect? = null
        private set

    private var accentOptions: List<String> = emptyList()
    private var accentSelected = 0
    private var accentGeometry: AccentGeometry? = null
    private var accentPressX = 0f
    private var accentKeyBottom = 0f
    private var accentDragUnlocked = false
    private var accentCancelThresholds = ResolvedCancelThresholds()
    private var accentPendingPointer = -1
    private var t9OverlayActive = false

    /**
     * Shows the key callout and schedules its long-press accent menu when the
     * key has one, cancelling any previous pending accent timer. Another
     * pointer cannot replace or dismiss an accent menu that is already open.
     *
     * When a different key is pressed while the current callout has been visible
     * for less than [AnimationTuning.calloutHandoverMinMs], the incoming key is
     * queued in a single slot so the earlier key finishes its crisp flash before
     * handing over smoothly to the newer key (matching iOS rollover behaviour).
     * Same-finger slides still switch with zero latency.
     */
    fun previewKey(
        pointerId: Int,
        key: KeyRect,
        pressX: Float,
        pressY: Float,
        plane: Plane,
        shiftState: ShiftState,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        if (accentActive && pointerId != accentPointer) return
        if (accentActive) {
            cancelAccent()
        } else {
            cancelPendingAccent()
        }
        val label = KeyLabels.labelOf(key.key, plane, shiftState)
        val row = key.key.accentRows[label]
        if (row != null) {
            scheduleAccent(pointerId, key, row, pressX, pressY, metrics, theme)
        }

        val currentKey = calloutKey
        val samePointerSlide = pointerId == calloutPointer
        val handoverMinMs = tuning.animation.calloutHandoverMinMs
        if (currentKey != null &&
            !samePointerSlide &&
            currentKey.key.id != key.key.id &&
            handoverMinMs > 0L
        ) {
            val elapsed = (clock() - calloutShownAtMs).coerceAtLeast(0L)
            val remaining = handoverMinMs - elapsed
            if (remaining > 0L) {
                queuedCallout = QueuedCallout(
                    pointerId = pointerId,
                    key = key,
                    label = label,
                    metrics = metrics,
                    theme = theme,
                )
                calloutDismissTimer.schedule(remaining) {
                    promoteQueuedOrDismiss()
                }
                invalidate()
                return
            }
        }

        showCalloutNow(pointerId, key, label, metrics, theme)
    }

    /**
     * Cancels a pending or active accent menu owned by [pointerId] and closes
     * its callout (promoting a queued key immediately if another finger is
     * waiting). Unrelated pointers cannot cancel another finger's preview.
     */
    fun clearPreview(pointerId: Int) {
        if (accentPendingPointer == pointerId) {
            cancelPendingAccent()
        }
        if (accentActive && accentPointer == pointerId) {
            cancelAccent()
        }
        if (queuedCallout?.pointerId == pointerId) {
            queuedCallout = null
            if (calloutPointer < 0 && calloutKey != null) {
                val remaining = tuning.animation.calloutMinDisplayMs -
                    (clock() - calloutShownAtMs).coerceAtLeast(0L)
                if (remaining <= 0L) {
                    dismissCallout()
                } else {
                    calloutDismissTimer.schedule(remaining) { promoteQueuedOrDismiss() }
                }
            } else {
                // Another pointer is still holding the active callout; cancel
                // the handover timer so it cannot dismiss the live callout.
                calloutDismissTimer.cancel()
            }
            return
        }
        if (calloutPointer == pointerId) {
            if (queuedCallout != null) {
                promoteQueuedOrDismiss()
            } else {
                dismissCallout()
            }
        }
    }

    /**
     * Releases the callout owned by [pointerId] after a normal tap release.
     * Enforces [AnimationTuning.calloutMinDisplayMs] so ultra-fast taps still
     * display a complete bubble before dismissing, and preserves any queued
     * rollover handover.
     */
    fun releaseCallout(pointerId: Int) {
        if (accentPendingPointer == pointerId) {
            cancelPendingAccent()
        }
        val queued = queuedCallout
        if (queued != null && queued.pointerId == pointerId) {
            queued.released = true
            return
        }
        if (calloutPointer != pointerId) return
        calloutPointer = -1
        if (queuedCallout != null) {
            // The handover timer is already scheduled to promote queuedCallout.
            return
        }
        val minMs = tuning.animation.calloutMinDisplayMs
        val elapsed = (clock() - calloutShownAtMs).coerceAtLeast(0L)
        val remaining = minMs - elapsed
        if (remaining <= 0L) {
            dismissCallout()
            return
        }
        calloutDismissTimer.schedule(remaining) {
            promoteQueuedOrDismiss()
        }
    }

    /** Dismisses a released callout waiting out its minimum display timer (e.g. on plane switch). */
    fun dismissPendingCallout() {
        val queued = queuedCallout
        if (calloutKey != null && calloutPointer < 0 && (queued == null || queued.released)) {
            dismissCallout()
        }
    }

    fun dismissCallout() {
        calloutDismissTimer.cancel()
        queuedCallout = null
        hintCalloutActive = false
        calloutKey = null
        calloutPointer = -1
        if (!t9OverlayActive && !accentActive) {
            popup.dismiss()
        }
        invalidate()
    }

    /**
     * Shows the key callout for a gesture that only needs to name itself (the
     * Shift syllable break). [anchor] decides where the bubble and its tail sit,
     * and its width feeds the callout's own sizing, so the caller may widen it
     * for a two-character label. Ownership stays with the gesture rather than a
     * pressed key, so [calloutKey] is left null and no key release can dismiss
     * it: the gesture disarms it explicitly.
     */
    fun showHintCallout(
        pointerId: Int,
        anchor: RectF,
        label: String,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        calloutDismissTimer.cancel()
        queuedCallout = null
        t9OverlayActive = false
        calloutKey = null
        calloutPointer = pointerId
        calloutShownAtMs = clock()
        hintCalloutActive = true
        popup.showCallout(anchor, label, hostView.width, theme, metrics)
        invalidate()
    }

    private fun showCalloutNow(
        pointerId: Int,
        key: KeyRect,
        label: String,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        calloutDismissTimer.cancel()
        queuedCallout = null
        t9OverlayActive = false
        hintCalloutActive = false
        calloutKey = key
        calloutPointer = pointerId
        calloutShownAtMs = clock()
        popup.showCallout(
            key.rect,
            label,
            hostView.width,
            theme,
            metrics,
        )
        invalidate()
    }

    private fun promoteQueuedOrDismiss() {
        calloutDismissTimer.cancel()
        if (t9OverlayActive) {
            queuedCallout = null
            calloutKey = null
            calloutPointer = -1
            return
        }
        val queued = queuedCallout
        if (queued == null) {
            dismissCallout()
            return
        }
        queuedCallout = null
        val stillHeld = !queued.released && isKeyStillPressed(queued.pointerId, queued.key)
        hintCalloutActive = false
        calloutKey = queued.key
        calloutPointer = if (stillHeld) queued.pointerId else -1
        calloutShownAtMs = clock()
        popup.showCallout(
            queued.key.rect,
            queued.label,
            hostView.width,
            queued.theme,
            queued.metrics,
        )
        invalidate()
        if (!stillHeld) {
            val minMs = tuning.animation.calloutMinDisplayMs
            if (minMs <= 0L) {
                dismissCallout()
            } else {
                calloutDismissTimer.schedule(minMs) {
                    promoteQueuedOrDismiss()
                }
            }
        }
    }

    private fun scheduleAccent(
        pointerId: Int,
        key: KeyRect,
        row: AccentRow,
        pressX: Float,
        pressY: Float,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
    ) {
        cancelPendingAccent()
        accentPendingPointer = pointerId
        accentTimer.schedule(tuning.gestures.longPressMs) {
            accentPendingPointer = -1
            if (!isKeyStillPressed(pointerId, key)) return@schedule
            if (!canOpenAccent()) return@schedule
            val options = buildList {
                addAll(row.left)
                add(row.anchor)
                addAll(row.right)
            }
            if (options.size <= 1) return@schedule
            val selectedIndex = row.left.size

            calloutDismissTimer.cancel()
            queuedCallout = null
            calloutKey = null
            calloutPointer = -1
            t9OverlayActive = false

            accentActive = true
            accentPointer = pointerId
            accentKey = key
            accentOptions = options
            accentSelected = selectedIndex
            accentPressX = pressX
            accentKeyBottom = key.rect.bottom
            accentDragUnlocked = false
            accentCancelThresholds = tuning.gestures.accentCancel.resolve(
                landscape = metrics.isLandscape,
                keyWidthPx = key.rect.width(),
                keyHeightPx = key.rect.height(),
                visualPtPx = metrics.appearance.visualPtPx,
                contentWidthPx = metrics.contentWidthPx,
            )

            val geometry = PopupGeometry.computeAccentGeometry(
                key.rect,
                hostView.width,
                options.size,
                selectedIndex,
                metrics,
            )
            accentGeometry = geometry

            popup.morphToAccents(
                keyRect = key.rect,
                geometry = geometry,
                accents = options,
                selected = selectedIndex,
                theme = theme,
                metrics = metrics,
                showWidthBadge = row.showWidthBadge,
            )
            onAccentOpened(pointerId)
            feedback(FeedbackEvent.LONG_PRESS_OPEN)
            invalidate()
        }
    }

    fun onAccentHorizontalMove(x: Float, slopPx: Float) {
        if (!accentActive) return
        if (!accentDragUnlocked && abs(x - accentPressX) >= slopPx) {
            accentDragUnlocked = true
        }
        if (accentDragUnlocked) {
            updateAccentSelection(x)
        }
    }

    fun updateAccentSelection(x: Float) {
        val g = accentGeometry ?: return
        if (!accentActive || accentOptions.isEmpty()) return
        val index = g.indexAt(x, accentOptions.size)
        if (index != accentSelected) {
            accentSelected = index
            popup.updateAccentSelection(index)
            feedback(FeedbackEvent.SELECTION_TICK)
            invalidate()
        }
    }

    private fun cancelPendingAccent() {
        accentTimer.cancel()
        accentPendingPointer = -1
    }

    fun cancelAccent() {
        cancelPendingAccent()
        // A cancelled slide may leave the accent window on screen; hide it so
        // the next callout starts from a clean state.
        if (accentActive && !t9OverlayActive) popup.dismiss()
        clearAccentStateOnly()
    }

    private fun clearAccentStateOnly() {
        accentActive = false
        accentPointer = -1
        accentKey = null
        accentOptions = emptyList()
        accentSelected = 0
        accentGeometry = null
        accentKeyBottom = 0f
        accentDragUnlocked = false
        accentCancelThresholds = ResolvedCancelThresholds()
    }

    private fun clearCalloutAndAccentForT9Overlay() {
        calloutDismissTimer.cancel()
        queuedCallout = null
        hintCalloutActive = false
        calloutKey = null
        calloutPointer = -1
        cancelPendingAccent()
        clearAccentStateOnly()
    }

    fun showT9CrossPopup(
        state: T9CrossPopupState,
        metrics: KeyboardMetrics,
        t9Metrics: T9Metrics,
        theme: KeyboardTheme,
    ) {
        clearCalloutAndAccentForT9Overlay()
        t9OverlayActive = true
        popup.showT9CrossPopup(state, hostView.width, theme, metrics, t9Metrics)
    }

    fun showT9FlickBubble(
        state: T9FlickBubbleState,
        metrics: KeyboardMetrics,
        t9Metrics: T9Metrics,
        theme: KeyboardTheme,
    ) {
        clearCalloutAndAccentForT9Overlay()
        t9OverlayActive = true
        popup.showT9FlickBubble(state, hostView.width, theme, metrics, t9Metrics)
    }

    fun dismissT9Overlay() {
        if (!t9OverlayActive) return
        t9OverlayActive = false
        if (calloutKey == null && !accentActive) {
            popup.dismiss()
        }
    }

    fun dismiss() {
        calloutDismissTimer.cancel()
        queuedCallout = null
        cancelAccent()
        calloutKey = null
        calloutPointer = -1
        t9OverlayActive = false
        popup.dismiss()
        invalidate()
    }

    fun ownsCallout(pointerId: Int): Boolean =
        pointerId == calloutPointer || queuedCallout?.pointerId == pointerId

    fun hasPreviewFor(pointerId: Int): Boolean =
        ownsCallout(pointerId) || accentPendingPointer == pointerId || isAccentActiveFor(pointerId)

    fun isAccentActiveFor(pointerId: Int): Boolean =
        accentActive && pointerId == accentPointer

    /** Text to commit when the accent finger lifts; [fallback] is the key label. */
    fun accentCommitText(fallback: String): String =
        accentOptions.getOrNull(accentSelected) ?: fallback

    fun isAccentCancelled(x: Float, y: Float): Boolean =
        accentActive && accentCancelThresholds.isExceeded(overflowDown = y - accentKeyBottom)
}
