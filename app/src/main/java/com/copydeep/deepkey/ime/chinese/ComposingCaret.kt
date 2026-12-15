package com.copydeep.deepkey.ime.chinese

/**
 * Insertion point helpers for editing an unfinished pinyin buffer.
 *
 * Rime only accepts a whole spelling through `set_input`, and the editor owns a
 * single marked-text span, so the keyboard keeps its own insertion point inside
 * the pinyin and rebuilds the buffer after every edit. These helpers are pure so
 * the editing rules can be unit tested without a connection or an engine.
 */
object ComposingCaret {
    /** Moves [caret] by [direction] within `0..length`. */
    fun move(caret: Int, length: Int, direction: Int): Int {
        if (length <= 0) return 0
        return (caret + direction).coerceIn(0, length)
    }

    /** Character index of the [letterIndex]-th letter, or the buffer end. */
    fun charIndex(buffer: String, letterIndex: Int): Int {
        val target = letterIndex.coerceAtLeast(0)
        var seen = 0
        for (index in buffer.indices) {
            if (buffer[index] !in 'a'..'z') continue
            if (seen == target) return index
            seen++
        }
        return buffer.length
    }

    /** Inserts [letter] before the [letterIndex]-th letter; past the end appends. */
    fun insert(buffer: String, letterIndex: Int, letter: Char): String {
        val at = charIndex(buffer, letterIndex)
        return buildString(buffer.length + 1) {
            append(buffer, 0, at)
            append(letter)
            append(buffer, at, buffer.length)
        }
    }

    /** Removes the letter before the [letterIndex]-th letter. */
    fun deleteBefore(buffer: String, letterIndex: Int): String? {
        val count = letterCount(buffer)
        val at = letterIndex.coerceIn(0, count)
        if (at <= 0) return null
        val index = charIndex(buffer, at - 1)
        return dropOrphanSeparators(buffer.removeRange(index, index + 1))
    }

    /** Number of pinyin letters in an apostrophe-separated display string. */
    fun letterCount(display: String): Int = display.count { it in 'a'..'z' }

    /**
     * True when [selection] can prove the editor hosted a caret inside its
     * marked text.
     *
     * `setComposingText` always leaves the caret at the span's end, so that
     * position proves nothing. Anything before the end does — including the
     * span's start, which is the only inside position for a one-letter pinyin
     * (`n`), so the start boundary must count as a confirmation.
     */
    fun canConfirmComposingCaret(selection: Int, start: Int, end: Int): Boolean =
        start >= 0 && end > start && selection >= start && selection < end

    /**
     * True when [selection] sits anywhere inside the marked text, its edges
     * included. Used to mirror taps on the first or last pinyin letter back
     * into the keyboard's own insertion point.
     */
    fun isWithinComposing(selection: Int, start: Int, end: Int): Boolean =
        start >= 0 && end >= start && selection in start..end

    /**
     * The spelling before the [letterIndex]-th pinyin letter. A manual
     * separator sitting exactly at the cut is left out, so the fragment never
     * ends with `'` (`ni'hao` cut at the second letter → `ni`).
     */
    fun prefix(display: String, letterIndex: Int): String =
        display.substring(0, splitIndex(display, letterIndex)).trimEnd('\'')

    /**
     * The rest of the spelling from the [letterIndex]-th pinyin letter on.
     * A separator right at the cut is dropped as well, so the fragment is a
     * clean rime spelling.
     */
    fun suffix(display: String, letterIndex: Int): String =
        display.substring(splitIndex(display, letterIndex)).trimStart('\'')

    /**
     * Offset in [display] that sits before the [letterIndex]-th pinyin letter.
     * Apostrophes stay attached to the syllable that follows them, so the mark
     * is painted as `ni'|hao` rather than `ni|'hao`.
     */
    fun splitIndex(display: String, letterIndex: Int): Int {
        val target = letterIndex.coerceIn(0, letterCount(display))
        if (target <= 0) return 0
        var seen = 0
        for (index in display.indices) {
            if (display[index] !in 'a'..'z') continue
            if (seen == target) return index
            seen++
        }
        return display.length
    }

