package com.copydeep.deepkey.ime.chinese

/**
 * Display segmentation for an unfinished pinyin buffer.
 *
 * Rime receives the spelling as one string (`nihao`) and re-segments it
 * itself, but the marked text shown in the editor reads much better with an
 * apostrophe between syllables (`ni'hao`). The split is only cosmetic: the
 * committed text never contains the separators.
 *
 * A manual separator (`xi'an`, `nihao'ma`) is kept exactly where the user
 * placed it, and every letter run around it still gets its automatic
 * syllables, so one manual break never wipes the automatic display:
 * `nihao'ma` → `ni'hao'ma`, `wo'aini` → `wo'ai'ni`. A trailing separator
 * (`nihao'`, appended by the syllable-break gesture) keeps the automatic
 * display of the letters before it: `ni'hao'`.
 *
 * Pure Kotlin over [T9SyllableTable], so the rules are unit tested without an
 * engine.
 */
object PinyinSegmentation {
    /** One reading of the buffer: text with separators, plus its cost. */
    private data class Split(val text: String, val cost: Int, val segments: Int)

    private val SYLLABLE_SET: Set<String> = T9SyllableTable.SYLLABLES.toHashSet()

    /** First letters of every syllable, so a lone pending letter still counts. */
    private val SYLLABLE_INITIALS: Set<Char> =
        T9SyllableTable.SYLLABLES.mapTo(HashSet()) { it[0] }

    /**
     * Splits [letters] into syllables separated by `'`.
     *
     * A reading made only of complete syllables always beats one that leaves a
     * single pending letter (`fang` stays `fang`, never `fan'g`); among equals
     * the reading with fewer segments wins, so no needless separators appear.
     * A buffer that no reading covers (`zhapisbsbsb` mixes whole spellings with
     * the abbreviations rime accepts but the syllable table does not) still gets
     * separators: the longest readable head is kept and the rest is cut once per
     * initial, so the marked text always shows where syllables start instead of
     * reading as one run.
     *
     * A manual separator inside the buffer (`xi'an`, `nihao'ma`) is left
     * exactly where the user placed it, while the letters around it are still
     * segmented on their own: a manual break never wipes the automatic display
     * (`nihao'ma` → `ni'hao'ma`, `wo'aini` → `wo'ai'ni`). A trailing one
     * (`nihao'`, appended by the syllable-break gesture) keeps the automatic
     * display of the letters before it: `ni'hao'`.
     *
     * Anything else that is not a plain `a`–`z` run (Latin text, digits) is
     * returned as-is.
     */
    fun segment(letters: String): String {
        if (letters.length <= 1) return letters
        if ('\'' in letters) {
            return letters.split('\'').joinToString("'") { part ->
                if (part.length <= 1) part else segment(part)
            }
        }
        if (letters.any { it !in 'a'..'z' }) return letters
        val length = letters.length
        // best[end][lastPending]: the split for each end position, keyed by
        // whether its final segment was a single pending letter.
        val best = Array(length + 1) { arrayOfNulls<Split>(2) }
        best[0][0] = Split("", 0, 0)
        for (start in 0 until length) {
            for (lastPending in 0..1) {
                val base = best[start][lastPending] ?: continue
                val maxPiece = minOf(T9SyllableTable.MAX_SYLLABLE_LENGTH, length - start)
                for (pieceLength in 1..maxPiece) {
                    val end = start + pieceLength
                    val piece = letters.substring(start, end)
                    val complete = piece in SYLLABLE_SET
                    // A single letter can stand for an unfinished syllable, but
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
        if (split != null) return split.text
        // No reading covers the whole buffer. Keep the longest head the table
        // can read as complete syllables (`zha|pi`), then cut the rest once per
        // initial (`s|b|s|b|s|b`), which is how rime itself reads the run.
        var head = length
        while (head > 0 && best[head][0] == null) head--
        val readable = best[head][0]?.text ?: ""
        val tail = segmentInitials(letters.substring(head))
        return when {
            readable.isEmpty() -> tail
            tail.isEmpty() -> readable
            else -> readable + "'" + tail
        }
    }

    /** Two-letter initials, which stay together instead of splitting per letter. */
    private val INITIAL_CLUSTERS = setOf("zh", "ch", "sh")

    /**
     * One separator per initial in [text], the fallback reading for a run the
     * syllable table cannot parse (`sbsbsb` → `s'b's'b's'b`, `zhx` → `zh'x`).
     */
    private fun segmentInitials(text: String): String {
        val out = StringBuilder(text.length * 2)
        var index = 0
        while (index < text.length) {
            if (out.isNotEmpty()) out.append('\'')
            val cluster = if (index + 1 < text.length) text.substring(index, index + 2) else ""
            if (cluster in INITIAL_CLUSTERS) {
                out.append(cluster)
                index += 2
            } else {
                out.append(text[index])
                index++
            }
        }
        return out.toString()
    }
}