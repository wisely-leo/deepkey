package com.copydeep.deepkey.ime

import java.io.File
import java.util.concurrent.Executor

/**
 * On-device frequency + recency store shared by emoji and kaomoji history.
 *
 * Entries are ranked and evicted using [HistoryRetention] (exponential time
 * decay + quota-bounded new-entry probation window), capped at [maxEntries],
 * debounced on disk, and stored atomically as UTF-8 TSV (`v1` header +
 * `<key>\t<count>\t<lastUsed>`). Nothing leaves the device.
 */
class FrequencyHistoryStore private constructor(
    private val file: File,
    private val maxEntries: Int,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val hasCustomClock: Boolean = false,
    initiallyHydrated: Boolean = true,
) {

    private data class Entry(var count: Int, var lastUsed: Long)

    private data class DiskEntry(val key: String, val count: Int, val lastUsed: Long)

    private data class ScoredEntry(val key: String, val entry: Entry, val score: Double)

    private val entries = HashMap<String, Entry>()
    private var lastRecordedAtMs = 0L
    private val persistence = FileHistoryPersistence<Map<String, Entry>, List<DiskEntry>>(
        lock = this,
        file = file,
        delaySeconds = SAVE_DELAY_SECONDS,
        initiallyHydrated = initiallyHydrated,
        logTag = TAG,
        clearInMemoryLocked = {
            entries.clear()
            lastRecordedAtMs = 0L
        },
        pruneLocked = { prune(nowMs = effectiveNowMs()) },
        readLoadedFromDisk = {
            val loaded = HashMap<String, Entry>()
            readInto(file, loaded)
            loaded.ifEmpty { null }
        },
        mergeLoadedLocked = ::mergeLoadedLocked,
        snapshotLocked = ::snapshotForDiskLocked,
        writeSnapshot = ::writeDiskSnapshot,
    )

    @Synchronized
    fun record(key: String, now: Long = clockMillis()) {
        if (persistence.isClosed || key.isEmpty() || !isSafeTsvKey(key)) return
        val entry = entries.getOrPut(key) { Entry(0, 0L) }
        entry.count = saturatingAdd(entry.count, 1)
        entry.lastUsed = maxOf(entry.lastUsed, now)
        if (now > lastRecordedAtMs) lastRecordedAtMs = now
        prune(nowMs = now)
        persistence.markDirtyLocked()
    }

    private fun isSafeTsvKey(key: String): Boolean {
        for (i in 0 until key.length) {
            val ch = key[i]
            if (ch == '\t' || ch == '\n' || ch == '\r') return false
        }
        return true
    }

    /** Time-decayed frequency first, most recently used first when scores tie. */
    @Synchronized
    fun sorted(): List<String> = snapshot().map { it.first }

    /**
     * Places recorded items that exist in [catalog] ahead of the rest in
     * decayed-frequency-then-recency order, preserving [catalog]'s curated order
     * for every unused item.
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

    /** Decayed-score-ordered keys paired with their raw local integer use counts. */
    @Synchronized
    fun snapshot(): List<Pair<String, Int>> = snapshotOf(entries, maxEntries, effectiveNowMs())

    fun clear(): Boolean = persistence.clearAndConfirm()

    private fun snapshotForDiskLocked(): List<DiskEntry> {
        prune(nowMs = effectiveNowMs())
        if (entries.isEmpty()) return emptyList()
        val list = ArrayList<DiskEntry>(entries.size)
        entries.forEach { (key, entry) ->
            list += DiskEntry(key, entry.count, entry.lastUsed)
        }
        return list
    }

    private fun writeDiskSnapshot(snapshot: List<DiskEntry>): Boolean {
        if (snapshot.isEmpty()) {
            return StoragePaths.deleteFileAndTemp(file)
        }
        return StoragePaths.writeAtomically(file) { writer ->
            writer.appendLine("v$SAVE_VERSION")
            for (entry in snapshot) {
                writer.appendLine("${entry.key}\t${entry.count}\t${entry.lastUsed}")
            }
        }
    }

    private fun effectiveNowMs(): Long {
        val wall = clockMillis()
        if (hasCustomClock) return wall
        val observed = lastRecordedAtMs
        // Callers passing synthetic low-epoch timestamps directly to record(key, now)
        // without injecting clockMillis keep decay/grace windows relative to that clock.
        if (observed > 0L && (wall - observed) > SYNTHETIC_CLOCK_GAP_MS) {
            return observed
        }
        return wall
    }

    private fun prune(nowMs: Long = effectiveNowMs()) {
        if (entries.size <= maxEntries) return
        val scored = entries.entries.map { (key, entry) ->
            ScoredEntry(
                key = key,
                entry = entry,
                score = HistoryRetention.decayedScore(entry.count, entry.lastUsed, nowMs, HALF_LIFE_MILLIS),
            )
        }
        val retained = HistoryRetention.selectRetained(
            items = scored,
            maxEntries = maxEntries,
            now = nowMs,
            graceWindow = GRACE_WINDOW_MILLIS,
            lastUsedOf = { it.entry.lastUsed },
            scoreComparator = SCORED_COMPARATOR,
            recencyComparator = RECENT_COMPARATOR,
        )
        entries.clear()
        for (item in retained) {
            entries[item.key] = item.entry
        }
    }

    /** Cancels any pending debounce timer and flushes once if dirty. */
    fun close(async: Boolean = false) = persistence.close(async = async)

    private fun mergeLoadedLocked(loaded: Map<String, Entry>) {
        for ((key, disk) in loaded) {
            val existing = entries[key]
            if (existing == null) {
                entries[key] = Entry(disk.count, disk.lastUsed)
            } else {
                existing.count = saturatingAdd(existing.count, disk.count)
                existing.lastUsed = maxOf(existing.lastUsed, disk.lastUsed)
            }
        }
    }

    companion object {
        private const val TAG = "FrequencyHistoryStore"
        private const val SAVE_DELAY_SECONDS = 1L
        private const val SAVE_VERSION = 1
        private const val HALF_LIFE_MILLIS = HistoryRetention.DEFAULT_HALF_LIFE_MILLIS
        private const val GRACE_WINDOW_MILLIS = HistoryRetention.DEFAULT_GRACE_WINDOW_MILLIS
        private const val SYNTHETIC_CLOCK_GAP_MS = 365L * 24L * 60L * 60L * 1000L

        private val SCORED_COMPARATOR = compareByDescending<ScoredEntry> { it.score }
            .thenByDescending { it.entry.lastUsed }
            .thenBy { it.key }

        private val RECENT_COMPARATOR = compareByDescending<ScoredEntry> { it.entry.lastUsed }
            .thenByDescending { it.score }
            .thenBy { it.key }

        fun load(file: File, maxEntries: Int): FrequencyHistoryStore {
            val store = FrequencyHistoryStore(file, maxEntries)
            store.persistence.readSync()
            return store
        }

        fun load(
            file: File,
            maxEntries: Int,
            clockMillis: () -> Long,
        ): FrequencyHistoryStore {
            val store = FrequencyHistoryStore(file, maxEntries, clockMillis, hasCustomClock = true)
            store.persistence.readSync()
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
            val store = FrequencyHistoryStore(file, maxEntries, initiallyHydrated = false)
            store.persistence.hydrateAsync(executor, onLoaded)
            return store
        }

        fun loadAsync(
            file: File,
            maxEntries: Int,
            executor: Executor,
            onLoaded: () -> Unit = {},
            clockMillis: () -> Long,
        ): FrequencyHistoryStore {
            val store = FrequencyHistoryStore(
                file = file,
                maxEntries = maxEntries,
                clockMillis = clockMillis,
                hasCustomClock = true,
                initiallyHydrated = false,
            )
            store.persistence.hydrateAsync(executor, onLoaded)
            return store
        }

        /** Reads a decayed-frequency-sorted snapshot without starting a writer thread. */
        fun readSnapshot(
            file: File,
            maxEntries: Int,
            nowMillis: Long = System.currentTimeMillis(),
        ): List<Pair<String, Int>> {
            if (!file.isFile) return emptyList()
            val loaded = HashMap<String, Entry>()
            try {
                readInto(file, loaded)
            } catch (error: Throwable) {
                runCatching { android.util.Log.w(TAG, "failed reading snapshot ${file.name}", error) }
                return emptyList()
            }
            return snapshotOf(loaded, maxEntries, nowMillis)
        }

        private fun readInto(file: File, target: MutableMap<String, Entry>) {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                var firstLine = true
                lines.forEach { rawLine ->
                    val line = if (firstLine) {
                        firstLine = false
                        rawLine.removePrefix("\uFEFF")
                    } else {
                        rawLine
                    }
                    if (line == "v$SAVE_VERSION") return@forEach
                    val parts = line.split('\t')
                    if (parts.size != 3) return@forEach
                    val key = parts[0]
                    val count = parts[1].toIntOrNull() ?: return@forEach
                    val lastUsed = parts[2].toLongOrNull() ?: return@forEach
                    if (count <= 0 || lastUsed <= 0L || key.isEmpty()) return@forEach
                    val existing = target[key]
                    if (existing == null) {
                        target[key] = Entry(count, lastUsed)
                    } else {
                        existing.count = saturatingAdd(existing.count, count)
                        existing.lastUsed = maxOf(existing.lastUsed, lastUsed)
                    }
                }
            }
        }

        private fun snapshotOf(
            map: Map<String, Entry>,
            maxEntries: Int,
            nowMs: Long,
        ): List<Pair<String, Int>> =
            map.entries
                .asSequence()
                .filter { it.value.count > 0 }
                .map { (key, entry) ->
                    ScoredEntry(
                        key = key,
                        entry = entry,
                        score = HistoryRetention.decayedScore(entry.count, entry.lastUsed, nowMs, HALF_LIFE_MILLIS),
                    )
                }
                .sortedWith(SCORED_COMPARATOR)
                .take(maxEntries)
                .map { it.key to it.entry.count }
                .toList()
    }
}
