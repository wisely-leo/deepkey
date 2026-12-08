package com.copydeep.deepkey.keyboard

/**
 * Chinese (Simplified Pinyin) long-press tone vowels and punctuation variants.
 * Straight apostrophe `'` is used as the primary key face with curly variants
 * in the long-press row.
 */
object ChineseAccentRows {
    val all: Map<String, AccentRow> = mapOf(
        // letters
        "e" to AccentRow(anchor = "ē", right = listOf("é", "ě", "è")),
        "E" to AccentRow(anchor = "Ē", right = listOf("É", "Ě", "È")),
        "u" to AccentRow(anchor = "ù", left = listOf("ū", "ú", "ǔ")),
        "U" to AccentRow(anchor = "Ù", left = listOf("Ū", "Ú", "Ǔ")),
        "i" to AccentRow(anchor = "ì", left = listOf("ī", "í", "ǐ")),
        "I" to AccentRow(anchor = "Ì", left = listOf("Ī", "Í", "Ǐ")),
        "o" to AccentRow(anchor = "ò", left = listOf("ō", "ó", "ǒ")),
        "O" to AccentRow(anchor = "Ò", left = listOf("Ō", "Ó", "Ǒ")),
        "a" to AccentRow(anchor = "ā", right = listOf("á", "ǎ", "à")),
        "A" to AccentRow(anchor = "Ā", right = listOf("Á", "Ǎ", "À")),
        "v" to AccentRow(anchor = "ü", right = listOf("ǖ", "ǘ", "ǚ", "ǜ")),
        "V" to AccentRow(anchor = "Ü", right = listOf("Ǖ", "Ǘ", "Ǚ", "Ǜ")),
        // numbers
        "1" to AccentRow(anchor = "1", right = listOf("一", "壹", "１", "①", "⑴", "⒈", "❶", "㊀", "㈠")),
        "2" to AccentRow(anchor = "2", left = listOf("贰"), right = listOf("二", "２", "②", "⑵", "⒉", "❷", "㊁", "㈡")),
        "3" to AccentRow(anchor = "3", left = listOf("③", "叁"), right = listOf("三", "３", "⑶", "⒊", "❸", "㊂", "㈢")),
        "4" to AccentRow(anchor = "4", left = listOf("⒋", "④", "肆"), right = listOf("四", "４", "⑷", "❹", "㊃", "㈣")),
        "5" to AccentRow(anchor = "5", left = listOf("㊄", "⒌", "⑤", "伍"), right = listOf("五", "５", "⑸", "❺", "㈤")),
        "6" to AccentRow(anchor = "6", left = listOf("㈥", "㊅", "⒍", "⑥", "陆"), right = listOf("六", "６", "⑹", "❻")),
        "7" to AccentRow(anchor = "7", left = listOf("㈦", "㊆", "❼", "⒎", "⑦", "柒"), right = listOf("七", "７", "⑺")),
        "8" to AccentRow(anchor = "8", left = listOf("㈧", "㊇", "❽", "⒏", "⑻", "⑧", "捌"), right = listOf("八", "８")),
        "9" to AccentRow(anchor = "9", left = listOf("㈨", "㊈", "❾", "⒐", "⑼", "⑨", "９", "玖"), right = listOf("九")),
        "0" to AccentRow(anchor = "0", left = listOf("°", "⓪", "零", "０")),
        "-" to AccentRow(anchor = "-", right = listOf("－", "—", "–", "•"), showWidthBadge = true),
        "/" to AccentRow(anchor = "/", right = listOf("／", "\\"), showWidthBadge = true),
        "：" to AccentRow(anchor = "：", right = listOf(":"), showWidthBadge = true),
        "；" to AccentRow(anchor = "；", right = listOf(";"), showWidthBadge = true),
        "（" to AccentRow(anchor = "（", right = listOf("("), showWidthBadge = true),
        "）" to AccentRow(anchor = "）", left = listOf(")"), showWidthBadge = true),
        "¥" to AccentRow(anchor = "¥", left = listOf("＄", "\$", "₽", "₩", "£", "€"), right = listOf("￥"), showWidthBadge = true),
        "@" to AccentRow(anchor = "@", right = listOf("＠"), showWidthBadge = true),
        "“" to AccentRow(anchor = "“", left = listOf("『", "「", "＂", "\""), showWidthBadge = true),
        "”" to AccentRow(anchor = "”", left = listOf("』", "」", "＂", "\""), showWidthBadge = true),
        "。" to AccentRow(anchor = "。", right = listOf("……", "…")),
        "，" to AccentRow(anchor = "，", left = listOf(","), showWidthBadge = true),
        "？" to AccentRow(anchor = "？", right = listOf("?"), showWidthBadge = true),
        "！" to AccentRow(anchor = "！", left = listOf("!"), showWidthBadge = true),
        "." to AccentRow(anchor = ".", left = listOf("…", "．"), showWidthBadge = true),
        // symbols
        "【" to AccentRow(anchor = "【", right = listOf("［", "[", "〔"), showWidthBadge = true),
        "】" to AccentRow(anchor = "】", right = listOf("］", "]", "〕"), showWidthBadge = true),
        "｛" to AccentRow(anchor = "｛", right = listOf("{"), showWidthBadge = true),
        "｝" to AccentRow(anchor = "｝", right = listOf("}"), showWidthBadge = true),
        "#" to AccentRow(anchor = "#", right = listOf("＃"), showWidthBadge = true),
        "%" to AccentRow(anchor = "%", left = listOf("‰", "％"), showWidthBadge = true),
        "^" to AccentRow(anchor = "^", left = listOf("＾"), showWidthBadge = true),
        "*" to AccentRow(anchor = "*", right = listOf("＊"), showWidthBadge = true),
        "+" to AccentRow(anchor = "+", left = listOf("＋"), showWidthBadge = true),
        "=" to AccentRow(anchor = "=", left = listOf("≈", "≠", "＝"), showWidthBadge = true),
        "_" to AccentRow(anchor = "_", right = listOf("＿"), showWidthBadge = true),
        "\\" to AccentRow(anchor = "\\", right = listOf("＼"), showWidthBadge = true),
        "｜" to AccentRow(anchor = "｜", right = listOf("|"), showWidthBadge = true),
        "～" to AccentRow(anchor = "～", left = listOf("~"), showWidthBadge = true),
        "《" to AccentRow(anchor = "《", right = listOf("〈", "<", "＜"), showWidthBadge = true),
        "》" to AccentRow(anchor = "》", left = listOf("＞", ">", "〉"), showWidthBadge = true),
        "&" to AccentRow(anchor = "&", left = listOf("§", "＆"), showWidthBadge = true),
        "·" to AccentRow(anchor = "·", left = listOf("°", "•")),
        "…" to AccentRow(anchor = "…", left = listOf("⋯")),
        "'" to AccentRow(anchor = "'", left = listOf("`", "‘", "’", "＇"), showWidthBadge = true),
    )

    fun forBase(base: String): AccentRow? = all[base]
}