    /** One manual syllable-break edit: the new buffer and the letter to keep. */
    data class BreakEdit(val buffer: String, val caret: Int)

    /**
     * Inserts or removes a manual syllable separator (`xian` → `xi'an`).
     *
     * [letterIndex] is the insertion point when it sits inside the run; at
     * either edge the best split found by [syllableBreakIndex] is used
     * instead, so a long press without moving the caret still segments the
     * ambiguous spelling. When the buffer already carries a manual separator the
     * whole segmentation is dropped, so the same press always toggles.
     *
     * The separator is the engine's own delimiter, so the gesture is never a
     * no-op on a buffer the syllable table cannot parse (`zhapisbsbsb`): the
     * first whole syllable wins, and a buffer without any syllable is cut in
     * the middle.
     *
     * Returns null only when there is nothing to separate: fewer than two
     * letters.
     */
    fun toggleBreak(buffer: String, letterIndex: Int?): BreakEdit? {
        val letters = letterCount(buffer)
        if (letters < 2) return null
        val caret = (letterIndex ?: letters).coerceIn(0, letters)
        if (buffer.contains('\'')) {
            // Off is always "no manual separators at all"; rime re-segments the
            // plain spelling on its own.
            return BreakEdit(buffer.filter { it in 'a'..'z' }, caret)
        }
        val split = if (caret in 1 until letters) {
            caret
        } else {
            syllableBreakIndex(buffer) ?: forcedBreakIndex(buffer, letters)
        }
        val at = charIndex(buffer, split)
        return BreakEdit(
            buffer = buffer.substring(0, at) + "'" + buffer.substring(at),
            caret = split,
        )
    }

    /**
     * Best place to cut [buffer] into two readings, measured in letters.
     *
     * A split where both sides are complete syllables wins (`xian` → `xi|an`);
     * otherwise the first complete-syllable head that leaves a possible
     * syllable prefix wins (`fang` → `fan|g`).
     */
    private fun syllableBreakIndex(buffer: String): Int? {
        val letters = buffer.filter { it in 'a'..'z' }
        if (letters.length < 2) return null
        var fallback: Int? = null
        for (split in 1 until letters.length) {
            if (!T9SyllableTable.isValidSyllable(letters.substring(0, split))) continue
            val tail = letters.substring(split)
            if (T9SyllableTable.isValidSyllable(tail)) return split
            if (fallback == null && tail in SYLLABLE_PREFIXES) fallback = split
        }
        return fallback
    }

    /**
     * Boundary used when no split reads as pinyin on both sides.
     *
     * Abbreviations (`s` for `shi`, `b` for `bu`) make long runs such as
     * `zhapisbsbsb` readable to rime while the syllable table only knows whole
     * spellings, so the table alone would drop the press. Keeping the first
     * whole syllable is the closest readable boundary; when the buffer starts
     * with letters that never form one, the middle keeps both halves usable
     * for a later press.
     */
    private fun forcedBreakIndex(buffer: String, letters: Int): Int {
        val plain = buffer.filter { it in 'a'..'z' }
        for (split in 1 until letters) {
            if (T9SyllableTable.isValidSyllable(plain.substring(0, split))) return split
        }
        return (letters / 2).coerceIn(1, letters - 1)
    }
    /** Every leading fragment of a real syllable, so `fan|g` can be spotted. */
    private val SYLLABLE_PREFIXES: Set<String> = buildSet {
        for (syllable in T9SyllableTable.SYLLABLES) {
            for (length in 1..syllable.length) add(syllable.substring(0, length))
        }
    }

    /**
     * Drops separators that lost their letters, and never leaves one trailing:
     * `xi''an` → `xi'an`, `'xian` → `xian`, `xian'` → `xian`.
     */
    private fun dropOrphanSeparators(text: String): String {
        if ('\'' !in text) return text
        val out = StringBuilder(text.length)
        for (ch in text) {
            if (ch == '\'') {
                if (out.isEmpty() || out.last() !in 'a'..'z') continue
                out.append(ch)
            } else {
                out.append(ch)
            }
        }
        while (out.isNotEmpty() && out.last() == '\'') out.setLength(out.length - 1)
        return out.toString()
    }
}