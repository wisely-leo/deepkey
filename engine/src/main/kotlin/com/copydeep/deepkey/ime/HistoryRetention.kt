package com.copydeep.deepkey.ime

import kotlin.math.pow

/**
 * Shared non-destructive exponential time-decay and quota-bounded probation
 * retention policy (SSOT) for on-device history stores ([FileUserHistory],
 * [FileChineseUserHistory], [FrequencyHistoryStore]).
 *
 * - Raw integer counts remain untouched for threshold gating (`count >= 2`)
 *   and Personal Data inspection.
 * - Ranking and eviction evaluate `effectiveScore = count * 2^(-age / halfLife)`
 *   with negative-age clamping (clock-skew safe) and bounded exponent clamping
 *   (no IEEE 754 underflow to `0.0` for very old timestamps).
 * - When overflowing `maxEntries`, retains 85% for top decayed-score entries
 *   (main pool) and reserves up to 15% for entries used within `graceWindow`
 *   ordered by recency descending (probation pool), backfilling any unused
 *   probation slots by decayed score.
 */
internal object HistoryRetention {
    const val DEFAULT_HALF_LIFE_SECONDS: Long = 30L * 24L * 60L * 60L
    const val DEFAULT_GRACE_WINDOW_SECONDS: Long = 7L * 24L * 60L * 60L
    const val DEFAULT_HALF_LIFE_MILLIS: Long = DEFAULT_HALF_LIFE_SECONDS * 1000L
    const val DEFAULT_GRACE_WINDOW_MILLIS: Long = DEFAULT_GRACE_WINDOW_SECONDS * 1000L

    private const val PROTECTED_RATIO: Double = 0.15
    private const val MAX_DECAY_HALF_LIVES: Double = 100.0

    fun decayedScore(
        count: Int,
        lastUsed: Long,
        now: Long,
        halfLife: Long,
    ): Double {
        if (count <= 0) return 0.0
        if (now <= lastUsed || halfLife <= 0L) return count.toDouble()
        val age = if (lastUsed < 0L) Long.MAX_VALUE else now - lastUsed
        val halfLives = (age.toDouble() / halfLife.toDouble()).coerceAtMost(MAX_DECAY_HALF_LIVES)
        return count.toDouble() * 2.0.pow(-halfLives)
    }

    fun isWithinGraceWindow(
        lastUsed: Long,
        now: Long,
        graceWindow: Long,
    ): Boolean {
        if (lastUsed <= 0L || graceWindow <= 0L) return false
        if (now <= lastUsed) return true
        return (now - lastUsed) <= graceWindow
    }

    fun protectedQuota(maxEntries: Int): Int {
        if (maxEntries <= 1) return 0
        return (maxEntries * PROTECTED_RATIO).toInt().coerceIn(1, maxEntries - 1)
    }

    /**
     * Selects up to [maxEntries] items to keep:
     * 1. Top `maxEntries - protectedQuota` items in [scoreComparator] order (main pool).
     * 2. From the remaining items, up to `protectedQuota` entries within [graceWindow]
     *    ordered by [recencyComparator] (probation pool).
     * 3. Any unfilled slots backfilled from remaining non-recent entries in
     *    [scoreComparator] order.
     */
    inline fun <T> selectRetained(
        items: List<T>,
        maxEntries: Int,
        now: Long,
        graceWindow: Long,
        crossinline lastUsedOf: (T) -> Long,
        scoreComparator: Comparator<T>,
        recencyComparator: Comparator<T>,
    ): List<T> {
        if (maxEntries <= 0) return emptyList()
        if (items.size <= maxEntries) return items

        val ranked = items.sortedWith(scoreComparator)
        val quota = protectedQuota(maxEntries)
        val mainLimit = maxEntries - quota

        val retained = ArrayList<T>(maxEntries)
        for (i in 0 until mainLimit) {
            retained += ranked[i]
        }

        val overflowCount = ranked.size - mainLimit
        val recentCandidates = ArrayList<T>(minOf(overflowCount, quota * 2))
        val nonRecent = ArrayList<T>(overflowCount)
        for (i in mainLimit until ranked.size) {
            val item = ranked[i]
            if (isWithinGraceWindow(lastUsedOf(item), now, graceWindow)) {
                recentCandidates += item
            } else {
                nonRecent += item
            }
        }

        if (recentCandidates.isNotEmpty()) {
            recentCandidates.sortWith(recencyComparator)
            val takeRecent = minOf(quota, recentCandidates.size)
            for (i in 0 until takeRecent) {
                retained += recentCandidates[i]
            }
        }

        if (retained.size < maxEntries) {
            for (i in 0 until nonRecent.size) {
                if (retained.size >= maxEntries) break
                retained += nonRecent[i]
            }
        }
        return retained
    }
}
