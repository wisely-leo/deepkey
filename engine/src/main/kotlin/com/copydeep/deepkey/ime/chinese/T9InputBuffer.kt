package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.ChineseEngine

/**
 * Stateful buffer for Chinese 9-key (T9) composing input.
 *
 * Mirrors iOS 18 Chinese T9 pinyin-bar semantics:
 * - **Tapping an option in the pinyin bar** ([selectPinyin]) commits that
 *   syllable lock onto a cascading prefix stack and immediately advances the
 *   pinyin bar to the remaining unlocked suffix (e.g. on `64426`, tapping `mi`
 *   updates the pinyin bar to `426`'s options: `gan, gao, han, hao, ga, ha, ...`).
 * - **Tapping「选拼音」** ([cyclePinyin]) cycles a highlighted selection within
 *   the current pinyin bar (`0 -> 1 -> ... -> last -> 0`) without wrapping back
 *   to unlocked.
 * - **Pressing Delete** ([backspace]) unwinds the most recent pinyin lock step
 *   first (clearing an active「选拼音」cycle or popping the last tapped lock
 *   made at the current raw length) before deleting raw input tokens.
 * - **Prefix candidate selection** ([consumeRimePrefix]) maps librime's UTF-8
 *   byte offset cleanly back across locked syllables and synthetic `'`
 *   delimiters to the remaining raw tokens.
 */
class T9InputBuffer {

    private data class LockedStep(
        val pinyin: String,
        val rawStart: Int,
        val rawEnd: Int,
        val rawLengthAtLock: Int,
    )

    private var raw = ""
    private val committedLocks = ArrayList<LockedStep>()
    private var cycledLock: LockedStep? = null

    private var cachedPinyinOptions: List<String>? = null
    private var cachedSelectedPinyinIndex: Int = UNSET_INDEX
    private var cachedRimeInput: String? = null
    private var cachedLockedPinyinSpecValid: Boolean = false
    private var cachedLockedPinyinSpec: String? = null

    private fun invalidateCache() {
        cachedPinyinOptions = null
        cachedSelectedPinyinIndex = UNSET_INDEX
        cachedRimeInput = null
        cachedLockedPinyinSpecValid = false
        cachedLockedPinyinSpec = null
    }

    /** Raw input tokens (`2`–`9`, `a`–`z`, `'`), independent of any pinyin locks. */
    val rawInput: String
        get() = raw

    /** All locked syllables in order (committed taps + active「选拼音」selection). */
    val lockedSyllables: List<String>
        get() = buildList(committedLocks.size + 1) {
            for (step in committedLocks) add(step.pinyin)
            cycledLock?.let { add(it.pinyin) }
        }

    /** First locked syllable (convenience view), or null when unlocked. */
    val lockedFirstSyllable: String?
        get() = committedLocks.firstOrNull()?.pinyin ?: cycledLock?.pinyin

    /**
     * Encoded locked syllables (`"mi"`, `"mi'gao"`, or `"~mi"` / `"mi'~gao"`
     * when the trailing lock is an active「选拼音」cycled highlight) for
     * lossless rotation and cold-start restore.
     */
    val lockedPinyinSpec: String?
        get() {
            if (cachedLockedPinyinSpecValid) return cachedLockedPinyinSpec
            val computed = if (committedLocks.isEmpty() && cycledLock == null) {
                null
            } else {
                buildString {
                    for (step in committedLocks) {
                        if (isNotEmpty()) append('\'')
                        append(step.pinyin)
                    }
                    cycledLock?.let { active ->
                        if (isNotEmpty()) append('\'')
                        append('~')
                        append(active.pinyin)
                    }
                }
            }
            cachedLockedPinyinSpec = computed
            cachedLockedPinyinSpecValid = true
            return computed
        }

    val isEmpty: Boolean
        get() = raw.isEmpty()

    /**
     * Valid pinyin options for the current active segment:
     * - While unlocked tokens remain after [committedLocks], lists options for
     *   the leading segment of that remaining suffix.
     * - Once all tokens are covered by [committedLocks], keeps showing the last
     *   locked segment's options so the active lock stays visible and switchable.
     */
    val pinyinOptions: List<String>
        get() {
            cachedPinyinOptions?.let { return it }
            val computed = if (raw.isEmpty()) {
                emptyList()
            } else {
                val start = unlockedRawStart()
                if (start < raw.length) {
                    T9SyllableTable.firstSyllableOptions(raw.substring(start))
                } else {
                    val last = committedLocks.lastOrNull()
                    if (last == null) emptyList() else T9SyllableTable.firstSyllableOptions(raw.substring(last.rawStart))
                }
            }
            cachedPinyinOptions = computed
            return computed
        }

