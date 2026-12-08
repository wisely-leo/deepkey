package com.copydeep.deepkey.ime.chinese

/**
 * Temporary full-pinyin engine used to validate composing, the candidate bar
 * and commit rules without native code. It is deliberately small and
 * deterministic; the librime-backed engine replaces it behind [ChineseEngine].
 */
class FakeChineseEngine : ChineseEngine {

    private var buffer = ""
    private var state: ComposingState? = null

    override val composing: ComposingState?
        get() = state

    override fun input(letter: Char): ComposingState? {
        val lower = letter.lowercaseChar()
        if (lower !in 'a'..'z') return state
        if (buffer.length >= MAX_BUFFER) return state
        buffer += lower
        return update()
    }

    override fun backspace(): ComposingState? {
        if (buffer.isEmpty()) return null
        buffer = buffer.dropLast(1)
        return update()
    }

    override fun select(index: Int): CandidateSelection? {
        val candidate = candidatesFor(buffer).getOrNull(index) ?: return null
        reset()
        return CandidateSelection(candidate, null)
    }

    override fun commit(): String? {
        if (buffer.isEmpty()) return null
        val text = candidatesFor(buffer).firstOrNull() ?: buffer
        reset()
        return text
    }

    override fun restore(buffer: String): ComposingState? {
        reset()
        var current: ComposingState? = null
        for (letter in buffer) current = input(letter)
        return current
    }

    override fun reset() {
        buffer = ""
        state = null
    }

    private fun update(): ComposingState? {
        if (buffer.isEmpty()) {
            state = null
            return null
        }
        val candidates = candidatesFor(buffer)
        return ComposingState(buffer, candidates).also { state = it }
    }

