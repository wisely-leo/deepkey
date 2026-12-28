package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.PinyinTapHint

import com.copydeep.deepkey.core.input.QwertyNeighbors
/**
 * Pure-Kotlin fallback typo planner for Chinese 26-key (QWERTY) full pinyin.
 *
 * Delegates syllable tables and structural input classification to
 * [PinyinSyllableAnalyzer] so normal full/fuzzy pinyin, in-progress trailing
 * prefixes (`zhon`, `wuson`, `nihaom`), and pure initial abbreviations (`wsm`,
 * `bzd`, `shj`, `zhr`) short-circuit cleanly to `null`.
 *
 * When a buffer cannot segment as full pinyin:
 * - **1-edit strong dead strings** (stranded `i`/`u`/`v`, >= 2 bare initial
 *   breaks, or illegal adjacent duplicate letters such as `niihao`, `zhonggguo`)
 *   produce a correction ranked for Slot 0 ([Placement.TOP]).
 * - **1-edit weak strings** (exactly 1 sandwiched bare initial such as
 *   `xianzsi` = `xian + z + si`) trigger only when the edited position has a
 *   clear spatial [PinyinTapHint] leaning toward that exact neighbor
 *   (`edgeBias >= 0.50f`), and are placed at Slot 1 ([Placement.SECOND]) so
 *   Space never hijacks intentional mixed abbreviations.
 * - **Trailing in-progress prefix steadiness**: strong corrections may keep
 *   one unedited valid trailing syllable prefix (e.g. `nihsom -> nihaom`,
 *   `wusonhzhon -> wusongzhon`) so candidates do not flicker off while typing a
 *   long phrase continuously.
 * - **Long-sentence localized 2-edit recovery**: for strong dead strings of
 *   length >= 7 where no 1-edit recovers the buffer, a bounded syllable Viterbi
 *   DP allows up to 2 single-syllable edits separated by at least 3 raw
 *   characters (`editPos2 - editPos1 >= 3`, never two edits in the same
 *   syllable), still emitting a single top-ranked corrected query for one
 *   shadow Rime query.
 */
object PinyinCorrectionPlanner {

    enum class Placement {
        /** Promote corrected candidates to Slot 0 (ahead of raw). */
        TOP,
        /** Insert corrected candidate at Slot 1 (behind raw Slot 0, never hijacking Space). */
        SECOND,
    }

    data class Plan(
        val correctedQuery: String,
        val placement: Placement,
        /** Sorted raw-buffer indices removed by double-tap dedup (0..2 elements). */
        val deletedRawIndices: IntArray = EMPTY_INT_ARRAY,
        /**
         * Length in [correctedQuery] covered by complete syllables (equals
         * `correctedQuery.length` for full-syllable corrections, or smaller when
         * an unedited trailing in-progress prefix is preserved).
         */
        val fullPrefixLength: Int = correctedQuery.length,
        /** Total edits applied (1 or 2). */
        val editCount: Int = 1,
        /**
         * True when a 1-edit substitution explicitly matched a strong spatial
         * [PinyinTapHint] (`secondaryChar == repl && edgeBias >= STRONG_EDGE_BIAS_THRESHOLD`).
         */
        val matchedStrongBias: Boolean = false,
    ) {
        /** Maps a consumed prefix length in [correctedQuery] back to the raw buffer length. */
        fun mapConsumedToRaw(correctedConsumed: Int, rawLength: Int): Int {
            if (correctedConsumed <= 0) return 0
            var rawConsumed = correctedConsumed
            for (delIdx in deletedRawIndices) {
                if (rawConsumed >= delIdx) {
                    rawConsumed++
                } else {
                    break
                }
            }
            return rawConsumed.coerceAtMost(rawLength)
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Plan) return false
            return correctedQuery == other.correctedQuery &&
                placement == other.placement &&
                deletedRawIndices.contentEquals(other.deletedRawIndices) &&
                fullPrefixLength == other.fullPrefixLength &&
                editCount == other.editCount &&
                matchedStrongBias == other.matchedStrongBias
        }

