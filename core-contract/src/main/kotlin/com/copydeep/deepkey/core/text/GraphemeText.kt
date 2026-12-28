package com.copydeep.deepkey.core.text

import java.text.BreakIterator

/**
 * Text boundaries for editor deletion and safe UI truncation.
 *
 * `deleteSurroundingTextInCodePoints(1, 0)` removes one Unicode code point.
 * That is not one user-visible character for emoji: people emoji are often
 * base + skin tone + ZWJ + profession, and a flag is two regional indicators.
 * [lastClusterLength] returns the UTF-16 length of the final extended grapheme
 * cluster so the whole emoji can be deleted at once.
 */
object GraphemeText {

    private val cachedIterator = ThreadLocal.withInitial {
        BreakIterator.getCharacterInstance()
    }

    /** UTF-16 length of the first grapheme cluster in [text], or 0. */
    fun firstClusterLength(text: CharSequence): Int {
        if (text.isEmpty()) return 0
        val iterator = cachedIterator.get() ?: BreakIterator.getCharacterInstance()
        iterator.setText(text.toString())
        val start = iterator.first()
        val end = iterator.next()
        if (end == BreakIterator.DONE || end <= start) return text.length.coerceAtLeast(1)
        return (end - start).coerceAtLeast(1)
    }

    /** UTF-16 length of the last grapheme cluster in [text], or 0. */
    fun lastClusterLength(text: CharSequence): Int {
        if (text.isEmpty()) return 0
        val iterator = cachedIterator.get() ?: BreakIterator.getCharacterInstance()
        iterator.setText(text.toString())
        val end = iterator.last()
        if (end <= 0) return 0
        val start = iterator.previous()
        return (end - start).coerceAtLeast(1)
    }

    /**
     * Number of user-perceived grapheme clusters in [text], avoiding UTF-16
     * overcounting for surrogate pairs (e.g. `"😀"` -> 1) and ZWJ/flag emoji.
     */
    fun clusterCount(text: CharSequence): Int {
        val len = text.length
        if (len == 0) return 0
        var asciiOnly = true
        var crlfPairs = 0
        for (i in 0 until len) {
            val ch = text[i]
            if (ch.code >= 0x80) {
                asciiOnly = false
                break
            }
            if (ch == '\r' && i + 1 < len && text[i + 1] == '\n') {
                crlfPairs++
            }
        }
        if (asciiOnly) return len - crlfPairs
        val iterator = cachedIterator.get() ?: BreakIterator.getCharacterInstance()
        iterator.setText(text.toString())
        var count = 0
        iterator.first()
        while (iterator.next() != BreakIterator.DONE) {
            count++
        }
        return count
    }

    /**
     * Largest UTF-16 offset `<= maxEnd` that falls on a grapheme cluster
     * boundary, so truncation never splits surrogate pairs, ZWJ emoji, flags,
     * skin-tone modifiers or combining marks.
     */
    fun floorClusterBoundary(text: CharSequence, maxEnd: Int): Int {
        if (maxEnd <= 0 || text.isEmpty()) return 0
        if (maxEnd >= text.length) return text.length
        val iterator = cachedIterator.get() ?: BreakIterator.getCharacterInstance()
        iterator.setText(text.toString())
        if (iterator.isBoundary(maxEnd)) return maxEnd
        val previous = iterator.preceding(maxEnd)
        return if (previous == BreakIterator.DONE) 0 else previous.coerceAtLeast(0)
    }
}
