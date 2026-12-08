package com.copydeep.deepkey.ime

import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Shared single-thread daemon scheduler for debounced local history writes
 * (English prediction history, emoji frequency, clipboard history).
 *
 * Replaces three separate per-store thread pools and uses immediate task
 * cancellation on close so [DeepKeyService.onDestroy] never stalls waiting
 * for debounce timers.
 */
internal object HistorySaveScheduler {

    private val executor = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "history-writer").apply { isDaemon = true }
    }.apply {
        removeOnCancelPolicy = true
        setKeepAliveTime(30L, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }

    fun schedule(delaySeconds: Long, task: Runnable): ScheduledFuture<*>? = try {
        executor.schedule(task, delaySeconds, TimeUnit.SECONDS)
    } catch (_: RejectedExecutionException) {
        null
    }

    fun execute(task: Runnable) {
        try {
            executor.execute(task)
        } catch (_: RejectedExecutionException) {
            // Process is shutting down; ignore best-effort background work.
        }
    }
}
