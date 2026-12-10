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

    /** Digit sequence -> every syllable with that keypad shape, in table order. */
    private val BY_DIGITS: Map<String, List<String>> = buildMap {
        for (syllable in SYLLABLES) {
            val key = digitsOf(syllable) ?: continue
            val existing = get(key)
            put(key, if (existing == null) listOf(syllable) else existing + syllable)
        }
    }

    private val MAX_SYLLABLE_DIGITS: Int = BY_DIGITS.keys.maxOfOrNull { it.length } ?: 1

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
     * Every pinyin spelling a digit string can produce, ordered by syllable
     * count (fewest first) so the shortest reading is the default candidate.
     */
    fun spellings(digits: String, limit: Int = 16): List<String> {
        if (digits.isEmpty() || digits.any { it !in '2'..'9' }) return emptyList()
        val results = ArrayList<String>(limit)
        val seen = HashSet<String>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<Pair<Int, String>>()
        queue.addLast(0 to "")
        var expanded = 0
        while (queue.isNotEmpty() && results.size < limit && expanded < MAX_NODES) {
            val (index, acc) = queue.removeFirst()
            if (!visited.add("$index|$acc")) continue
            expanded++
            if (index == digits.length) {
                if (acc.isNotEmpty() && seen.add(acc)) results += acc
                continue
            }
            val maxLength = minOf(MAX_SYLLABLE_DIGITS, digits.length - index)
            for (length in 1..maxLength) {
                val syllables = BY_DIGITS[digits.substring(index, index + length)] ?: continue
                for (syllable in syllables) {
                    queue.addLast((index + length) to (acc + syllable))
                }
            }
        }
        return results
    }

    /**
     * Best-effort expansion for a buffer that is still being typed: the
     * complete spellings when the whole buffer segments, otherwise the longest
     * syllable-complete prefix. Each reading carries how many digits it covers
     * so the caller can keep the unfinished tail after a commit.
     *
     * A single digit has no syllable of its own for most keys (`4` can only be
     * `g`, `h` or `i`), so its letters are offered as one-letter readings. rime
     * ships `abbrev` + `initials`, so `g`, `j`, `p` or `w` still produce
     * abbreviation candidates instead of leaving the key looking dead.
     */
    fun readings(digits: String, limit: Int = 16): List<Pair<String, Int>> {
        if (digits.isEmpty() || digits.any { it !in '2'..'9' }) return emptyList()
        val full = spellings(digits, limit)
        if (full.isNotEmpty()) return full.map { it to digits.length }
        for (cut in digits.length - 1 downTo 1) {
            val partial = spellings(digits.substring(0, cut), limit)
            if (partial.isNotEmpty()) return partial.map { it to cut }
        }
        if (digits.length == 1) {
            // Real one-letter syllables first (`a`/`e`/`o`), then the rest of
            // the key's letters so every digit key answers with something.
            val syllables = BY_DIGITS[digits].orEmpty()
            val letters = KEY_LETTERS[digits[0]].orEmpty()
            return (syllables + letters.filter { it !in syllables })
                .distinct()
                .take(limit)
                .map { it to 1 }
        }
        return emptyList()
    }
}