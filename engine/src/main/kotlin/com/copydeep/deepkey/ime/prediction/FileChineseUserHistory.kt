package com.copydeep.deepkey.ime.prediction

import com.copydeep.deepkey.ime.FileHistoryPersistence
import com.copydeep.deepkey.ime.HistoryRetention
import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.ime.saturatingAdd
import java.io.File
import java.util.concurrent.Executor

/** Read-only view of locally learned Chinese starters and association pairs. */
data class ChineseHistorySnapshot(
    val starters: List<Pair<String, Int>>,
    val bigrams: List<Triple<String, String, Int>>,
) {
    val isEmpty: Boolean get() = starters.isEmpty() && bigrams.isEmpty()

    val totalEntries: Int get() = starters.size + bigrams.size

    companion object {
        val Empty = ChineseHistorySnapshot(emptyList(), emptyList())
    }
}

/**
 * Compact on-device history store for Simplified Chinese next-word prediction.
 *
 * Mirrors [FileUserHistory]: keeps sentence starters and (previous -> next)
 * pairs in memory with frequency + last-used timestamps, writes atomically to
 * a plain TSV after a 2-second debounce, and never leaves the device.
 */
class FileChineseUserHistory private constructor(
    private val file: File,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    initiallyHydrated: Boolean = true,
) : ChineseUserHistory {

    private data class Record(
        val count: Int,
        val lastUsedSec: Long,
    )

    private data class LoadedData(
        val starters: Map<String, Record>,
        val bigrams: Map<String, Map<String, Record>>,
    )

    private data class DiskSnapshot(
        val starters: List<Pair<String, Record>>,
        val bigrams: List<PairEntry>,
    )

    private val startersMap = HashMap<String, Record>()
    private val bigramsMap = HashMap<String, MutableMap<String, Record>>()
    private val persistence = FileHistoryPersistence(
        lock = this,
        file = file,
        delaySeconds = SAVE_DELAY_SECONDS,
        initiallyHydrated = initiallyHydrated,
        clearInMemoryLocked = {
            startersMap.clear()
            bigramsMap.clear()
        },
        pruneLocked = ::prune,
        readLoadedFromDisk = {
            val loadedStarters = HashMap<String, Record>()
            val loadedBigrams = HashMap<String, MutableMap<String, Record>>()
            readInto(file, loadedStarters, loadedBigrams, fallbackTimestampSec = clockSeconds())
            if (loadedStarters.isEmpty() && loadedBigrams.isEmpty()) null else LoadedData(loadedStarters, loadedBigrams)
        },
        mergeLoadedLocked = ::mergeLoadedLocked,
        snapshotLocked = ::snapshotForDiskLocked,
        writeSnapshot = ::writeDiskSnapshot,
    )

    @Synchronized
    override fun starters(limit: Int): List<ChineseHistoryEntry> {
        if (limit <= 0 || startersMap.isEmpty()) return emptyList()
        return topKEntries(startersMap, limit)
    }

    @Synchronized
    override fun continuations(head: String, limit: Int): List<ChineseHistoryEntry> {
        if (limit <= 0 || head.isEmpty()) return emptyList()
        val nexts = bigramsMap[head] ?: return emptyList()
        return topKEntries(nexts, limit)
    }

    @Synchronized
    override fun hasContinuations(head: String): Boolean =
        head.isNotEmpty() && !bigramsMap[head].isNullOrEmpty()

    /** Selects the top-[limit] entries ranked by time-decayed effective score without sorting the full map. */
    private fun topKEntries(
        map: Map<String, Record>,
        limit: Int,
    ): List<ChineseHistoryEntry> {
        val now = clockSeconds()
        val cap = minOf(limit, map.size)
        val top = ArrayList<ScoredEntry>(cap)
        for ((text, rec) in map) {
            val score = HistoryRetention.decayedScore(rec.count, rec.lastUsedSec, now, HALF_LIFE_SECONDS)
            top.insertTopK(cap, ScoredEntry(text, rec, score), ::isBetterEntry)
        }
        return ArrayList<ChineseHistoryEntry>(top.size).apply {
            for (i in 0 until top.size) {
                val e = top[i]
                add(ChineseHistoryEntry(e.text, e.record.count))
            }
        }
    }

    @Synchronized
    override fun recordStarter(word: String) {
        if (persistence.isClosed) return
        if (!isLearnableWord(word)) return
        val now = clockSeconds()
        val prev = startersMap[word]
        startersMap[word] = Record(saturatingAdd(prev?.count ?: 0, 1), now)
        persistence.markDirtyLocked()
    }

    @Synchronized
    override fun recordPair(previous: String, next: String) {
        if (persistence.isClosed) return
        if (!isLearnableHead(previous) || !isLearnableWord(next)) return
        val now = clockSeconds()
        val bucket = bigramsMap.getOrPut(previous) { HashMap() }
        val prev = bucket[next]
        bucket[next] = Record(saturatingAdd(prev?.count ?: 0, 1), now)
        persistence.markDirtyLocked()
    }

    fun clearAndConfirm(): Boolean = persistence.clearAndConfirm()

    @Synchronized
    fun snapshot(): ChineseHistorySnapshot = snapshotOf(startersMap, bigramsMap)

    /** Cancels any pending debounce timer and flushes once if dirty. */
    fun close(async: Boolean = false) = persistence.close(async = async)

    private fun snapshotForDiskLocked(): DiskSnapshot {
        prune()
        if (startersMap.isEmpty() && bigramsMap.isEmpty()) {
            return DiskSnapshot(emptyList(), emptyList())
        }
        val starterList = ArrayList<Pair<String, Record>>(startersMap.size)
        startersMap.forEach { (word, rec) ->
            if (rec.count > 0) starterList += word to rec
        }
        val bigramList = ArrayList<PairEntry>()
        bigramsMap.forEach { (previous, nexts) ->
            nexts.forEach { (next, rec) ->
                if (rec.count > 0) bigramList += PairEntry(previous, next, rec)
            }
        }
        return DiskSnapshot(starterList, bigramList)
    }

    private fun writeDiskSnapshot(snapshot: DiskSnapshot): Boolean {
        if (snapshot.starters.isEmpty() && snapshot.bigrams.isEmpty()) {
            return StoragePaths.deleteFileAndTemp(file)
        }
        return StoragePaths.writeAtomically(file) { writer ->
            writer.appendLine("v$SAVE_VERSION")
            for ((word, rec) in snapshot.starters) {
                writer.appendLine("S\t$word\t${rec.count}\t${rec.lastUsedSec}")
            }
            for (entry in snapshot.bigrams) {
                writer.appendLine(
                    "B\t${entry.previous}\t${entry.next}\t${entry.record.count}\t${entry.record.lastUsedSec}",
                )
            }
        }
    }

    private fun prune() {
        val now = clockSeconds()
        if (startersMap.size > MAX_STARTERS) {
            val scored = startersMap.entries.map { (text, rec) ->
                ScoredEntry(
                    text = text,
                    record = rec,
                    score = HistoryRetention.decayedScore(rec.count, rec.lastUsedSec, now, HALF_LIFE_SECONDS),
                )
            }
            val kept = HistoryRetention.selectRetained(
                items = scored,
                maxEntries = MAX_STARTERS,
                now = now,
                graceWindow = GRACE_WINDOW_SECONDS,
                lastUsedOf = { it.record.lastUsedSec },
                scoreComparator = SCORED_ENTRY_COMPARATOR,
                recencyComparator = RECENT_ENTRY_COMPARATOR,
            )
            startersMap.clear()
            for (item in kept) {
                startersMap[item.text] = item.record
            }
        }
        val pairCount = bigramsMap.values.sumOf { it.size }
        if (pairCount > MAX_BIGRAMS) {
            val scored = ArrayList<ScoredPair>(pairCount)
            bigramsMap.forEach { (previous, nexts) ->
                nexts.forEach { (next, rec) ->
                    scored += ScoredPair(
                        previous = previous,
                        next = next,
                        record = rec,
                        score = HistoryRetention.decayedScore(rec.count, rec.lastUsedSec, now, HALF_LIFE_SECONDS),
                    )
                }
            }
            val kept = HistoryRetention.selectRetained(
                items = scored,
                maxEntries = MAX_BIGRAMS,
                now = now,
                graceWindow = GRACE_WINDOW_SECONDS,
                lastUsedOf = { it.record.lastUsedSec },
                scoreComparator = SCORED_PAIR_COMPARATOR,
                recencyComparator = RECENT_PAIR_COMPARATOR,
            )
            bigramsMap.clear()
            for (item in kept) {
                bigramsMap.getOrPut(item.previous) { HashMap() }[item.next] = item.record
            }
        }
    }

    private fun mergeLoadedLocked(loaded: LoadedData) {
        for ((word, rec) in loaded.starters) {
            if (rec.count <= 0) continue
            val existing = startersMap[word]
            startersMap[word] = mergeRecord(existing, rec)
        }
        for ((previous, nexts) in loaded.bigrams) {
            val target = bigramsMap.getOrPut(previous) { HashMap() }
            for ((next, rec) in nexts) {
                if (rec.count <= 0) continue
                target[next] = mergeRecord(target[next], rec)
            }
        }
    }

    private data class PairEntry(
        val previous: String,
        val next: String,
        val record: Record,
    )

    private data class ScoredEntry(
        val text: String,
        val record: Record,
        val score: Double,
    )

    private data class ScoredPair(
        val previous: String,
        val next: String,
        val record: Record,
        val score: Double,
    )

    companion object {
        private const val MAX_STARTERS = 500
        private const val MAX_BIGRAMS = 2000
        private const val MAX_HEAD_LEN = 3
        private const val MAX_WORD_LEN = 4
        private const val SAVE_DELAY_SECONDS = 2L
        private const val SAVE_VERSION = 1
        private const val HALF_LIFE_SECONDS = HistoryRetention.DEFAULT_HALF_LIFE_SECONDS
        private const val GRACE_WINDOW_SECONDS = HistoryRetention.DEFAULT_GRACE_WINDOW_SECONDS

        private val ENTRY_COMPARATOR = compareByDescending<Map.Entry<String, Record>> { it.value.count }
            .thenByDescending { it.value.lastUsedSec }
            .thenBy { it.key }

        private val PAIR_COMPARATOR = compareByDescending<PairEntry> { it.record.count }
            .thenByDescending { it.record.lastUsedSec }
            .thenBy { it.previous }
            .thenBy { it.next }

        private val SCORED_ENTRY_COMPARATOR = compareByDescending<ScoredEntry> { it.score }
            .thenByDescending { it.record.lastUsedSec }
            .thenBy { it.text }

        private val RECENT_ENTRY_COMPARATOR = compareByDescending<ScoredEntry> { it.record.lastUsedSec }
            .thenByDescending { it.score }
            .thenBy { it.text }

        private val SCORED_PAIR_COMPARATOR = compareByDescending<ScoredPair> { it.score }
            .thenByDescending { it.record.lastUsedSec }
            .thenBy { it.previous }
            .thenBy { it.next }

        private val RECENT_PAIR_COMPARATOR = compareByDescending<ScoredPair> { it.record.lastUsedSec }
            .thenByDescending { it.score }
            .thenBy { it.previous }
            .thenBy { it.next }

        private fun isBetterEntry(a: ScoredEntry, b: ScoredEntry): Boolean {
            if (a.score != b.score) return a.score > b.score
            if (a.record.lastUsedSec != b.record.lastUsedSec) {
                return a.record.lastUsedSec > b.record.lastUsedSec
            }
            return a.text < b.text
        }

        internal fun isLearnableWord(text: String): Boolean =
            text.isNotEmpty() &&
                text.codePointCount(0, text.length) in 1..MAX_WORD_LEN &&
                ChinesePredictor.isPureCjk(text)

        internal fun isLearnableHead(text: String): Boolean =
            text.isNotEmpty() &&
                text.codePointCount(0, text.length) in 1..MAX_HEAD_LEN &&
                ChinesePredictor.isPureCjk(text)

        fun load(
            file: File,
            clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
        ): FileChineseUserHistory {
            val history = FileChineseUserHistory(file, clockSeconds)
            history.persistence.readSync()
            return history
        }

        fun loadAsync(
            file: File,
            executor: Executor,
            onLoaded: () -> Unit = {},
            clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
        ): FileChineseUserHistory {
            val history = FileChineseUserHistory(file, clockSeconds, initiallyHydrated = false)
            history.persistence.hydrateAsync(executor, onLoaded)
            return history
        }

        /** Reads a point-in-time snapshot directly from disk for Settings inspection. */
        fun readSnapshot(file: File): ChineseHistorySnapshot {
            if (!file.isFile) return ChineseHistorySnapshot.Empty
            val starters = HashMap<String, Record>()
            val bigrams = HashMap<String, MutableMap<String, Record>>()
            return try {
                readInto(file, starters, bigrams, fallbackTimestampSec = 0L)
                snapshotOf(starters, bigrams)
            } catch (_: Throwable) {
                ChineseHistorySnapshot.Empty
            }
        }

        private fun mergeRecord(existing: Record?, incoming: Record): Record =
            if (existing == null) {
                incoming
            } else {
                Record(
                    count = saturatingAdd(existing.count, incoming.count),
                    lastUsedSec = maxOf(existing.lastUsedSec, incoming.lastUsedSec),
                )
            }

        private fun readInto(
            file: File,
            starters: MutableMap<String, Record>,
            bigrams: MutableMap<String, MutableMap<String, Record>>,
            fallbackTimestampSec: Long = 0L,
        ) {
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                var firstLine = true
                reader.forEachLine { rawLine ->
                    val line = if (firstLine) {
                        firstLine = false
                        rawLine.removePrefix("\uFEFF")
                    } else {
                        rawLine
                    }
                    val parts = line.split('\t')
                    when (parts.firstOrNull()) {
                        "S" -> if (parts.size >= 3) {
                            val word = parts[1]
                            val count = parts[2].toIntOrNull() ?: return@forEachLine
                            val ts = parts.getOrNull(3)?.toLongOrNull()?.takeIf { it > 0L }
                                ?: fallbackTimestampSec
                            if (count > 0 && isLearnableWord(word)) {
                                starters[word] = mergeRecord(starters[word], Record(count, ts))
                            }
                        }
                        "B" -> if (parts.size >= 4) {
                            val previous = parts[1]
                            val next = parts[2]
                            val count = parts[3].toIntOrNull() ?: return@forEachLine
                            val ts = parts.getOrNull(4)?.toLongOrNull()?.takeIf { it > 0L }
                                ?: fallbackTimestampSec
                            if (count > 0 && isLearnableHead(previous) && isLearnableWord(next)) {
                                val bucket = bigrams.getOrPut(previous) { HashMap() }
                                bucket[next] = mergeRecord(bucket[next], Record(count, ts))
                            }
                        }
                    }
                }
            }
        }

        private fun snapshotOf(
            starters: Map<String, Record>,
            bigrams: Map<String, Map<String, Record>>,
        ): ChineseHistorySnapshot {
            val sortedStarters = starters.entries
                .filter { it.value.count > 0 }
                .sortedWith(ENTRY_COMPARATOR)
                .map { it.key to it.value.count }
            val sortedBigrams = bigrams.entries
                .flatMap { (previous, nexts) ->
                    nexts.entries
                        .filter { it.value.count > 0 }
                        .map { PairEntry(previous, it.key, it.value) }
                }
                .sortedWith(PAIR_COMPARATOR)
                .map { Triple(it.previous, it.next, it.record.count) }
            return ChineseHistorySnapshot(sortedStarters, sortedBigrams)
        }
    }
}
