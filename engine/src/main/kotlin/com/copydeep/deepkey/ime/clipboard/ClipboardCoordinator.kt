package com.copydeep.deepkey.ime.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import com.copydeep.deepkey.core.model.ClipboardEntry
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.FavoriteAddResult
import com.copydeep.deepkey.core.spi.ClipboardViewGateway
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.core.tuning.KeyboardChromeLocale
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.ime.HandlerMainScheduler
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File
import java.util.concurrent.Executor

/**
 * Abstraction over Android's [ClipboardManager] so [ClipboardCoordinator] can
 * be unit-tested thoroughly on the JVM.
 */
interface SystemClipboardSource {
    data class Clip(val text: String, val timestamp: Long)

    fun readPrimaryClip(): Clip?
    fun setOnPrimaryClipChangedListener(listener: (() -> Unit)?)
}

private class AndroidSystemClipboardSource(
    context: Context,
) : SystemClipboardSource {

    private val appContext = context.applicationContext
    private val clipboardManager: ClipboardManager? =
        context.getSystemService(ClipboardManager::class.java)
    private var activeListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    override fun readPrimaryClip(): SystemClipboardSource.Clip? = runCatching {
        val manager = clipboardManager ?: return@runCatching null
        // Cheap pre-filter avoids pulling large non-text/sensitive ClipData over Binder.
        val peekDescription = manager.primaryClipDescription ?: return@runCatching null
        if (!isAllowedTextDescription(peekDescription)) return@runCatching null
        val clip = manager.primaryClip ?: return@runCatching null
        // Re-verify sensitivity, MIME type, and timestamp directly on the fetched
        // ClipData to close the TOCTOU window between the two Binder IPCs.
        val description = clip.description ?: return@runCatching null
        if (!isAllowedTextDescription(description)) return@runCatching null
        if (clip.itemCount == 0) return@runCatching null
        val item = clip.getItemAt(0)
        val text = item.text?.toString()
            ?: if (item.uri == null) item.coerceToText(appContext)?.toString() else null
        if (text.isNullOrBlank() || text.length > ClipboardHistoryStore.MAX_TEXT_LENGTH) {
            return@runCatching null
        }
        SystemClipboardSource.Clip(text = text, timestamp = description.timestamp)
    }.getOrNull()

    override fun setOnPrimaryClipChangedListener(listener: (() -> Unit)?) {
        activeListener?.let { clipboardManager?.removePrimaryClipChangedListener(it) }
        activeListener = if (listener != null) {
            ClipboardManager.OnPrimaryClipChangedListener { listener() }.also {
                clipboardManager?.addPrimaryClipChangedListener(it)
            }
        } else {
            null
        }
    }

    private fun isAllowedTextDescription(description: ClipDescription): Boolean {
        if (description.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true) {
            return false
        }
        return description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
    }

    private companion object {
        // Matches ClipDescription.EXTRA_IS_SENSITIVE (API 33+) and the
        // de-facto convention used by password managers on API 28..32.
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}

/**
 * Owns system clipboard listening, local recent + favorites persistence,
 * quick-paste capsule freshness arbitration, and clipboard-page management actions.
 */
class ClipboardCoordinator(
    private val clipboardSource: SystemClipboardSource,
    private val scheduler: MainScheduler,
    private val ioExecutor: Executor,
    historyFile: File,
    private val viewProvider: () -> ClipboardViewGateway?,
    private val isKeyboardShown: () -> Boolean,
    private val isCapsuleEnabled: () -> Boolean = { true },
    private val onNewClip: (String) -> Unit = {},
    private val onCapsuleInvalidated: () -> Unit = {},
    nowElapsedMs: () -> Long = SystemClock::elapsedRealtime,
    nowWallMs: () -> Long = System::currentTimeMillis,
) {

    constructor(
        context: Context,
        handler: Handler,
        ioExecutor: Executor,
        viewProvider: () -> ClipboardViewGateway?,
        isKeyboardShown: () -> Boolean,
        isCapsuleEnabled: () -> Boolean = { true },
        onNewClip: (String) -> Unit = {},
        onCapsuleInvalidated: () -> Unit = {},
    ) : this(
        clipboardSource = AndroidSystemClipboardSource(context),
        scheduler = HandlerMainScheduler(handler),
        ioExecutor = ioExecutor,
        historyFile = StoragePaths.clipboardHistoryFile(context),
        viewProvider = viewProvider,
        isKeyboardShown = isKeyboardShown,
        isCapsuleEnabled = isCapsuleEnabled,
        onNewClip = onNewClip,
        onCapsuleInvalidated = onCapsuleInvalidated,
    )

    private var lastClipText: String? = null
    private var lastClipTimestamp: Long = 0L
    private var storeHydrated = false
    private var pendingInitialSync = false
    private val capsuleState = ClipboardCapsuleState(
        nowElapsedMs = nowElapsedMs,
        nowWallMs = nowWallMs,
    )

    @Volatile
    private var closed = false

    private val store: ClipboardHistoryStore

    init {
        val initLock = Any()
        var storeReady = false
        var loadCompleted = false
        store = ClipboardHistoryStore.loadAsync(
            file = historyFile,
            executor = ioExecutor,
            onLoaded = {
                val shouldDispatch = synchronized(initLock) {
                    loadCompleted = true
                    storeReady
                }
                if (shouldDispatch) scheduleHydrationComplete()
            },
        )
        val shouldDispatch = synchronized(initLock) {
            storeReady = true
            loadCompleted
        }
        if (shouldDispatch) scheduleHydrationComplete()
    }

    private fun scheduleHydrationComplete() {
        scheduler.post {
            if (closed) return@post
            storeHydrated = true
            if (lastClipText == null) {
                val persisted = store.mostRecentText()
                if (persisted != null) {
                    lastClipText = persisted
                    lastClipTimestamp = TIMESTAMP_HYDRATED_UNKNOWN
                }
            }
            val view = viewProvider()
            if (view != null && view.isClipboardPageActive) {
                syncEntriesToView()
            }
            if (pendingInitialSync) {
                pendingInitialSync = false
                syncFromSystem(fromListener = false, notifyIfCaptured = true)
            }
        }
    }

    private var attached = false

    fun attach() {
        if (attached) return
        clipboardSource.setOnPrimaryClipChangedListener { syncFromSystem(fromListener = true) }
        attached = true
    }

    fun close(async: Boolean = false) {
        closed = true
        if (attached) {
            clipboardSource.setOnPrimaryClipChangedListener(null)
            attached = false
        }
        store.close(async = async)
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
    fun syncFromSystem(
        fromListener: Boolean = false,
        notifyIfCaptured: Boolean = fromListener,
    ) {
        if (closed) return
        if (!fromListener && !storeHydrated) {
            pendingInitialSync = true
            return
        }
        val clip = clipboardSource.readPrimaryClip()
        if (clip == null) {
            // Sensitive, non-text, oversized, or cleared clip replaced the system
            // clipboard; reset dedup state so re-copying an earlier text is captured,
            // and drop any stale pending quick-paste capsule.
            lastClipText = null
            lastClipTimestamp = 0L
            invalidatePendingCapsule()
            return
        }
        val alreadySeen = clip.text == lastClipText && (
            clip.timestamp == 0L ||
                clip.timestamp == lastClipTimestamp ||
                (!fromListener && lastClipTimestamp == TIMESTAMP_HYDRATED_UNKNOWN)
            )
        if (alreadySeen) {
            if (clip.timestamp != 0L && lastClipTimestamp == TIMESTAMP_HYDRATED_UNKNOWN) {
                lastClipTimestamp = clip.timestamp
            }
            return
        }
        lastClipText = clip.text
        lastClipTimestamp = clip.timestamp
        store.record(clip.text)
        val hadPendingCapsule = capsuleState.hasPending
        if (capsuleState.onClipCaptured(
                text = clip.text,
                clipTimestampMs = clip.timestamp,
                fromListener = fromListener,
                enabled = isCapsuleEnabled(),
            )
        ) {
            if (notifyIfCaptured) {
                onNewClip(clip.text)
            }
        } else if (hadPendingCapsule) {
            onCapsuleInvalidated()
        }
        val view = viewProvider()
        if (isKeyboardShown() && view != null && view.isClipboardPageActive) {
            syncEntriesToView()
        }
    }

    /** Returns the latest unconsumed fresh clip eligible for the floating capsule. */
    fun pendingCapsuleText(): String? = capsuleState.pendingText(enabled = isCapsuleEnabled())

    /** Marks the active capsule clip consumed (tapped to paste or dismissed via `x`). */
    fun consumePendingCapsule() {
        capsuleState.consume()
    }

    /** Marks the active capsule clip consumed when the user pasted the exact same text from the clipboard page. */
    fun consumePendingCapsuleIfMatches(text: String) {
        if (capsuleState.consumeIfMatches(text)) {
            onCapsuleInvalidated()
        }
    }

    /** Clears any active/pending capsule immediately when the user turns Quick Paste off. */
    fun onCapsuleSettingChanged(enabled: Boolean) {
        if (!enabled) {
            invalidatePendingCapsule()
        }
    }

    private fun invalidatePendingCapsule() {
        if (capsuleState.invalidate()) {
            onCapsuleInvalidated()
        }
    }

    fun entriesSnapshot(): List<ClipboardEntry> = store.allEntries()

    /** Clears all stored clipboard records synchronously on a background thread. */
    fun clearAllSync(): Boolean = store.clearAll()

    /** Syncs in-memory clipboard state and view on the main thread after [clearAllSync]. */
    fun onClearedAllOnMain() {
        if (closed) return
        val current = clipboardSource.readPrimaryClip()
        lastClipText = current?.text
        lastClipTimestamp = current?.timestamp ?: 0L
        invalidatePendingCapsule()
        syncEntriesToView()
    }

    fun clearTab(tab: ClipboardTab) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.clearRecent()
            ClipboardTab.FAVORITES -> store.clearFavorites()
        }
        if (removed > 0) {
            if (tab == ClipboardTab.RECENT) {
                invalidatePendingCapsule()
            }
            syncEntriesToView()
            showToast { it.clipboardToastCleared }
        }
    }

    fun deleteItem(tab: ClipboardTab, text: String) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.deleteRecent(text)
            ClipboardTab.FAVORITES -> store.deleteFavorite(text)
        }
        if (removed) {
            if (tab == ClipboardTab.RECENT) {
                consumePendingCapsuleIfMatches(text)
            }
            syncEntriesToView()
            showToast { it.clipboardToastDeleted }
        }
    }

    fun addFavorite(text: String) {
        val result = store.addFavorite(text)
        if (result == FavoriteAddResult.ADDED) syncEntriesToView()
        when (result) {
            FavoriteAddResult.ADDED -> showToast { it.clipboardToastFavorited }
            FavoriteAddResult.ALREADY_EXISTS -> showToast { it.clipboardToastAlreadyFavorited }
            FavoriteAddResult.LIMIT_REACHED -> showToast {
                it.clipboardToastFavoritesFull(ClipboardHistoryStore.MAX_FAVORITES)
            }
            FavoriteAddResult.IGNORED -> Unit
        }
    }

    private fun showToast(message: (KeyboardChromeLocale) -> String) {
        val view = viewProvider() ?: return
        view.showToast(message(KeyboardStrings.locale(view.chromeLanguageTag)))
    }

    fun moveFavorite(text: String, delta: Int) {
        if (store.moveFavorite(text, delta)) {
            syncEntriesToView()
        }
    }

    private companion object {
        /** Sentinel marking `lastClipText` hydrated from disk without a system clip timestamp. */
        const val TIMESTAMP_HYDRATED_UNKNOWN = -1L
    }
}