        override fun hashCode(): Int {
            var result = correctedQuery.hashCode()
            result = 31 * result + placement.hashCode()
            result = 31 * result + deletedRawIndices.contentHashCode()
            result = 31 * result + fullPrefixLength
            result = 31 * result + editCount
            result = 31 * result + matchedStrongBias.hashCode()
            return result
        }
    }

    internal const val MIN_BUFFER_LENGTH = 3
    internal const val MIN_TWO_EDIT_LENGTH = 7
    internal const val MAX_BUFFER_LENGTH = 32
    internal const val MIN_TWO_EDIT_GAP = 3
    internal const val WEAK_EDGE_BIAS_THRESHOLD = 0.50f
    internal const val STRONG_EDGE_BIAS_THRESHOLD = 0.65f

    private const val MAX_SYLLABLE_LENGTH = T9SyllableTable.MAX_SYLLABLE_LENGTH
    /** Strictly exceeds max [scoreSubstitution] (155f) so 0-edit transitions always outrank edits. */
    private const val TWO_EDIT_BASE_COST = -200f
    private const val SHORT_MIXED_ABBREV_LENGTH = 4
    private val EMPTY_INT_ARRAY = IntArray(0)

    private data class SegmentResult(
        val syllableCount: Int,
        val fullPrefixLength: Int,
    )

    private data class SyllableEdit(
        val replacement: String,
        val editRawPos: Int,
        val deletedRawIndex: Int,
        val score: Float,
    )

    private class DpNode(
        val score: Float,
        val corrected: String,
        val lastEditPos: Int,
        val deletedRawIndices: IntArray,
    )

    /**
     * Precomputed O(n) prefix/suffix syllable reachability tables for a raw
     * buffer so [planSingleEdit] only inspects syllables crossing the edited
     * position rather than re-segmenting the entire buffer per candidate.
     */
    private class RawBoundaryIndex(
        val prefixSyl: IntArray,
        val suffixFull: IntArray,
        val suffixTailAnySyl: IntArray,
        val suffixTailAnySplit: IntArray,
        val suffixTailPosSyl: IntArray,
        val suffixTailPosSplit: IntArray,
    )

    /** Computes an optional 1- or 2-edit correction plan for a QWERTY Chinese buffer. */
    fun plan(
        raw: String,
        tapHints: List<PinyinTapHint> = emptyList(),
        fuzzyPinyin: Boolean = true,
    ): Plan? = plan(raw, tapHints, fuzzyPinyin, analysis = null)

    internal fun plan(
        raw: String,
        tapHints: List<PinyinTapHint>,
        fuzzyPinyin: Boolean,
        analysis: PinyinSyllableAnalyzer.Analysis?,
    ): Plan? {
        val len = raw.length
        if (len < MIN_BUFFER_LENGTH || len > MAX_BUFFER_LENGTH) return null
        val resolved = analysis ?: PinyinSyllableAnalyzer.analyze(raw, fuzzyPinyin)
        if (!resolved.isAsciiLowercase || resolved.isValidPinyin || resolved.isPureConsonantAbbrev) {
            return null
        }

        val minAbbrevs = minInternalAbbrevsTrie(raw, fuzzyPinyin)
        val isStrong = minAbbrevs >= 2

        // Fast path: try 1-edit (double-tap dedup + adjacent-key substitution),
        // allowing unedited syllables to stay fuzzy-valid and keeping an
        // unedited valid trailing prefix on strong dead strings.
        val singleEdit = planSingleEdit(
            raw = raw,
            tapHints = tapHints,
            isStrong = isStrong,
            minAbbrevs = minAbbrevs,
            fuzzyPinyin = fuzzyPinyin,
        )
        if (singleEdit != null) return singleEdit

        // Long-sentence localized 2-edit recovery: only when 1-edit found
        // nothing, buffer is long enough (>= 7 chars), and the string is a
        // multi-break strong dead string (minAbbrevs >= 3 or stranded i/u/v,
        // or >= 2 breaks alongside >= 2 adjacent duplicate letters so legal
        // cross-syllable `nn` boundaries like `fennufennu` never trigger DP).
        if (len >= MIN_TWO_EDIT_LENGTH &&
            (minAbbrevs >= 3 || (minAbbrevs >= 2 && countAdjacentDuplicates(raw) >= 2))
        ) {
            return planTwoEdits(
                raw = raw,
                tapHints = tapHints,
                fuzzyPinyin = fuzzyPinyin,
            )
        }
        return null
    }

    private fun planSingleEdit(
        raw: String,
        tapHints: List<PinyinTapHint>,
        isStrong: Boolean,
        minAbbrevs: Int,
        fuzzyPinyin: Boolean,
    ): Plan? {
        val len = raw.length
        val index = buildRawBoundaryIndex(raw, fuzzyPinyin)
        val shortMixedAbbrev = len <= SHORT_MIXED_ABBREV_LENGTH && minAbbrevs == 2
        var bestPlan: Plan? = null
        var bestScore = Float.NEGATIVE_INFINITY
        var bestPos = -1

        // 1a. Double-tap duplicate deletion (e.g. niihao -> nihao, niihaom -> nihaom).
        for (i in 0 until len - 1) {
            if (raw[i] != raw[i + 1]) continue
            val deletedRawPos = i + 1
            val seg = segmentEditBridge(
                candLen = len - 1,
                editCorrectedPos = i,
                rawShiftAfterEdit = 1,
                allowTrailingPrefix = true,
                index = index,
            ) { s, e ->
                PinyinSyllableAnalyzer.isStandardWithDeletedChar(
                    s = raw,
                    rawStart = s,
                    rawEnd = e + 1,
                    deletedRawPos = deletedRawPos,
                )
            } ?: continue
            val candidate = removeCharAt(raw, deletedRawPos)
            val isFull = seg.fullPrefixLength == candidate.length
            val score = (if (isFull) 130f else 105f) - 4f * seg.syllableCount
            if (isBetter(score, deletedRawPos, candidate, bestScore, bestPos, bestPlan?.correctedQuery)) {
                bestScore = score
                bestPos = deletedRawPos
                bestPlan = Plan(
                    correctedQuery = candidate,
                    placement = Placement.TOP,
                    deletedRawIndices = intArrayOf(deletedRawPos),
                    fullPrefixLength = seg.fullPrefixLength,
                    editCount = 1,
                )
            }
        }

        // 1b. Single-character QWERTY adjacent-key substitution.
        val chars = raw.toCharArray()
        for (pos in 0 until len) {
            val orig = chars[pos]
            val hint = tapHints.getOrNull(pos)?.takeIf { it.primaryChar == orig }
            if (!isStrong) {
                // Weak string (single sandwiched initial like xianzsi): only
                // allow full-syllable correction to the exact neighbor leaned toward.
                val sec = hint?.secondaryChar ?: continue
                if (sec == orig || sec !in 'a'..'z') continue
                if (hint.edgeBias < WEAK_EDGE_BIAS_THRESHOLD) continue
                chars[pos] = sec
                val seg = segmentEditBridge(
                    candLen = len,
                    editCorrectedPos = pos,
                    rawShiftAfterEdit = 0,
                    allowTrailingPrefix = false,
                    index = index,
                ) { s, e -> PinyinSyllableAnalyzer.isStandardChars(chars, s, e) }
                val candidate = if (seg != null) String(chars) else null
                chars[pos] = orig
                if (seg == null || candidate == null) continue
                val score = 100f * hint.edgeBias - 4f * seg.syllableCount
                if (isBetter(score, pos, candidate, bestScore, bestPos, bestPlan?.correctedQuery)) {
                    bestScore = score
                    bestPos = pos
                    bestPlan = Plan(
                        correctedQuery = candidate,
                        placement = Placement.SECOND,
                        deletedRawIndices = EMPTY_INT_ARRAY,
                        fullPrefixLength = seg.fullPrefixLength,
                        editCount = 1,
                    )
                }
                continue
            }

            // Strong dead string: try physical QWERTY neighbors (and hint secondary if any).
            fun considerStrongReplacement(repl: Char, sameRow: Boolean, dist: Float) {
                chars[pos] = repl
                val seg = segmentEditBridge(
                    candLen = len,
                    editCorrectedPos = pos,
                    rawShiftAfterEdit = 0,
                    allowTrailingPrefix = true,
                    index = index,
                ) { s, e -> PinyinSyllableAnalyzer.isStandardChars(chars, s, e) }
                val candidate = if (seg != null) String(chars) else null
                chars[pos] = orig
                if (seg == null || candidate == null) return

                // Guard 3–4 char mixed abbreviations like `msde` (没事的), `bsde` (不是的),
                // `msle` (没事了), `grde` (个人的), or `ahd`/`per`: 2 bare initials +
                // 1–2 char syllable turning into a 2-syllable split (`made`/`bade`/`oer`)
                // must not hijack Space without strong spatial bias (1-syllable typos
                // like `hso -> hao` and `zhso -> zhao` still promote to TOP).
                val placement: Placement
                val score: Float
                if (shortMixedAbbrev && seg.syllableCount >= 2) {
                    if (hint == null || hint.secondaryChar != repl || hint.edgeBias < WEAK_EDGE_BIAS_THRESHOLD) {
                        return
                    }
                    if (seg.fullPrefixLength != candidate.length) return
                    placement = Placement.SECOND
                    score = 100f * hint.edgeBias - 4f * seg.syllableCount
                } else {
                    placement = Placement.TOP
                    val fullBonus = if (seg.fullPrefixLength == candidate.length) 25f else 0f
                    score = fullBonus + scoreSubstitution(
                        neighborSameRow = sameRow,
                        neighborDist = dist,
                        replacement = repl,
                        hint = hint,
                        sylCount = seg.syllableCount,
                    )
                }
                if (isBetter(score, pos, candidate, bestScore, bestPos, bestPlan?.correctedQuery)) {
                    val strongBias = hint != null &&
                        hint.secondaryChar == repl &&
                        hint.edgeBias >= STRONG_EDGE_BIAS_THRESHOLD
                    bestScore = score
                    bestPos = pos
                    bestPlan = Plan(
                        correctedQuery = candidate,
                        placement = placement,
                        deletedRawIndices = EMPTY_INT_ARRAY,
                        fullPrefixLength = seg.fullPrefixLength,
                        editCount = 1,
                        matchedStrongBias = strongBias,
                    )
                }
            }

            var testedHintSecondary = false
            for (neighbor in QwertyNeighbors.of(orig)) {
                val repl = neighbor.ch
                if (hint?.secondaryChar == repl) testedHintSecondary = true
                considerStrongReplacement(repl, neighbor.sameRow, neighbor.dist)
            }
            val extraSec = hint?.secondaryChar
            if (!testedHintSecondary && extraSec != null && extraSec != orig && extraSec in 'a'..'z') {
                considerStrongReplacement(extraSec, sameRow = false, dist = 1.5f)
            }
        }

        return bestPlan
    }

    /**
     * Bounded syllable-level Viterbi DP allowing up to 2 single-syllable edits
     * separated by at least [MIN_TWO_EDIT_GAP] raw characters, plus an optional
     * unedited trailing valid syllable prefix.
     */
    private fun planTwoEdits(
        raw: String,
        tapHints: List<PinyinTapHint>,
        fuzzyPinyin: Boolean,
    ): Plan? {
        val n = raw.length
        val sylMask = if (fuzzyPinyin) {
            PinyinSyllableAnalyzer.FLAG_FUZZY
        } else {
            PinyinSyllableAnalyzer.FLAG_STANDARD
        }
        // dp[pos][edits] = best node covering raw[0 until pos] with `edits` (0..2).
        val dp = Array(n + 1) { arrayOfNulls<DpNode>(3) }
        dp[0][0] = DpNode(score = 0f, corrected = "", lastEditPos = -100, deletedRawIndices = EMPTY_INT_ARRAY)
        val scratchChars = CharArray(MAX_SYLLABLE_LENGTH)

        for (i in 0 until n) {
            val maxEnd = (i + MAX_SYLLABLE_LENGTH + 1).coerceAtMost(n)
            val node0 = dp[i][0]
            val node1 = dp[i][1]
            val node2 = dp[i][2]
            if (node0 == null && node1 == null && node2 == null) continue

            var trieNode = 0
            for (end in i + 1..maxEnd) {
                val winLen = end - i
                if (trieNode >= 0 && winLen <= MAX_SYLLABLE_LENGTH) {
                    trieNode = PinyinSyllableAnalyzer.trieStep(trieNode, raw[end - 1])
                } else {
                    trieNode = -1
                }

                // 0-edit syllable transition (keeps valid full/fuzzy/algebra syllables intact).
                if (trieNode >= 0 && (PinyinSyllableAnalyzer.trieFlags(trieNode) and sylMask) != 0) {
                    val sub = raw.substring(i, end)
                    val segDelta = -4f
                    if (node0 != null) {
                        relax(dp, end, 0, node0.score + segDelta, node0.corrected + sub, node0.lastEditPos, node0.deletedRawIndices)
                    }
                    if (node1 != null) {
                        relax(dp, end, 1, node1.score + segDelta, node1.corrected + sub, node1.lastEditPos, node1.deletedRawIndices)
                    }
                    if (node2 != null) {
                        relax(dp, end, 2, node2.score + segDelta, node2.corrected + sub, node2.lastEditPos, node2.deletedRawIndices)
                    }
                    continue
                }

                // 1-edit syllable transition (only from edits 0 -> 1 or 1 -> 2).
                if (node0 == null && node1 == null) continue
                if (winLen < 2) continue
                val edit = bestSingleSyllableEdit(
                    raw = raw,
                    rawStart = i,
                    rawEnd = end,
                    tapHints = tapHints,
                    scratchChars = scratchChars,
                ) ?: continue

                // Base cost ensures 0-edit paths always outrank unnecessary edits
                // even when a spatial tap hint adds maximum substitution bonus.
                val editDelta = TWO_EDIT_BASE_COST + edit.score - 4f
                if (node0 != null) {
                    val del = if (edit.deletedRawIndex >= 0) intArrayOf(edit.deletedRawIndex) else EMPTY_INT_ARRAY
                    relax(dp, end, 1, node0.score + editDelta, node0.corrected + edit.replacement, edit.editRawPos, del)
                }
                if (node1 != null && edit.editRawPos - node1.lastEditPos >= MIN_TWO_EDIT_GAP) {
                    val del = appendSortedIndex(node1.deletedRawIndices, edit.deletedRawIndex)
                    relax(dp, end, 2, node1.score + editDelta, node1.corrected + edit.replacement, edit.editRawPos, del)
                }
            }
        }

        // Prefer a 100% complete 2-edit parse at index `n`.
        dp[n][2]?.let { full ->
            return Plan(
                correctedQuery = full.corrected,
                placement = Placement.TOP,
                deletedRawIndices = full.deletedRawIndices,
                fullPrefixLength = full.corrected.length,
                editCount = 2,
            )
        }

        // Otherwise allow an unedited valid trailing prefix after a 2-edit prefix.
        var bestPrefixPlan: Plan? = null
        var bestPrefixScore = Float.NEGATIVE_INFINITY
        val minStart = (n - MAX_SYLLABLE_LENGTH).coerceAtLeast(1)
        for (split in n - 1 downTo minStart) {
            val node = dp[split][2] ?: continue
            if (!PinyinSyllableAnalyzer.isPrefixSlice(raw, split, n, fuzzyPinyin)) continue
            val tailLen = n - split
            val score = node.score - tailLen * 0.5f
            if (score > bestPrefixScore) {
                bestPrefixScore = score
                bestPrefixPlan = Plan(
                    correctedQuery = node.corrected + raw.substring(split, n),
                    placement = Placement.TOP,
                    deletedRawIndices = node.deletedRawIndices,
                    fullPrefixLength = node.corrected.length,
                    editCount = 2,
                )
            }
        }
        return bestPrefixPlan
    }

    /**
     * Finds the highest-scoring 1-edit transformation (double-tap dedup or
     * QWERTY neighbor substitution) turning a broken slice `raw[rawStart until rawEnd]`
     * into a single canonical Mandarin syllable.
     */
    private fun bestSingleSyllableEdit(
        raw: String,
        rawStart: Int,
        rawEnd: Int,
        tapHints: List<PinyinTapHint>,
        scratchChars: CharArray,
    ): SyllableEdit? {
        val len = rawEnd - rawStart
        var best: SyllableEdit? = null

        // Double-tap dedup inside this syllable window (allows 7-char -> 6-char e.g. shuuang -> shuang).
        for (k in 0 until len - 1) {
            val pos = rawStart + k
            if (raw[pos] != raw[pos + 1]) continue
            val deletedRawPos = pos + 1
            if (!PinyinSyllableAnalyzer.isStandardWithDeletedChar(raw, rawStart, rawEnd, deletedRawPos)) {
                continue
            }
            val score = 70f
            if (best == null || score > best.score) {
                val dedup = StringBuilder(len - 1)
                    .append(raw, rawStart, deletedRawPos)
                    .append(raw, deletedRawPos + 1, rawEnd)
                    .toString()
                best = SyllableEdit(
                    replacement = dedup,
                    editRawPos = deletedRawPos,
                    deletedRawIndex = deletedRawPos,
                    score = score,
                )
            }
        }

        if (len > MAX_SYLLABLE_LENGTH) return best

        // Single-char physical QWERTY neighbor substitution inside this syllable window.
        for (k in 0 until len) scratchChars[k] = raw[rawStart + k]
        for (k in 0 until len) {
            val orig = scratchChars[k]
            val rawPos = rawStart + k
            val hint = tapHints.getOrNull(rawPos)?.takeIf { it.primaryChar == orig }
            val neighbors = QwertyNeighbors.of(orig)
            var testedHintSecondary = false
            for (neighbor in neighbors) {
                val repl = neighbor.ch
                if (hint?.secondaryChar == repl) testedHintSecondary = true
                scratchChars[k] = repl
                val valid = PinyinSyllableAnalyzer.isStandardChars(scratchChars, 0, len)
                if (valid) {
                    val score = scoreSubstitution(
                        neighborSameRow = neighbor.sameRow,
                        neighborDist = neighbor.dist,
                        replacement = repl,
                        hint = hint,
                        sylCount = 0,
                    )
                    if (best == null || score > best.score) {
                        best = SyllableEdit(
                            replacement = String(scratchChars, 0, len),
                            editRawPos = rawPos,
                            deletedRawIndex = -1,
                            score = score,
                        )
                    }
                }
                scratchChars[k] = orig
            }
            val extraSec = hint?.secondaryChar
            if (!testedHintSecondary && extraSec != null && extraSec != orig && extraSec in 'a'..'z') {
                scratchChars[k] = extraSec
                val valid = PinyinSyllableAnalyzer.isStandardChars(scratchChars, 0, len)
                if (valid) {
                    val score = scoreSubstitution(
                        neighborSameRow = false,
                        neighborDist = 1.5f,
                        replacement = extraSec,
                        hint = hint,
                        sylCount = 0,
                    )
                    if (best == null || score > best.score) {
                        best = SyllableEdit(
                            replacement = String(scratchChars, 0, len),
                            editRawPos = rawPos,
                            deletedRawIndex = -1,
                            score = score,
                        )
                    }
                }
                scratchChars[k] = orig
            }
        }
        return best
    }

    private fun relax(
        dp: Array<Array<DpNode?>>,
        pos: Int,
        edits: Int,
        score: Float,
        corrected: String,
        lastEditPos: Int,
        deletedRawIndices: IntArray,
    ) {
        val existing = dp[pos][edits]
        if (existing == null || score > existing.score) {
            dp[pos][edits] = DpNode(score, corrected, lastEditPos, deletedRawIndices)
        }
    }

    private fun appendSortedIndex(existing: IntArray, index: Int): IntArray {
        if (index < 0) return existing
        if (existing.isEmpty()) return intArrayOf(index)
        val out = IntArray(existing.size + 1)
        var pos = 0
        var inserted = false
        for (v in existing) {
            if (!inserted && index < v) {
                out[pos++] = index
                inserted = true
            }
            out[pos++] = v
        }
        if (!inserted) out[pos] = index
        return out
    }

    private fun countAdjacentDuplicates(s: String): Int {
        var count = 0
        var i = 0
        while (i < s.length - 1) {
            if (s[i] == s[i + 1]) {
                count++
                i += 2
            } else {
                i++
            }
        }
        return count
    }

    internal fun minInternalAbbrevs(
        s: String,
        validSyllables: Set<String> = PinyinSyllableAnalyzer.FUZZY_SYLLABLES,
        validPrefixes: Set<String> = PinyinSyllableAnalyzer.FUZZY_PREFIXES,
    ): Int {
        if (validSyllables === PinyinSyllableAnalyzer.FUZZY_SYLLABLES &&
            validPrefixes === PinyinSyllableAnalyzer.FUZZY_PREFIXES
        ) {
            return minInternalAbbrevsTrie(s, fuzzyPinyin = true)
        }
        if (validSyllables === PinyinSyllableAnalyzer.STANDARD_SYLLABLES &&
            validPrefixes === PinyinSyllableAnalyzer.EXACT_PREFIXES
        ) {
            return minInternalAbbrevsTrie(s, fuzzyPinyin = false)
        }
        val n = s.length
        // dpFull[i]: min abbrevs to cover [0..i) ending on a full syllable (or start).
        // dpAny[i]: min abbrevs to cover [0..i) ending on a bare abbrev.
        val dpFull = IntArray(n + 1) { Int.MAX_VALUE }
        val dpAny = IntArray(n + 1) { Int.MAX_VALUE }
        dpFull[0] = 0
        var best = Int.MAX_VALUE

        for (i in 0 until n) {
            val curFull = dpFull[i]
            val curAny = dpAny[i]
            val curMin = minOf(curFull, curAny)
            if (curMin == Int.MAX_VALUE) continue

            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            for (end in i + 1..maxEnd) {
                val sub = s.substring(i, end)
                if (sub in validSyllables && curMin < dpFull[end]) {
                    dpFull[end] = curMin
                }
                // Free trailing prefix only immediately after a full syllable.
                if (end == n && curFull != Int.MAX_VALUE && sub in validPrefixes && curFull < best) {
                    best = curFull
                }
            }
            val ch = s[i]
            if (ch != 'i' && ch != 'u' && ch != 'v') {
                val nextCost = curMin + 1
                if (nextCost < dpAny[i + 1]) dpAny[i + 1] = nextCost
                if (i + 2 <= n && ch in "zcs" && s[i + 1] == 'h') {
                    if (nextCost < dpAny[i + 2]) dpAny[i + 2] = nextCost
                }
            }
        }
        return minOf(best, dpFull[n], dpAny[n])
    }

    private fun minInternalAbbrevsTrie(s: String, fuzzyPinyin: Boolean): Int {
        val n = s.length
        val sylMask = if (fuzzyPinyin) {
            PinyinSyllableAnalyzer.FLAG_FUZZY
        } else {
            PinyinSyllableAnalyzer.FLAG_STANDARD
        }
        val preMask = if (fuzzyPinyin) {
            PinyinSyllableAnalyzer.FLAG_FUZZY_PREFIX
        } else {
            PinyinSyllableAnalyzer.FLAG_EXACT_PREFIX
        }
        val dpFull = IntArray(n + 1) { Int.MAX_VALUE }
        val dpAny = IntArray(n + 1) { Int.MAX_VALUE }
        dpFull[0] = 0
        var best = Int.MAX_VALUE

        for (i in 0 until n) {
            val curFull = dpFull[i]
            val curAny = dpAny[i]
            val curMin = minOf(curFull, curAny)
            if (curMin == Int.MAX_VALUE) continue

            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            var node = 0
            for (end in i + 1..maxEnd) {
                node = PinyinSyllableAnalyzer.trieStep(node, s[end - 1])
                if (node < 0) break
                val f = PinyinSyllableAnalyzer.trieFlags(node)
                if ((f and sylMask) != 0 && curMin < dpFull[end]) {
                    dpFull[end] = curMin
                }
                if (end == n && curFull != Int.MAX_VALUE && (f and preMask) != 0 && curFull < best) {
                    best = curFull
                }
            }
            val ch = s[i]
            if (ch != 'i' && ch != 'u' && ch != 'v') {
                val nextCost = curMin + 1
                if (nextCost < dpAny[i + 1]) dpAny[i + 1] = nextCost
                if (i + 2 <= n && (ch == 'z' || ch == 'c' || ch == 's') && s[i + 1] == 'h') {
                    if (nextCost < dpAny[i + 2]) dpAny[i + 2] = nextCost
                }
            }
        }
        return minOf(best, dpFull[n], dpAny[n])
    }

    private fun buildRawBoundaryIndex(
        raw: String,
        fuzzyPinyin: Boolean,
    ): RawBoundaryIndex {
        val n = raw.length
        val sylMask = if (fuzzyPinyin) {
            PinyinSyllableAnalyzer.FLAG_FUZZY
        } else {
            PinyinSyllableAnalyzer.FLAG_STANDARD
        }
        val preMask = if (fuzzyPinyin) {
            PinyinSyllableAnalyzer.FLAG_FUZZY_PREFIX
        } else {
            PinyinSyllableAnalyzer.FLAG_EXACT_PREFIX
        }
        val prefixSyl = IntArray(n + 1) { Int.MAX_VALUE }
        prefixSyl[0] = 0
        for (i in 0 until n) {
            val cur = prefixSyl[i]
            if (cur == Int.MAX_VALUE) continue
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            var node = 0
            for (end in i + 1..maxEnd) {
                node = PinyinSyllableAnalyzer.trieStep(node, raw[end - 1])
                if (node < 0) break
                if ((PinyinSyllableAnalyzer.trieFlags(node) and sylMask) != 0 && cur + 1 < prefixSyl[end]) {
                    prefixSyl[end] = cur + 1
                }
            }
        }

        val suffixFull = IntArray(n + 1) { Int.MAX_VALUE }
        val suffixTailAnySyl = IntArray(n + 1) { Int.MAX_VALUE }
        val suffixTailAnySplit = IntArray(n + 1) { -1 }
        val suffixTailPosSyl = IntArray(n + 1) { Int.MAX_VALUE }
        val suffixTailPosSplit = IntArray(n + 1) { -1 }
        suffixFull[n] = 0

        val minTailStart = (n - MAX_SYLLABLE_LENGTH).coerceAtLeast(1)
        for (i in n - 1 downTo 0) {
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            var node = 0
            for (end in i + 1..maxEnd) {
                node = PinyinSyllableAnalyzer.trieStep(node, raw[end - 1])
                if (node < 0) break
                val f = PinyinSyllableAnalyzer.trieFlags(node)
                if (end == n && i >= minTailStart && (f and preMask) != 0) {
                    suffixTailAnySyl[i] = 0
                    suffixTailAnySplit[i] = i
                }
                if ((f and sylMask) == 0) continue
                val fullNext = suffixFull[end]
                if (fullNext != Int.MAX_VALUE && fullNext + 1 < suffixFull[i]) {
                    suffixFull[i] = fullNext + 1
                }
                if (end < n) {
                    val tailNext = suffixTailAnySyl[end]
                    if (tailNext != Int.MAX_VALUE) {
                        val candSyl = tailNext + 1
                        val candSplit = suffixTailAnySplit[end]
                        if (candSyl < suffixTailAnySyl[i] ||
                            (candSyl == suffixTailAnySyl[i] && candSplit > suffixTailAnySplit[i])
                        ) {
                            suffixTailAnySyl[i] = candSyl
                            suffixTailAnySplit[i] = candSplit
                        }
                        if (candSyl < suffixTailPosSyl[i] ||
                            (candSyl == suffixTailPosSyl[i] && candSplit > suffixTailPosSplit[i])
                        ) {
                            suffixTailPosSyl[i] = candSyl
                            suffixTailPosSplit[i] = candSplit
                        }
                    }
                }
            }
        }

        return RawBoundaryIndex(
            prefixSyl = prefixSyl,
            suffixFull = suffixFull,
            suffixTailAnySyl = suffixTailAnySyl,
            suffixTailAnySplit = suffixTailAnySplit,
            suffixTailPosSyl = suffixTailPosSyl,
            suffixTailPosSplit = suffixTailPosSplit,
        )
    }

    /**
     * Checks whether a canonical syllable covering [editCorrectedPos] bridges
     * valid unedited prefix/suffix boundaries in [index]. [rawShiftAfterEdit]
     * is `0` for in-place substitutions and `1` for double-tap deletions.
     */
    private inline fun segmentEditBridge(
        candLen: Int,
        editCorrectedPos: Int,
        rawShiftAfterEdit: Int,
        allowTrailingPrefix: Boolean,
        index: RawBoundaryIndex,
        isStandardSlice: (start: Int, end: Int) -> Boolean,
    ): SegmentResult? {
        var bestFullSyl = Int.MAX_VALUE
        var bestPrefixSyl = Int.MAX_VALUE
        var bestPrefixSplit = -1

        val sMin = (editCorrectedPos - MAX_SYLLABLE_LENGTH + 1).coerceAtLeast(0)
        for (s in sMin..editCorrectedPos) {
            val pre = index.prefixSyl[s]
            if (pre == Int.MAX_VALUE) continue
            val eMax = (s + MAX_SYLLABLE_LENGTH).coerceAtMost(candLen)
            for (e in editCorrectedPos + 1..eMax) {
                val eRaw = e + rawShiftAfterEdit
                val sufFull = index.suffixFull[eRaw]
                val hasFull = sufFull != Int.MAX_VALUE
                var tailSyl = Int.MAX_VALUE
                var tailSplit = -1
                if (!hasFull && allowTrailingPrefix) {
                    if (pre >= 1) {
                        tailSyl = index.suffixTailAnySyl[eRaw]
                        tailSplit = index.suffixTailAnySplit[eRaw]
                    } else {
                        tailSyl = index.suffixTailPosSyl[eRaw]
                        tailSplit = index.suffixTailPosSplit[eRaw]
                    }
                }
                if (!hasFull && tailSyl == Int.MAX_VALUE) continue
                if (!isStandardSlice(s, e)) continue
                if (hasFull) {
                    val total = pre + 1 + sufFull
                    if (total < bestFullSyl) bestFullSyl = total
                } else {
                    val total = pre + 1 + tailSyl
                    val candSplit = tailSplit - rawShiftAfterEdit
                    if (total < bestPrefixSyl || (total == bestPrefixSyl && candSplit > bestPrefixSplit)) {
                        bestPrefixSyl = total
                        bestPrefixSplit = candSplit
                    }
                }
            }
        }

        return when {
            bestFullSyl != Int.MAX_VALUE -> SegmentResult(syllableCount = bestFullSyl, fullPrefixLength = candLen)
            bestPrefixSyl != Int.MAX_VALUE -> SegmentResult(syllableCount = bestPrefixSyl, fullPrefixLength = bestPrefixSplit)
            else -> null
        }
    }

    private fun scoreSubstitution(
        neighborSameRow: Boolean,
        neighborDist: Float,
        replacement: Char,
        hint: PinyinTapHint?,
        sylCount: Int,
    ): Float {
        var score = if (neighborSameRow) 25f else (12f / neighborDist.coerceAtLeast(1f))
        if (hint != null && hint.secondaryChar != null) {
            if (hint.secondaryChar == replacement) {
                score += 30f + 100f * hint.edgeBias
            } else if (hint.edgeBias >= 0.55f) {
                score -= 10f
            }
        }
        score -= 4f * sylCount
        return score
    }

    private fun isBetter(
        score: Float,
        pos: Int,
        candidate: String,
        bestScore: Float,
        bestPos: Int,
        bestCandidate: String?,
    ): Boolean {
        if (bestCandidate == null) return true
        if (score != bestScore) return score > bestScore
        if (pos != bestPos) return pos > bestPos
        return candidate < bestCandidate
    }

    private fun removeCharAt(s: String, index: Int): String =
        StringBuilder(s.length - 1).append(s, 0, index).append(s, index + 1, s.length).toString()
}
