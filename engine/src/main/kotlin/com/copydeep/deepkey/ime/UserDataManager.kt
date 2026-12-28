package com.copydeep.deepkey.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.copydeep.deepkey.core.model.ClipboardEntry
import com.copydeep.deepkey.ime.clipboard.ClipboardCoordinator
import com.copydeep.deepkey.ime.clipboard.ClipboardHistoryStore
import com.copydeep.deepkey.ime.clipboard.IgnoredClipMarker
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.prediction.ChineseHistorySnapshot
import com.copydeep.deepkey.ime.prediction.EnglishHistorySnapshot
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import java.io.File

/** Snapshot of all on-device user-learned and historical keyboard data. */
data class UserDataSummary(
    val english: EnglishHistorySnapshot,
    val chineseUserDbBytes: Long,
    val chineseHistory: ChineseHistorySnapshot = ChineseHistorySnapshot.Empty,
    val emoji: List<Pair<String, Int>>,
    val kaomoji: List<Pair<String, Int>> = emptyList(),
    val clipboard: List<ClipboardEntry>,
) {
    val hasAnyData: Boolean
        get() = !english.isEmpty ||
            chineseUserDbBytes > 0L ||
            !chineseHistory.isEmpty ||
            emoji.isNotEmpty() ||
            kaomoji.isNotEmpty() ||
            clipboard.isNotEmpty()
}

/**
 * Coordinates inspection and reset of all local user data between the Settings
 * UI and a live [DeepKeyService] instance (if running in the same process).
 *
 * All clear operations are consistently asynchronous and run disk I/O off the
 * main thread, invoking their completion callback on the main looper.
 */
object UserDataManager {

    /**
     * Registered by [DeepKeyService] while alive so resets keep in-memory
     * stores and Rime sessions in sync with on-disk files.
     */
    interface LiveServiceHook {
        fun englishSnapshot(): EnglishHistorySnapshot?
        fun chineseHistorySnapshot(): ChineseHistorySnapshot?
        fun emojiSnapshot(): List<Pair<String, Int>>
        fun kaomojiSnapshot(): List<Pair<String, Int>>
        fun clipboardSnapshot(): List<ClipboardEntry>
        fun clearEnglish(onComplete: (Boolean) -> Unit)
        fun clearChinese(userDbDir: File, onComplete: (Boolean) -> Unit)
        fun clearEmoji(onComplete: (Boolean) -> Unit)
        fun clearKaomoji(onComplete: (Boolean) -> Unit)
        fun clearClipboard(onComplete: (Boolean) -> Unit)
        fun clearAll(userDbDir: File, onComplete: (Boolean) -> Unit)
    }

    enum class ClearKind {
        ENGLISH,
        CHINESE,
        EMOJI,
        KAOMOJI,
        CLIPBOARD,
        ALL,
    }

    interface ClearListener {
        fun onClearStateChanged(inFlight: Boolean) {}
        fun onClearFinished(kind: ClearKind, ok: Boolean) {}
    }

    private const val TAG = "UserDataManager"

    @Volatile
    private var liveHook: LiveServiceHook? = null

    private val clearStateLock = Any()
    private var activeClearCount = 0
    private val clearListeners = LinkedHashSet<ClearListener>()

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    val isClearInFlight: Boolean
        get() = synchronized(clearStateLock) { activeClearCount > 0 }

    fun addClearListener(listener: ClearListener) {
        synchronized(clearStateLock) {
            clearListeners += listener
        }
    }

    fun removeClearListener(listener: ClearListener) {
        synchronized(clearStateLock) {
            clearListeners -= listener
        }
    }

    fun attach(hook: LiveServiceHook) {
        liveHook = hook
    }

    fun detach(hook: LiveServiceHook) {
        if (liveHook === hook) {
            liveHook = null
        }
    }

    /**
     * Executes a disk cleanup task on the shared auto-expiring
     * [HistorySaveScheduler] thread (serializing cleanly with history reads
     * and debounced saves) and posts the result to the main looper.
     */
    fun postMain(action: () -> Unit) {
        mainHandler.post(action)
    }

    fun runIo(task: () -> Boolean, onComplete: (Boolean) -> Unit) {
        runIo(
            task = task,
            ioExecute = HistorySaveScheduler::execute,
            postResult = ::postMain,
            onComplete = onComplete,
        )
    }

    internal fun runIo(
        task: () -> Boolean,
        ioExecute: (Runnable) -> Boolean,
        postResult: (() -> Unit) -> Unit,
        onComplete: (Boolean) -> Unit,
    ) {
        val submitted = ioExecute(
            Runnable {
                val ok = try {
                    task()
                } catch (error: Throwable) {
                    runCatching { android.util.Log.w(TAG, "user data I/O task failed", error) }
                    false
                }
                postResult { onComplete(ok) }
            },
        )
        if (!submitted) {
            postResult { onComplete(false) }
        }
    }

