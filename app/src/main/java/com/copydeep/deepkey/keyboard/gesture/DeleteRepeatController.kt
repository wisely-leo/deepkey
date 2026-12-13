package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.keyboard.tuning.DeleteRepeatTuning

/**
 * Press-and-hold delete: the first character is removed on press, repeats start
 * after [DeleteRepeatTuning.startDelayMs], then use the slow/fast intervals.
 *
 * Timers go through [Host] so the state machine can be tested deterministically
 * instead of relying on Android's main-looper timing.
 */
class DeleteRepeatController(
    private val host: Host,
    private val timing: DeleteRepeatTuning = DeleteRepeatTuning(),
) {

    interface Host {
        fun postDelayed(runnable: Runnable, delayMs: Long)
        fun removeCallbacks(runnable: Runnable)
        fun onDelete(isRepeat: Boolean): Boolean
        /**
         * Called once the moment hold-repeat activates (after [DeleteRepeatTuning.startDelayMs]),
         * right before the first repeat deletion fires.
         */
        fun onDeleteRepeatStarted(pointerId: Int) {}
        /**
         * Called once when a hold-repeat session ends (finger up, drag-away,
         * cancel, or failed repeat tick). Never called for a plain tap that
         * ended before [DeleteRepeatTuning.startDelayMs].
         */
        fun onDeleteRepeatEnded() {}
        fun feedback()
        fun invalidate()

        /**
         * The press lasted [DeleteRepeatTuning.startDelayMs], so the view may
         * reveal the hold bubble. Optional, so gesture tests need no extra
         * bookkeeping.
         */
        fun onHoldStarted() {}
    }

    private var pointerId = -1
    private var started = false
    private var count = 0
    private var starter: Runnable? = null

    private val repeater = object : Runnable {
        override fun run() {
            if (pointerId < 0) return
            if (!host.onDelete(isRepeat = true)) {
                cancel()
                host.invalidate()
                return
            }
            host.feedback()
            count++
            host.postDelayed(
                this,
                if (count < timing.slowTicks) {
                    timing.slowIntervalMs
                } else {
                    timing.fastIntervalMs
                },
            )
        }
    }

    val isActive: Boolean get() = pointerId >= 0

    /** True once [DeleteRepeatTuning.startDelayMs] has elapsed and repeat deletion is active. */
    val isRepeating: Boolean get() = pointerId >= 0 && started

    val activePointerId: Int get() = pointerId

    fun start(pointerId: Int) {
        cancel()
        this.pointerId = pointerId
        started = false
        count = 0

        // iOS deletes the first character the moment the key goes down.
        if (!host.onDelete(isRepeat = false)) return
        count = 1

        // Keep a reference: a tap must not leave the starter queued and begin
        // repeating in the middle of a later press.
        val runnable = Runnable {
            if (this.pointerId == pointerId && !started) {
                started = true
                host.onDeleteRepeatStarted(pointerId)
                host.onHoldStarted()
                repeater.run()
            }
        }
        starter = runnable
        host.postDelayed(runnable, timing.startDelayMs)
    }

    fun cancel(notifyEnded: Boolean = true) {
        val wasRepeating = started
        starter?.let(host::removeCallbacks)
        starter = null
        host.removeCallbacks(repeater)
        pointerId = -1
        started = false
        count = 0
        if (notifyEnded && wasRepeating) host.onDeleteRepeatEnded()
    }
}
