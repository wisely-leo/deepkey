package com.copydeep.deepkey.ime.prediction

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionEligibilityTest {

    @Test
    fun normalTextIsEligible() {
        assertTrue(
            SuggestionEligibility.isEligible(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            ),
        )
        assertTrue(
            SuggestionEligibility.isEligible(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            ),
        )
    }

    @Test
    fun passwordFieldsAreNotEligible() {
        assertFalse(
            SuggestionEligibility.isEligible(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            ),
        )
        assertFalse(
            SuggestionEligibility.isEligible(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            ),
        )
    }

    @Test
    fun addressFieldsAreNotEligible() {
        assertFalse(
            SuggestionEligibility.isEligible(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            ),
        )
        assertFalse(
            SuggestionEligibility.isEligible(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            ),
        )
    }

    @Test
    fun numericFieldsAreNotEligible() {
        assertFalse(SuggestionEligibility.isEligible(InputType.TYPE_CLASS_NUMBER))
        assertFalse(SuggestionEligibility.isEligible(InputType.TYPE_CLASS_PHONE))
    }

    @Test
    fun editorsCanOptOut() {
        assertFalse(
            SuggestionEligibility.isEligible(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            ),
        )
    }

    @Test
    fun noSuggestionSearchFieldsStillAllowChinese() {
        val inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        assertFalse(SuggestionEligibility.showsSuggestions(inputType))
        assertTrue(SuggestionEligibility.allowsChinese(inputType))
    }

    @Test
    fun uriAndEmailFieldsStillAllowChinese() {
        val uri = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val email = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        assertFalse(SuggestionEligibility.showsSuggestions(uri))
        assertFalse(SuggestionEligibility.showsSuggestions(email))
        assertTrue(SuggestionEligibility.allowsChinese(uri))
        assertTrue(SuggestionEligibility.allowsChinese(email))
    }

    @Test
    fun passwordAndNumericFieldsDisallowChinese() {
        assertFalse(
            SuggestionEligibility.allowsChinese(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            ),
        )
        assertFalse(
            SuggestionEligibility.allowsChinese(
                InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            ),
        )
        assertFalse(SuggestionEligibility.allowsChinese(InputType.TYPE_CLASS_NUMBER))
        assertFalse(SuggestionEligibility.allowsChinese(InputType.TYPE_CLASS_PHONE))
    }

    @Test
    fun typeNullIsTreatedAsGenericTextForChinese() {
        assertFalse(SuggestionEligibility.showsSuggestions(InputType.TYPE_NULL))
        assertTrue(SuggestionEligibility.allowsChinese(InputType.TYPE_NULL))
    }

    @Test
    fun personalizedLearningRespectsPasswordsAndIncognitoFlag() {
        val normal = InputType.TYPE_CLASS_TEXT
        val visiblePassword = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val numberPassword = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val noLearning = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING

        assertTrue(SuggestionEligibility.allowsPersonalizedLearning(normal, 0))
        assertTrue(SuggestionEligibility.allowsEnglishLearning(normal, 0))

        assertFalse(SuggestionEligibility.allowsPersonalizedLearning(normal, noLearning))
        assertFalse(SuggestionEligibility.allowsEnglishLearning(normal, noLearning))

        assertFalse(SuggestionEligibility.allowsPersonalizedLearning(visiblePassword, 0))
        assertFalse(SuggestionEligibility.allowsEnglishLearning(visiblePassword, 0))

        assertFalse(SuggestionEligibility.allowsPersonalizedLearning(numberPassword, 0))
        assertFalse(SuggestionEligibility.allowsEnglishLearning(numberPassword, 0))

        val noSuggestions = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        assertTrue(SuggestionEligibility.allowsPersonalizedLearning(noSuggestions, 0))
        assertFalse(SuggestionEligibility.allowsEnglishLearning(noSuggestions, 0))
    }
}
