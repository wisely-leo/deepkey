package com.copydeep.deepkey.ime

import android.text.InputType

/**
 * Auto-capitalization rules matching iOS' "Auto-Capitalization" behaviour:
 * sentence mode capitalizes only the first letter of a sentence, word mode
 * capitalizes every word. The decision is made from the editor's text instead
 * of tracking keys, so deletions and cursor moves are handled as well.
 */
object AutoCaps {

    /** Closing punctuation that may follow a sentence terminator. */
    private const val CLOSERS = "\"'’”)]}>"

    fun shouldCapitalize(inputType: Int, textBeforeCursor: CharSequence?): Boolean {
        if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        if (inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) return true

        val sentences = inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        val words = inputType and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0
        if (!sentences && !words) return false

        val text = textBeforeCursor ?: return false
        return if (sentences) isSentenceStart(text) else isWordStart(text)
    }

    private fun isSentenceStart(text: CharSequence): Boolean {
        var i = text.length - 1
        while (i >= 0) {
            val c = text[i]
            if (c == '\n' || c == '\r') return true
            if (!c.isWhitespace()) break
            i--
        }
        if (i < 0) return true

        while (i >= 0 && text[i] in CLOSERS) i--
        if (i < 0) return false
        return text[i] == '.' || text[i] == '!' || text[i] == '?'
    }

    private fun isWordStart(text: CharSequence): Boolean {
        if (text.isEmpty()) return true
        return text.last().isWhitespace()
    }
}
