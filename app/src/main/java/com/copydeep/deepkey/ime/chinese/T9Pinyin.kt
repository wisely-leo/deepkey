package com.copydeep.deepkey.ime.chinese

/**
 * Digit -> pinyin expansion for the nine-key grid.
 *
 * Every pinyin syllable is mapped to the phone-keypad digits of its letters
 * (`abc`=2 … `wxyz`=9), so a digit string such as `726` can be segmented back
 * into syllable spellings (`san`, `ran`, `sao`, …). Spellings are handed to the
 * rime engine verbatim: multi-syllable inputs are concatenated because rime
 * re-segments them itself.
 */
object T9Pinyin {

    /** Standard Hanyu Pinyin syllables without tones (ü written as `v`). */
    private const val SYLLABLE_DATA =
        "a ai an ang ao " +
            "ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu " +
            "ca cai can cang cao ce cen ceng cha chai chan chang chao che chen " +
            "cheng chi chong chou chu chua chuai chuan chuang chui chun chuo ci " +
            "cong cou cu cuan cui cun cuo " +
            "da dai dan dang dao de dei den deng di dia dian diao die ding diu " +
            "dong dou du duan dui dun duo " +
            "e ei en eng er " +
            "fa fan fang fei fen feng fo fou fu " +
            "ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan " +
            "guang gui gun guo " +
            "ha hai han hang hao he hei hen heng hong hou hu hua huai huan " +
            "huang hui hun huo " +
            "ji jia jian jiang jiao jie jin jing jiong jiu ju juan jue jun " +
            "ka kai kan kang kao ke kei ken keng kong kou ku kua kuai kuan " +
            "kuang kui kun kuo " +
            "la lai lan lang lao le lei leng li lia lian liang liao lie lin " +
            "ling liu lo long lou lu luan lue luo lv lve " +
            "ma mai man mang mao me mei men meng mi mian miao mie min ming " +
            "miu mo mou mu " +
            "na nai nan nang nao ne nei nen neng ni nian niang niao nie nin " +
            "ning niu nong nou nu nuan nue nuo nv nve " +
            "o ou " +
            "pa pai pan pang pao pei pen peng pi pian piao pie pin ping po " +
            "pou pu " +
            "qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun " +
            "ran rang rao re ren reng ri rong rou ru rua ruan rui run ruo " +
            "sa sai san sang sao se sen seng sha shai shan shang shao she " +
            "shei shen sheng shi shou shu shua shuai shuan shuang shui shun " +
            "shuo si song sou su suan sui sun suo " +
            "ta tai tan tang tao te teng ti tian tiao tie ting tong tou tu " +
            "tuan tui tun tuo " +
            "wa wai wan wang wei wen weng wo wu " +
            "xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun " +
            "ya yan yang yao ye yi yin ying yo yong you yu yuan yue yun " +
            "za zai zan zang zao ze zei zen zeng zha zhai zhan zhang zhao " +
            "zhe zhen zheng zhi zhong zhou zhu zhua zhuai zhuan zhuang zhui " +
            "zhun zhuo zi zong zou zu zuan zui zun zuo"

    private val SYLLABLES: List<String> = SYLLABLE_DATA.trim().split(" ")

    private val SYLLABLE_SET: Set<String> = SYLLABLES.toHashSet()

    private val MAX_SYLLABLE_LETTERS: Int = SYLLABLES.maxOfOrNull { it.length } ?: 6

    /** First letters of every syllable, so a lone pending key still reads as pinyin. */
    private val SYLLABLE_INITIALS: Set<Char> = SYLLABLES.mapTo(HashSet()) { it[0] }

    /** Digit sequence -> every syllable with that keypad shape, in table order. */
    private val BY_DIGITS: Map<String, List<String>> = buildMap {
        for (syllable in SYLLABLES) {
            val key = digitsOf(syllable) ?: continue
            val existing = get(key)
            put(key, if (existing == null) listOf(syllable) else existing + syllable)
        }
    }

    private val MAX_SYLLABLE_DIGITS: Int = BY_DIGITS.keys.maxOfOrNull { it.length } ?: 1

    /** Every prefix of every syllable, so an unfinished tail still reads as pinyin. */
    private val SYLLABLE_PREFIXES: Set<String> = buildSet {
        for (syllable in SYLLABLES) {
            for (length in 1..syllable.length) add(syllable.substring(0, length))
        }
    }

    private const val MAX_NODES = 2048
    /** Letters carried by each keypad digit, in keypad order (`4` → `g h i`). */
    private val KEY_LETTERS: Map<Char, List<String>> = buildMap {
        for (letter in 'a'..'z') {
            val digit = digitOf(letter) ?: continue
            put(digit, get(digit).orEmpty() + letter.toString())
        }
    }

    /** Keypad digit for one letter, or null for anything outside `a`–`z`. */
    fun digitOf(letter: Char): Char? = when (letter.lowercaseChar()) {
        in 'a'..'c' -> '2'
        in 'd'..'f' -> '3'
        in 'g'..'i' -> '4'
        in 'j'..'l' -> '5'
        in 'm'..'o' -> '6'
        in 'p'..'s' -> '7'
        in 't'..'v' -> '8'
        in 'w'..'z' -> '9'
        else -> null
    }

