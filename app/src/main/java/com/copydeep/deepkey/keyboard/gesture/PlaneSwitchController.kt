package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.KeyType
import com.copydeep.deepkey.keyboard.Plane

/**
 * Temporary plane switch (holding 123 / #+= / ABC and sliding to a key).
 *
 * The controller owns the gesture state; the keyboard view supplies geometry,
 * popup and plane effects through [Host]. This keeps the transition logic
 * testable without MotionEvent or a real keyboard.
 */
class PlaneSwitchController(private val host: Host) {

    interface Host {
        /** Movement threshold in pixels (`moveSlopPt * visualPtPx`). */
        val moveSlopPx: Float

        /** Plane before the switch key was pressed. */
        val currentPlane: Plane

        /** Index of the key under (x, y), or -1. */
        fun keyIndexAt(x: Float, y: Float): Int

        fun keyTypeAt(index: Int): KeyType
        fun dismissPopup()
        /** [keyId] is the switch key that started the gesture (e.g. more_symbols). */
        fun setPlane(plane: Plane, keyId: String? = null)

        /** Shows the character callout and schedules its long-press menu when present. */
        fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float)

        /** Cancels any pending long-press menu and dismisses a callout owned by [pointerId]. */
        fun clearPreview(pointerId: Int)
        fun performKey(keyIndex: Int)
        fun invalidate()
    }

    private data class State(
        val pointerId: Int,
        val returnPlane: Plane,
        val keyId: String?,
        val downX: Float,
        val downY: Float,
        var targetIndex: Int = -1,
        var moved: Boolean = false,
        var onExcluded: Boolean = false,
        var chordUsed: Boolean = false,
    )

    private var state: State? = null

    val isActive: Boolean get() = state != null

    /** True while the switch finger itself is sliding across keys to pick a target. */
    val isSliding: Boolean get() = state?.moved == true

    val activePointerId: Int get() = state?.pointerId ?: -1

    /** Key index currently previewed by the slide, or -1. */
    val targetKeyIndex: Int get() = state?.targetIndex ?: -1

    fun begin(
        pointerId: Int,
        targetPlane: Plane,
        x: Float,
        y: Float,
        keyId: String? = null,
    ) {
        host.dismissPopup()
        state = State(
            pointerId = pointerId,
            returnPlane = host.currentPlane,
            keyId = keyId,
            downX = x,
            downY = y,
        )
        host.setPlane(targetPlane, keyId)
        host.invalidate()
    }

    /**
     * Another finger pressed a key while the switch key was held. Locks the
     * switch finger into chord-hold mode so minor drift never starts a single-
     * finger slide, and releasing the switch finger returns to the start plane.
     */
    fun onChordKeyDown() {
        val current = state ?: return
        current.chordUsed = true
        if (current.targetIndex >= 0) {
            current.targetIndex = -1
            host.clearPreview(current.pointerId)
        }
        current.moved = false
        current.onExcluded = false
    }

    fun update(pointerId: Int, x: Float, y: Float) {
        val current = state ?: return
        if (current.pointerId != pointerId) return
        if (current.chordUsed) return

        // The new plane has a different key under the same finger (123 becomes
        // ABC); a tap with slight jitter must not select it.
        val dx = x - current.downX
        val dy = y - current.downY
        val slop = host.moveSlopPx
        if (dx * dx + dy * dy < slop * slop) {
            val hadTarget = current.targetIndex >= 0
            current.moved = false
            current.onExcluded = false
            current.targetIndex = -1
            if (hadTarget) {
                host.clearPreview(pointerId)
                host.invalidate()
            }
            return
        }

        current.moved = true
        val rawIndex = host.keyIndexAt(x, y)
        val excluded = rawIndex >= 0 &&
            GesturePolicy.isPlaneSwitchExcluded(host.keyTypeAt(rawIndex))
        current.onExcluded = excluded
        val target = if (excluded) -1 else rawIndex
        if (target == current.targetIndex) return

        current.targetIndex = target
        val targetType = if (target >= 0) host.keyTypeAt(target) else null
        if (targetType == KeyType.CHAR || targetType == KeyType.KAOMOJI) {
            host.previewCharKey(pointerId, target, x, y)
        } else {
            host.clearPreview(pointerId)
        }
        host.invalidate()
    }

    fun commit(pointerId: Int) {
        val current = state ?: return
        if (current.pointerId != pointerId) return

        val target = current.targetIndex
        val returnPlane = current.returnPlane
        val moved = current.moved
        val onExcluded = current.onExcluded
        val chordUsed = current.chordUsed
        state = null
        host.clearPreview(pointerId)

        if (chordUsed) {
            if (host.currentPlane != returnPlane) {
                host.setPlane(returnPlane)
            }
            host.invalidate()
            return
        }

        if (!moved) {
            // Released on the switch key itself: stay on the new plane.
            host.invalidate()
            return
        }
        if (target < 0 || onExcluded) {
            // Excluded key or outside the keys: no output, go back.
            host.setPlane(returnPlane)
            host.invalidate()
            return
        }
        when (host.keyTypeAt(target)) {
            KeyType.SWITCH_NUMBERS,
            KeyType.SWITCH_ALPHA,
            KeyType.KAOMOJI,
            -> host.performKey(target)
            else -> {
                val planeBefore = host.currentPlane
                host.performKey(target)
                // Respect an auto-return plane transition already performed by
                // the committed character (e.g. jump punctuation returning to
                // LETTERS) instead of overwriting it and rebuilding twice.
                if (host.currentPlane == planeBefore) {
                    host.setPlane(returnPlane)
                }
            }
        }
        host.invalidate()
    }

    fun cancel(revert: Boolean) {
        val current = state ?: return
        state = null
        host.clearPreview(current.pointerId)
        if (revert) host.setPlane(current.returnPlane)
        host.invalidate()
    }
}
