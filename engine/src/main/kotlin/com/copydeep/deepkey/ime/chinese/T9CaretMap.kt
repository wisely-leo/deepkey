package com.copydeep.deepkey.ime.chinese

/**
 * Maps a nine-key digit insertion point (raw tokens) to a character offset in
 * the composition shown by the editor, and back.
 *
 * The T9 buffer is `[locked pinyin prefix][unlocked raw tail]`: locked
 * syllables were already confirmed from the digits they cover, so only the tail
 * is editable. The display rime returns ends with that same tail, which is what
 * makes a character offset inside the pinyin recoverable at all.
 */
object T9CaretMap {
    /** Raw tokens covered by the locked pinyin prefix. */
    fun lockedRawCount(raw: String, lockedPinyin: String?): Int {
        val locked = lockedPinyin ?: return 0
        return locked.count { it in 'a'..'z' }.coerceIn(0, raw.length)
    }

    /** Character offset in [display] for [rawIndex] raw tokens, or null when unknown. */
    fun charOffset(raw: String, lockedPinyin: String?, display: String, rawIndex: Int): Int? {
        if (raw.isEmpty()) return null
        val locked = lockedRawCount(raw, lockedPinyin)
        val tail = raw.substring(locked)
        if (tail.isEmpty()) return display.length
        if (!display.endsWith(tail)) return null
        return display.length - tail.length + (rawIndex - locked).coerceIn(0, tail.length)
    }

    /** Raw token index for a character [offset] inside [display], or null when unknown. */
    fun rawIndex(raw: String, lockedPinyin: String?, display: String, offset: Int): Int? {
        if (raw.isEmpty()) return null
        val locked = lockedRawCount(raw, lockedPinyin)
        val tail = raw.substring(locked)
        if (tail.isEmpty()) return raw.length
        if (!display.endsWith(tail)) return null
        return locked + (offset - (display.length - tail.length)).coerceIn(0, tail.length)
    }
}