    /**
     * Index of the highlighted option in [pinyinOptions], or `-1` when none is
     * highlighted (freshly unlocked suffix or immediately after advancing to the
     * next syllable).
     */
    val selectedPinyinIndex: Int
        get() {
            if (cachedSelectedPinyinIndex != UNSET_INDEX) return cachedSelectedPinyinIndex
            val computed = if (raw.isEmpty()) {
                -1
            } else {
                val options = pinyinOptions
                if (options.isEmpty()) {
                    -1
                } else {
                    val start = unlockedRawStart()
                    if (start < raw.length) {
                        cycledLock?.let { options.indexOf(it.pinyin) } ?: -1
                    } else {
                        val last = committedLocks.lastOrNull()
                        if (last == null) -1 else options.indexOf(last.pinyin)
                    }
                }
            }
            cachedSelectedPinyinIndex = computed
            return computed
        }

    /**
     * Exact ASCII query string sent to librime's `t9` schema. Inserts synthetic
     * `'` delimiters between locked syllables and before any trailing unlocked
     * tokens whenever no explicit `'` is already present.
     */
    val rimeInput: String
        get() {
            cachedRimeInput?.let { return it }
            val locks = allLockSteps()
            val computed = if (locks.isEmpty()) {
                raw
            } else {
                buildString(raw.length + locks.size) {
                    var pos = 0
                    for (step in locks) {
                        if (isNotEmpty() && last() != '\'') append('\'')
                        append(step.pinyin)
                        pos = step.rawEnd
                    }
                    if (pos < raw.length) {
                        val rest = raw.substring(pos)
                        if (isNotEmpty() && !rest.startsWith('\'') && last() != '\'') {
                            append('\'')
                        }
                        append(rest)
                    }
                }
            }
            cachedRimeInput = computed
            return computed
        }

    /** True when [rimeInput] contains at least one synthetic `'` delimiter. */
    val hasSyntheticDelimiter: Boolean
        get() {
            val locks = allLockSteps()
            if (locks.isEmpty()) return false
            return rimeInput.count { it == '\'' } > raw.count { it == '\'' }
        }

    /**
     * Appends one T9 input character (`2`–`9`, `a`–`z`, or `'`).
     * Promotes any active「选拼音」selection into [committedLocks] so the chosen
     * syllable stays locked as the user continues typing.
     */
    fun append(ch: Char): Boolean {
        val normalized = ch.lowercaseChar()
        if (!T9SyllableTable.isT9InputChar(normalized)) return false
        if (normalized == '\'' && (raw.isEmpty() || raw.endsWith('\''))) return false
        if (raw.length >= ChineseEngine.MAX_BUFFER) return false
        cycledLock?.let { active ->
            committedLocks.add(active)
            cycledLock = null
        }
        raw += normalized
        invalidateCache()
        return true
    }

    /**
     * Unwinds one step:
     * 1. Clears an active「选拼音」selection (restoring unlocked state without deleting digits).
     * 2. Pops the latest pinyin-bar lock if no new tokens were typed after it.
     * 3. Otherwise deletes the last raw token and trims any lock that no longer fits.
     */
    fun backspace(): Boolean {
        if (raw.isEmpty()) return false
        if (cycledLock != null) {
            cycledLock = null
            invalidateCache()
            return true
        }
        val lastCommitted = committedLocks.lastOrNull()
        if (lastCommitted != null && lastCommitted.rawLengthAtLock == raw.length) {
            committedLocks.removeAt(committedLocks.lastIndex)
            invalidateCache()
            return true
        }
        raw = raw.dropLast(1)
        while (committedLocks.isNotEmpty() && committedLocks.last().rawEnd > raw.length) {
            committedLocks.removeAt(committedLocks.lastIndex)
        }
        invalidateCache()
        return true
    }

