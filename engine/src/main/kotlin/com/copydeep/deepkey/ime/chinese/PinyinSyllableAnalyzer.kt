package com.copydeep.deepkey.ime.chinese

/**
 * Pure-Kotlin QWERTY Mandarin syllable vocabulary and single-pass structural
 * analyzer, peer to [T9SyllableTable].
 *
 * Matches the deployed `rime_ice` (fuzzy) and `rime_ice_exact` (canonical)
 * schemas 1-for-1 with zero drift, providing pure pinyin facts shared by
 * [PinyinCorrectionPlanner], [MixedEnglishCatalog], and [RimeCandidatePipeline]
 * without leaking English or typo-correction policies into this layer.
 */
internal object PinyinSyllableAnalyzer {

    /**
     * Pure structural facts about a QWERTY buffer against the active Rime
     * syllable table (`rime_ice` when fuzzy is enabled, `rime_ice_exact` otherwise).
     */
    data class Analysis(
        val isAsciiLowercase: Boolean,
        val isValidPinyin: Boolean,
        val isPureAbbrev: Boolean,
        val hasVowel: Boolean,
        /** Minimum canonical Mandarin syllables (+ optional trailing canonical prefix), or [Int.MAX_VALUE]. */
        val canonicalSyllableCount: Int,
    ) {
        /** True when Rime natively treats the entire buffer as full/fuzzy pinyin or pure initial abbrev. */
        val isValidChineseInput: Boolean
            get() = isValidPinyin || isPureAbbrev

        /** True when every character is a consonant initial (no `a/e/i/o/u/v`) with no full syllable. */
        val isPureConsonantAbbrev: Boolean
            get() = isPureAbbrev && !hasVowel
    }

    private const val MAX_SYLLABLE_LENGTH = T9SyllableTable.MAX_SYLLABLE_LENGTH

    private val NON_ASCII_ANALYSIS = Analysis(
        isAsciiLowercase = false,
        isValidPinyin = false,
        isPureAbbrev = false,
        hasVowel = false,
        canonicalSyllableCount = Int.MAX_VALUE,
    )

