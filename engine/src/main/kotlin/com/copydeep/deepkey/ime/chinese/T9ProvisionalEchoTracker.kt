package com.copydeep.deepkey.ime.chinese

/**
 * Tracks provisional display text and pending keystroke echo while async T9
 * Rime queries are in flight (main-thread confined).
 *
 * On fast idle paths (< 2 ms) the newest keystroke is held in [pendingEcho]
 * rather than flashing raw digits into the editor, while [literalText] still
 * includes it so Return (确认) never drops a fast keystroke. Under heavy
 * backpressure ([pendingQueryCount] > 0), buffered echo flushes immediately.
 */
internal class T9ProvisionalEchoTracker {

    sealed interface EditHint {
        data class Input(val ch: Char) : EditHint
        data class Backspace(val rawShrank: Boolean) : EditHint
        data object PinyinChange : EditHint
        data object Flush : EditHint
        data object Restore : EditHint
        data object Expand : EditHint
        data object PrefixRemaining : EditHint
    }

    private var pendingEcho = ""

    fun clear() {
        pendingEcho = ""
    }

    fun literalText(currentText: String): String =
        if (pendingEcho.isNotEmpty()) currentText + pendingEcho else currentText

    fun buildProvisionalText(
        previousText: String?,
        hint: EditHint,
        pendingQueryCount: Int,
        t9Buffer: T9InputBuffer,
    ): String {
        val prevText = previousText?.takeIf { it.isNotEmpty() }
        return when (hint) {
            is EditHint.Input -> when {
                prevText == null -> {
                    pendingEcho = ""
                    t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
                }
                pendingQueryCount > 0 -> {
                    val echoed = "$prevText$pendingEcho${hint.ch}"
                    pendingEcho = ""
                    echoed
                }
                else -> {
                    pendingEcho += hint.ch
                    prevText
                }
            }
            is EditHint.Backspace -> when {
                pendingEcho.isNotEmpty() && hint.rawShrank -> {
                    pendingEcho = pendingEcho.dropLast(1)
                    prevText ?: t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
                }
                prevText == null -> {
                    pendingEcho = ""
                    t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
                }
                hint.rawShrank -> trimLastVisibleChar(prevText, fallback = t9Buffer.rimeInput)
                else -> {
                    pendingEcho = ""
                    prevText
                }
            }
            EditHint.PinyinChange, EditHint.Flush, EditHint.Restore -> {
                pendingEcho = ""
                prevText ?: t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
            }
            EditHint.Expand -> {
                prevText ?: t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
            }
            EditHint.PrefixRemaining -> {
                pendingEcho = ""
                t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
            }
        }
    }

    companion object {
        /**
         * Drops one trailing visible character (and any dangling whitespace or
         * syllable delimiter left behind) for smooth provisional T9 deletion;
         * falls back to [fallback] so non-empty buffers never render blank.
         */
        fun trimLastVisibleChar(text: String, fallback: String): String {
            var end = text.length
            while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\'')) {
                end--
            }
            if (end > 0) end--
            while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\'')) {
                end--
            }
            return if (end > 0) text.substring(0, end) else fallback
        }
    }
}