    /**
     * Locks the pinyin option at [index] in [pinyinOptions] and advances the
     * pinyin bar to the remaining unlocked suffix (if any).
     */
    fun selectPinyin(index: Int): Boolean {
        val options = pinyinOptions
        val target = options.getOrNull(index) ?: return false
        val start = unlockedRawStart()
        if (start < raw.length) {
            committedLocks.add(
                LockedStep(
                    pinyin = target,
                    rawStart = start,
                    rawEnd = start + target.length,
                    rawLengthAtLock = raw.length,
                ),
            )
            cycledLock = null
            invalidateCache()
            return true
        }
        val last = committedLocks.lastOrNull() ?: return false
        committedLocks[committedLocks.lastIndex] = LockedStep(
            pinyin = target,
            rawStart = last.rawStart,
            rawEnd = last.rawStart + target.length,
            rawLengthAtLock = raw.length,
        )
        invalidateCache()
        return true
    }

    /**
     * Cycles through [pinyinOptions] for the「选拼音」key:
     * `unlocked -> 0 -> 1 -> ... -> last -> 0` (never wraps back to unlocked;
     * use [backspace] to return to unlocked).
     */
    fun cyclePinyin(): Boolean {
        val options = pinyinOptions
        if (options.isEmpty()) return false
        val start = unlockedRawStart()
        if (start < raw.length) {
            val current = cycledLock?.let { options.indexOf(it.pinyin) } ?: -1
            val nextIndex = (current + 1) % options.size
            val nextPinyin = options[nextIndex]
            cycledLock = LockedStep(
                pinyin = nextPinyin,
                rawStart = start,
                rawEnd = start + nextPinyin.length,
                rawLengthAtLock = raw.length,
            )
            invalidateCache()
            return true
        }
        val last = committedLocks.lastOrNull() ?: return false
        val current = options.indexOf(last.pinyin)
        val nextIndex = (current + 1) % options.size
        val nextPinyin = options[nextIndex]
        // Convert the trailing committed lock into a cycledLock so stepping to
        // a shorter syllable keeps cycling within the same segment's options
        // instead of jumping ahead to the uncovered suffix.
        committedLocks.removeAt(committedLocks.lastIndex)
        cycledLock = LockedStep(
            pinyin = nextPinyin,
            rawStart = last.rawStart,
            rawEnd = last.rawStart + nextPinyin.length,
            rawLengthAtLock = raw.length,
        )
        invalidateCache()
        return true
    }

    /**
     * Advances the buffer after librime consumed [consumedBytes] of [rimeInput].
     * Preserves any locked syllables that lie strictly inside the unconsumed tail.
     */
    fun consumeRimePrefix(consumedBytes: Int) {
        val query = rimeInput
        if (consumedBytes <= 0 || consumedBytes >= query.length) {
            clear()
            return
        }
        val locks = allLockSteps()
        val rawConsumed = rawOffsetForRimeBytes(locks, consumedBytes)
        val trimmedTail = raw.substring(rawConsumed.coerceAtMost(raw.length))
        val leadingDelims = trimmedTail.takeWhile { it == '\'' }.length
        val shift = (rawConsumed + leadingDelims).coerceAtMost(raw.length)
        val newRaw = raw.substring(shift)
        val surviving = ArrayList<LockedStep>()
        for (step in locks) {
            if (step.rawStart >= shift && step.rawEnd <= raw.length) {
                surviving.add(
                    LockedStep(
                        pinyin = step.pinyin,
                        rawStart = step.rawStart - shift,
                        rawEnd = step.rawEnd - shift,
                        rawLengthAtLock = newRaw.length,
                    ),
                )
            }
        }
        raw = newRaw
        committedLocks.clear()
        committedLocks.addAll(surviving)
        cycledLock = null
        invalidateCache()
    }

    /**
     * Rebuilds buffer state from [rawBuffer] and an optional encoded [locked]
     * spec (`"mi"`, `"mi'gao"`, or trailing `"~mi"` for an active「选拼音」
     * cycled highlight).
     */
    fun restore(rawBuffer: String, locked: String? = null): Boolean {
        clear()
        val sanitized = sanitizeT9Buffer(rawBuffer)
        if (sanitized.isEmpty()) return false
        raw = sanitized
        invalidateCache()
        if (!locked.isNullOrEmpty()) {
            val parts = locked.split('\'').filter { it.isNotEmpty() }
            for (part in parts) {
                val isCycled = part.startsWith('~')
                val target = if (isCycled) part.substring(1) else part
                val idx = pinyinOptions.indexOf(target)
                if (idx < 0) break
                if (isCycled) {
                    val start = unlockedRawStart()
                    if (start < raw.length) {
                        cycledLock = LockedStep(
                            pinyin = target,
                            rawStart = start,
                            rawEnd = start + target.length,
                            rawLengthAtLock = raw.length,
                        )
                        invalidateCache()
                    } else {
                        selectPinyin(idx)
                    }
                    break
                } else {
                    selectPinyin(idx)
                }
            }
        }
        return true
    }

