package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.ime.HistorySaveScheduler
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledFuture

/** Logical pages inside the full-page clipboard picker (left to right). */
enum class ClipboardTab {
    FAVORITES,
    RECENT,
}

/** Result of adding a snippet to the independent favorites page. */
enum class FavoriteAddResult {
    ADDED,
    ALREADY_EXISTS,
    LIMIT_REACHED,
    IGNORED,
}

/** One stored clipboard snippet (either a recent copy or an independent favorite). */
data class ClipboardEntry(
    val text: String,
    val timestamp: Long,
    val favorite: Boolean = false,
)

/**
 * Local on-device clipboard store holding two independent 6-slot collections:
 *  - [recent]: rolling newest-first history of recent copies.
 *  - [favorites]: user-curated snippets appended in order, reordered via move
 *    actions, and completely unaffected by new copies or clearing [recent].
 *
 * Nothing leaves the device. Legacy `v1` files (with pinned flags) migrate
 * seamlessly on load: pinned items become favorites while keeping recent copies.
 */
class ClipboardHistoryStore private constructor(
    private val file: File,
) {

    private val recent = ArrayList<ClipboardEntry>()
    private val favorites = ArrayList<ClipboardEntry>()
    private var pendingSave: ScheduledFuture<*>? = null
    private var dirty = false
    private var clearedBeforeHydrate = false
    private var closed = false

    @Synchronized
    fun record(text: String, now: Long = System.currentTimeMillis()) {
        if (closed || text.isBlank() || text.length > MAX_TEXT_LENGTH) return
        recent.removeAll { it.text == text }
        recent.add(0, ClipboardEntry(text, now, favorite = false))
        while (recent.size > MAX_ENTRIES) {
            recent.removeAt(recent.size - 1)
        }
        scheduleSaveLocked()
    }

    @Synchronized
    fun deleteRecent(text: String): Boolean {
        if (closed) return false
        val removed = recent.removeAll { it.text == text }
        if (removed) scheduleSaveLocked()
        return removed
    }

    @Synchronized
    fun clearRecent(): Int {
        val removed = recent.size
        if (removed == 0) return 0
        recent.clear()
        scheduleSaveLocked()
        return removed
    }

    @Synchronized
    fun addFavorite(text: String, now: Long = System.currentTimeMillis()): FavoriteAddResult {
        if (closed || text.isBlank() || text.length > MAX_TEXT_LENGTH) {
            return FavoriteAddResult.IGNORED
        }
        if (favorites.any { it.text == text }) return FavoriteAddResult.ALREADY_EXISTS
        if (favorites.size >= MAX_FAVORITES) return FavoriteAddResult.LIMIT_REACHED
        favorites.add(ClipboardEntry(text, now, favorite = true))
        scheduleSaveLocked()
        return FavoriteAddResult.ADDED
    }

    @Synchronized
    fun deleteFavorite(text: String): Boolean {
        if (closed) return false
        val removed = favorites.removeAll { it.text == text }
        if (removed) scheduleSaveLocked()
        return removed
    }

    /** Moves one favorite earlier (`delta < 0`) or later (`delta > 0`) by one slot. */
    @Synchronized
    fun moveFavorite(text: String, delta: Int): Boolean {
        if (closed || delta == 0) return false
        val index = favorites.indexOfFirst { it.text == text }
        if (index < 0) return false
        val target = index + if (delta < 0) -1 else 1
        if (target !in favorites.indices) return false
        val item = favorites[index]
        favorites[index] = favorites[target]
        favorites[target] = item
        scheduleSaveLocked()
        return true
    }

    @Synchronized
    fun clearFavorites(): Int {
        val removed = favorites.size
        if (removed == 0) return 0
        favorites.clear()
        scheduleSaveLocked()
        return removed
    }

    /** Removes every recent and favorite record, deletes the disk file, and returns whether cleanup succeeded. */
    @Synchronized
    fun clearAll(): Boolean {
        recent.clear()
        favorites.clear()
        clearedBeforeHydrate = true
        cancelPendingSaveLocked()
        dirty = false
        return saveLocked()
    }

    @Synchronized
    fun recentEntries(): List<ClipboardEntry> = recent.toList()

    @Synchronized
    fun favoriteEntries(): List<ClipboardEntry> = favorites.toList()

    /** Favorites followed by recent entries for the Local Data settings screen. */
    @Synchronized
    fun allEntries(): List<ClipboardEntry> = ArrayList<ClipboardEntry>(favorites.size + recent.size).apply {
        addAll(favorites)
        addAll(recent)
    }

    @Synchronized
    fun mostRecentText(): String? = recent.firstOrNull()?.text

    private fun scheduleSaveLocked() {
        dirty = true
        if (pendingSave != null || closed) return
        pendingSave = HistorySaveScheduler.schedule(SAVE_DELAY_SECONDS) {
            flushIfDirty()
        }
    }

    private fun cancelPendingSaveLocked() {
        pendingSave?.cancel(false)
        pendingSave = null
    }

    @Synchronized
    private fun flushIfDirty() {
        pendingSave = null
        if (!dirty) return
        dirty = false
        saveLocked()
    }

    private fun saveLocked(): Boolean {
        if (recent.isEmpty() && favorites.isEmpty()) {
            return StoragePaths.deleteFileAndTemp(file)
        }
        return StoragePaths.writeAtomically(file) { writer ->
            writer.appendLine("v$SAVE_VERSION")
            val encoder = Base64.getEncoder()
            for (entry in favorites) {
                val encoded = encoder.encodeToString(entry.text.toByteArray(Charsets.UTF_8))
                writer.appendLine("F\t$encoded\t${entry.timestamp}")
            }
            for (entry in recent) {
                val encoded = encoder.encodeToString(entry.text.toByteArray(Charsets.UTF_8))
                writer.appendLine("R\t$encoded\t${entry.timestamp}")
            }
        }
    }

    /** Cancels any pending debounce timer and flushes once if dirty. */
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        cancelPendingSaveLocked()
        if (dirty) {
            dirty = false
            saveLocked()
        }
    }

    private fun read() {
        if (!file.isFile) return
        try {
            readInto(file, recent, favorites)
        } catch (_: IOException) {
            recent.clear()
            favorites.clear()
        }
    }

    @Synchronized
    private fun mergeLoaded(
        loadedRecent: List<ClipboardEntry>,
        loadedFavorites: List<ClipboardEntry>,
    ) {
        if (closed || clearedBeforeHydrate) return
        for (disk in loadedRecent) {
            if (recent.size >= MAX_ENTRIES) break
            if (recent.any { it.text == disk.text }) continue
            recent += disk.copy(favorite = false)
        }
        for (disk in loadedFavorites) {
            if (favorites.size >= MAX_FAVORITES) break
            if (favorites.any { it.text == disk.text }) continue
            favorites += disk.copy(favorite = true)
        }
    }

    companion object {
        const val MAX_ENTRIES = StoragePaths.CLIPBOARD_MAX_ENTRIES
        const val MAX_FAVORITES = StoragePaths.CLIPBOARD_MAX_FAVORITES

        /**
         * Clips longer than this are ignored rather than truncated so huge
         * copies never block the UI thread or leave partial pastes in history.
         */
        const val MAX_TEXT_LENGTH = StoragePaths.CLIPBOARD_MAX_TEXT_LENGTH
        private const val SAVE_DELAY_SECONDS = 1L
        private const val SAVE_VERSION = 2

        fun load(file: File): ClipboardHistoryStore {
            val store = ClipboardHistoryStore(file)
            store.read()
            return store
        }

        /**
         * Creates a live store immediately without blocking the caller thread
         * and merges any on-disk entries on [executor].
         */
        fun loadAsync(
            file: File,
            executor: Executor,
            onLoaded: () -> Unit = {},
        ): ClipboardHistoryStore {
            val store = ClipboardHistoryStore(file)
            executor.execute {
                val loadedRecent = ArrayList<ClipboardEntry>(MAX_ENTRIES)
                val loadedFavorites = ArrayList<ClipboardEntry>(MAX_FAVORITES)
                if (file.isFile) {
                    try {
                        readInto(file, loadedRecent, loadedFavorites)
                    } catch (_: IOException) {
                        loadedRecent.clear()
                        loadedFavorites.clear()
                    }
                }
                store.mergeLoaded(loadedRecent, loadedFavorites)
                onLoaded()
            }
            return store
        }

        /** Reads stored entries (favorites + recent) directly without starting a writer thread. */
        fun readEntries(file: File): List<ClipboardEntry> {
            if (!file.isFile) return emptyList()
            val loadedRecent = ArrayList<ClipboardEntry>(MAX_ENTRIES)
            val loadedFavorites = ArrayList<ClipboardEntry>(MAX_FAVORITES)
            try {
                readInto(file, loadedRecent, loadedFavorites)
            } catch (_: IOException) {
                return emptyList()
            }
            return ArrayList<ClipboardEntry>(loadedFavorites.size + loadedRecent.size).apply {
                addAll(loadedFavorites)
                addAll(loadedRecent)
            }
        }

        private fun readInto(
            file: File,
            targetRecent: MutableList<ClipboardEntry>,
            targetFavorites: MutableList<ClipboardEntry>,
        ) {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                var formatVersion = 1
                var firstLine = true
                for (line in lines) {
                    if (firstLine) {
                        firstLine = false
                        when (line) {
                            "v$SAVE_VERSION" -> {
                                formatVersion = SAVE_VERSION
                                continue
                            }
                            "v1" -> {
                                formatVersion = 1
                                continue
                            }
                        }
                    }
                    val parts = line.split('\t')
                    if (parts.size != 3) continue
                    if (formatVersion == SAVE_VERSION) {
                        val kind = parts[0]
                        val text = decodeText(parts[1]) ?: continue
                        val timestamp = parts[2].toLongOrNull() ?: 0L
                        when (kind) {
                            "F" -> if (targetFavorites.size < MAX_FAVORITES &&
                                targetFavorites.none { it.text == text }
                            ) {
                                targetFavorites += ClipboardEntry(text, timestamp, favorite = true)
                            }
                            "R" -> if (targetRecent.size < MAX_ENTRIES &&
                                targetRecent.none { it.text == text }
                            ) {
                                targetRecent += ClipboardEntry(text, timestamp, favorite = false)
                            }
                        }
                    } else {
                        // Legacy v1 format: <base64>\t<timestamp>\t<0|1 fixed>.
                        val text = decodeText(parts[0]) ?: continue
                        val timestamp = parts[1].toLongOrNull() ?: 0L
                        if (targetRecent.size < MAX_ENTRIES &&
                            targetRecent.none { it.text == text }
                        ) {
                            targetRecent += ClipboardEntry(text, timestamp, favorite = false)
                        }
                        if (parts[2] == "1" &&
                            targetFavorites.size < MAX_FAVORITES &&
                            targetFavorites.none { it.text == text }
                        ) {
                            targetFavorites += ClipboardEntry(text, timestamp, favorite = true)
                        }
                    }
                }
            }
        }

        private fun decodeText(encoded: String): String? {
            val text = runCatching {
                String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)
            }.getOrNull() ?: return null
            if (text.isBlank() || text.length > MAX_TEXT_LENGTH) return null
            return text
        }
    }
}
