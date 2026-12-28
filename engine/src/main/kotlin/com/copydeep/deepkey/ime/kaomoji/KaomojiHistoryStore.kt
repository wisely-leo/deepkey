package com.copydeep.deepkey.ime.kaomoji

import com.copydeep.deepkey.ime.FrequencyHistoryStore
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File
import java.util.concurrent.Executor

/**
 * On-device kaomoji frequency store. Used kaomoji bubble ahead of unused ones
 * by use count then recency; unused entries keep their curated order.
 */
class KaomojiHistoryStore private constructor(
    private val delegate: FrequencyHistoryStore,
) {
    fun record(kaomoji: String) = delegate.record(kaomoji)
    fun record(kaomoji: String, now: Long) = delegate.record(kaomoji, now)
    fun sorted(): List<String> = delegate.sorted()
    fun orderCatalog(catalog: List<String>): List<String> = delegate.orderCatalog(catalog)
    fun snapshot(): List<Pair<String, Int>> = delegate.snapshot()
    fun clear(): Boolean = delegate.clear()
    fun close(async: Boolean = false) = delegate.close(async = async)

    companion object {
        const val MAX_ENTRIES = StoragePaths.KAOMOJI_HISTORY_MAX_ENTRIES

        fun load(file: File): KaomojiHistoryStore =
            KaomojiHistoryStore(FrequencyHistoryStore.load(file, MAX_ENTRIES))

        fun load(file: File, clockMillis: () -> Long): KaomojiHistoryStore =
            KaomojiHistoryStore(FrequencyHistoryStore.load(file, MAX_ENTRIES, clockMillis))

        fun loadAsync(
            file: File,
            executor: Executor,
            onLoaded: () -> Unit = {},
        ): KaomojiHistoryStore =
            KaomojiHistoryStore(FrequencyHistoryStore.loadAsync(file, MAX_ENTRIES, executor, onLoaded))

        fun readSnapshot(file: File): List<Pair<String, Int>> =
            FrequencyHistoryStore.readSnapshot(file, MAX_ENTRIES)
    }
}
