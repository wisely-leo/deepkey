package com.copydeep.deepkey.ime.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.keyboard.KeyboardView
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
    /** A new text copy was recorded; the IME parks it in the candidate strip. */
    private val onTextCopied: (String) -> Unit = {},
) {

    private val clipboardManager: ClipboardManager? =
        context.getSystemService(ClipboardManager::class.java)

    private var lastClipText: String? = null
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
        ClipboardManager.OnPrimaryClipChangedListener {
            // A fresh copy event counts even when the text equals the last one;
            // the 15-second chip window restarts in that case.
            syncFromSystem(notifyIfUnchanged = true)
        }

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
    fun syncFromSystem(notifyIfUnchanged: Boolean = false): String? {
        val text = readClipboard() ?: return null
        if (text == lastClipText) {
            if (notifyIfUnchanged) {
                store.record(text)
                onTextCopied(text)
            }
            return text
        }
        lastClipText = text
        store.record(text)
        onTextCopied(text)
        val view = viewProvider()
        if (isKeyboardShown() && view != null && view.isClipboardPageActive) {
            syncEntriesToView()
        }
        return text
    }

    fun entriesSnapshot(): List<ClipboardEntry> = store.allEntries()

    /** Newest recent copy, used to restore the candidate-strip chip on focus. */
    fun latestRecentEntry(): ClipboardEntry? = store.recentEntries().firstOrNull()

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
        lastClipText = readClipboard() ?: lastClipText
        syncEntriesToView()
    }

    fun clearTab(tab: ClipboardTab) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.clearRecent()
            ClipboardTab.FAVORITES -> store.clearFavorites()
        }
        if (removed > 0) {
            syncEntriesToView()
            showToast("已清空", "Cleared")
        }
    }

    fun deleteItem(tab: ClipboardTab, text: String) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.deleteRecent(text)
            ClipboardTab.FAVORITES -> store.deleteFavorite(text)
        }
        if (removed) {
            syncEntriesToView()
            showToast("已删除", "Deleted")
        }
    }

    fun addFavorite(text: String) {
        val result = store.addFavorite(text)
        if (result == FavoriteAddResult.ADDED) syncEntriesToView()
        when (result) {
            FavoriteAddResult.ADDED -> showToast("已加入收藏", "Added to favorites")
            FavoriteAddResult.ALREADY_EXISTS -> showToast("已在收藏中", "Already in favorites")
            FavoriteAddResult.LIMIT_REACHED -> showToast(
                "最多收藏 ${ClipboardHistoryStore.MAX_FAVORITES} 条",
                "Up to ${ClipboardHistoryStore.MAX_FAVORITES} items can be favorited",
            )
            FavoriteAddResult.IGNORED -> Unit
        }
    }

    private fun showToast(zh: String, en: String) {
        val view = viewProvider() ?: return
        view.showToast(if (view.inputMode.isChinese) zh else en)
    }

    fun moveFavorite(text: String, delta: Int) {
        if (store.moveFavorite(text, delta)) {
            syncEntriesToView()
        }
    }

    private fun readClipboard(): String? = runCatching {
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
        text
    }.getOrNull()

    private companion object {
        // Matches ClipDescription.EXTRA_IS_SENSITIVE (API 33+) and the
        // de-facto convention used by password managers on API 28..32.
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
