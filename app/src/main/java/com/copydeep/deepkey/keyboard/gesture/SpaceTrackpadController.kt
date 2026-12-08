package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import kotlin.math.abs
import kotlin.math.max

/**
 * Space-bar trackpad: hold Space for [GestureTuning.longPressMs], then move
 * the finger to step the cursor left/right. The host owns the visual fade and
 * the actual cursor movement.
 */
class SpaceTrackpadController(
    private val host: Host,
    private val tuning: GestureTuning = GestureTuning(),
) {

    interface Host {
        /** Pixels of horizontal movement per cursor step. */
        val stepPx: Float

        fun postDelayed(runnable: Runnable, delayMs: Long)
        fun removeCallbacks(runnable: Runnable)
        fun setActive(active: Boolean)
        fun moveCursor(direction: Int)
        fun feedback()
        fun invalidate()
    }

    private var pointerId = -1
    private var active = false
    private var lastX = 0f
    private var accumulated = 0f
    private var longPress: Runnable? = null

    val isActive: Boolean get() = active

    val activePointerId: Int get() = pointerId

    fun start(pointerId: Int, x: Float) {
        cancel()
        this.pointerId = pointerId
        lastX = x
        accumulated = 0f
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

    fun move(x: Float) {
        if (pointerId < 0) return
        val dx = x - lastX
        lastX = x
        if (!active) return
        accumulated += dx
        val threshold = max(1f, host.stepPx)
        while (abs(accumulated) >= threshold) {
            val direction = if (accumulated > 0f) 1 else -1
            host.moveCursor(direction)
            accumulated -= direction * threshold
        }
    }

    fun cancel() {
        val wasActive = active
        longPress?.let(host::removeCallbacks)
        longPress = null
        pointerId = -1
        active = false
        accumulated = 0f
        if (wasActive) host.setActive(false)
        host.invalidate()
    }
}
