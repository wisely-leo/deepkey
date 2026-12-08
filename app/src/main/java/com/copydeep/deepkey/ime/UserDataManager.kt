package com.copydeep.deepkey.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.copydeep.deepkey.ime.clipboard.ClipboardEntry
import com.copydeep.deepkey.ime.clipboard.ClipboardHistoryStore
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.prediction.EnglishHistorySnapshot
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import java.io.File
import java.util.concurrent.Executors

/** Snapshot of all on-device user-learned and historical keyboard data. */
data class UserDataSummary(
    val english: EnglishHistorySnapshot,
    val chineseUserDbBytes: Long,
    val emoji: List<Pair<String, Int>>,
    val kaomoji: List<Pair<String, Int>> = emptyList(),
    val clipboard: List<ClipboardEntry>,
) {
    val hasAnyData: Boolean
        get() = !english.isEmpty ||
            chineseUserDbBytes > 0L ||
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
    internal interface LiveServiceHook {
        fun englishSnapshot(): EnglishHistorySnapshot?
        fun emojiSnapshot(): List<Pair<String, Int>>
        fun kaomojiSnapshot(): List<Pair<String, Int>>
        fun clipboardSnapshot(): List<ClipboardEntry>
        fun clearEnglish(onComplete: (Boolean) -> Unit)
        fun clearChinese(userDbDir: File, onComplete: (Boolean) -> Unit)
        fun clearEmoji(onComplete: (Boolean) -> Unit)
        fun clearKaomoji(onComplete: (Boolean) -> Unit)
        fun clearClipboard(onComplete: (Boolean) -> Unit)
    }

    @Volatile
    private var liveHook: LiveServiceHook? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "user-data-io").apply { isDaemon = true }
    }

    internal fun attach(hook: LiveServiceHook) {
        liveHook = hook
    }

    internal fun detach(hook: LiveServiceHook) {
        if (liveHook === hook) {
            liveHook = null
        }
    }

    /** Executes a disk cleanup task on the background I/O thread and posts result to main. */
    internal fun runIo(task: () -> Boolean, onComplete: (Boolean) -> Unit) {
        ioExecutor.execute {
            val ok = task()
            mainHandler.post { onComplete(ok) }
        }
    }

    fun inspect(context: Context): UserDataSummary {
        val app = context.applicationContext
        val hook = liveHook
        val english = hook?.englishSnapshot()
            ?: FileUserHistory.readSnapshot(StoragePaths.predictionHistoryFile(app))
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
            emoji = emoji,
            kaomoji = kaomoji,
            clipboard = clipboard,
        )
    }

    /** Runs [inspect] on a background thread and posts the result on the main thread. */
    fun inspectAsync(context: Context, onReady: (UserDataSummary) -> Unit) {
        val app = context.applicationContext
        ioExecutor.execute {
            val summary = inspect(app)
            mainHandler.post { onReady(summary) }
        }
    }

    fun clearEnglish(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        if (hook != null) {
            hook.clearEnglish(onComplete)
            return
        }
        runIo({ StoragePaths.deleteFileAndTemp(StoragePaths.predictionHistoryFile(app)) }, onComplete)
    }

    fun clearChinese(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val dir = StoragePaths.chineseUserDbDir(app)
        val hook = liveHook
        if (hook != null) {
            hook.clearChinese(dir, onComplete)
            return
        }
        runIo({ !dir.exists() || dir.deleteRecursively() }, onComplete)
    }

    fun clearEmoji(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        if (hook != null) {
            hook.clearEmoji(onComplete)
            return
        }
        runIo({ StoragePaths.deleteFileAndTemp(StoragePaths.emojiHistoryFile(app)) }, onComplete)
    }

    fun clearKaomoji(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        if (hook != null) {
            hook.clearKaomoji(onComplete)
            return
        }
        runIo({ StoragePaths.deleteFileAndTemp(StoragePaths.kaomojiHistoryFile(app)) }, onComplete)
    }

    fun clearClipboard(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        if (hook != null) {
            hook.clearClipboard(onComplete)
            return
        }
        runIo({ StoragePaths.deleteFileAndTemp(StoragePaths.clipboardHistoryFile(app)) }, onComplete)
    }

    fun clearAll(context: Context, onComplete: (Boolean) -> Unit) {
        val app = context.applicationContext
        val hook = liveHook
        if (hook != null) {
            hook.clearEnglish { englishOk ->
                hook.clearEmoji { emojiOk ->
                    hook.clearKaomoji { kaomojiOk ->
                        hook.clearClipboard { clipboardOk ->
                            hook.clearChinese(StoragePaths.chineseUserDbDir(app)) { chineseOk ->
                                onComplete(englishOk && emojiOk && kaomojiOk && clipboardOk && chineseOk)
                            }
                        }
                    }
                }
            }
            return
        }
        runIo(
            task = {
                val englishOk = StoragePaths.deleteFileAndTemp(StoragePaths.predictionHistoryFile(app))
                val emojiOk = StoragePaths.deleteFileAndTemp(StoragePaths.emojiHistoryFile(app))
                val kaomojiOk = StoragePaths.deleteFileAndTemp(StoragePaths.kaomojiHistoryFile(app))
                val clipboardOk = StoragePaths.deleteFileAndTemp(StoragePaths.clipboardHistoryFile(app))
                val dir = StoragePaths.chineseUserDbDir(app)
                val chineseOk = !dir.exists() || dir.deleteRecursively()
                englishOk && emojiOk && kaomojiOk && clipboardOk && chineseOk
            },
            onComplete = onComplete,
        )
    }
}
