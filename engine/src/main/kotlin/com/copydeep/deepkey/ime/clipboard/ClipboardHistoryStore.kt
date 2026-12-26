package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.core.model.ClipboardEntry
import com.copydeep.deepkey.core.model.FavoriteAddResult
import com.copydeep.deepkey.ime.DebouncedSaveController
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.Executor

/**
 * Local on-device clipboard store holding two independent collections:
 *  - [recent]: rolling newest-first history of recent copies (up to
 *    [MAX_ENTRIES], browsed by vertical scrolling on the clipboard page).
 *  - [favorites]: user-curated 6-slot snippets appended in order, reordered via
 *    move actions, and completely unaffected by new copies or clearing [recent].
 *
 * Nothing leaves the device. Legacy `v1` files (with pinned flags) migrate
 * seamlessly on load: pinned items become favorites while keeping recent copies.
 */
class ClipboardHistoryStore private constructor(
    private val file: File,
    initiallyHydrated: Boolean = true,
) {

    private data class DiskSnapshot(
        val favorites: List<ClipboardEntry>,
        val recent: List<ClipboardEntry>,
    )

    private val recent = ArrayList<ClipboardEntry>()
    private val favorites = ArrayList<ClipboardEntry>()
    private var clearedBeforeHydrate = false
    private var clearedRecentBeforeHydrate = false
    private var clearedFavoritesBeforeHydrate = false
    private val deletedRecentBeforeHydrate = HashSet<String>()
    private val deletedFavoritesBeforeHydrate = HashSet<String>()
    private val saveController = DebouncedSaveController(
        lock = this,
        delaySeconds = SAVE_DELAY_SECONDS,
        snapshotLocked = ::snapshotForDiskLocked,
        writeSnapshot = ::writeDiskSnapshot,
        initiallyHydrated = initiallyHydrated,
    )

    @Synchronized
    fun record(text: String, now: Long = System.currentTimeMillis()) {
        if (saveController.isClosed || text.isBlank() || text.length > MAX_TEXT_LENGTH) return
        if (!saveController.isHydrated) deletedRecentBeforeHydrate.remove(text)
        recent.removeAll { it.text == text }
        recent.add(0, ClipboardEntry(text, now, favorite = false))
        while (recent.size > MAX_ENTRIES) {
            recent.removeAt(recent.size - 1)
        }
        trimToCharBudgetLocked()
        saveController.markDirtyLocked()
    }

    @Synchronized
    fun deleteRecent(text: String): Boolean {
        if (saveController.isClosed) return false
        val removed = recent.removeAll { it.text == text }
        if (!saveController.isHydrated) {
            deletedRecentBeforeHydrate.add(text)
            saveController.markDirtyLocked()
        } else if (removed) {
            saveController.markDirtyLocked()
        }
        return removed
    }

    @Synchronized
    fun clearRecent(): Int {
        if (saveController.isClosed) return 0
        val removed = recent.size
        if (!saveController.isHydrated) {
            clearedRecentBeforeHydrate = true
            deletedRecentBeforeHydrate.clear()
            recent.clear()
            saveController.markDirtyLocked()
            return removed
        }
        if (removed == 0) return 0
        recent.clear()
        saveController.markDirtyLocked()
        return removed
    }

    @Synchronized
    fun addFavorite(text: String, now: Long = System.currentTimeMillis()): FavoriteAddResult {
        if (saveController.isClosed || text.isBlank() || text.length > MAX_TEXT_LENGTH) {
            return FavoriteAddResult.IGNORED
        }
        if (favorites.any { it.text == text }) return FavoriteAddResult.ALREADY_EXISTS
        if (favorites.size >= MAX_FAVORITES) return FavoriteAddResult.LIMIT_REACHED
        if (!saveController.isHydrated) deletedFavoritesBeforeHydrate.remove(text)
        favorites.add(ClipboardEntry(text, now, favorite = true))
        saveController.markDirtyLocked()
        return FavoriteAddResult.ADDED
    }

    @Synchronized
    fun deleteFavorite(text: String): Boolean {
        if (saveController.isClosed) return false
        val removed = favorites.removeAll { it.text == text }
        if (!saveController.isHydrated) {
            deletedFavoritesBeforeHydrate.add(text)
            saveController.markDirtyLocked()
        } else if (removed) {
            saveController.markDirtyLocked()
        }
        return removed
    }

    /** Moves one favorite earlier (`delta < 0`) or later (`delta > 0`) by one slot. */
    @Synchronized
    fun moveFavorite(text: String, delta: Int): Boolean {
        if (saveController.isClosed || delta == 0) return false
        val index = favorites.indexOfFirst { it.text == text }
        if (index < 0) return false
        val target = index + if (delta < 0) -1 else 1
        if (target !in favorites.indices) return false
        val item = favorites[index]
        favorites[index] = favorites[target]
        favorites[target] = item
        saveController.markDirtyLocked()
        return true
    }

    @Synchronized
    fun clearFavorites(): Int {
        if (saveController.isClosed) return 0
        val removed = favorites.size
        if (!saveController.isHydrated) {
            clearedFavoritesBeforeHydrate = true
            deletedFavoritesBeforeHydrate.clear()
            favorites.clear()
            saveController.markDirtyLocked()
            return removed
        }
        if (removed == 0) return 0
        favorites.clear()
        saveController.markDirtyLocked()
        return removed
    }

    /** Removes every recent and favorite record, deletes the disk file, and returns whether cleanup succeeded. */
    fun clearAll(): Boolean {
        val prepared = synchronized(this) {
            recent.clear()
            favorites.clear()
            clearedBeforeHydrate = true
            saveController.prepareClearLocked()
        }
        return saveController.commitPrepared(prepared)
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

    /**
     * 全部 recent 条目的总字数超过预算时从最旧的一条开始丢（至少保留最新一条）。
     * 单条上限 × 100 条的最坏情况会把常驻堆推到 10MB 量级，并让每次落盘都要重写
     * 近 9MB 的 Base64 文件；有预算后两者都被压到 1MB 以内。
     */
    private fun trimToCharBudgetLocked() {
        var total = 0
        for (entry in recent) total += entry.text.length
        while (total > MAX_TOTAL_CHARS && recent.size > 1) {
            val oldest = recent.removeAt(recent.size - 1)
            total -= oldest.text.length
        }
    }

    private fun snapshotForDiskLocked(): DiskSnapshot =
        if (recent.isEmpty() && favorites.isEmpty()) {
            DiskSnapshot(emptyList(), emptyList())
        } else {
            DiskSnapshot(favorites.toList(), recent.toList())
        }

    private fun writeDiskSnapshot(snapshot: DiskSnapshot): Boolean {
        if (snapshot.recent.isEmpty() && snapshot.favorites.isEmpty()) {
            return StoragePaths.deleteFileAndTemp(file)
        }
        return StoragePaths.writeAtomically(file) { writer ->
            writer.appendLine("v$SAVE_VERSION")
            val encoder = Base64.getEncoder()
            for (entry in snapshot.favorites) {
                val encoded = encoder.encodeToString(entry.text.toByteArray(Charsets.UTF_8))
                writer.appendLine("F\t$encoded\t${entry.timestamp}")
            }
            for (entry in snapshot.recent) {
                val encoded = encoder.encodeToString(entry.text.toByteArray(Charsets.UTF_8))
                writer.appendLine("R\t$encoded\t${entry.timestamp}")
            }
        }
    }

    /** Cancels any pending debounce timer and flushes once if dirty. */
    fun close(async: Boolean = false) {
        val prepared = synchronized(this) { saveController.prepareCloseLocked() }
        saveController.flushPrepared(prepared, async = async)
    }

    private fun read() {
        if (!file.isFile) return
        val migratedFromLegacy = try {
            readInto(file, recent, favorites)
        } catch (_: IOException) {
            recent.clear()
            favorites.clear()
            false
        }
        if (migratedFromLegacy) {
            synchronized(this) {
                saveController.markDirtyLocked()
            }
        }
    }

    private fun mergeLoaded(
        loadedRecent: List<ClipboardEntry>,
        loadedFavorites: List<ClipboardEntry>,
        migratedFromLegacy: Boolean,
    ) {
        val prepared = synchronized(this) {
            if (!clearedBeforeHydrate) {
                if (!clearedRecentBeforeHydrate) {
                    for (disk in loadedRecent) {
                        if (recent.size >= MAX_ENTRIES) break
                        if (disk.text in deletedRecentBeforeHydrate) continue
                        if (recent.any { it.text == disk.text }) continue
                        recent += disk.copy(favorite = false)
                    }
                }
                if (!clearedFavoritesBeforeHydrate) {
                    val preHydrationFavorites = favorites.toList()
                    favorites.clear()
                    for (disk in loadedFavorites) {
                        if (favorites.size >= MAX_FAVORITES) break
                        if (disk.text in deletedFavoritesBeforeHydrate) continue
                        if (favorites.any { it.text == disk.text }) continue
                        favorites += disk.copy(favorite = true)
                    }
                    for (added in preHydrationFavorites) {
                        if (favorites.size >= MAX_FAVORITES) break
                        if (favorites.any { it.text == added.text }) continue
                        favorites += added
                    }
                }
                if (migratedFromLegacy) {
                    saveController.markDirtyLocked()
                }
            }
            trimToCharBudgetLocked()
            clearedRecentBeforeHydrate = false
            clearedFavoritesBeforeHydrate = false
            deletedRecentBeforeHydrate.clear()
            deletedFavoritesBeforeHydrate.clear()
            saveController.markHydratedLocked()
        }
        saveController.commitPrepared(prepared)
    }

    companion object {
        const val MAX_ENTRIES = StoragePaths.CLIPBOARD_MAX_ENTRIES
        const val MAX_FAVORITES = StoragePaths.CLIPBOARD_MAX_FAVORITES

        /**
         * Clips longer than this are ignored rather than truncated so huge
         * copies never block the UI thread or leave partial pastes in history.
         */
        const val MAX_TEXT_LENGTH = StoragePaths.CLIPBOARD_MAX_TEXT_LENGTH
        const val MAX_TOTAL_CHARS = StoragePaths.CLIPBOARD_MAX_TOTAL_CHARS
        private const val SAVE_DELAY_SECONDS = 1L
        private const val SAVE_VERSION = 2
        // Each UTF-16 code unit encodes to at most 3 UTF-8 bytes (4-byte UTF-8 takes 2 UTF-16 units),
        // so Base64 of MAX_TEXT_LENGTH chars can never exceed MAX_TEXT_LENGTH * 4 characters.
        private const val MAX_ENCODED_TEXT_LENGTH = MAX_TEXT_LENGTH * 4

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
            val store = ClipboardHistoryStore(file, initiallyHydrated = false)
            executor.execute {
                val loadedRecent = ArrayList<ClipboardEntry>(MAX_ENTRIES)
                val loadedFavorites = ArrayList<ClipboardEntry>(MAX_FAVORITES)
                var migratedFromLegacy = false
                if (file.isFile) {
                    try {
                        migratedFromLegacy = readInto(file, loadedRecent, loadedFavorites)
                    } catch (_: IOException) {
                        loadedRecent.clear()
                        loadedFavorites.clear()
                    }
                }
                store.mergeLoaded(loadedRecent, loadedFavorites, migratedFromLegacy)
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

        /** Returns true when a legacy pre-`v2` file was parsed and should be rewritten as `v2`. */
        private fun readInto(
            file: File,
            targetRecent: MutableList<ClipboardEntry>,
            targetFavorites: MutableList<ClipboardEntry>,
        ): Boolean {
            var formatVersion = 0
            var migratedFromLegacy = false
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                var firstLine = true
                for (rawLine in lines) {
                    val line = if (firstLine) {
                        firstLine = false
                        rawLine.removePrefix("\uFEFF")
                    } else {
                        rawLine
                    }
                    if (formatVersion == 0) {
                        if (line.isBlank()) continue
                        when (line) {
                            "v$SAVE_VERSION" -> {
                                formatVersion = SAVE_VERSION
                                continue
                            }
                            "v1" -> {
                                formatVersion = 1
                                migratedFromLegacy = true
                                continue
                            }
                            else -> {
                                // Only allow headerless legacy v1 rows (<base64>\t<timestamp>\t<0|1>).
                                // Unknown or future version headers (e.g. "v3") or malformed headers
                                // must never be migrated or overwritten.
                                val headerParts = line.split('\t')
                                if (headerParts.size != 3 ||
                                    decodeText(headerParts[0]) == null ||
                                    headerParts[1].toLongOrNull() == null ||
                                    (headerParts[2] != "0" && headerParts[2] != "1")
                                ) {
                                    return false
                                }
                                formatVersion = 1
                                migratedFromLegacy = true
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
            return migratedFromLegacy
        }

        private fun decodeText(encoded: String): String? {
            if (encoded.isEmpty() || encoded.length > MAX_ENCODED_TEXT_LENGTH) return null
            val text = runCatching {
                String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)
            }.getOrNull() ?: return null
            if (text.isBlank() || text.length > MAX_TEXT_LENGTH) return null
            return text
        }
    }
}
