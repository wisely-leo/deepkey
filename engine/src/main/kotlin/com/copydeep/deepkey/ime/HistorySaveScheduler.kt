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
object HistorySaveScheduler {

    private const val TAG = "HistorySaveScheduler"

    private val executor = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "history-writer").apply { isDaemon = true }
    }.apply {
        removeOnCancelPolicy = true
        setKeepAliveTime(30L, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }

    fun schedule(delaySeconds: Long, task: Runnable): ScheduledFuture<*>? = try {
        executor.schedule(safeRunnable(task), delaySeconds, TimeUnit.SECONDS)
    } catch (_: RejectedExecutionException) {
        null
    }

    fun execute(task: Runnable): Boolean = try {
        executor.execute(safeRunnable(task))
        true
    } catch (_: RejectedExecutionException) {
        // Process is shutting down; signal rejection so callers can fail-safe.
        false
    }

    private fun safeRunnable(task: Runnable): Runnable = Runnable {
        try {
            task.run()
        } catch (error: Throwable) {
            runCatching { android.util.Log.w(TAG, "uncaught history scheduler error", error) }
        }
    }
}

/**
 * Shared debounced-save state machine for local history stores
 * ([FrequencyHistoryStore], [ClipboardHistoryStore], [FileUserHistory],
 * [FileChineseUserHistory]).
 *
 * Snapshots are captured under [lock] in microseconds and serialized/written
 * outside [lock] under an internal I/O lock so background disk writes never
 * block main-thread typing or lookups. A monotonic generation counter drops
 * any stale snapshot that loses a race against a newer write (e.g. clear).
 */
internal class DebouncedSaveController<S>(
    private val lock: Any,
    private val delaySeconds: Long,
    private val snapshotLocked: () -> S,
    private val writeSnapshot: (S) -> Boolean,
    initiallyHydrated: Boolean = true,
) {
    internal class PreparedWrite<S>(
        val snapshot: S,
        val generation: Long,
    )

    private val ioLock = Any()
    private var pendingSave: ScheduledFuture<*>? = null
    private var dirty = false
    @Volatile
    private var enqueuedGeneration = 0L
    private var highestAttemptedGeneration = 0L

    var isHydrated: Boolean = initiallyHydrated
        private set

    var isClosed: Boolean = false
        private set

    fun markDirtyLocked() {
        dirty = true
        if (!isHydrated || pendingSave != null || isClosed) return
        pendingSave = HistorySaveScheduler.schedule(delaySeconds) {
            flushIfDirty()
        }
    }

    /**
     * Marks async hydration complete. Returns a [PreparedWrite] to flush
     * outside [lock] if the store was already closed with pending mutations,
     * or schedules the normal debounced write while open.
     */
    fun markHydratedLocked(): PreparedWrite<S>? {
        if (isHydrated) return null
        isHydrated = true
        if (!dirty) return null
        if (isClosed) {
            return takeSnapshotLocked()
        }
        if (pendingSave == null) {
            pendingSave = HistorySaveScheduler.schedule(delaySeconds) {
                flushIfDirty()
            }
        }
        return null
    }

    /** Prepares an immediate write after clearing the in-memory store; call [commitPrepared] outside [lock]. */
    fun prepareClearLocked(): PreparedWrite<S> {
        isHydrated = true
        cancelPendingLocked()
        return takeSnapshotLocked()
    }

    /** Marks the store closed and returns any dirty snapshot to flush outside [lock]. */
    fun prepareCloseLocked(): PreparedWrite<S>? {
        if (isClosed) return null
        isClosed = true
        cancelPendingLocked()
        return if (dirty && isHydrated) takeSnapshotLocked() else null
    }

    /**
     * Executes a [PreparedWrite] outside [lock]. Safe to call from any thread;
     * stale snapshots superseded by a newer generation are skipped cleanly.
     */
    fun commitPrepared(prepared: PreparedWrite<S>?): Boolean {
        if (prepared == null) return true
        val saved = synchronized(ioLock) {
            if (prepared.generation <= highestAttemptedGeneration ||
                prepared.generation < enqueuedGeneration
            ) {
                return true
            }
            highestAttemptedGeneration = prepared.generation
            try {
                writeSnapshot(prepared.snapshot)
            } catch (error: Throwable) {
                runCatching { android.util.Log.w("DebouncedSave", "snapshot write failed", error) }
                false
            }
        }
        if (!saved) {
            synchronized(lock) {
                if (enqueuedGeneration == prepared.generation) {
                    dirty = true
                }
            }
        }
        return saved
    }

    /** Flushes a [PreparedWrite] either on [HistorySaveScheduler] or synchronously on the caller thread. */
    fun flushPrepared(prepared: PreparedWrite<S>?, async: Boolean) {
        if (prepared == null) return
        if (async) {
            HistorySaveScheduler.execute { commitPrepared(prepared) }
        } else {
            commitPrepared(prepared)
        }
    }

    private fun takeSnapshotLocked(): PreparedWrite<S> {
        dirty = false
        val gen = ++enqueuedGeneration
        return PreparedWrite(snapshotLocked(), gen)
    }

    private fun cancelPendingLocked() {
        pendingSave?.cancel(false)
        pendingSave = null
    }

    private fun flushIfDirty() {
        val prepared = synchronized(lock) {
            pendingSave = null
            if (!dirty || !isHydrated) return
            takeSnapshotLocked()
        }
        commitPrepared(prepared)
    }
}

/** Adds positive [delta] to [current] without overflowing past [Int.MAX_VALUE]. */
internal fun saturatingAdd(current: Int, delta: Int): Int {
    if (delta <= 0) return current
    return if (current > Int.MAX_VALUE - delta) Int.MAX_VALUE else current + delta
}
