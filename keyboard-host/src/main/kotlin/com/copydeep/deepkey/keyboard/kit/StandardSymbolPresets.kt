package com.copydeep.deepkey.keyboard.kit

import com.copydeep.deepkey.core.model.AccentRow

/**
 * Reusable long-press symbol variant tables shared by standard ASCII and
 * Chinese symbol pages across QWERTY and T9 packs without cross-pack coupling.
 * Language-specific letter accents stay owned by each pack module.
 */
object StandardSymbolAccents {

    val asciiSymbols: Map<String, AccentRow> = mapOf(
        "0" to AccentRow(left = listOf("°")),
        "-" to AccentRow(right = listOf("–", "—", "•")),
        "/" to AccentRow(right = listOf("\\")),
        "$" to AccentRow(left = listOf("¢", "₽", "₩", "¥", "£", "€")),
        "&" to AccentRow(right = listOf("§")),
        "\"" to AccentRow(left = listOf("«", "»", "„", "“", "”")),
        "." to AccentRow(right = listOf("…")),
        "?" to AccentRow(right = listOf("¿")),
        "!" to AccentRow(right = listOf("¡")),
        "'" to AccentRow(left = listOf("`", "‘", "’")),
        "%" to AccentRow(right = listOf("‰")),
        "=" to AccentRow(left = listOf("≈", "≠")),
    ).mapValues { (base, row) ->
        if (row.anchor.isEmpty()) row.copy(anchor = base) else row
    }

    val chineseSymbols: Map<String, AccentRow> = mapOf(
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

    fun asciiForBase(base: String): AccentRow? = asciiSymbols[base]

    fun chineseForBase(base: String): AccentRow? = chineseSymbols[base]
}

/**
 * Reusable iOS 18 auto-return character sets for standard ASCII and Chinese
 * number/symbol pages.
 */
object StandardSymbolJumpRules {

    const val APOSTROPHE_KEY: String = "'"

    val asciiJumpChars: Set<String> = setOf(APOSTROPHE_KEY)

    val chineseJumpChars: Set<String> = setOf(
        // Numbers page.
        "；", "（", "）", "@", "“", "”", "。", "，", "、", "？", "！",
        // Symbols page.
        "【", "】", "｛", "｝", "#", "%", "^", "*", "+", "=", "_", "\\",
        "｜", "《", "》", "&", "·", "'",
    )

    fun charReturnsToLetters(chinese: Boolean, baseKey: String): Boolean =
        if (chinese) baseKey in chineseJumpChars else baseKey in asciiJumpChars

    fun spaceReturnsToLetters(chinese: Boolean): Boolean = chinese
}