    fun clear() {
        raw = ""
        committedLocks.clear()
        cycledLock = null
        invalidateCache()
    }

    /**
     * Formats human-readable composing text for the editor from Rime's first
     * candidate [firstComment] (e.g. `"ni hao"`, `"mi gao"`) and its covered
     * byte span [firstEnd], falling back to [rimeInput] when no comment exists.
     */
    fun formatDisplayText(firstComment: String?, firstEnd: Int): String {
        val query = rimeInput
        if (query.isEmpty()) return ""
        val comment = firstComment?.trim().orEmpty()
        if (comment.isEmpty()) return query

        val locks = lockedSyllables
        var formatted = if (locks.isNotEmpty()) {
            val tokens = comment.split(' ').filter { it.isNotEmpty() }
            val matched = locks.size <= tokens.size &&
                locks.indices.all { i -> tokens[i] == locks[i] }
            if (matched) {
                buildString {
                    for (i in tokens.indices) {
                        if (i > 0) append(' ')
                        append(tokens[i])
                        if (i < locks.size) append('\'')
                    }
                }
            } else {
                comment
            }
        } else {
            comment
        }

        if (firstEnd in 1 until query.length) {
            val tail = query.substring(firstEnd).trimStart('\'')
            if (tail.isNotEmpty()) {
                formatted = "$formatted $tail"
            } else if (query.endsWith('\'') && !formatted.endsWith('\'')) {
                formatted = "$formatted'"
            }
        } else if (query.endsWith('\'') && !formatted.endsWith('\'')) {
            formatted = "$formatted'"
        }
        return formatted
    }

    private fun unlockedRawStart(): Int {
        var pos = committedLocks.lastOrNull()?.rawEnd ?: 0
        while (pos < raw.length && raw[pos] == '\'') pos++
        return pos
    }

    private fun allLockSteps(): List<LockedStep> {
        val active = cycledLock ?: return committedLocks
        return ArrayList<LockedStep>(committedLocks.size + 1).apply {
            addAll(committedLocks)
            add(active)
        }
    }

    /** Maps a byte offset inside [rimeInput] back to the corresponding index in [raw]. */
    private fun rawOffsetForRimeBytes(locks: List<LockedStep>, consumedBytes: Int): Int {
        if (locks.isEmpty()) return consumedBytes.coerceAtMost(raw.length)
        var rimePos = 0
        var rawPos = 0
        var hasEmitted = false
        var lastWasDelim = false

        for (step in locks) {
            // Skip any explicit delimiters in raw before this locked step.
            while (rawPos < step.rawStart && raw[rawPos] == '\'') {
                if (rimePos >= consumedBytes) return rawPos
                rimePos++
                rawPos++
                hasEmitted = true
                lastWasDelim = true
            }
            if (hasEmitted && !lastWasDelim) {
                // Synthetic delimiter between previous token and this lock.
                if (rimePos >= consumedBytes) return rawPos
                rimePos++
                lastWasDelim = true
            }
            val len = step.pinyin.length
            if (consumedBytes < rimePos + len) {
                return rawPos + (consumedBytes - rimePos)
            }
            rimePos += len
            rawPos = step.rawEnd
            hasEmitted = true
            lastWasDelim = false
        }

        if (rawPos < raw.length) {
            val restStartsDelim = raw[rawPos] == '\''
            if (hasEmitted && !restStartsDelim && !lastWasDelim) {
                if (rimePos >= consumedBytes) return rawPos
                rimePos++
            }
            return (rawPos + (consumedBytes - rimePos)).coerceAtMost(raw.length)
        }
        return raw.length
    }

    companion object {
        private const val UNSET_INDEX = Int.MIN_VALUE

        /** Keeps valid T9 chars (`2`–`9`, lowercase `a`–`z`, non-leading/non-duplicate `'`). */
        fun sanitizeT9Buffer(buffer: String): String =
            buildString(buffer.length.coerceAtMost(ChineseEngine.MAX_BUFFER)) {
                for (ch in buffer) {
                    if (length >= ChineseEngine.MAX_BUFFER) break
                    val lower = ch.lowercaseChar()
                    if (!T9SyllableTable.isT9InputChar(lower)) continue
                    if (lower == '\'' && (isEmpty() || last() == '\'')) continue
                    append(lower)
                }
            }
    }
}
