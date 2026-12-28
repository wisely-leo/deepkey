package com.copydeep.deepkey.ime

import com.copydeep.deepkey.ime.chinese.RimeChineseEngine
import com.copydeep.deepkey.ime.chinese.RimeNative
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide single-thread coordinator matching `rime_bridge.cc`'s
 * process-global `rime::Service` lifecycle and LevelDB `user/` directory.
 *
 * Serializes every `nativeStart`, async query, `nativeStop`, session teardown,
 * and `userDbDir` deletion on one FIFO daemon thread so:
 * 1. A delayed [RimeController.close] from a dying `DeepKeyService` can never
 *    tear down a newer service instance's active librime runtime (guarded by
 *    [activeRuntimeEpoch], strictly confined to [executor]).
 * 2. Online [RimeController.resetUserDb] and offline [UserDataManager] Chinese
 *    resets never race `userDbDir.deleteRecursively()` against LevelDB I/O in
 *    `nativeStart()` or `nativeStop()`.
 */
internal class RimeRuntimeExecutor(
    val executor: Executor = createSharedExecutor(),
    private val stopNative: () -> Unit = {
        if (RimeNative.available) RimeNative.nativeStop()
    },
) {
    private val nextEpoch = AtomicLong(0L)

    // Strictly confined to [executor] thread.
    private var activeRuntimeEpoch: Long = 0L
    private var activeRuntimeRevoke: (() -> Unit)? = null

    fun allocateEpoch(): Long = nextEpoch.incrementAndGet()

    /**
     * Called on [executor] immediately after `RimeNative.nativeStart()` succeeds.
     * [onRevoked] is invoked if a later [resetUserDb], offline clear, or
     * overlapping `nativeStart()` from another service instance tears down this
     * runtime epoch.
     */
    fun markStartedOnWorker(epoch: Long, onRevoked: (() -> Unit)? = null) {
        val displacedRevoke = if (activeRuntimeEpoch != 0L && activeRuntimeEpoch != epoch) {
            activeRuntimeRevoke
        } else {
            null
        }
        activeRuntimeEpoch = epoch
        activeRuntimeRevoke = onRevoked
        displacedRevoke?.invoke()
    }

    /**
     * Called on [executor] when startup fails/rolls back after calling
     * `nativeStop()` (or after `nativeStart()` finalized a previous runtime).
     * When [stoppingEpoch] displaced an earlier owner's epoch, notifies that
     * displaced owner without revoking [stoppingEpoch] itself.
     */
    fun markStoppedOnWorker(stoppingEpoch: Long = 0L) {
        val displacedRevoke = if (
            activeRuntimeEpoch != 0L &&
            (stoppingEpoch == 0L || activeRuntimeEpoch != stoppingEpoch)
        ) {
            activeRuntimeRevoke
        } else {
            null
        }
        activeRuntimeEpoch = 0L
        activeRuntimeRevoke = null
        displacedRevoke?.invoke()
    }

    /**
     * Stops the native runtime and destroys [previous] only if [epoch] is still
     * the live owner on [executor]. If a newer service instance already started
     * (or stopped) librime, [previous] is marked closed locally without touching
     * the newer runtime or any recycled session handle.
     */
    fun stopIfOwned(epoch: Long, previous: RimeChineseEngine?) {
        if (epoch == 0L) {
            previous?.markClosedLocally()
            return
        }
        try {
            executor.execute {
                if (activeRuntimeEpoch == epoch) {
                    previous?.close()
                    stopNative()
                    activeRuntimeEpoch = 0L
                    activeRuntimeRevoke = null
                } else {
                    previous?.markClosedLocally()
                }
            }
        } catch (_: RejectedExecutionException) {
            previous?.markClosedLocally()
        }
    }

    /**
     * Destroys a stale session created after [RimeController] became inactive
     * without disturbing any newer runtime epoch.
     */
    fun destroySessionIfOwned(epoch: Long, stale: RimeChineseEngine) {
        if (epoch == 0L) {
            stale.markClosedLocally()
            return
        }
        try {
            executor.execute {
                if (activeRuntimeEpoch == epoch) {
                    stale.close()
                } else {
                    stale.markClosedLocally()
                }
            }
        } catch (_: RejectedExecutionException) {
            stale.markClosedLocally()
        }
    }

    /**
     * Stops any active native runtime on [executor] before deleting [userDbDir],
     * guaranteeing LevelDB is closed and serialized against all `prepare()` /
     * `close()` tasks across the entire process.
     */
    fun resetUserDb(
        userDbDir: File,
        closingEpoch: Long,
        previous: RimeChineseEngine?,
        onComplete: (Boolean) -> Unit,
    ) {
        try {
            executor.execute {
                val revokedCallback: (() -> Unit)?
                if (closingEpoch != 0L && activeRuntimeEpoch == closingEpoch) {
                    previous?.close()
                    revokedCallback = null
                } else {
                    previous?.markClosedLocally()
                    revokedCallback = if (activeRuntimeEpoch != 0L) activeRuntimeRevoke else null
                }
                if (activeRuntimeEpoch != 0L) {
                    stopNative()
                    activeRuntimeEpoch = 0L
                    activeRuntimeRevoke = null
                }
                val deleted = !userDbDir.exists() || userDbDir.deleteRecursively()
                revokedCallback?.invoke()
                onComplete(deleted)
            }
        } catch (_: RejectedExecutionException) {
            previous?.markClosedLocally()
            onComplete(false)
        }
    }

    /** Offline `userDbDir` reset serialized on the same process-wide Rime thread. */
    fun deleteUserDbOffline(
        userDbDir: File,
        onComplete: (Boolean) -> Unit,
    ) {
        resetUserDb(
            userDbDir = userDbDir,
            closingEpoch = 0L,
            previous = null,
            onComplete = onComplete,
        )
    }

    companion object {
        val shared: RimeRuntimeExecutor = RimeRuntimeExecutor()

        private fun createSharedExecutor(): Executor =
            ThreadPoolExecutor(
                1,
                1,
                30L,
                TimeUnit.SECONDS,
                LinkedBlockingQueue(),
            ) { runnable ->
                Thread(runnable, "rime-engine").apply { isDaemon = true }
            }.apply {
                allowCoreThreadTimeOut(true)
            }
    }
}
