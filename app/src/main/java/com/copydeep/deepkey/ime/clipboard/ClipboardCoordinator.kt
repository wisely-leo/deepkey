package com.copydeep.deepkey.ime.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.tuning.KeyboardStrings
import java.util.concurrent.Executor

/**
 * Owns system clipboard listening, local recent + favorites persistence, and
 * clipboard-page management actions.
 */
internal class ClipboardCoordinator(
    private val context: Context,
    private val handler: Handler,
    private val ioExecutor: Executor,
    private val viewProvider: () -> KeyboardView?,
    private val isKeyboardShown: () -> Boolean,
    /** Invoked on the main thread whenever a fresh copy is recorded. */
    private val onCopied: (String) -> Unit = {},
) {

    private val clipboardManager: ClipboardManager? =
        context.getSystemService(ClipboardManager::class.java)

    private data class SystemClip(val text: String, val timestamp: Long)

    private var lastClipText: String? = null
    private var lastClipTimestamp: Long = 0L
    @Volatile
    private var closed = false

    private val store: ClipboardHistoryStore = ClipboardHistoryStore.loadAsync(
        file = StoragePaths.clipboardHistoryFile(context),
        executor = ioExecutor,
        onLoaded = {
            handler.post {
                if (closed) return@post
                if (lastClipText == null) {
                    lastClipText = store.mostRecentText()
                }
                val view = viewProvider()
                if (view != null && view.isClipboardPageActive) {
                    syncEntriesToView()
                }
            }
        },
    )

    private val listener =
        ClipboardManager.OnPrimaryClipChangedListener { syncFromSystem() }

    private var attached = false

    fun attach() {
        if (attached) return
        clipboardManager?.addPrimaryClipChangedListener(listener)
        attached = true
    }

    fun close() {
        closed = true
        if (attached) {
            clipboardManager?.removePrimaryClipChangedListener(listener)
            attached = false
        }
        store.close()
    }

    /** Pushes stored recent and favorite lists to the clipboard page. */
    fun syncEntriesToView() {
        val view = viewProvider() ?: return
        view.setClipboardEntries(
            recent = store.recentEntries().map { it.text },
            favorites = store.favoriteEntries().map { it.text },
        )
    }

    /**
     * Reads the current system clipboard and records any new copy. Invoked both
     * by the process-level clipboard listener (including while hidden) and on
     * input-view start to catch copies made while the IME process was not alive.
     */
    fun syncFromSystem() {
        val clip = readClipboard()
        if (clip == null) {
            // Sensitive, non-text, oversized, or cleared clip replaced the system
            // clipboard; reset dedup state so re-copying an earlier text is captured.
            lastClipText = null
            lastClipTimestamp = 0L
            return
        }
        if (clip.text == lastClipText &&
            (clip.timestamp == 0L || clip.timestamp == lastClipTimestamp)
        ) {
            return
        }
        lastClipText = clip.text
        lastClipTimestamp = clip.timestamp
        store.record(clip.text)
        onCopied(clip.text)
        val view = viewProvider()
        if (isKeyboardShown() && view != null && view.isClipboardPageActive) {
            syncEntriesToView()
        }
    }

    fun entriesSnapshot(): List<ClipboardEntry> = store.allEntries()

    /**
     * Clears every stored clipboard record (both recent and favorites) from the
     * app settings screen. Keeps [lastClipText] aligned with the current system
     * clipboard so the cleared text is not immediately re-imported on next focus.
     */
    fun clearAllAsync(onComplete: (Boolean) -> Unit) {
        ioExecutor.execute {
            val cleared = store.clearAll()
            handler.post {
                if (!closed) onClearedAllOnMain()
                onComplete(cleared)
            }
        }
    }

    /** Clears all stored clipboard records synchronously on a background thread. */
    fun clearAllSync(): Boolean = store.clearAll()

    /** Syncs in-memory clipboard state and view on the main thread after [clearAllSync]. */
    fun onClearedAllOnMain() {
        if (closed) return
        val current = readClipboard()
        lastClipText = current?.text
        lastClipTimestamp = current?.timestamp ?: 0L
        syncEntriesToView()
    }

    fun clearTab(tab: ClipboardTab) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.clearRecent()
            ClipboardTab.FAVORITES -> store.clearFavorites()
        }
        if (removed > 0) {
            syncEntriesToView()
            showToast { KeyboardStrings.clipboardToastCleared(it) }
        }
    }

    fun deleteItem(tab: ClipboardTab, text: String) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.deleteRecent(text)
            ClipboardTab.FAVORITES -> store.deleteFavorite(text)
        }
        if (removed) {
            syncEntriesToView()
            showToast { KeyboardStrings.clipboardToastDeleted(it) }
        }
    }

    fun addFavorite(text: String) {
        val result = store.addFavorite(text)
        if (result == FavoriteAddResult.ADDED) syncEntriesToView()
        when (result) {
            FavoriteAddResult.ADDED -> showToast { KeyboardStrings.clipboardToastFavorited(it) }
            FavoriteAddResult.ALREADY_EXISTS -> showToast { KeyboardStrings.clipboardToastAlreadyFavorited(it) }
            FavoriteAddResult.LIMIT_REACHED -> showToast {
                KeyboardStrings.clipboardToastFavoritesFull(it, ClipboardHistoryStore.MAX_FAVORITES)
            }
            FavoriteAddResult.IGNORED -> Unit
        }
    }

    private fun showToast(message: (chinese: Boolean) -> String) {
        val view = viewProvider() ?: return
        view.showToast(message(view.inputMode.isChinese))
    }

    fun moveFavorite(text: String, delta: Int) {
        if (store.moveFavorite(text, delta)) {
            syncEntriesToView()
        }
    }

    private fun readClipboard(): SystemClip? = runCatching {
        val manager = clipboardManager ?: return@runCatching null
        val description = manager.primaryClipDescription ?: return@runCatching null
        if (description.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true) {
            return@runCatching null
        }
        // Only text clips are useful here; ignoring images/URIs also avoids
        // resolving a content URI on the main thread.
        if (!description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
            !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        ) {
            return@runCatching null
        }
        val clip = manager.primaryClip ?: return@runCatching null
        if (clip.itemCount == 0) return@runCatching null
        val item = clip.getItemAt(0)
        val text = item.text?.toString()
            ?: if (item.uri == null) item.coerceToText(context)?.toString() else null
        if (text.isNullOrBlank() || text.length > ClipboardHistoryStore.MAX_TEXT_LENGTH) {
            return@runCatching null
        }
        SystemClip(text = text, timestamp = description.timestamp)
    }.getOrNull()

    private companion object {
        // Matches ClipDescription.EXTRA_IS_SENSITIVE (API 33+) and the
        // de-facto convention used by password managers on API 28..32.
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