    /** Digit sequence for [text], or null when it holds a non-letter. */
    fun digitsOf(text: String): String? {
        if (text.isEmpty()) return null
        val out = StringBuilder(text.length)
        for (ch in text) out.append(digitOf(ch) ?: return null)
        return out.toString()
    }

    /**
     * One way to read the digit buffer.
     *
     * [spelling] is what rime receives (syllables concatenated); [display] is
     * what the reading row shows, with `'` between syllables so users can tell
     * where one syllable ends and the next begins (`pan'zi` instead of `panzi`).
     * [digits] is how many keys the reading covers; a still-unfinished tail is
     * appended to [display] and kept in the buffer after a commit.
     *
     * [usable] is false for the raw-key fallback used when no syllable prefix
     * matches at all: the row must still answer the key press, but there is no
     * pinyin to hand to rime.
     */
    data class Reading(
        val spelling: String,
        val display: String,
        val digits: Int,
        val usable: Boolean = true,
    )

    /**
     * Best place to force a syllable break in a run of pinyin letters, or null
     * when no useful split exists.
     *
     * A split where both sides are complete syllables wins (`xian` → `xi|an`);
     * otherwise the longest complete-syllable head that leaves a possible
     * syllable tail is used (`fan|g` for `fang`). Callers pass plain spellings:
     * a string that already carries a separator has no automatic split.
     */
    fun syllableBreakIndex(letters: String): Int? {
        if (letters.length < 2) return null
        var fallback: Int? = null
        for (index in 1 until letters.length) {
            if (letters.substring(0, index) !in SYLLABLE_SET) continue
            val tail = letters.substring(index)
            if (tail in SYLLABLE_SET) return index
            if (fallback == null && tail in SYLLABLE_PREFIXES) fallback = index
        }
        return fallback
    }

    /**
     * Separates the syllables of a plain pinyin string with `'` (`nihao` →
     * `ni'hao`), so the marked text the keyboard writes into the editor reads
     * the same way as the nine-key reading row.
     *
     * A complete segmentation always wins and costs nothing. A lone letter may
     * stand in for the syllable still being typed, so the buffer keeps its
     * separators while it is unfinished:
     *
     *  - `ni'h`      → `ni` + pending `h`
     *  - `ni'hao'm`  → `ni` + `hao` + pending `m`
     *  - `ni'h'ma`   → `ni` + pending `h` + `ma`
     *
     * Two pending letters in a row are not pinyin (`abc`), so that buffer is
     * returned untouched. Only Chinese input calls this; English typing never
     * reaches it.
     */
    fun segmentSpelling(letters: String): String {
        if (letters.length <= 1) return letters
        if (letters.any { it !in 'a'..'z' }) return letters
        val length = letters.length
        // best[end][lastPending] keeps the split per end position and per
        // whether its final segment was a lone pending letter.
        val best = Array(length + 1) { arrayOfNulls<Split>(2) }
        best[0][0] = Split("", 0, 0)
        for (start in 0 until length) {
            for (lastPending in 0..1) {
                val base = best[start][lastPending] ?: continue
                val maxLength = minOf(MAX_SYLLABLE_LETTERS, length - start)
                for (pieceLength in 1..maxLength) {
                    val end = start + pieceLength
                    val piece = letters.substring(start, end)
                    val complete = piece in SYLLABLE_SET
                    // A single letter answers for the unfinished syllable, but
                    // never right after another pending letter.
                    val pending = !complete &&
                        pieceLength == 1 &&
                        piece[0] in SYLLABLE_INITIALS &&
                        lastPending == 0
                    if (!complete && !pending) continue
                    val text = if (base.text.isEmpty()) piece else base.text + "'" + piece
                    val candidate = Split(
                        text = text,
                        cost = base.cost + if (complete) 0 else 1,
                        segments = base.segments + 1,
                    )
                    val slot = if (pending) 1 else 0
                    val existing = best[end][slot]
                    if (existing == null ||
                        candidate.cost < existing.cost ||
                        (candidate.cost == existing.cost && candidate.segments < existing.segments)
                    ) {
                        best[end][slot] = candidate
                    }
                }
            }
        }
        val done = listOfNotNull(best[length][0], best[length][1])
        val split = done.minWithOrNull(
            compareBy<Split> { it.cost }.thenBy { it.segments },
        )
        return split?.text ?: letters
    }

    private data class Split(
        val text: String,
        /** How many lone pending letters the split needed; fewer is better. */
        val cost: Int,
        val segments: Int,
    )

    private data class Pending(
        val index: Int,
        val spelling: String,
        val syllables: List<String>,
    )

