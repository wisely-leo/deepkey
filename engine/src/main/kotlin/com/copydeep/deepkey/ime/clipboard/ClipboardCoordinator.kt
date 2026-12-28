package com.copydeep.deepkey.ime.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.os.TransactionTooLargeException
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
import java.security.MessageDigest
import java.util.concurrent.Executor

/**
 * Abstraction over Android's [ClipboardManager] so [ClipboardCoordinator] can
 * be unit-tested thoroughly on the JVM.
 */
interface SystemClipboardSource {
    data class Clip(val text: String, val timestamp: Long)

    /**
     * Structured result of probing the system clipboard so callers can
     * distinguish empty/sensitive clips, oversized clips, unchanged-timestamp
     * short-circuits, and transient Binder failures.
     */
    sealed interface ReadResult {
        data class Present(val clip: Clip) : ReadResult
        data object EmptyOrSensitive : ReadResult
        data class OversizedOrBlank(val timestamp: Long) : ReadResult
        data object UnchangedTimestamp : ReadResult
        data object TransientError : ReadResult
    }

    fun readPrimaryClip(): Clip?

    /**
     * Reads the system clipboard, optionally short-circuiting the full
     * `primaryClip` Binder IPC when [skipTimestamp] `> 0` matches
     * `primaryClipDescription.timestamp`.
     *
     * Default implementation preserves source compatibility for existing
     * [SystemClipboardSource] fakes/implementations.
     */
    fun readPrimaryClipResult(skipTimestamp: Long = 0L): ReadResult {
        val clip = readPrimaryClip()
        return if (clip != null) ReadResult.Present(clip) else ReadResult.EmptyOrSensitive
    }

    fun setOnPrimaryClipChangedListener(listener: (() -> Unit)?)
}

private class AndroidSystemClipboardSource(
    context: Context,
) : SystemClipboardSource {

    private val appContext = context.applicationContext
    private val clipboardManager: ClipboardManager? =
        context.getSystemService(ClipboardManager::class.java)
    private var activeListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    override fun readPrimaryClip(): SystemClipboardSource.Clip? =
        (readPrimaryClipResult(skipTimestamp = 0L) as? SystemClipboardSource.ReadResult.Present)?.clip

    override fun readPrimaryClipResult(skipTimestamp: Long): SystemClipboardSource.ReadResult {
        val manager = clipboardManager ?: return SystemClipboardSource.ReadResult.EmptyOrSensitive
        var peekTimestamp = 0L
        return try {
            // Cheap pre-filter avoids pulling large non-text/sensitive/unchanged ClipData over Binder.
            val peekDescription = manager.primaryClipDescription
                ?: return SystemClipboardSource.ReadResult.EmptyOrSensitive
            if (!isAllowedTextDescription(peekDescription)) {
                return SystemClipboardSource.ReadResult.EmptyOrSensitive
            }
            peekTimestamp = peekDescription.timestamp
            if (skipTimestamp > 0L && peekTimestamp > 0L && peekTimestamp == skipTimestamp) {
                return SystemClipboardSource.ReadResult.UnchangedTimestamp
            }
            val clip = manager.primaryClip ?: return SystemClipboardSource.ReadResult.EmptyOrSensitive
            // Re-verify sensitivity, MIME type, and timestamp directly on the fetched
            // ClipData to close the TOCTOU window between the two Binder IPCs.
            val description = clip.description ?: return SystemClipboardSource.ReadResult.EmptyOrSensitive
            if (!isAllowedTextDescription(description)) {
                return SystemClipboardSource.ReadResult.EmptyOrSensitive
            }
            if (clip.itemCount == 0) return SystemClipboardSource.ReadResult.EmptyOrSensitive
            val item = clip.getItemAt(0)
            val text = item.text?.toString()
                ?: if (item.uri == null) item.coerceToText(appContext)?.toString() else null
            if (text.isNullOrBlank() || text.length > ClipboardHistoryStore.MAX_TEXT_LENGTH) {
                return SystemClipboardSource.ReadResult.OversizedOrBlank(description.timestamp)
            }
            SystemClipboardSource.ReadResult.Present(
                SystemClipboardSource.Clip(text = text, timestamp = description.timestamp),
            )
        } catch (error: Throwable) {
            if (isTransactionTooLarge(error)) {
                SystemClipboardSource.ReadResult.OversizedOrBlank(peekTimestamp)
            } else {
                SystemClipboardSource.ReadResult.TransientError
            }
        }
    }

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

    private fun isTransactionTooLarge(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is TransactionTooLargeException) return true
            current = current.cause
        }
        return false
    }

    private companion object {
        // Matches ClipDescription.EXTRA_IS_SENSITIVE (API 33+) and the
        // de-facto convention used by password managers on API 28..32.
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}

