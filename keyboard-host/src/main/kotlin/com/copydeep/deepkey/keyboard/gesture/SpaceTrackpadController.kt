package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.spi.TimerScheduler
import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import kotlin.math.abs
import kotlin.math.max

/**
 * Space-bar trackpad: hold Space for [GestureTuning.longPressMs], then move
 * the finger to step the cursor left/right. The host owns the visual fade and
 * the actual cursor movement.
 */
internal class SpaceTrackpadController(
    private val host: Host,
    private val tuning: GestureTuning = GestureTuning(),
) {

    interface Host : TimerScheduler {
        /** Pixels of horizontal movement per cursor step. */
        val stepPx: Float

        fun setActive(active: Boolean)
        /** Moves cursor one step; returns `false` when clamped at a document boundary. */
        fun moveCursor(direction: Int): Boolean
        /**
         * Called with every drag sample while active. Returning true means the
         * host took over cursor movement for this drag (preview overlay or
         * direct caret move), so the step-by-step horizontal moves are skipped.
         */
        fun drag(x: Float, y: Float): Boolean = false
        fun feedback()
        fun invalidate()
    }

    private var pointerId = -1
    private var active = false
    private var lastX = 0f
    private var lastY = 0f
    private var accumulated = 0f
    private var blockedDirection = 0
    private var longPress: Runnable? = null

    val isActive: Boolean get() = active

    val activePointerId: Int get() = pointerId

    fun start(pointerId: Int, x: Float, y: Float = 0f) {
        cancel()
        if (!x.isFinite() || !y.isFinite()) return
        this.pointerId = pointerId
        lastX = x
        lastY = y
        accumulated = 0f
        blockedDirection = 0
        val runnable = Runnable {
            if (this.pointerId == pointerId) {
                active = true
                host.setActive(true)
                host.feedback()
                host.invalidate()
            }
        }
        longPress = runnable
        host.postDelayed(runnable, tuning.longPressMs)
    }

    fun move(x: Float) = move(x, lastY)

    fun move(x: Float, y: Float) {
        if (pointerId < 0 || !x.isFinite() || !y.isFinite()) return
        val dx = x - lastX
        lastX = x
        lastY = y
        if (!active || !dx.isFinite()) return
        if (host.drag(x, y)) {
            accumulated = 0f
            return
        }
        if (blockedDirection != 0) {
            if (dx * blockedDirection < 0f) {
                blockedDirection = 0
            } else {
                accumulated = 0f
                return
            }
        }
        accumulated += dx
        if (!accumulated.isFinite()) {
            accumulated = 0f
            return
        }
        val rawStep = host.stepPx
        val threshold = if (rawStep.isFinite()) max(1f, rawStep) else 1f
        while (abs(accumulated) >= threshold) {
            val direction = if (accumulated > 0f) 1 else -1
            if (!host.moveCursor(direction)) {
                accumulated = 0f
                blockedDirection = direction
                break
            }
            accumulated -= direction * threshold
        }
    }

    fun cancel(notifyDeactivated: Boolean = true) {
        val wasActive = active
        longPress?.let(host::removeCallbacks)
        longPress = null
        pointerId = -1
        active = false
        accumulated = 0f
        blockedDirection = 0
        if (wasActive && notifyDeactivated) host.setActive(false)
        host.invalidate()
    }
}
