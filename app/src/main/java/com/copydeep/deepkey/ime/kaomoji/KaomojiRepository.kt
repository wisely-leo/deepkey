package com.copydeep.deepkey.ime.kaomoji

import android.content.Context
import java.io.IOException

/**
 * Loads the curated kaomoji list bundled in assets/kaomoji/kaomoji.tsv.
 *
 * Each row is `text<TAB>source_type`; only the first column is used at
 * runtime. The list is short (78 entries), so it can be read on first use.
 */
object KaomojiRepository {
    private const val ASSET = "kaomoji/kaomoji.tsv"

    fun load(context: Context): List<String> = try {
        context.assets.open(ASSET).bufferedReader().useLines { lines -> parse(lines) }
    } catch (_: IOException) {
        emptyList()
    }

    fun parse(lines: Sequence<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (line in lines) {
            val text = line.substringBefore('\t').trim()
            if (text.isNotEmpty()) out += text
        }
        return out.toList()
    }
}