    private fun candidatesFor(prefix: String): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val exact = LinkedHashSet<String>()
        val prefixed = LinkedHashSet<String>()
        for (entry in ENTRIES) {
            when {
                entry.pinyin == prefix -> exact += entry.word
                entry.pinyin.startsWith(prefix) -> prefixed += entry.word
            }
        }
        prefixed.removeAll(exact)
        return (exact + prefixed).take(MAX_CANDIDATES)
    }

    private data class Entry(val pinyin: String, val word: String)

    private companion object {
        const val MAX_CANDIDATES = 12
        const val MAX_BUFFER = 32

        /** Ordered by rough frequency within each pinyin. */
        val ENTRIES = listOf(
            Entry("ni", "你"),
            Entry("ni", "呢"),
            Entry("ni", "泥"),
            Entry("ni", "拟"),
            Entry("ni", "逆"),
            Entry("ni", "倪"),
            Entry("ni", "尼"),
            Entry("ni", "腻"),
            Entry("hao", "好"),
            Entry("hao", "号"),
            Entry("hao", "浩"),
            Entry("hao", "豪"),
            Entry("hao", "毫"),
            Entry("hao", "耗"),
            Entry("hao", "郝"),
            Entry("wo", "我"),
            Entry("wo", "窝"),
            Entry("wo", "握"),
            Entry("wo", "卧"),
            Entry("wo", "涡"),
            Entry("shi", "是"),
            Entry("shi", "时"),
            Entry("shi", "事"),
            Entry("shi", "十"),
            Entry("shi", "使"),
            Entry("shi", "世"),
            Entry("shi", "市"),
            Entry("shi", "式"),
            Entry("shi", "识"),
            Entry("shi", "实"),
            Entry("shi", "师"),
            Entry("shi", "诗"),
            Entry("shi", "始"),
            Entry("shi", "士"),
            Entry("shi", "示"),
            Entry("de", "的"),
            Entry("de", "得"),
            Entry("de", "地"),
            Entry("de", "德"),
            Entry("de", "底"),
            Entry("zai", "在"),
            Entry("zai", "再"),
            Entry("zai", "载"),
            Entry("zai", "灾"),
            Entry("you", "有"),
            Entry("you", "又"),
            Entry("you", "由"),
            Entry("you", "友"),
            Entry("you", "右"),
            Entry("you", "油"),
            Entry("you", "游"),
            Entry("you", "优"),
            Entry("ren", "人"),
            Entry("ren", "认"),
            Entry("ren", "任"),
            Entry("ren", "忍"),
            Entry("ren", "仁"),
            Entry("zhe", "这"),
            Entry("zhe", "着"),
            Entry("zhe", "者"),
            Entry("zhe", "折"),
            Entry("zhe", "哲"),
            Entry("zhong", "中"),
            Entry("zhong", "种"),
            Entry("zhong", "重"),
            Entry("zhong", "众"),
            Entry("zhong", "钟"),
            Entry("guo", "国"),
            Entry("guo", "过"),
            Entry("guo", "果"),
            Entry("guo", "锅"),
            Entry("guo", "郭"),
            Entry("da", "大"),
            Entry("da", "打"),
            Entry("da", "达"),
            Entry("da", "答"),
            Entry("da", "搭"),
            Entry("xue", "学"),
            Entry("xue", "雪"),
            Entry("xue", "血"),
            Entry("xue", "穴"),
            Entry("sheng", "生"),
            Entry("sheng", "声"),
            Entry("sheng", "省"),
            Entry("sheng", "胜"),
            Entry("sheng", "升"),
            Entry("shang", "上"),
            Entry("shang", "商"),
            Entry("shang", "伤"),
            Entry("shang", "尚"),
            Entry("xia", "下"),
            Entry("xia", "夏"),
            Entry("xia", "吓"),
            Entry("xia", "虾"),
            Entry("lai", "来"),
            Entry("lai", "赖"),
            Entry("lai", "莱"),
            Entry("qu", "去"),
            Entry("qu", "取"),
            Entry("qu", "区"),
            Entry("qu", "曲"),
            Entry("qu", "趣"),
            Entry("kan", "看"),
            Entry("kan", "刊"),
            Entry("kan", "砍"),
            Entry("shuo", "说"),
            Entry("shuo", "硕"),
            Entry("hua", "话"),
            Entry("hua", "花"),
            Entry("hua", "化"),
            Entry("hua", "画"),
            Entry("hua", "华"),
            Entry("jian", "见"),
            Entry("jian", "件"),
            Entry("jian", "间"),
            Entry("jian", "建"),
            Entry("jian", "简"),
            Entry("jian", "减"),
            Entry("xie", "谢"),
            Entry("xie", "些"),
            Entry("xie", "写"),
            Entry("xie", "鞋"),
            Entry("xie", "协"),
            Entry("qing", "请"),
            Entry("qing", "清"),
            Entry("qing", "情"),
            Entry("qing", "轻"),
            Entry("qing", "青"),
            Entry("wen", "问"),
            Entry("wen", "文"),
            Entry("wen", "闻"),
            Entry("wen", "稳"),
            Entry("ming", "名"),
            Entry("ming", "明"),
            Entry("ming", "命"),
            Entry("ming", "鸣"),
            Entry("tian", "天"),
            Entry("tian", "田"),
            Entry("tian", "甜"),
            Entry("tian", "填"),
            Entry("di", "第"),
            Entry("di", "低"),
            Entry("di", "弟"),
            Entry("fang", "方"),
            Entry("fang", "放"),
            Entry("fang", "房"),
            Entry("fang", "防"),
            Entry("shui", "水"),
            Entry("shui", "谁"),
            Entry("shui", "睡"),
            Entry("shui", "税"),
            Entry("chi", "吃"),
            Entry("chi", "迟"),
            Entry("chi", "持"),
            Entry("chi", "池"),
            Entry("he", "和"),
            Entry("he", "喝"),
            Entry("he", "河"),
            Entry("he", "合"),
            Entry("he", "盒"),
            Entry("xiang", "想"),
            Entry("xiang", "向"),
            Entry("xiang", "象"),
            Entry("xiang", "相"),
            Entry("zhidao", "知道"),
            Entry("juede", "觉得"),
            Entry("xuyao", "需要"),
            Entry("keyi", "可以"),
            Entry("buneng", "不能"),
            Entry("yige", "一个"),
            Entry("zhege", "这个"),
            Entry("nage", "那个"),
            Entry("nihao", "你好"),
            Entry("xiexie", "谢谢"),
            Entry("zaijian", "再见"),
            Entry("zhongguo", "中国"),
            Entry("xuexi", "学习"),
            Entry("pengyou", "朋友"),
            Entry("women", "我们"),
            Entry("tamen", "他们"),
            Entry("shenme", "什么"),
            Entry("weishenme", "为什么"),
            Entry("duibuqi", "对不起"),
            Entry("meiguanxi", "没关系"),
            Entry("shijie", "世界"),
            Entry("gongzuo", "工作"),
            Entry("shenghuo", "生活"),
            Entry("dianhua", "电话"),
            Entry("shouji", "手机"),
            Entry("diannao", "电脑"),
            Entry("beijing", "北京"),
            Entry("shanghai", "上海"),
            Entry("xianzai", "现在"),
            Entry("mingtian", "明天"),
            Entry("jintian", "今天"),
            Entry("zuotian", "昨天"),
            Entry("shengri", "生日"),
            Entry("kuaile", "快乐"),
            Entry("gongxi", "恭喜"),
            Entry("fuwu", "服务"),
            Entry("zixun", "咨询"),
            Entry("baojia", "报价"),
        )
    }
}
