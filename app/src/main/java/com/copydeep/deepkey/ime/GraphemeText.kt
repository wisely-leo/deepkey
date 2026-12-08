package com.copydeep.deepkey.ime

import java.text.BreakIterator

/**
 * Text boundaries for editor deletion.
 *
 * `deleteSurroundingTextInCodePoints(1, 0)` removes one Unicode code point.
 * That is not one user-visible character for emoji: people emoji are often
 * base + skin tone + ZWJ + profession, and a flag is two regional indicators.
 * Deleting one code point turns such an emoji into a different emoji instead
 * of removing it. [lastClusterLength] returns the UTF-16 length of the final
 * extended grapheme cluster so the whole emoji can be deleted at once.
 */
object GraphemeText {

    private val cachedIterator = ThreadLocal.withInitial {
        BreakIterator.getCharacterInstance()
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
