package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.core.model.ClipboardEntry
import com.copydeep.deepkey.core.model.FavoriteAddResult
import com.copydeep.deepkey.ime.FileHistoryPersistence
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharsetEncoder
import java.nio.charset.CodingErrorAction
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

    private data class LoadedData(
        val recent: List<ClipboardEntry>,
        val favorites: List<ClipboardEntry>,
        val migratedFromLegacy: Boolean,
    )

    private data class DiskSnapshot(
        val favorites: List<ClipboardEntry>,
        val recent: List<ClipboardEntry>,
    )

    private val recent = ArrayList<ClipboardEntry>()
    private val favorites = ArrayList<ClipboardEntry>()
    private var clearedRecentBeforeHydrate = false
    private var clearedFavoritesBeforeHydrate = false
    private val deletedRecentBeforeHydrate = HashSet<String>()
    private val deletedFavoritesBeforeHydrate = HashSet<String>()
    private val persistence = FileHistoryPersistence<LoadedData, DiskSnapshot>(
        lock = this,
        file = file,
        delaySeconds = SAVE_DELAY_SECONDS,
        initiallyHydrated = initiallyHydrated,
        logTag = TAG,
        clearInMemoryLocked = {
            recent.clear()
            favorites.clear()
        },
        readLoadedFromDisk = {
            val loadedRecent = ArrayList<ClipboardEntry>(MAX_ENTRIES)
            val loadedFavorites = ArrayList<ClipboardEntry>(MAX_FAVORITES)
            val migrated = readInto(file, loadedRecent, loadedFavorites)
            if (loadedRecent.isEmpty() && loadedFavorites.isEmpty() && !migrated) {
                null
            } else {
                LoadedData(loadedRecent, loadedFavorites, migrated)
            }
        },
        mergeLoadedLocked = ::mergeLoadedLocked,
        onHydrationCompleteLocked = {
            trimToCharBudgetLocked()
            clearedRecentBeforeHydrate = false
            clearedFavoritesBeforeHydrate = false
            deletedRecentBeforeHydrate.clear()
            deletedFavoritesBeforeHydrate.clear()
        },
        snapshotLocked = ::snapshotForDiskLocked,
        writeSnapshot = ::writeDiskSnapshot,
    )

    @Synchronized
    fun record(text: String, now: Long = System.currentTimeMillis()) {
        if (persistence.isClosed || text.isBlank() || text.length > MAX_TEXT_LENGTH) return
        if (!persistence.isHydrated) deletedRecentBeforeHydrate.remove(text)
        recent.removeAll { it.text == text }
        recent.add(0, ClipboardEntry(text, now, favorite = false))
        while (recent.size > MAX_ENTRIES) {
            recent.removeAt(recent.size - 1)
        }
        trimToCharBudgetLocked()
        persistence.markDirtyLocked()
    }

    @Synchronized
    fun deleteRecent(text: String): Boolean {
        if (persistence.isClosed) return false
        val removed = recent.removeAll { it.text == text }
        if (!persistence.isHydrated) {
            deletedRecentBeforeHydrate.add(text)
            persistence.markDirtyLocked()
        } else if (removed) {
            persistence.markDirtyLocked()
        }
        return removed
    }

    @Synchronized
    fun clearRecent(): Int {
        if (persistence.isClosed) return 0
        val removed = recent.size
        if (!persistence.isHydrated) {
            clearedRecentBeforeHydrate = true
            deletedRecentBeforeHydrate.clear()
            recent.clear()
            persistence.markDirtyLocked()
            return removed
        }
        if (removed == 0) return 0
        recent.clear()
        persistence.markDirtyLocked()
        return removed
    }

    @Synchronized
    fun addFavorite(text: String, now: Long = System.currentTimeMillis()): FavoriteAddResult {
        if (persistence.isClosed || text.isBlank() || text.length > MAX_TEXT_LENGTH) {
            return FavoriteAddResult.IGNORED
        }
        if (favorites.any { it.text == text }) return FavoriteAddResult.ALREADY_EXISTS
        if (favorites.size >= MAX_FAVORITES) return FavoriteAddResult.LIMIT_REACHED
        if (!persistence.isHydrated) deletedFavoritesBeforeHydrate.remove(text)
        favorites.add(ClipboardEntry(text, now, favorite = true))
        persistence.markDirtyLocked()
        return FavoriteAddResult.ADDED
    }

    @Synchronized
    fun deleteFavorite(text: String): Boolean {
        if (persistence.isClosed) return false
        val removed = favorites.removeAll { it.text == text }
        if (!persistence.isHydrated) {
            deletedFavoritesBeforeHydrate.add(text)
            persistence.markDirtyLocked()
        } else if (removed) {
            persistence.markDirtyLocked()
        }
        return removed
    }

    /** Moves one favorite earlier (`delta < 0`) or later (`delta > 0`) by one slot. */
    @Synchronized
    fun moveFavorite(text: String, delta: Int): Boolean {
        if (persistence.isClosed || delta == 0) return false
        val index = favorites.indexOfFirst { it.text == text }
        if (index < 0) return false
        val target = index + if (delta < 0) -1 else 1
        if (target !in favorites.indices) return false
        val item = favorites[index]
        favorites[index] = favorites[target]
        favorites[target] = item
        persistence.markDirtyLocked()
        return true
    }

    @Synchronized
    fun clearFavorites(): Int {
        if (persistence.isClosed) return 0
        val removed = favorites.size
        if (!persistence.isHydrated) {
            clearedFavoritesBeforeHydrate = true
            deletedFavoritesBeforeHydrate.clear()
            favorites.clear()
            persistence.markDirtyLocked()
            return removed
        }
        if (removed == 0) return 0
        favorites.clear()
        persistence.markDirtyLocked()
        return removed
    }

    /** Removes every recent and favorite record, deletes the disk file, and returns whether cleanup succeeded. */
    fun clearAll(): Boolean = persistence.clearAndConfirm()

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
        return StoragePaths.writeAtomicallyStream(file) { out ->
            out.write(VERSION_HEADER_BYTES)
            val encoder = Base64.getEncoder()
            val utf8Encoder = Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
            val chunk = ByteBuffer.allocate(STREAM_ENCODE_BUFFER_BYTES)
            val nonClosing = NonClosingOutputStream(out)
            for (entry in snapshot.favorites) {
                writeStreamingEntry(out, nonClosing, encoder, utf8Encoder, chunk, 'F'.code, entry)
            }
            for (entry in snapshot.recent) {
                writeStreamingEntry(out, nonClosing, encoder, utf8Encoder, chunk, 'R'.code, entry)
            }
        }
    }

    private fun writeStreamingEntry(
        out: OutputStream,
        nonClosing: OutputStream,
        base64: Base64.Encoder,
        utf8Encoder: CharsetEncoder,
        chunk: ByteBuffer,
        kindByte: Int,
        entry: ClipboardEntry,
    ) {
        out.write(kindByte)
        out.write('\t'.code)
        utf8Encoder.reset()
        val chars = CharBuffer.wrap(entry.text)
        base64.wrap(nonClosing).use { b64Out ->
            while (true) {
                chunk.clear()
                val result = utf8Encoder.encode(chars, chunk, true)
                val produced = chunk.position()
                if (produced > 0) {
                    b64Out.write(chunk.array(), 0, produced)
                }
                if (!result.isOverflow) break
            }
            while (true) {
                chunk.clear()
                val result = utf8Encoder.flush(chunk)
                val produced = chunk.position()
                if (produced > 0) {
                    b64Out.write(chunk.array(), 0, produced)
                }
                if (!result.isOverflow) break
            }
        }
        out.write('\t'.code)
        writeAsciiLong(out, entry.timestamp)
        out.write('\n'.code)
    }

    private fun writeAsciiLong(out: OutputStream, value: Long) {
        val text = value.toString()
        for (i in 0 until text.length) {
            out.write(text[i].code)
        }
    }

    private class NonClosingOutputStream(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = out.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun flush() = out.flush()
        override fun close() = out.flush()
    }

    /** Cancels any pending debounce timer and flushes once if dirty. */
    fun close(async: Boolean = false) = persistence.close(async = async)

    private fun mergeLoadedLocked(loaded: LoadedData) {
        if (!clearedRecentBeforeHydrate) {
            for (disk in loaded.recent) {
                if (recent.size >= MAX_ENTRIES) break
                if (disk.text in deletedRecentBeforeHydrate) continue
                if (recent.any { it.text == disk.text }) continue
                recent += disk.copy(favorite = false)
            }
        }
        if (!clearedFavoritesBeforeHydrate) {
            val preHydrationFavorites = favorites.toList()
            favorites.clear()
            for (disk in loaded.favorites) {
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
        if (loaded.migratedFromLegacy) {
            persistence.markDirtyLocked()
        }
    }

    companion object {
        private const val TAG = "ClipboardHistoryStore"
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
        private const val STREAM_ENCODE_BUFFER_BYTES = 12 * 1024
        private val VERSION_HEADER_BYTES = "v$SAVE_VERSION\n".toByteArray(Charsets.US_ASCII)
        // Each UTF-16 code unit encodes to at most 3 UTF-8 bytes (4-byte UTF-8 takes 2 UTF-16 units),
        // so Base64 of MAX_TEXT_LENGTH chars can never exceed MAX_TEXT_LENGTH * 4 characters.
        private const val MAX_ENCODED_TEXT_LENGTH = MAX_TEXT_LENGTH * 4

        fun load(file: File): ClipboardHistoryStore {
            val store = ClipboardHistoryStore(file)
            store.persistence.readSync()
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
            store.persistence.hydrateAsync(executor, onLoaded)
            return store
        }

        /** Reads stored entries (favorites + recent) directly without starting a writer thread. */
        fun readEntries(file: File): List<ClipboardEntry> {
            if (!file.isFile) return emptyList()
            val loadedRecent = ArrayList<ClipboardEntry>(MAX_ENTRIES)
            val loadedFavorites = ArrayList<ClipboardEntry>(MAX_FAVORITES)
            try {
                readInto(file, loadedRecent, loadedFavorites)
            } catch (error: Throwable) {
                runCatching { android.util.Log.w(TAG, "failed reading entries ${file.name}", error) }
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
