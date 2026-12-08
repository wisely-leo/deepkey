package com.copydeep.deepkey.ime.prediction

import com.copydeep.deepkey.ime.HistorySaveScheduler
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File
import java.io.IOException
import java.util.concurrent.ScheduledFuture

/** Read-only view of locally learned English words and word pairs. */
data class EnglishHistorySnapshot(
    val words: List<Pair<String, Int>>,
    val bigrams: List<Triple<String, String, Int>>,
) {
    val isEmpty: Boolean get() = words.isEmpty() && bigrams.isEmpty()

    companion object {
        val Empty = EnglishHistorySnapshot(emptyList(), emptyList())
    }
}

/**
 * Very small on-device history store. Words and word pairs are kept in memory
 * and written to a plain TSV after a short debounce; nothing leaves the phone.
 */
class FileUserHistory private constructor(
    private val file: File,
) : UserHistory {

    private val words = HashMap<String, Int>()
    private val bigrams = HashMap<String, MutableMap<String, Int>>()
    private var pendingSave: ScheduledFuture<*>? = null
    private var dirty = false
    private var closed = false

    @Synchronized
    override fun wordCount(word: String): Int = words[word.lowercase()] ?: 0

    @Synchronized
    override fun bigramCount(previousWord: String, word: String): Int =
        bigrams[previousWord.lowercase()]?.get(word.lowercase()) ?: 0

    @Synchronized
    override fun record(previousWord: String?, word: String) {
        if (closed) return
        val normalized = word.lowercase()
        if (normalized.isEmpty()) return
        words[normalized] = (words[normalized] ?: 0) + 1
        if (!previousWord.isNullOrEmpty()) {
            val previous = previousWord.lowercase()
            val next = bigrams.getOrPut(previous) { HashMap() }
            next[normalized] = (next[normalized] ?: 0) + 1
        }
        scheduleSaveLocked()
    }

    @Synchronized
    override fun clear() {
        words.clear()
        bigrams.clear()
        cancelPendingSaveLocked()
        dirty = false
        saveLocked()
    }

    @Synchronized
    fun clearAndConfirm(): Boolean {
        words.clear()
        bigrams.clear()
        cancelPendingSaveLocked()
        dirty = false
        return saveLocked()
    }

    @Synchronized
    fun snapshot(): EnglishHistorySnapshot = snapshotOf(words, bigrams)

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
        if (words.isEmpty() && bigrams.isEmpty()) {
            return StoragePaths.deleteFileAndTemp(file)
        }
        return StoragePaths.writeAtomically(file) { writer ->
            writer.appendLine("v$SAVE_VERSION")
            words.forEach { (word, count) ->
                if (count > 0) writer.appendLine("W\t$word\t$count")
            }
            bigrams.forEach { (previous, nexts) ->
                nexts.forEach { (word, count) ->
                    if (count > 0) writer.appendLine("B\t$previous\t$word\t$count")
                }
            }
        }
    }

    private fun prune() {
        if (words.size > MAX_WORDS) {
            val kept = words.entries
                .sortedByDescending { it.value }
                .take(MAX_WORDS)
                .associate { it.key to it.value }
            words.clear()
            words.putAll(kept)
        }
        val pairCount = bigrams.values.sumOf { it.size }
        if (pairCount > MAX_BIGRAMS) {
            val kept = bigrams.entries
                .flatMap { (previous, nexts) ->
                    nexts.map { (word, count) -> Triple(previous, word, count) }
                }
                .sortedByDescending { it.third }
                .take(MAX_BIGRAMS)
                .groupBy { it.first }
                .mapValues { (_, entries) ->
                    entries.associate { it.second to it.third }.toMutableMap()
                }
            bigrams.clear()
            bigrams.putAll(kept)
        }
    }

    /** Cancels any pending debounce timer and flushes once if dirty. */
    @Synchronized
    override fun close() {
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
            readInto(file, words, bigrams)
        } catch (_: IOException) {
            // A corrupt history is not worth blocking the keyboard over.
            words.clear()
            bigrams.clear()
        }
    }

    companion object {
        private const val MAX_WORDS = 2000
        private const val MAX_BIGRAMS = 2000
        private const val SAVE_DELAY_SECONDS = 2L
        private const val SAVE_VERSION = 1

        fun load(file: File): FileUserHistory {
            val history = FileUserHistory(file)
            history.read()
            return history
        }

        /** Reads a frequency-sorted snapshot without starting a writer thread. */
        fun readSnapshot(file: File): EnglishHistorySnapshot {
            if (!file.isFile) return EnglishHistorySnapshot.Empty
            val words = HashMap<String, Int>()
            val bigrams = HashMap<String, MutableMap<String, Int>>()
            try {
                readInto(file, words, bigrams)
            } catch (_: IOException) {
                return EnglishHistorySnapshot.Empty
            }
            return snapshotOf(words, bigrams)
        }

        private fun readInto(
            file: File,
            words: MutableMap<String, Int>,
            bigrams: MutableMap<String, MutableMap<String, Int>>,
        ) {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    val parts = line.split('\t')
                    when {
                        parts.size == 3 && parts[0] == "W" -> {
                            val count = parts[2].toIntOrNull() ?: return@forEach
                            if (count > 0) words[parts[1]] = count
                        }
                        parts.size == 4 && parts[0] == "B" -> {
                            val count = parts[3].toIntOrNull() ?: return@forEach
                            if (count <= 0) return@forEach
                            val next = bigrams.getOrPut(parts[1]) { HashMap() }
                            next[parts[2]] = count
                        }
                    }
                }
            }
        }

        private fun snapshotOf(
            words: Map<String, Int>,
            bigrams: Map<String, Map<String, Int>>,
        ): EnglishHistorySnapshot {
            val sortedWords = words.entries
                .asSequence()
                .filter { it.value > 0 }
                .sortedWith(
                    compareByDescending<Map.Entry<String, Int>> { it.value }
                        .thenBy { it.key },
                )
                .map { it.key to it.value }
                .toList()
            val sortedBigrams = bigrams.entries
                .asSequence()
                .flatMap { (prev, nexts) ->
                    nexts.entries.asSequence()
                        .filter { it.value > 0 }
                        .map { Triple(prev, it.key, it.value) }
                }
                .sortedWith(
                    compareByDescending<Triple<String, String, Int>> { it.third }
                        .thenBy { it.first }
                        .thenBy { it.second },
                )
                .toList()
            return EnglishHistorySnapshot(sortedWords, sortedBigrams)
        }
    }
}
