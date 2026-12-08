package com.copydeep.deepkey.ime.prediction

/**
 * Google Books frequencies are literary: "help"/"held"/"hell" outrank "hello".
 * QuickType is used for messages, so a small hand-written conversational prior
 * corrects the most visible cases until a better frequency corpus is adopted.
 */
internal object ConversationalPrior {

    private val weights: Map<String, Double> = mapOf(
        "hello" to 30.0,
        "hi" to 30.0,
        "hey" to 30.0,
        "thanks" to 15.0,
        "okay" to 15.0,
        "yeah" to 15.0,
        "bye" to 15.0,
        "please" to 8.0,
        "sorry" to 8.0,
        "welcome" to 5.0,
        "good" to 3.0,
        "great" to 3.0,
        "love" to 3.0,
        "nice" to 3.0,
        "sure" to 3.0,
        "maybe" to 3.0,
        "morning" to 3.0,
        "night" to 3.0,
    )

    fun multiplier(word: String): Double = weights[word.lowercase()] ?: 1.0
}