    /**
     * Every syllable segmentation a digit string can produce, ordered by
     * syllable count (fewest first) so the shortest reading is the default.
     */
    private fun expandSegments(digits: String, limit: Int): List<List<String>> {
        if (digits.isEmpty() || digits.any { it !in '2'..'9' }) return emptyList()
        val results = ArrayList<List<String>>(limit)
        val seen = HashSet<String>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<Pending>()
        queue.addLast(Pending(0, "", emptyList()))
        var expanded = 0
        while (queue.isNotEmpty() && results.size < limit && expanded < MAX_NODES) {
            val node = queue.removeFirst()
            val visitKey = buildString {
                append(node.index)
                append('|')
                for (syllable in node.syllables) {
                    append(syllable)
                    append('\'')
                }
            }
            if (!visited.add(visitKey)) continue
            expanded++
            if (node.index == digits.length) {
                val display = node.syllables.joinToString("'")
                if (display.isNotEmpty() && seen.add(display)) results += node.syllables
                continue
            }
            val maxLength = minOf(MAX_SYLLABLE_DIGITS, digits.length - node.index)
            for (length in 1..maxLength) {
                val syllables =
                    BY_DIGITS[digits.substring(node.index, node.index + length)] ?: continue
                for (syllable in syllables) {
                    queue.addLast(
                        Pending(
                            index = node.index + length,
                            spelling = node.spelling + syllable,
                            syllables = node.syllables + syllable,
                        ),
                    )
                }
            }
        }
        return results
    }

    /**
     * Every pinyin spelling a digit string can produce, ordered by syllable
     * count (fewest first) so the shortest reading is the default candidate.
     * Different segmentations of the same spelling (`xian` / `xi'an`) collapse
     * to one entry here; [composingReadings] keeps both for the reading row.
     */
    fun spellings(digits: String, limit: Int = 16): List<String> {
        val out = LinkedHashSet<String>()
        for (segments in expandSegments(digits, limit)) {
            out += segments.joinToString("")
            if (out.size >= limit) break
        }
        return out.toList()
    }

    /**
     * Best-effort expansion for a buffer that is still being typed: the
     * complete readings when the whole buffer segments, otherwise the longest
     * syllable-complete prefix. Each reading carries how many digits it covers
     * so the caller can keep the unfinished tail after a commit. The tail is
     * never drawn: digits belong to the numeric nine-key layout, so the pinyin
     * row only ever shows letters.
     *
     * A single digit has no syllable of its own for most keys (`4` can only be
     * `g`, `h` or `i`), so its letters are offered as one-letter readings. rime
     * ships `abbrev` + `initials`, so `g`, `j`, `p` or `w` still produce
     * abbreviation candidates instead of leaving the key looking dead.
     *
     * When not even the first key starts a syllable, the buffer is answered
     * with the letters of the pressed keys (`77` → `pp`), never with digits.
     */
    fun composingReadings(digits: String, limit: Int = 16): List<Reading> {
        if (digits.isEmpty() || digits.any { it !in '2'..'9' }) return emptyList()
        val full = expandSegments(digits, limit)
        if (full.isNotEmpty()) {
            return full.map { segments ->
                Reading(
                    spelling = segments.joinToString(""),
                    display = segments.joinToString("'"),
                    digits = digits.length,
                )
            }
        }
        for (cut in digits.length - 1 downTo 1) {
            val partial = expandSegments(digits.substring(0, cut), limit)
            if (partial.isNotEmpty()) {
                // The complete prefix is read as pinyin and still produces
                // candidates; the pending keys are appended as their letters
                // (`4267` → `gao'p`) so every tap answers visibly without
                // putting digits in the pinyin row.
                val tail = keyLetters(digits.substring(cut))
                return partial.map { segments ->
                    Reading(
                        spelling = segments.joinToString(""),
                        display = segments.joinToString("'") + "'" + tail,
                        digits = cut,
                    )
                }
            }
        }
        if (digits.length == 1) {
            // Real one-letter syllables first (`a`/`e`/`o`), then the rest of
            // the key's letters so every digit key answers with something.
            val syllables = BY_DIGITS[digits].orEmpty()
            val letters = KEY_LETTERS[digits[0]].orEmpty()
            return (syllables + letters.filter { it !in syllables })
                .distinct()
                .take(limit)
                .map { Reading(spelling = it, display = it, digits = 1) }
        }
        // No syllable anywhere: answer with one letter per key (keypad order)
        // so the row shows letters and rime can still match abbreviations.
        val letters = keyLetters(digits)
        if (letters.isEmpty()) return emptyList()
        return listOf(Reading(spelling = letters, display = letters, digits = digits.length))
    }

    /** One letter per key, in keypad order (`726` → `san` style fallback). */
    private fun keyLetters(digits: String): String = buildString(digits.length) {
        for (digit in digits) {
            KEY_LETTERS[digit]?.firstOrNull()?.let(::append)
        }
    }

    /**
     * Pair form kept for callers/tests that only need the rime spelling and
     * the number of digits it covers. [composingReadings] also exposes the
     * apostrophe-segmented display and the letter fallback.
     */
    fun readings(digits: String, limit: Int = 16): List<Pair<String, Int>> =
        composingReadings(digits, limit)
            .filter { it.usable }
            .distinctBy { it.spelling }
            .map { it.spelling to it.digits }
}