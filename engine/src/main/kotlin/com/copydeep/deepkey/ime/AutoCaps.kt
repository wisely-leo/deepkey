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

    /**
     * True when [inputType] is a non-secret, non-address text field requesting
     * any auto-capitalization mode. Delegated to [EditorFieldProfile] so
     * standard and implicit text fields share one consistent rule.
     */
    fun isEligible(inputType: Int): Boolean =
        EditorFieldProfile.from(inputType).allowsAutoCaps

    fun shouldCapitalize(inputType: Int, textBeforeCursor: CharSequence?): Boolean =
        shouldCapitalize(inputType, textBeforeCursor, EditorFieldProfile.from(inputType))

    fun shouldCapitalize(
        inputType: Int,
        textBeforeCursor: CharSequence?,
        profile: EditorFieldProfile,
    ): Boolean {
        if (!profile.allowsAutoCaps) return false
        if (profile.isAllCaps) return true

        val text = textBeforeCursor ?: return false
        val words = inputType and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0
        val sentences = inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        return (words && isWordStart(text)) || (sentences && isSentenceStart(text))
    }

    /**
     * True when [text] ends at a sentence boundary.
     *
     * Matches iOS 18 Auto-Capitalization by default ([requireSpaceAfterTerminator] = true):
     * `.`, `!`, and `?` only capitalize after following whitespace (or newline) so
     * domains and abbreviations like `github.com` or `e.g.` stay lowercase. Next-word
     * prediction (which inserts a leading space after punctuation) passes `false`.
     */
    internal fun isSentenceStart(
        text: CharSequence,
        requireSpaceAfterTerminator: Boolean = true,
    ): Boolean {
        var i = text.length - 1
        var sawWhitespace = false
        while (i >= 0) {
            val c = text[i]
            if (c == '\n' || c == '\r') return true
            if (!c.isWhitespace()) break
            sawWhitespace = true
            i--
        }
        if (i < 0) return true
        if (requireSpaceAfterTerminator && !sawWhitespace) return false

        while (i >= 0 && text[i] in CLOSERS) i--
        if (i < 0) return false
        return text[i] == '.' || text[i] == '!' || text[i] == '?'
    }

    private fun isWordStart(text: CharSequence): Boolean {
        if (text.isEmpty()) return true
        return text.last().isWhitespace()
    }
}
