package com.copydeep.deepkey.keyboard

import android.os.Handler

/**
 * Single-slot delayed main-thread timer backed by a shared [Handler] (normally
 * `KeyboardView.handler`). Replaces per-controller `Runnable?` + `postDelayed`
 * + `removeCallbacks` boilerplate and avoids allocating redundant `Handler`
 * instances.
 */
internal class DelayedTimer(private val handler: Handler) {

    private var pending: Runnable? = null

    val isScheduled: Boolean get() = pending != null

    fun schedule(delayMs: Long, action: () -> Unit) {
        cancel()
        val runnable = object : Runnable {
            override fun run() {
                if (pending !== this) return
                pending = null
                action()
            }
        }
        pending = runnable
        handler.postDelayed(runnable, delayMs)
    }

    fun cancel() {
        pending?.let(handler::removeCallbacks)
        pending = null
    }
}