    /** Canonical Mandarin syllables + `jqxy` `u -> v` aliases (matches `rime_ice_exact`). */
    val STANDARD_SYLLABLES: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildSet(450) {
            addAll(T9SyllableTable.SYLLABLES)
            for (syl in T9SyllableTable.SYLLABLES) {
                if (syl.length >= 2 && syl[0] in "jqxy" && syl[1] == 'u') {
                    add(syl[0] + "v" + syl.substring(2))
                }
            }
        }
    }

    /** Standard syllables plus the 6 bidirectional fuzzy-pinyin derivations (matches `rime_ice`). */
    val FUZZY_SYLLABLES: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildSet(500) {
            addAll(STANDARD_SYLLABLES)
            for (syl in STANDARD_SYLLABLES) {
                if (syl.length >= 2 && syl[0] in "zcs") {
                    if (syl[1] == 'h') {
                        add(syl[0] + syl.substring(2))
                    } else {
                        add("${syl[0]}h${syl.substring(1)}")
                    }
                }
                if (syl.endsWith("en")) add(syl + "g")
                if (syl.endsWith("eng")) add(syl.dropLast(1))
                if (syl.endsWith("in")) add(syl + "g")
                if (syl.endsWith("ing")) add(syl.dropLast(1))
            }
        }
    }

    val EXACT_PREFIXES: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildPrefixSet(STANDARD_SYLLABLES)
    }

    val FUZZY_PREFIXES: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildPrefixSet(FUZZY_SYLLABLES)
    }

    fun syllables(fuzzyPinyin: Boolean): Set<String> =
        if (fuzzyPinyin) FUZZY_SYLLABLES else STANDARD_SYLLABLES

    fun prefixes(fuzzyPinyin: Boolean): Set<String> =
        if (fuzzyPinyin) FUZZY_PREFIXES else EXACT_PREFIXES

    /** True when [raw] is a single canonical Mandarin syllable (including `jqxy` `v` aliases). */
    fun isStandardSyllable(raw: String): Boolean = raw in STANDARD_SYLLABLES

    /** Classifies [raw] in one pass against the active Rime syllable vocabulary. */
    fun analyze(
        raw: String,
        fuzzyPinyin: Boolean = true,
    ): Analysis {
        val len = raw.length
        if (len == 0) return NON_ASCII_ANALYSIS
        var hasVowel = false
        for (i in 0 until len) {
            val ch = raw[i]
            if (ch !in 'a'..'z') return NON_ASCII_ANALYSIS
            if (ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u' || ch == 'v') {
                hasVowel = true
            }
        }
        val canonicalCount = minStandardSyllableCount(raw)
        val isValidPinyin = if (canonicalCount != Int.MAX_VALUE) {
            true
        } else if (fuzzyPinyin) {
            isValidFullOrInProgress(raw, FUZZY_SYLLABLES, FUZZY_PREFIXES)
        } else {
            false
        }
        return Analysis(
            isAsciiLowercase = true,
            isValidPinyin = isValidPinyin,
            isPureAbbrev = isPureAbbrev(raw),
            hasVowel = hasVowel,
            canonicalSyllableCount = canonicalCount,
        )
    }

    /**
     * Minimum number of canonical Mandarin syllables ([STANDARD_SYLLABLES], plus
     * at most one optional trailing canonical prefix in [EXACT_PREFIXES]) needed
     * to cover [raw], or [Int.MAX_VALUE] when [raw] cannot be covered.
     */
    fun minStandardSyllableCount(raw: String): Int {
        val n = raw.length
        if (n == 0) return Int.MAX_VALUE
        for (i in 0 until n) {
            if (raw[i] !in 'a'..'z') return Int.MAX_VALUE
        }
        val dp = IntArray(n + 1) { Int.MAX_VALUE }
        dp[0] = 0
        for (i in 0 until n) {
            val cur = dp[i]
            if (cur == Int.MAX_VALUE) continue
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            for (end in i + 1..maxEnd) {
                if (raw.substring(i, end) in STANDARD_SYLLABLES && cur + 1 < dp[end]) {
                    dp[end] = cur + 1
                }
            }
        }
        var best = dp[n]
        val minTailStart = (n - MAX_SYLLABLE_LENGTH).coerceAtLeast(0)
        for (i in minTailStart until n) {
            val cur = dp[i]
            if (cur != Int.MAX_VALUE && cur + 1 < best && raw.substring(i, n) in EXACT_PREFIXES) {
                best = cur + 1
            }
        }
        return best
    }

    /**
     * True when [raw] segments completely into full Mandarin syllables
     * (canonical, plus fuzzy derivations when [fuzzyPinyin] is true) with no
     * dangling incomplete prefix.
     */
    fun isCompleteFullPinyin(
        raw: String,
        fuzzyPinyin: Boolean = true,
    ): Boolean {
        val n = raw.length
        if (n == 0) return false
        for (i in 0 until n) {
            if (raw[i] !in 'a'..'z') return false
        }
        val validSyllables = syllables(fuzzyPinyin)
        val dp = BooleanArray(n + 1)
        dp[0] = true
        for (i in 0 until n) {
            if (!dp[i]) continue
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            for (end in i + 1..maxEnd) {
                if (raw.substring(i, end) in validSyllables) {
                    dp[end] = true
                }
            }
        }
        return dp[n]
    }

    /**
     * True if [s] segments completely into [validSyllables], OR into zero or
     * more [validSyllables] followed by one valid trailing syllable prefix
     * (covering normal mid-word typing such as `zhon`, `wuson`, `nihaom`).
     */
    fun isValidFullOrInProgress(
        s: String,
        validSyllables: Set<String> = FUZZY_SYLLABLES,
        validPrefixes: Set<String> = FUZZY_PREFIXES,
    ): Boolean {
        val n = s.length
        val dp = BooleanArray(n + 1)
        dp[0] = true
        for (i in 0 until n) {
            if (!dp[i]) continue
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            for (end in i + 1..maxEnd) {
                val sub = s.substring(i, end)
                if (sub in validSyllables) {
                    dp[end] = true
                }
                if (end == n && sub in validPrefixes) {
                    return true
                }
            }
        }
        return dp[n]
    }

    /**
     * True when every letter is a valid initial (no `i`/`u`/`v`) and the string
     * contains no multi-character canonical Mandarin syllable — typical of
     * intentional initial abbreviations (`wsm`, `bzd`, `shj`, `zhr`, `xhs`).
     */
    fun isPureAbbrev(s: String): Boolean {
        val n = s.length
        for (i in 0 until n) {
            val c = s[i]
            if (c == 'i' || c == 'u' || c == 'v') return false
        }
        for (i in 0 until n) {
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            for (end in i + 2..maxEnd) {
                if (s.substring(i, end) in STANDARD_SYLLABLES) return false
            }
        }
        return true
    }

    private fun buildPrefixSet(syllables: Set<String>): Set<String> = buildSet(syllables.size * 2) {
        for (syl in syllables) {
            for (end in 1..syl.length) {
                add(syl.substring(0, end))
            }
        }
    }
}
