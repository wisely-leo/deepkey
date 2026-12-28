package com.copydeep.deepkey.packs.enqwerty

import com.copydeep.deepkey.core.model.AccentRow
import com.copydeep.deepkey.keyboard.kit.StandardSymbolAccents

/**
 * English (US) long-press letter diacritics paired with standard ASCII symbol
 * variants from [StandardSymbolAccents].
 */
object EnAccentRows {

    val letterAccents: Map<String, AccentRow> = mapOf(
        // Lowercase
        "w" to AccentRow(right = listOf("ŵ")),
        "e" to AccentRow(
            left = listOf("ë", "é"),
            right = listOf("è", "ê", "ě", "ẽ", "ē", "ė", "ę"),
        ),
        "r" to AccentRow(right = listOf("ř")),
        "t" to AccentRow(right = listOf("ț", "ť", "þ")),
        "y" to AccentRow(left = listOf("ÿ", "ŷ", "ý")),
        "u" to AccentRow(
            left = listOf("ų", "ů", "ű", "ū", "ũ", "ǔ", "ü", "ú"),
            right = listOf("ù", "û"),
        ),
        "i" to AccentRow(
            left = listOf("į", "ı", "ī", "ĩ", "ǐ", "ï", "í"),
            right = listOf("ì", "î"),
        ),
        "o" to AccentRow(
            left = listOf("ő", "ō", "õ", "ø", "œ", "ǒ", "ö", "ô", "ó", "ò"),
        ),
        "a" to AccentRow(
            right = listOf("à", "á", "â", "ä", "ǎ", "æ", "ã", "å", "ā", "ă", "ą"),
        ),
        "s" to AccentRow(right = listOf("ß", "ş", "ș", "ś", "š")),
        "d" to AccentRow(right = listOf("ď", "ð")),
        "g" to AccentRow(right = listOf("ğ", "ġ")),
        "h" to AccentRow(right = listOf("ħ")),
        "k" to AccentRow(left = listOf("ķ")),
        "l" to AccentRow(left = listOf("ľ", "ļ", "ł")),
        "z" to AccentRow(right = listOf("ź", "ž", "ż")),
        "c" to AccentRow(right = listOf("ç", "ć", "č", "ċ")),
        "n" to AccentRow(left = listOf("ň", "ņ", "ń", "ñ")),

        // Uppercase
        "W" to AccentRow(right = listOf("Ŵ")),
        "E" to AccentRow(
            left = listOf("Ë", "É"),
            right = listOf("È", "Ê", "Ě", "Ẽ", "Ē", "Ė", "Ę"),
        ),
        "R" to AccentRow(right = listOf("Ř")),
        "T" to AccentRow(right = listOf("Ț", "Ť", "Þ")),
        "Y" to AccentRow(left = listOf("Ÿ", "Ŷ", "Ý")),
        "U" to AccentRow(
            left = listOf("Ų", "Ů", "Ű", "Ū", "Ũ", "Ǔ", "Ü", "Ú"),
            right = listOf("Ù", "Û"),
        ),
        "I" to AccentRow(
            left = listOf("Į", "İ", "Ī", "Ĩ", "Ǐ", "Ï", "Í"),
            right = listOf("Ì", "Î"),
        ),
        "O" to AccentRow(
            left = listOf("Ő", "Ō", "Õ", "Ø", "Œ", "Ǒ", "Ö", "Ô", "Ó", "Ò"),
        ),
        "A" to AccentRow(
            right = listOf("À", "Á", "Â", "Ä", "Ǎ", "Æ", "Ã", "Å", "Ā", "Ă", "Ą"),
        ),
        "S" to AccentRow(right = listOf("ẞ", "Ś", "Š", "Ş", "Ș")),
        "D" to AccentRow(right = listOf("Ď", "Ð")),
        "G" to AccentRow(right = listOf("Ğ", "Ġ")),
        "H" to AccentRow(right = listOf("Ħ")),
        "K" to AccentRow(left = listOf("Ķ")),
        "L" to AccentRow(left = listOf("Ľ", "Ļ", "Ł")),
        "Z" to AccentRow(right = listOf("Ź", "Ž", "Ż")),
        "C" to AccentRow(right = listOf("Ç", "Ć", "Č", "Ċ")),
        "N" to AccentRow(left = listOf("Ň", "Ņ", "Ń", "Ñ")),
    ).mapValues { (base, row) ->
        if (row.anchor.isEmpty()) row.copy(anchor = base) else row
    }

    val all: Map<String, AccentRow> = letterAccents + StandardSymbolAccents.asciiSymbols

    /** Fixed long-press row for [base], or null when the key has no variants. */
    fun forBase(base: String): AccentRow? =
        letterAccents[base] ?: StandardSymbolAccents.asciiForBase(base)
}
