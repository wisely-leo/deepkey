package com.copydeep.deepkey.ime.prediction

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Field eligibility for the two different jobs of the 53pt strip and for
 * local personalized learning.
 *
 * QuickType is a prediction feature and must stay out of passwords, numeric,
 * URI, email and no-suggestion fields. Chinese candidates are not optional
 * predictions: a text field that disables suggestions (search boxes often do)
 * still needs pinyin composing and candidates, so the two rules are separate.
 */
object SuggestionEligibility {

    /** English QuickType cells. */
    fun isEligible(inputType: Int): Boolean = showsSuggestions(inputType)

    /** True for any text or numeric password field. */
    fun isPasswordField(inputType: Int): Boolean {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputClass) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /**
     * True when the IME may record local usage history (emoji frequency,
     * RIME user dictionary, etc.) for this field. Respects both password
     * input types and [EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING].
     */
    fun allowsPersonalizedLearning(inputType: Int, imeOptions: Int): Boolean {
        if (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) {
            return false
        }
        return !isPasswordField(inputType)
    }

    /**
     * True when English word/bigram history may learn from this field: it must
     * both allow QuickType suggestions (excluding passwords, email, URI,
     * numeric and NO_SUGGESTIONS fields) and allow personalized learning.
     */
    fun allowsEnglishLearning(inputType: Int, imeOptions: Int): Boolean =
        showsSuggestions(inputType) && allowsPersonalizedLearning(inputType, imeOptions)

    fun showsSuggestions(inputType: Int): Boolean {
        if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) {
            return false
        }
        if (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) {
            return false
        }
        return when (inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            -> false
            else -> true
        }
    }

    /**
     * Chinese composing and candidates. Only secret and strictly numeric
     * fields are excluded; URI/email/search fields are often used for text
     * search and must keep the Chinese strip even if they opt out of
     * suggestions. TYPE_NULL is treated as a generic text field.
     */
    fun allowsChinese(inputType: Int): Boolean {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        if (inputClass != InputType.TYPE_CLASS_TEXT && inputType != InputType.TYPE_NULL) {
            return false
        }
        if (inputType == InputType.TYPE_NULL) return true
        return !isPasswordField(inputType)
    }
}
