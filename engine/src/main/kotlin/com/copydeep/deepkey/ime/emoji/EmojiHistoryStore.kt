package com.copydeep.deepkey.ime.emoji

import com.copydeep.deepkey.ime.FrequencyHistoryStore
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File
import java.util.concurrent.Executor

/**
 * Recently-used emoji, ordered by use count and then by recency. Kept capped at
 * [MAX_ENTRIES] (one full emoji page); nothing leaves the device.
 */
class EmojiHistoryStore private constructor(
    private val delegate: FrequencyHistoryStore,
) {
    fun record(emoji: String) = delegate.record(emoji)
    fun record(emoji: String, now: Long) = delegate.record(emoji, now)
    fun sorted(): List<String> = delegate.sorted()
    fun snapshot(): List<Pair<String, Int>> = delegate.snapshot()
    fun clear(): Boolean = delegate.clear()
    fun close(async: Boolean = false) = delegate.close(async = async)

    companion object {
        const val MAX_ENTRIES = StoragePaths.EMOJI_HISTORY_MAX_ENTRIES

        fun load(file: File): EmojiHistoryStore =
            EmojiHistoryStore(FrequencyHistoryStore.load(file, MAX_ENTRIES))

        fun load(file: File, clockMillis: () -> Long): EmojiHistoryStore =
            EmojiHistoryStore(FrequencyHistoryStore.load(file, MAX_ENTRIES, clockMillis))

        fun loadAsync(
            file: File,
            executor: Executor,
            onLoaded: () -> Unit = {},
        ): EmojiHistoryStore =
            EmojiHistoryStore(FrequencyHistoryStore.loadAsync(file, MAX_ENTRIES, executor, onLoaded))

        fun readSnapshot(file: File): List<Pair<String, Int>> =
            FrequencyHistoryStore.readSnapshot(file, MAX_ENTRIES)
    }
}
