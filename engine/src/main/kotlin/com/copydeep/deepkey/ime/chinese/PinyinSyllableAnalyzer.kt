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
    private const val ALPHABET = 26

    const val FLAG_STANDARD: Int = 1
    const val FLAG_FUZZY: Int = 2
    const val FLAG_EXACT_PREFIX: Int = 4
    const val FLAG_FUZZY_PREFIX: Int = 8

    /** Compact 26-way flat ASCII Trie built once from standard + fuzzy syllables. */
    private class SyllableTrie(
        val children: ShortArray,
        val flags: ByteArray,
    )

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

    private val trie: SyllableTrie by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildTrie()
    }

    fun syllables(fuzzyPinyin: Boolean): Set<String> =
        if (fuzzyPinyin) FUZZY_SYLLABLES else STANDARD_SYLLABLES

    fun prefixes(fuzzyPinyin: Boolean): Set<String> =
        if (fuzzyPinyin) FUZZY_PREFIXES else EXACT_PREFIXES

    /** Advances from [node] by lowercase ASCII [ch], returning `-1` when no edge exists. */
    fun trieStep(node: Int, ch: Char): Int {
        val idx = ch - 'a'
        if (idx !in 0 until ALPHABET) return -1
        return trie.children[node * ALPHABET + idx].toInt()
    }

    /** Returns the bitmask of `FLAG_*` bits for a valid trie [node]. */
    fun trieFlags(node: Int): Int = trie.flags[node].toInt()

    /** True when `s[start until end]` is a canonical Mandarin syllable. */
    fun isStandardSlice(s: String, start: Int, end: Int): Boolean {
        val len = end - start
        if (len <= 0 || len > MAX_SYLLABLE_LENGTH) return false
        val children = trie.children
        var node = 0
        for (i in start until end) {
            val idx = s[i] - 'a'
            if (idx !in 0 until ALPHABET) return false
            node = children[node * ALPHABET + idx].toInt()
            if (node < 0) return false
        }
        return (trie.flags[node].toInt() and FLAG_STANDARD) != 0
    }

    /** True when `chars[start until end]` is a canonical Mandarin syllable. */
    fun isStandardChars(chars: CharArray, start: Int, end: Int): Boolean {
        val len = end - start
        if (len <= 0 || len > MAX_SYLLABLE_LENGTH) return false
        val children = trie.children
        var node = 0
        for (i in start until end) {
            val idx = chars[i] - 'a'
            if (idx !in 0 until ALPHABET) return false
            node = children[node * ALPHABET + idx].toInt()
            if (node < 0) return false
        }
        return (trie.flags[node].toInt() and FLAG_STANDARD) != 0
    }

    /**
     * True when `s[rawStart until rawEnd]` with the single character at
     * [deletedRawPos] skipped is a canonical Mandarin syllable.
     */
    fun isStandardWithDeletedChar(
        s: String,
        rawStart: Int,
        rawEnd: Int,
        deletedRawPos: Int,
    ): Boolean {
        val children = trie.children
        var node = 0
        var count = 0
        for (i in rawStart until rawEnd) {
            if (i == deletedRawPos) continue
            val idx = s[i] - 'a'
            if (idx !in 0 until ALPHABET) return false
            node = children[node * ALPHABET + idx].toInt()
            if (node < 0) return false
            count++
        }
        return count > 0 && (trie.flags[node].toInt() and FLAG_STANDARD) != 0
    }

    /** True when `s[start until end]` is a valid syllable prefix under [fuzzyPinyin]. */
    fun isPrefixSlice(s: String, start: Int, end: Int, fuzzyPinyin: Boolean): Boolean {
        val len = end - start
        if (len <= 0 || len > MAX_SYLLABLE_LENGTH) return false
        val children = trie.children
        var node = 0
        for (i in start until end) {
            val idx = s[i] - 'a'
            if (idx !in 0 until ALPHABET) return false
            node = children[node * ALPHABET + idx].toInt()
            if (node < 0) return false
        }
        val mask = if (fuzzyPinyin) FLAG_FUZZY_PREFIX else FLAG_EXACT_PREFIX
        return (trie.flags[node].toInt() and mask) != 0
    }

    /** True when [raw] is a single canonical Mandarin syllable (including `jqxy` `v` aliases). */
    fun isStandardSyllable(raw: String): Boolean = isStandardSlice(raw, 0, raw.length)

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
            isValidFullOrInProgressTrie(raw, fuzzyPinyin = true)
        } else {
            false
        }
        val pureAbbrev = if (isValidPinyin && len > 3) false else isPureAbbrev(raw)
        return Analysis(
            isAsciiLowercase = true,
            isValidPinyin = isValidPinyin,
            isPureAbbrev = pureAbbrev,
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
        val t = trie
        val children = t.children
        val flags = t.flags
        val dp = IntArray(n + 1) { Int.MAX_VALUE }
        dp[0] = 0
        var best = Int.MAX_VALUE
        for (i in 0 until n) {
            val cur = dp[i]
            if (cur == Int.MAX_VALUE) continue
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            var node = 0
            for (end in i + 1..maxEnd) {
                node = children[node * ALPHABET + (raw[end - 1] - 'a')].toInt()
                if (node < 0) break
                val f = flags[node].toInt()
                if ((f and FLAG_STANDARD) != 0 && cur + 1 < dp[end]) {
                    dp[end] = cur + 1
                }
                if (end == n && (f and FLAG_EXACT_PREFIX) != 0 && cur + 1 < best) {
                    best = cur + 1
                }
            }
        }
        return if (dp[n] < best) dp[n] else best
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
        val t = trie
        val children = t.children
        val flags = t.flags
        val sylMask = if (fuzzyPinyin) FLAG_FUZZY else FLAG_STANDARD
        val dp = BooleanArray(n + 1)
        dp[0] = true
        for (i in 0 until n) {
            if (!dp[i]) continue
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            var node = 0
            for (end in i + 1..maxEnd) {
                node = children[node * ALPHABET + (raw[end - 1] - 'a')].toInt()
                if (node < 0) break
                if ((flags[node].toInt() and sylMask) != 0) {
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
        if (validSyllables === FUZZY_SYLLABLES && validPrefixes === FUZZY_PREFIXES) {
            return isValidFullOrInProgressTrie(s, fuzzyPinyin = true)
        }
        if (validSyllables === STANDARD_SYLLABLES && validPrefixes === EXACT_PREFIXES) {
            return isValidFullOrInProgressTrie(s, fuzzyPinyin = false)
        }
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

    private fun isValidFullOrInProgressTrie(s: String, fuzzyPinyin: Boolean): Boolean {
        val n = s.length
        val t = trie
        val children = t.children
        val flags = t.flags
        val sylMask = if (fuzzyPinyin) FLAG_FUZZY else FLAG_STANDARD
        val preMask = if (fuzzyPinyin) FLAG_FUZZY_PREFIX else FLAG_EXACT_PREFIX
        val dp = BooleanArray(n + 1)
        dp[0] = true
        for (i in 0 until n) {
            if (!dp[i]) continue
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            var node = 0
            for (end in i + 1..maxEnd) {
                val idx = s[end - 1] - 'a'
                if (idx !in 0 until ALPHABET) break
                node = children[node * ALPHABET + idx].toInt()
                if (node < 0) break
                val f = flags[node].toInt()
                if ((f and sylMask) != 0) {
                    dp[end] = true
                }
                if (end == n && (f and preMask) != 0) {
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
        val t = trie
        val children = t.children
        val flags = t.flags
        for (i in 0 until n) {
            val maxEnd = (i + MAX_SYLLABLE_LENGTH).coerceAtMost(n)
            var node = 0
            for (end in i + 1..maxEnd) {
                val idx = s[end - 1] - 'a'
                if (idx !in 0 until ALPHABET) break
                node = children[node * ALPHABET + idx].toInt()
                if (node < 0) break
                if (end - i >= 2 && (flags[node].toInt() and FLAG_STANDARD) != 0) return false
            }
        }
        return true
    }

    private fun buildTrie(): SyllableTrie {
        // Upper bound on nodes across ~500 short pinyin syllables is < 1,200.
        var capacity = 1280
        var children = ShortArray(capacity * ALPHABET) { -1 }
        var flags = ByteArray(capacity)
        var nodeCount = 1

        fun ensureCapacity(needed: Int) {
            if (needed <= capacity) return
            val nextCap = capacity * 2
            val nextChildren = ShortArray(nextCap * ALPHABET) { -1 }
            children.copyInto(nextChildren)
            val nextFlags = ByteArray(nextCap)
            flags.copyInto(nextFlags)
            children = nextChildren
            flags = nextFlags
            capacity = nextCap
        }

        fun insert(syl: String, endFlag: Int, prefixFlag: Int) {
            var node = 0
            for (i in 0 until syl.length) {
                val idx = syl[i] - 'a'
                if (idx !in 0 until ALPHABET) return
                val edge = node * ALPHABET + idx
                var next = children[edge].toInt()
                if (next < 0) {
                    ensureCapacity(nodeCount + 1)
                    next = nodeCount++
                    children[edge] = next.toShort()
                }
                node = next
                flags[node] = (flags[node].toInt() or prefixFlag).toByte()
            }
            flags[node] = (flags[node].toInt() or endFlag).toByte()
        }

        for (syl in STANDARD_SYLLABLES) {
            insert(syl, FLAG_STANDARD, FLAG_EXACT_PREFIX)
        }
        for (syl in FUZZY_SYLLABLES) {
            insert(syl, FLAG_FUZZY, FLAG_FUZZY_PREFIX)
        }
        return SyllableTrie(
            children = children.copyOf(nodeCount * ALPHABET),
            flags = flags.copyOf(nodeCount),
        )
    }

    private fun buildPrefixSet(syllables: Set<String>): Set<String> = buildSet(syllables.size * 2) {
        for (syl in syllables) {
            for (end in 1..syl.length) {
                add(syl.substring(0, end))
            }
        }
    }
}
