package com.copydeep.deepkey.keyboard.core

/**
 * Pure rules for the clipboard peek chip that a fresh copy parks in the
 * candidate strip: how long it is offered and how its one-line label is built.
 * No Android imports so the behaviour stays JVM-testable.
 */
object ClipboardPeek {
    /** A copied text is offered for 15 seconds, then it disappears for good. */
    const val TTL_MS = 15_000L

    /** Chip prefix marking the cell as a clipboard snippet, not a candidate. */
    const val PREFIX = "\uD83D\uDCCB "

    /**
     * One-line label for the chip. Newlines would break the single strip line
     * and runs of whitespace waste the narrow bar, so both collapse to one
     * space. The text is otherwise kept in full: when it is longer than the bar
     * it scrolls, exactly like a normal candidate. Blank text has no label.
     */
    fun label(text: String?): String? {
        val raw = text?.replace('\n', ' ')?.replace('\r', ' ')?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val collapsed = raw.replace(Regex("\\s+"), " ")
        return PREFIX + collapsed
    }

    /** True while [nowMs] is still inside the copy's one-shot window. */
    fun isWithinWindow(nowMs: Long, deadlineMs: Long): Boolean = nowMs <= deadlineMs
}