    fun inspect(context: Context): UserDataSummary {
        val app = context.applicationContext
        val hook = liveHook
        val english = hook?.englishSnapshot()
            ?: FileUserHistory.readSnapshot(StoragePaths.predictionHistoryFile(app))
        val chineseHistory = hook?.chineseHistorySnapshot()
            ?: FileChineseUserHistory.readSnapshot(StoragePaths.chinesePredictionHistoryFile(app))
        val emoji = hook?.emojiSnapshot()
            ?: EmojiHistoryStore.readSnapshot(StoragePaths.emojiHistoryFile(app))
        val kaomoji = hook?.kaomojiSnapshot()
            ?: KaomojiHistoryStore.readSnapshot(StoragePaths.kaomojiHistoryFile(app))
        val clipboard = hook?.clipboardSnapshot()
            ?: ClipboardHistoryStore.readEntries(StoragePaths.clipboardHistoryFile(app))
        val chineseBytes = StoragePaths.directorySizeBytes(StoragePaths.chineseUserDbDir(app))
        return UserDataSummary(
            english = english,
            chineseUserDbBytes = chineseBytes,
            chineseHistory = chineseHistory,
            emoji = emoji,
            kaomoji = kaomoji,
            clipboard = clipboard,
        )
    }

    /** Runs [inspect] on the shared history I/O thread and posts the result on the main thread. */
    fun inspectAsync(context: Context, onReady: (UserDataSummary) -> Unit) {
        val app = context.applicationContext
        HistorySaveScheduler.execute {
            val summary = inspect(app)
            mainHandler.post { onReady(summary) }
        }
    }

    fun clearEnglish(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        runTrackedClear(ClearKind.ENGLISH, onComplete) { done ->
            if (hook != null) {
                hook.clearEnglish(done)
            } else {
                runIo({ StoragePaths.deleteFileAndTemp(StoragePaths.predictionHistoryFile(app)) }, done)
            }
        }
    }

    fun clearChinese(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val dir = StoragePaths.chineseUserDbDir(app)
        val hook = liveHook
        runTrackedClear(ClearKind.CHINESE, onComplete) { done ->
            if (hook != null) {
                hook.clearChinese(dir, done)
            } else {
                clearChineseOffline(
                    historyFile = StoragePaths.chinesePredictionHistoryFile(app),
                    userDbDir = dir,
                    onComplete = done,
                )
            }
        }
    }

    internal fun clearChineseOffline(
        historyFile: File,
        userDbDir: File,
        rimeRuntime: RimeRuntimeExecutor = RimeRuntimeExecutor.shared,
        ioExecute: (Runnable) -> Boolean = HistorySaveScheduler::execute,
        postResult: (() -> Unit) -> Unit = ::postMain,
        onComplete: (Boolean) -> Unit,
    ) {
        val submitted = ioExecute(
            Runnable {
                val historyOk = safeDeleteFileAndTemp(historyFile)
                try {
                    rimeRuntime.deleteUserDbOffline(userDbDir) { rimeOk ->
                        postResult { onComplete(historyOk && rimeOk) }
                    }
                } catch (error: Throwable) {
                    runCatching { android.util.Log.w(TAG, "failed scheduling offline Rime clear", error) }
                    postResult { onComplete(false) }
                }
            },
        )
        if (!submitted) {
            postResult { onComplete(false) }
        }
    }

    fun clearEmoji(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        runTrackedClear(ClearKind.EMOJI, onComplete) { done ->
            if (hook != null) {
                hook.clearEmoji(done)
            } else {
                runIo({ StoragePaths.deleteFileAndTemp(StoragePaths.emojiHistoryFile(app)) }, done)
            }
        }
    }

    fun clearKaomoji(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        runTrackedClear(ClearKind.KAOMOJI, onComplete) { done ->
            if (hook != null) {
                hook.clearKaomoji(done)
            } else {
                runIo({ StoragePaths.deleteFileAndTemp(StoragePaths.kaomojiHistoryFile(app)) }, done)
            }
        }
    }

    fun clearClipboard(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        runTrackedClear(ClearKind.CLIPBOARD, onComplete) { done ->
            if (hook != null) {
                hook.clearClipboard(done)
            } else {
                val ignoredMarker = ClipboardCoordinator.captureOfflineIgnoredMarker(context)
                val ignoredFile = StoragePaths.clipboardIgnoredFile(app)
                runIo(
                    {
                        val historyOk = StoragePaths.deleteFileAndTemp(StoragePaths.clipboardHistoryFile(app))
                        IgnoredClipMarker.write(ignoredFile, ignoredMarker)
                        historyOk
                    },
                    done,
                )
            }
        }
    }

