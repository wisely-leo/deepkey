package com.copydeep.deepkey.ime.chinese

import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns cross-thread concurrency coordination for [RimeChineseEngine]:
 * - Monotonic [querySeq] coalescing and [resetEpochSeq] fencing
 * - Progressive forward delivery gating against UI starvation
 * - [nativeLock] critical section & cached last completed query result for
 *   zero-double-wait select/commit sync barriers
 * - Safe double-checked async `clearNative` and idempotent session teardown.
 */
internal class RimeQueryScheduler(
    private val queryExecutor: Executor?,
    private val mainExecutor: Executor?,
) {
    // Main-thread confined tracking.
    var syncedSeq: Long = 0L
        private set
    var displayedSeq: Long = 0L
        private set
    var deferredQueryPending: Boolean = false
    var pendingReuseSession: Boolean = false

    // Cross-thread coordination.
    private val querySeq = AtomicLong(0L)
    private val resetEpochSeq = AtomicLong(0L)
    /** Bumped whenever the live buffer changes, so a queued preview cannot run stale. */
    private val previewSeq = AtomicLong(0L)
    private val pendingQueryCount = AtomicInteger(0)
    private val closing = AtomicBoolean(false)
    private val sessionDestroyed = AtomicBoolean(false)
    private val nativeLock = Any()

    // Guarded by nativeLock.
    private var lastCompletedSeq = 0L
    private var lastCompletedResult: RimeCandidatePipeline.QueryResult? = null
    var nativeSessionQuery: String? = null

    val isAsync: Boolean
        get() = queryExecutor != null && mainExecutor != null

    val isClosing: Boolean
        get() = closing.get()

    val pendingCount: Int
        get() = pendingQueryCount.get()

    val currentQuerySeq: Long
        get() = querySeq.get()

    fun needsSyncBarrier(): Boolean =
        syncedSeq != querySeq.get() || deferredQueryPending

    fun nextSeq(bumpResetEpoch: Boolean = false): Long {
        val seq = querySeq.incrementAndGet()
        if (bumpResetEpoch) advanceResetEpoch(seq - 1L)
        return seq
    }

    fun nextEpochSeq(): Long {
        val seq = querySeq.incrementAndGet()
        advanceResetEpoch(seq)
        return seq
    }

    fun advanceResetEpoch(epoch: Long) {
        resetEpochSeq.accumulateAndGet(epoch, ::maxOf)
    }

    fun clearMainThreadTracking() {
        syncedSeq = 0L
        displayedSeq = 0L
        deferredQueryPending = false
        pendingReuseSession = false
    }

    fun markExactApplied(seq: Long) {
        syncedSeq = seq
        displayedSeq = seq
        pendingReuseSession = false
    }

    fun isStaleDelivery(seq: Long): Boolean =
        closing.get() || deferredQueryPending || seq <= resetEpochSeq.get() || seq <= displayedSeq

    fun isExactDelivery(seq: Long): Boolean = seq == querySeq.get()

    fun markProgressiveDisplayed(seq: Long) {
        displayedSeq = seq
    }

    inline fun <T> withNativeLock(block: () -> T): T = synchronized(nativeLock) { block() }

    fun bumpPreviewSeq() {
        previewSeq.incrementAndGet()
    }

    fun nextPreviewSeq(): Long = previewSeq.incrementAndGet()

    fun isPreviewCurrent(seq: Long): Boolean =
        !closing.get() && !sessionDestroyed.get() && previewSeq.get() == seq

    /**
     * Runs one throwaway preview query off the main thread on the same
     * executor as regular queries. [computeLocked] runs under the native lock
     * and must restore the live input before returning.
     */
    fun executePreview(
        seq: Long,
        computeLocked: () -> List<String>?,
        deliverOnMain: (List<String>) -> Unit,
    ): Boolean {
        val worker = queryExecutor ?: return false
        val main = mainExecutor ?: return false
        try {
            worker.execute {
                if (!isPreviewCurrent(seq)) return@execute
                val texts = synchronized(nativeLock) {
                    if (!isPreviewCurrent(seq)) return@synchronized null
                    computeLocked()
                } ?: return@execute
                if (!isPreviewCurrent(seq)) return@execute
                main.execute {
                    if (isPreviewCurrent(seq)) deliverOnMain(texts)
                }
            }
        } catch (_: RejectedExecutionException) {
            return false
        }
        return true
    }

    fun invalidateNativeCacheLocked() {
        lastCompletedSeq = 0L
        lastCompletedResult = null
        nativeSessionQuery = null
    }

    fun tryReuseCompletedLocked(targetSeq: Long): RimeCandidatePipeline.QueryResult? {
        val cached = lastCompletedResult
        return if (!deferredQueryPending && lastCompletedSeq == targetSeq && cached != null) {
            cached
        } else {
            null
        }
    }

    fun recordCompletedLocked(seq: Long, result: RimeCandidatePipeline.QueryResult) {
        lastCompletedSeq = seq
        lastCompletedResult = result
    }

    fun enqueueAsyncQuery(
        seq: Long,
        computeOutsideLock: () -> RimeCandidatePipeline.QueryStrategy,
        runLocked: (RimeCandidatePipeline.QueryStrategy) -> RimeCandidatePipeline.QueryResult?,
        deliverOnMain: (RimeCandidatePipeline.QueryResult) -> Unit,
    ): Boolean {
        val worker = queryExecutor ?: return false
        val main = mainExecutor ?: return false
        pendingQueryCount.incrementAndGet()
        try {
            worker.execute {
                try {
                    if (closing.get() || seq != querySeq.get()) return@execute
                    val strategy = computeOutsideLock()
                    val result = synchronized(nativeLock) {
                        if (closing.get() || seq != querySeq.get()) return@synchronized null
                        runLocked(strategy)?.also { recordCompletedLocked(seq, it) }
                    } ?: return@execute
                    if (closing.get() || seq <= resetEpochSeq.get()) return@execute
                    main.execute { deliverOnMain(result) }
                } finally {
                    pendingQueryCount.decrementAndGet()
                }
            }
        } catch (_: RejectedExecutionException) {
            pendingQueryCount.decrementAndGet()
            return false
        }
        return true
    }

    fun scheduleNativeWork(
        seq: Long,
        runLocked: () -> Unit,
    ): Boolean {
        val worker = queryExecutor ?: return false
        return try {
            worker.execute {
                if (closing.get() || seq != querySeq.get()) return@execute
                synchronized(nativeLock) {
                    if (closing.get() || seq != querySeq.get()) return@synchronized
                    runLocked()
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    fun scheduleClearNative(
        seq: Long,
        session: Long,
        bridge: RimeChineseEngine.NativeBridge,
    ) {
        val worker = queryExecutor
        if (worker != null) {
            try {
                worker.execute {
                    if (closing.get() || seq != querySeq.get()) return@execute
                    synchronized(nativeLock) {
                        if (closing.get() || seq != querySeq.get()) return@synchronized
                        invalidateNativeCacheLocked()
                        bridge.clear(session)
                    }
                }
            } catch (_: RejectedExecutionException) {
                // Service is tearing down; nativeStop will clear all sessions.
            }
        } else {
            synchronized(nativeLock) {
                if (closing.get()) return@synchronized
                invalidateNativeCacheLocked()
                bridge.clear(session)
            }
        }
    }

    fun markClosing(): Long {
        closing.set(true)
        return nextEpochSeq()
    }

    fun closeSession(session: Long, bridge: RimeChineseEngine.NativeBridge) {
        closing.set(true)
        nextEpochSeq()
        if (sessionDestroyed.compareAndSet(false, true) && session != 0L) {
            synchronized(nativeLock) {
                invalidateNativeCacheLocked()
                bridge.destroySession(session)
            }
        }
    }

    fun markClosedLocally() {
        closing.set(true)
        sessionDestroyed.set(true)
        nextEpochSeq()
    }
}
