package com.copydeep.deepkey.ime

import java.io.File
import java.util.concurrent.Executor

/**
 * Shared debounced-persistence and async-hydration coordinator for all
 * on-device TSV history stores ([FrequencyHistoryStore],
 * [com.copydeep.deepkey.ime.clipboard.ClipboardHistoryStore],
 * [com.copydeep.deepkey.ime.prediction.FileUserHistory], and
 * [com.copydeep.deepkey.ime.prediction.FileChineseUserHistory]).
 */
internal class FileHistoryPersistence<Loaded, Snapshot>(
    private val lock: Any,
    private val file: File,
    delaySeconds: Long,
    initiallyHydrated: Boolean,
    private val logTag: String = TAG,
    private val clearInMemoryLocked: () -> Unit,
    private val pruneLocked: () -> Unit = {},
    private val readLoadedFromDisk: () -> Loaded?,
    private val mergeLoadedLocked: (Loaded) -> Unit,
    private val onHydrationCompleteLocked: () -> Unit = {},
    snapshotLocked: () -> Snapshot,
    writeSnapshot: (Snapshot) -> Boolean,
) {
    private var clearedBeforeHydrate: Boolean = false

    private val saveController = DebouncedSaveController(
        lock = lock,
        delaySeconds = delaySeconds,
        snapshotLocked = snapshotLocked,
        writeSnapshot = writeSnapshot,
        initiallyHydrated = initiallyHydrated,
    )

    val isClosed: Boolean get() = saveController.isClosed

    val isHydrated: Boolean get() = saveController.isHydrated

    fun markDirtyLocked() {
        saveController.markDirtyLocked()
    }

    fun clearAndConfirm(): Boolean {
        val prepared = synchronized(lock) {
            clearInMemoryLocked()
            clearedBeforeHydrate = true
            saveController.prepareClearLocked()
        }
        return saveController.commitPrepared(prepared)
    }

    fun close(async: Boolean = false) {
        val prepared = synchronized(lock) { saveController.prepareCloseLocked() }
        saveController.flushPrepared(prepared, async = async)
    }

    fun readSync() {
        if (!file.isFile) return
        val loaded = try {
            readLoadedFromDisk()
        } catch (error: Throwable) {
            runCatching { android.util.Log.w(logTag, "failed reading ${file.name}", error) }
            synchronized(lock) { clearInMemoryLocked() }
            return
        }
        if (loaded != null) {
            synchronized(lock) {
                mergeLoadedLocked(loaded)
                pruneLocked()
            }
        }
    }

    fun hydrateAsync(executor: Executor, onLoaded: () -> Unit) {
        executor.execute {
            val loaded = if (file.isFile) {
                try {
                    readLoadedFromDisk()
                } catch (error: Throwable) {
                    runCatching { android.util.Log.w(logTag, "failed hydrating ${file.name}", error) }
                    null
                }
            } else {
                null
            }
            val prepared = synchronized(lock) {
                if (!clearedBeforeHydrate && loaded != null) {
                    mergeLoadedLocked(loaded)
                    pruneLocked()
                }
                onHydrationCompleteLocked()
                saveController.markHydratedLocked()
            }
            saveController.commitPrepared(prepared)
            onLoaded()
        }
    }

    private companion object {
        const val TAG = "FileHistoryPersistence"
    }
}