    fun clearAll(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val dir = StoragePaths.chineseUserDbDir(app)
        val hook = liveHook
        runTrackedClear(ClearKind.ALL, onComplete) { done ->
            if (hook != null) {
                hook.clearAll(dir, done)
            } else {
                val ignoredMarker = ClipboardCoordinator.captureOfflineIgnoredMarker(context)
                clearAllOffline(
                    englishFile = StoragePaths.predictionHistoryFile(app),
                    chineseHistoryFile = StoragePaths.chinesePredictionHistoryFile(app),
                    emojiFile = StoragePaths.emojiHistoryFile(app),
                    kaomojiFile = StoragePaths.kaomojiHistoryFile(app),
                    clipboardFile = StoragePaths.clipboardHistoryFile(app),
                    userDbDir = dir,
                    clipboardIgnoredFile = StoragePaths.clipboardIgnoredFile(app),
                    clipboardIgnoredMarker = ignoredMarker,
                    onComplete = done,
                )
            }
        }
    }

    internal fun runTrackedClear(
        kind: ClearKind,
        onComplete: (Boolean) -> Unit,
        start: ((Boolean) -> Unit) -> Unit,
    ) {
        val enteredInFlight = synchronized(clearStateLock) {
            val wasIdle = activeClearCount == 0
            activeClearCount++
            wasIdle
        }
        if (enteredInFlight) {
            notifyClearStateChanged(inFlight = true)
        }
        var completed = false
        val finish: (Boolean) -> Unit = { ok ->
            var shouldDeliver = false
            var becameIdle = false
            synchronized(clearStateLock) {
                if (!completed) {
                    completed = true
                    activeClearCount = (activeClearCount - 1).coerceAtLeast(0)
                    becameIdle = activeClearCount == 0
                    shouldDeliver = true
                }
            }
            if (shouldDeliver) {
                if (becameIdle) {
                    notifyClearStateChanged(inFlight = false)
                }
                notifyClearFinished(kind, ok)
                onComplete(ok)
            }
        }
        try {
            start(finish)
        } catch (t: Throwable) {
            finish(false)
            throw t
        }
    }

    private fun notifyClearStateChanged(inFlight: Boolean) {
        val snapshot = synchronized(clearStateLock) { clearListeners.toList() }
        for (listener in snapshot) {
            listener.onClearStateChanged(inFlight)
        }
    }

    private fun notifyClearFinished(kind: ClearKind, ok: Boolean) {
        val snapshot = synchronized(clearStateLock) { clearListeners.toList() }
        for (listener in snapshot) {
            listener.onClearFinished(kind, ok)
        }
    }

    internal fun clearAllOffline(
        englishFile: File,
        chineseHistoryFile: File,
        emojiFile: File,
        kaomojiFile: File,
        clipboardFile: File,
        userDbDir: File,
        rimeRuntime: RimeRuntimeExecutor = RimeRuntimeExecutor.shared,
        ioExecute: (Runnable) -> Boolean = HistorySaveScheduler::execute,
        postResult: (() -> Unit) -> Unit = ::postMain,
        clipboardIgnoredFile: File? = null,
        clipboardIgnoredMarker: IgnoredClipMarker? = null,
        onComplete: (Boolean) -> Unit,
    ) {
        val submitted = ioExecute(
            Runnable {
                val englishOk = safeDeleteFileAndTemp(englishFile)
                val chineseHistoryOk = safeDeleteFileAndTemp(chineseHistoryFile)
                val emojiOk = safeDeleteFileAndTemp(emojiFile)
                val kaomojiOk = safeDeleteFileAndTemp(kaomojiFile)
                val clipboardOk = safeDeleteFileAndTemp(clipboardFile)
                if (clipboardIgnoredFile != null) {
                    runCatching { IgnoredClipMarker.write(clipboardIgnoredFile, clipboardIgnoredMarker) }
                }
                val localOk = englishOk && chineseHistoryOk && emojiOk && kaomojiOk && clipboardOk
                try {
                    rimeRuntime.deleteUserDbOffline(userDbDir) { rimeOk ->
                        postResult { onComplete(localOk && rimeOk) }
                    }
                } catch (error: Throwable) {
                    runCatching { android.util.Log.w(TAG, "failed scheduling offline Rime clearAll", error) }
                    postResult { onComplete(false) }
                }
            },
        )
        if (!submitted) {
            postResult { onComplete(false) }
        }
    }

    private fun safeDeleteFileAndTemp(file: File): Boolean = try {
        StoragePaths.deleteFileAndTemp(file)
    } catch (error: Throwable) {
        runCatching { android.util.Log.w(TAG, "failed deleting ${file.name}", error) }
        false
    }
}
