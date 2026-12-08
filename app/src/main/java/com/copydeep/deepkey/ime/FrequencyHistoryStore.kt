package com.copydeep.deepkey.ime

import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledFuture

/**
 * On-device frequency + recency store shared by emoji and kaomoji history.
 *
 * Entries are ordered by use count descending and then by last-used timestamp
 * descending, capped at [maxEntries], debounced on disk, and stored atomically
 * as UTF-8 TSV (`v1` header + `<key>\t<count>\t<lastUsed>`). Nothing leaves
 * the device.
 */
class FrequencyHistoryStore private constructor(
    private val file: File,
    private val maxEntries: Int,
) {

    private data class Entry(var count: Int, var lastUsed: Long)

    private val entries = HashMap<String, Entry>()
    private var pendingSave: ScheduledFuture<*>? = null
    private var dirty = false
    private var clearedBeforeHydrate = false
    private var closed = false

    @Synchronized
    fun record(key: String, now: Long = System.currentTimeMillis()) {
        if (closed || key.isEmpty()) return
        val entry = entries.getOrPut(key) { Entry(0, 0L) }
        entry.count += 1
        entry.lastUsed = now
        prune(protectedKey = key)
        scheduleSaveLocked()
    }

    /** Frequency first, most recently used first when counts tie. */
    @Synchronized
    fun sorted(): List<String> = snapshot().map { it.first }

    /**
     * Places recorded items that exist in [catalog] ahead of the rest in
     * frequency-then-recency order, preserving [catalog]'s curated order for
     * every unused item.
     */
    fun orderCatalog(catalog: List<String>): List<String> {
        val used = sorted()
        if (used.isEmpty() || catalog.isEmpty()) return catalog
        val catalogSet = catalog.toHashSet()
        val ordered = ArrayList<String>(catalog.size)
        val placed = HashSet<String>(used.size)
        for (item in used) {
            if (item in catalogSet && placed.add(item)) ordered += item
        }
        if (placed.isEmpty()) return catalog
        for (item in catalog) {
            if (item !in placed) ordered += item
        }
        return ordered
    }

    /** Frequency-ordered keys with their local use counts. */
    @Synchronized
    fun snapshot(): List<Pair<String, Int>> = snapshotOf(entries, maxEntries)

    @Synchronized
    fun clear(): Boolean {
        entries.clear()
        clearedBeforeHydrate = true
        cancelPendingSaveLocked()
        dirty = false
        return saveLocked()
    }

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
        prune()
        if (entries.isEmpty()) {
            return StoragePaths.deleteFileAndTemp(file)
        }
        return StoragePaths.writeAtomically(file) { writer ->
            writer.appendLine("v$SAVE_VERSION")
            entries.forEach { (key, entry) ->
                writer.appendLine("$key\t${entry.count}\t${entry.lastUsed}")
            }
        }
    }

    private fun prune(protectedKey: String? = null) {
        if (entries.size <= maxEntries) return
        val kept = ArrayList<Map.Entry<String, Entry>>(maxEntries)
        if (protectedKey != null) {
            entries.entries.firstOrNull { it.key == protectedKey }?.let { kept += it }
        }
        val remainingLimit = (maxEntries - kept.size).coerceAtLeast(0)
        entries.entries
            .asSequence()
            .filter { it.key != protectedKey }
            .sortedWith(
                compareByDescending<Map.Entry<String, Entry>> { it.value.count }
                    .thenByDescending { it.value.lastUsed },
            )
            .take(remainingLimit)
            .forEach { kept += it }
        val retained = kept.associate { it.key to it.value }
        entries.clear()
        entries.putAll(retained)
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
            readInto(file, entries)
            prune()
        } catch (_: IOException) {
            entries.clear()
        }
    }

    @Synchronized
    private fun mergeLoaded(loaded: Map<String, Entry>) {
        if (closed || clearedBeforeHydrate || loaded.isEmpty()) return
        for ((key, disk) in loaded) {
            val existing = entries[key]
            if (existing == null) {
                entries[key] = Entry(disk.count, disk.lastUsed)
            } else {
                existing.count += disk.count
                existing.lastUsed = maxOf(existing.lastUsed, disk.lastUsed)
            }
        }
        prune()
    }

    companion object {
        private const val SAVE_DELAY_SECONDS = 1L
        private const val SAVE_VERSION = 1

        fun load(file: File, maxEntries: Int): FrequencyHistoryStore {
            val store = FrequencyHistoryStore(file, maxEntries)
            store.read()
            return store
        }

        /**
         * Creates a live store immediately without blocking the caller thread
         * and merges any on-disk entries on [executor].
         */
        fun loadAsync(
            file: File,
            maxEntries: Int,
            executor: Executor,
            onLoaded: () -> Unit = {},
        ): FrequencyHistoryStore {
            val store = FrequencyHistoryStore(file, maxEntries)
            executor.execute {
                val loaded = HashMap<String, Entry>()
                if (file.isFile) {
                    try {
                        readInto(file, loaded)
                    } catch (_: IOException) {
                        loaded.clear()
                    }
                }
                store.mergeLoaded(loaded)
                onLoaded()
            }
            return store
        }

        /** Reads a frequency-ordered snapshot without starting a writer thread. */
        fun readSnapshot(file: File, maxEntries: Int): List<Pair<String, Int>> {
            if (!file.isFile) return emptyList()
            val loaded = HashMap<String, Entry>()
            try {
                readInto(file, loaded)
            } catch (_: IOException) {
                return emptyList()
            }
            return snapshotOf(loaded, maxEntries)
        }

        private fun readInto(file: File, target: MutableMap<String, Entry>) {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    if (line == "v$SAVE_VERSION") return@forEach
                    val parts = line.split('\t')
                    if (parts.size != 3) return@forEach
                    val count = parts[1].toIntOrNull() ?: return@forEach
                    val lastUsed = parts[2].toLongOrNull() ?: return@forEach
                    if (count <= 0 || parts[0].isEmpty()) return@forEach
                    target[parts[0]] = Entry(count, lastUsed)
                }
            }
        }

        private fun snapshotOf(
            map: Map<String, Entry>,
            maxEntries: Int,
        ): List<Pair<String, Int>> =
            map.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Entry>> { it.value.count }
                        .thenByDescending { it.value.lastUsed },
                )
                .take(maxEntries)
                .map { it.key to it.value.count }
    }
}