/**
 * Privacy-preserving fingerprint of a cleared/deleted system clipboard item
 * persisted as SHA-256 + timestamp (never plaintext) so offline clears,
 * recent deletions, and process restarts do not resurrect dismissed clips.
 */
internal data class IgnoredClipMarker(
    val textHash: String,
    val clipTimestamp: Long,
    val clearedAtWallMs: Long,
) {
    fun matches(clip: SystemClipboardSource.Clip, fromListener: Boolean = false): Boolean {
        if (textHash.isNotEmpty()) {
            val clipHash = sha256Hex(clip.text)
            if (clipHash != textHash) return false
            if (clipTimestamp > 0L && clip.timestamp > 0L) {
                return clip.timestamp == clipTimestamp
            }
            if (clip.timestamp > 0L) {
                // Marker lacks an exact clip timestamp (e.g. hydrated delete or offline
                // clear): suppress clips predating the clear/delete while accepting
                // brand-new explicit re-copies with a newer timestamp.
                return if (clearedAtWallMs > 0L) {
                    clip.timestamp <= clearedAtWallMs
                } else {
                    !fromListener
                }
            }
            // OEM returned clip.timestamp == 0L: suppress focus/restart resurrections,
            // but accept explicit live listener re-copies.
            return !fromListener
        }
        return clearedAtWallMs > 0L && clip.timestamp > 0L && clip.timestamp <= clearedAtWallMs
    }

    companion object {
        private const val FORMAT_VERSION = "v1"

        fun forClip(text: String, clipTimestamp: Long, clearedAtWallMs: Long): IgnoredClipMarker =
            IgnoredClipMarker(
                textHash = sha256Hex(text),
                clipTimestamp = clipTimestamp.coerceAtLeast(0L),
                clearedAtWallMs = clearedAtWallMs.coerceAtLeast(0L),
            )

        fun fallbackWallTime(clearedAtWallMs: Long): IgnoredClipMarker =
            IgnoredClipMarker(
                textHash = "",
                clipTimestamp = 0L,
                clearedAtWallMs = clearedAtWallMs.coerceAtLeast(0L),
            )

        fun write(file: File, marker: IgnoredClipMarker?): Boolean {
            if (marker == null) return StoragePaths.deleteFileAndTemp(file)
            return StoragePaths.writeAtomically(file) { writer ->
                writer.appendLine(FORMAT_VERSION)
                writer.appendLine("${marker.textHash}\t${marker.clipTimestamp}\t${marker.clearedAtWallMs}")
            }
        }

        fun read(file: File): IgnoredClipMarker? {
            if (!file.isFile) return null
            return runCatching {
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    val iter = lines.iterator()
                    if (!iter.hasNext()) return@useLines null
                    val header = iter.next().removePrefix("\uFEFF")
                    if (header != FORMAT_VERSION || !iter.hasNext()) return@useLines null
                    val parts = iter.next().split('\t')
                    if (parts.size != 3) return@useLines null
                    val hash = parts[0]
                    val clipTs = parts[1].toLongOrNull() ?: return@useLines null
                    val clearedAt = parts[2].toLongOrNull() ?: return@useLines null
                    if (hash.isEmpty() && clearedAt <= 0L) return@useLines null
                    IgnoredClipMarker(hash, clipTs.coerceAtLeast(0L), clearedAt.coerceAtLeast(0L))
                }
            }.getOrNull()
        }

        fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            val out = CharArray(digest.size * 2)
            for (i in digest.indices) {
                val b = digest[i].toInt() and 0xFF
                out[i * 2] = HEX_CHARS[b ushr 4]
                out[i * 2 + 1] = HEX_CHARS[b and 0x0F]
            }
            return String(out)
        }

        private val HEX_CHARS = "0123456789abcdef".toCharArray()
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
    private val nowWallMs: () -> Long = System::currentTimeMillis,
    private val ignoredFile: File = File(historyFile.parentFile, "${historyFile.name}.ignored"),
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
        ignoredFile = StoragePaths.clipboardIgnoredFile(context),
    )

    private var lastClipText: String? = null
    private var lastClipTimestamp: Long = 0L
    private var lastSeenSystemTimestamp: Long = 0L
    private var ignoredMarker: IgnoredClipMarker? = null
    private var ignoredFileMayExistOnDisk = true
    private var markerModifiedBeforeHydrate = false
    private var storeHydrated = false
    private var pendingInitialSync = false
    private var pendingListenerSync = false
    private val pendingFavorites = ArrayDeque<String>()
    private val capsuleState = ClipboardCapsuleState(
        nowElapsedMs = nowElapsedMs,
        nowWallMs = nowWallMs,
    )

    @Volatile
    private var closed = false

    @Volatile
    private var latestKnownClip: SystemClipboardSource.Clip? = null

    @Volatile
    private var pendingClearIgnoredMarker: IgnoredClipMarker? = null

    @Volatile
    private var hasPendingClearMarker: Boolean = false

    private val store: ClipboardHistoryStore

    init {
        val initLock = Any()
        var storeReady = false
        var loadCompleted = false
        var loadedMarker: IgnoredClipMarker? = null
        store = ClipboardHistoryStore.loadAsync(
            file = historyFile,
            executor = ioExecutor,
            onLoaded = {
                loadedMarker = IgnoredClipMarker.read(ignoredFile)
                val shouldDispatch = synchronized(initLock) {
                    loadCompleted = true
                    storeReady
                }
                if (shouldDispatch) scheduleHydrationComplete(loadedMarker)
            },
        )
        val shouldDispatch = synchronized(initLock) {
            storeReady = true
            loadCompleted
        }
        if (shouldDispatch) scheduleHydrationComplete(loadedMarker)
    }

    private fun scheduleHydrationComplete(loadedMarker: IgnoredClipMarker?) {
        scheduler.post {
            if (closed) return@post
            storeHydrated = true
            if (!markerModifiedBeforeHydrate) {
                ignoredMarker = loadedMarker
                ignoredFileMayExistOnDisk = loadedMarker != null
            }
            if (lastClipText == null) {
                val persisted = store.mostRecentText()
                if (persisted != null) {
                    lastClipText = persisted
                    lastClipTimestamp = TIMESTAMP_HYDRATED_UNKNOWN
                    latestKnownClip = SystemClipboardSource.Clip(persisted, 0L)
                }
            }
            while (pendingFavorites.isNotEmpty()) {
                applyAddFavorite(pendingFavorites.removeFirst())
            }
            val view = viewProvider()
            if (view != null && view.isClipboardPageActive) {
                syncEntriesToView()
            }
            if (pendingListenerSync || pendingInitialSync) {
                val fromListener = pendingListenerSync
                pendingListenerSync = false
                pendingInitialSync = false
                syncFromSystem(fromListener = fromListener, notifyIfCaptured = true)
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
        pendingFavorites.clear()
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
        if (!storeHydrated) {
            if (fromListener) {
                pendingListenerSync = true
            } else {
                pendingInitialSync = true
            }
            return
        }
        // Only short-circuit by description timestamp on focus sync; live listener
        // callbacks always read ClipData so rapid same-ms programmatic copies are caught.
        val skipTimestamp = if (!fromListener) lastSeenSystemTimestamp else 0L
        val clip = when (val result = clipboardSource.readPrimaryClipResult(skipTimestamp)) {
            SystemClipboardSource.ReadResult.UnchangedTimestamp -> return
            SystemClipboardSource.ReadResult.TransientError -> return
            SystemClipboardSource.ReadResult.EmptyOrSensitive -> {
                lastClipText = null
                lastClipTimestamp = 0L
                lastSeenSystemTimestamp = 0L
                latestKnownClip = null
                clearIgnoredMarkerAsync()
                invalidatePendingCapsule()
                return
            }
            is SystemClipboardSource.ReadResult.OversizedOrBlank -> {
                lastClipText = null
                lastClipTimestamp = 0L
                lastSeenSystemTimestamp = result.timestamp.coerceAtLeast(0L)
                latestKnownClip = null
                clearIgnoredMarkerAsync()
                invalidatePendingCapsule()
                return
            }
            is SystemClipboardSource.ReadResult.Present -> result.clip
        }
        if (clip.timestamp > 0L) {
            lastSeenSystemTimestamp = clip.timestamp
        }
        val ignored = ignoredMarker
        if (ignored != null) {
            if (ignored.matches(clip, fromListener = fromListener)) {
                lastClipText = clip.text
                lastClipTimestamp = clip.timestamp
                latestKnownClip = clip
                return
            }
            clearIgnoredMarkerAsync()
        }
        val alreadySeen = clip.text == lastClipText && (
            (!fromListener && clip.timestamp == 0L) ||
                (clip.timestamp > 0L && clip.timestamp == lastClipTimestamp) ||
                (!fromListener && lastClipTimestamp == TIMESTAMP_HYDRATED_UNKNOWN)
            )
        if (alreadySeen) {
            if (clip.timestamp != 0L && lastClipTimestamp == TIMESTAMP_HYDRATED_UNKNOWN) {
                lastClipTimestamp = clip.timestamp
                latestKnownClip = clip
            }
            return
        }
        lastClipText = clip.text
        lastClipTimestamp = clip.timestamp
        latestKnownClip = clip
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

    /**
     * Captures the current system clip fingerprint on the main thread right
     * before [clearAllSync] runs on an IO thread so the suppression marker is
     * persisted even if the service is destroyed before [onClearedAllOnMain].
     */
    fun prepareClearAllOnMain() {
        if (closed) return
        val marker = captureIgnoredMarkerFromSystem(fallbackClip = latestKnownClip)
        pendingClearIgnoredMarker = marker
        hasPendingClearMarker = true
        ignoredMarker = marker
        ignoredFileMayExistOnDisk = marker != null
        markerModifiedBeforeHydrate = true
        pendingFavorites.clear()
        invalidatePendingCapsule()
    }

    /** Clears all stored clipboard records synchronously on a background thread. */
    fun clearAllSync(): Boolean {
        val marker = if (hasPendingClearMarker) {
            hasPendingClearMarker = false
            pendingClearIgnoredMarker.also { pendingClearIgnoredMarker = null }
        } else {
            latestKnownClip?.let { clip ->
                IgnoredClipMarker.forClip(clip.text, clip.timestamp, nowWallMs())
            }
        }
        val cleared = store.clearAll()
        IgnoredClipMarker.write(ignoredFile, marker)
        return cleared
    }

    /** Syncs in-memory clipboard state and view on the main thread after [clearAllSync]. */
    fun onClearedAllOnMain() {
        if (closed) return
        pendingFavorites.clear()
        when (val result = clipboardSource.readPrimaryClipResult(skipTimestamp = 0L)) {
            is SystemClipboardSource.ReadResult.Present -> {
                val clip = result.clip
                lastClipText = clip.text
                lastClipTimestamp = clip.timestamp
                lastSeenSystemTimestamp = clip.timestamp.coerceAtLeast(0L)
                latestKnownClip = clip
                setIgnoredMarkerAsync(IgnoredClipMarker.forClip(clip.text, clip.timestamp, nowWallMs()))
            }
            is SystemClipboardSource.ReadResult.OversizedOrBlank -> {
                lastClipText = null
                lastClipTimestamp = 0L
                lastSeenSystemTimestamp = result.timestamp.coerceAtLeast(0L)
                latestKnownClip = null
                clearIgnoredMarkerAsync()
            }
            SystemClipboardSource.ReadResult.EmptyOrSensitive -> {
                lastClipText = null
                lastClipTimestamp = 0L
                lastSeenSystemTimestamp = 0L
                latestKnownClip = null
                clearIgnoredMarkerAsync()
            }
            SystemClipboardSource.ReadResult.TransientError,
            SystemClipboardSource.ReadResult.UnchangedTimestamp,
            -> {
                // Keep any previously captured marker/dedup state intact across transient Binder errors.
                if (ignoredMarker == null) {
                    val fallback = latestKnownClip?.let {
                        IgnoredClipMarker.forClip(it.text, it.timestamp, nowWallMs())
                    } ?: IgnoredClipMarker.fallbackWallTime(nowWallMs())
                    setIgnoredMarkerAsync(fallback)
                }
            }
        }
        invalidatePendingCapsule()
        syncEntriesToView()
    }

    fun clearTab(tab: ClipboardTab) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.clearRecent()
            ClipboardTab.FAVORITES -> {
                pendingFavorites.clear()
                store.clearFavorites()
            }
        }
        if (removed > 0) {
            if (tab == ClipboardTab.RECENT) {
                val marker = captureIgnoredMarkerFromSystem(fallbackClip = latestKnownClip)
                setIgnoredMarkerAsync(marker)
                invalidatePendingCapsule()
            }
            syncEntriesToView()
            showToast { it.clipboardToastCleared }
        }
    }

    fun deleteItem(tab: ClipboardTab, text: String) {
        val removed = when (tab) {
            ClipboardTab.RECENT -> store.deleteRecent(text)
            ClipboardTab.FAVORITES -> {
                pendingFavorites.removeAll { it == text }
                store.deleteFavorite(text)
            }
        }
        if (removed) {
            if (tab == ClipboardTab.RECENT) {
                if (text == lastClipText) {
                    var clipTs = lastClipTimestamp.coerceAtLeast(0L)
                    if (clipTs == 0L) {
                        val live = clipboardSource.readPrimaryClipResult(skipTimestamp = 0L)
                        if (live is SystemClipboardSource.ReadResult.Present &&
                            live.clip.text == text &&
                            live.clip.timestamp > 0L
                        ) {
                            clipTs = live.clip.timestamp
                            lastClipTimestamp = clipTs
                            lastSeenSystemTimestamp = clipTs
                            latestKnownClip = live.clip
                        }
                    }
                    setIgnoredMarkerAsync(IgnoredClipMarker.forClip(text, clipTs, nowWallMs()))
                }
                consumePendingCapsuleIfMatches(text)
            }
            syncEntriesToView()
            showToast { it.clipboardToastDeleted }
        }
    }

    fun addFavorite(text: String) {
        if (closed) return
        if (!storeHydrated) {
            if (text.isNotBlank() && text.length <= ClipboardHistoryStore.MAX_TEXT_LENGTH) {
                pendingFavorites.addLast(text)
            }
            return
        }
        applyAddFavorite(text)
    }

    private fun applyAddFavorite(text: String) {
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

    private fun captureIgnoredMarkerFromSystem(
        fallbackClip: SystemClipboardSource.Clip?,
    ): IgnoredClipMarker? = when (val result = clipboardSource.readPrimaryClipResult(skipTimestamp = 0L)) {
        is SystemClipboardSource.ReadResult.Present -> {
            val clip = result.clip
            lastClipText = clip.text
            lastClipTimestamp = clip.timestamp
            lastSeenSystemTimestamp = clip.timestamp.coerceAtLeast(0L)
            latestKnownClip = clip
            IgnoredClipMarker.forClip(clip.text, clip.timestamp, nowWallMs())
        }
        SystemClipboardSource.ReadResult.EmptyOrSensitive,
        is SystemClipboardSource.ReadResult.OversizedOrBlank,
        -> null
        SystemClipboardSource.ReadResult.TransientError,
        SystemClipboardSource.ReadResult.UnchangedTimestamp,
        -> fallbackClip?.let {
            IgnoredClipMarker.forClip(it.text, it.timestamp, nowWallMs())
        } ?: IgnoredClipMarker.fallbackWallTime(nowWallMs())
    }

    private fun setIgnoredMarkerAsync(marker: IgnoredClipMarker?) {
        ignoredMarker = marker
        ignoredFileMayExistOnDisk = marker != null
        markerModifiedBeforeHydrate = true
        ioExecutor.execute {
            runCatching { IgnoredClipMarker.write(ignoredFile, marker) }
        }
    }

    private fun clearIgnoredMarkerAsync() {
        if (ignoredMarker == null && !ignoredFileMayExistOnDisk) return
        setIgnoredMarkerAsync(null)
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

    companion object {
        /** Sentinel marking `lastClipText` hydrated from disk without a system clip timestamp. */
        private const val TIMESTAMP_HYDRATED_UNKNOWN = -1L

        /**
         * Captures the current foreground system clipboard fingerprint (SHA-256 +
         * timestamp, or wall-clock fallback on transient error) when Settings
         * triggers an offline clipboard clear while [DeepKeyService] is not alive.
         */
        internal fun captureOfflineIgnoredMarker(
            context: Context,
            nowWallMs: Long = System.currentTimeMillis(),
        ): IgnoredClipMarker? {
            val source = AndroidSystemClipboardSource(context)
            return when (val result = source.readPrimaryClipResult(skipTimestamp = 0L)) {
                is SystemClipboardSource.ReadResult.Present ->
                    IgnoredClipMarker.forClip(result.clip.text, result.clip.timestamp, nowWallMs)
                SystemClipboardSource.ReadResult.EmptyOrSensitive,
                is SystemClipboardSource.ReadResult.OversizedOrBlank,
                -> null
                SystemClipboardSource.ReadResult.TransientError,
                SystemClipboardSource.ReadResult.UnchangedTimestamp,
                -> IgnoredClipMarker.fallbackWallTime(nowWallMs)
            }
        }
    }
}
