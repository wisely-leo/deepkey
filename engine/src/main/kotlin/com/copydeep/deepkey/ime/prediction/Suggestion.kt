package com.copydeep.deepkey.ime.prediction

enum class SuggestionKind {
    /**
     * The raw text the user has typed so far. It is displayed in quotes and
     * accepting it only appends a space; the text is already in the editor.
     */
    LITERAL,

    /** Completes the word currently being typed. */
    COMPLETION,

    /** Predicts the next word from the previous one. */
    PREDICTION,
}

/**
 * One QuickType cell.
 *
 * [label] is what the strip draws ([commitText] may differ, e.g. the literal
 * cell displays `“is”` but commits only a space). [replacePrefix] is the number
 * of code points before the cursor that the suggestion replaces. [learnWord]
 * is recorded in local history after a tap; null means "do not learn".
 */
data class Suggestion(
    val label: String,
    val commitText: String,
    val kind: SuggestionKind,
    val replacePrefix: Int,
    val appendSpace: Boolean = true,
    val leadingSpace: Boolean = false,
    val learnWord: String? = null,
    val previousWord: String? = null,
    val learnDisplay: String? = null,
)
