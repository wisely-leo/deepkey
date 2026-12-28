package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.Plane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorFieldProfileTest {

    private val enCaps: KeyboardCapabilities = KeyboardCapabilities(
        isAsciiSafe = true,
        supportsAutoCaps = true,
        usesComposingEngine = false,
        preferredLanguageTag = "en",
        usesT9Grid = false,
    )
    private val zhQwertyCaps: KeyboardCapabilities = KeyboardCapabilities(
        isAsciiSafe = false,
        supportsAutoCaps = false,
        usesComposingEngine = true,
        preferredLanguageTag = "zh",
        usesT9Grid = false,
    )
    private val zhT9Caps: KeyboardCapabilities = KeyboardCapabilities(
        isAsciiSafe = false,
        supportsAutoCaps = false,
        usesComposingEngine = true,
        preferredLanguageTag = "zh",
        usesT9Grid = true,
    )
    private val allCaps: List<KeyboardCapabilities> = listOf(enCaps, zhQwertyCaps, zhT9Caps)

    @Test
    fun normalTextAndNoSuggestionsAndFilterKeepFullCapabilities() {
        val cases = listOf(
            InputType.TYPE_CLASS_TEXT,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_FILTER,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_FILTER or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )
        for (inputType in cases) {
            val profile = EditorFieldProfile.from(inputType)
            assertEquals(EditorFieldProfile.FieldKind.STANDARD_TEXT, profile.kind)
            assertFalse(profile.isPassword)
            assertTrue(profile.showsEnglishSuggestions)
            assertTrue(profile.allowsPersonalizedLearning)
            assertTrue(profile.allowsEnglishLearning)
            assertTrue(profile.allowsClipboardCapsule)
            assertTrue(profile.allowsChinese)
            assertTrue(profile.showsChinesePredictions)
            assertFalse(profile.isRawKeyInput)
            assertEquals(Plane.LETTERS, profile.initialPlane)
            for (caps in allCaps) {
                assertEquals(EditorFieldProfile.EnglishFallback.NONE, profile.fallbackFor(caps))
            }
        }
    }

    @Test
    fun malformedClasslessMultilineTextIsNormalizedAsImplicitText() {
        // Real Douyin livestream comment EditorInfo captured via dumpsys:
        // inputType=0x20000 (TYPE_TEXT_FLAG_MULTI_LINE without TYPE_CLASS_TEXT),
        // imeOptions=0x10000004 (IME_FLAG_NO_EXTRACT_UI | IME_ACTION_SEND).
        val douyinLive = EditorFieldProfile.from(
            inputType = InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_SEND,
        )
        assertEquals(EditorFieldProfile.FieldKind.IMPLICIT_TEXT, douyinLive.kind)
        assertFalse(douyinLive.isPassword)
        assertTrue(douyinLive.allowsChinese)
        assertTrue(douyinLive.showsChinesePredictions)
        assertTrue(douyinLive.showsEnglishSuggestions)
        assertTrue(douyinLive.allowsPersonalizedLearning)
        assertTrue(douyinLive.allowsEnglishLearning)
        assertTrue(douyinLive.allowsClipboardCapsule)
        assertTrue(douyinLive.isMultilineText)
        assertFalse(douyinLive.isRawKeyInput)
        assertFalse(douyinLive.allowsAutoCaps)
        assertEquals(Plane.LETTERS, douyinLive.initialPlane)
        for (caps in allCaps) {
            assertEquals(EditorFieldProfile.EnglishFallback.NONE, douyinLive.fallbackFor(caps))
        }

        // Other text-exclusive flags without TYPE_CLASS_TEXT also normalize as IMPLICIT_TEXT.
        val classlessCapSentences = EditorFieldProfile.from(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        assertEquals(EditorFieldProfile.FieldKind.IMPLICIT_TEXT, classlessCapSentences.kind)
        assertTrue(classlessCapSentences.allowsChinese)
        assertTrue(classlessCapSentences.showsEnglishSuggestions)
        assertTrue(classlessCapSentences.allowsAutoCaps)
        assertFalse(classlessCapSentences.isRawKeyInput)

        // Malformed classless multiline + email keeps email SOFT fallback & suppresses suggestions/AutoCaps.
        val classlessMultilineEmail = EditorFieldProfile.from(
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        )
        assertEquals(EditorFieldProfile.FieldKind.IMPLICIT_TEXT, classlessMultilineEmail.kind)
        assertTrue(classlessMultilineEmail.isEmail)
        assertFalse(classlessMultilineEmail.showsEnglishSuggestions)
        assertFalse(classlessMultilineEmail.allowsAutoCaps)
        assertTrue(classlessMultilineEmail.allowsChinese)
        assertEquals(
            EditorFieldProfile.EnglishFallback.SOFT,
            classlessMultilineEmail.fallbackFor(zhQwertyCaps),
        )
    }

    @Test
    fun bareTypeNullAndStandaloneNoSuggestionsStayRawNullWithChineseEnabled() {
        // Termux default (TYPE_NULL = 0x0) and standalone NO_SUGGESTIONS (0x80000).
        for (inputType in listOf(InputType.TYPE_NULL, InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)) {
            val profile = EditorFieldProfile.from(inputType)
            assertEquals(EditorFieldProfile.FieldKind.RAW_NULL, profile.kind)
            assertFalse(profile.isPassword)
            assertTrue(profile.allowsChinese)
            assertFalse(profile.showsEnglishSuggestions)
            assertFalse(profile.allowsEnglishLearning)
            assertTrue(profile.allowsPersonalizedLearning)
            assertTrue(profile.allowsClipboardCapsule)
            assertTrue(profile.isRawKeyInput)
            assertFalse(profile.isMultilineText)
            assertFalse(profile.allowsAutoCaps)
            assertEquals(Plane.LETTERS, profile.initialPlane)
            for (caps in allCaps) {
                assertEquals(EditorFieldProfile.EnglishFallback.NONE, profile.fallbackFor(caps))
            }
        }
    }

    @Test
    fun hiddenTextPasswordsFailClosedAndHardLockEnglish() {
        val hiddenPasswords = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            // Classless malformed hidden passwords.
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )
        for (inputType in hiddenPasswords) {
            val profile = EditorFieldProfile.from(inputType)
            assertTrue(profile.isPassword)
            assertTrue(profile.isHiddenPassword)
            assertFalse(profile.isVisiblePassword)
            assertFalse(profile.allowsChinese)
            assertFalse(profile.showsEnglishSuggestions)
            assertFalse(profile.allowsPersonalizedLearning)
            assertFalse(profile.allowsEnglishLearning)
            assertFalse(profile.allowsClipboardCapsule)
            assertFalse(profile.allowsAutoCaps)
            assertEquals(Plane.LETTERS, profile.initialPlane)
            assertEquals(
                EditorFieldProfile.EnglishFallback.NONE,
                profile.fallbackFor(enCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.HARD,
                profile.fallbackFor(zhQwertyCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.HARD,
                profile.fallbackFor(zhT9Caps),
            )
        }
    }

    @Test
    fun visiblePasswordsAndTermuxCharBasedFailClosedForPrivacyYetSoftFallbackForGlobe() {
        val standardVisible = EditorFieldProfile.from(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        )
        assertEquals(EditorFieldProfile.FieldKind.STANDARD_TEXT, standardVisible.kind)
        assertFalse(standardVisible.isRawKeyInput)

        // Termux enforce-char-based-input omits TYPE_CLASS_* (0x00080090).
        val termuxCharBased = EditorFieldProfile.from(
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )
        assertEquals(EditorFieldProfile.FieldKind.CLASSLESS_PASSWORD, termuxCharBased.kind)
        assertTrue(termuxCharBased.isRawKeyInput)

        for (profile in listOf(standardVisible, termuxCharBased)) {
            assertTrue(profile.isPassword)
            assertFalse(profile.isHiddenPassword)
            assertTrue(profile.isVisiblePassword)
            assertFalse(profile.showsEnglishSuggestions)
            assertFalse(profile.allowsPersonalizedLearning)
            assertFalse(profile.allowsEnglishLearning)
            assertFalse(profile.allowsClipboardCapsule)
            assertFalse(profile.allowsAutoCaps)
            // Allows Chinese composing once the user explicitly taps Globe to override SOFT fallback,
            // while still suppressing idle next-word predictions so password text is never read.
            assertTrue(profile.allowsChinese)
            assertFalse(profile.showsChinesePredictions)
            assertEquals(
                EditorFieldProfile.EnglishFallback.NONE,
                profile.fallbackFor(enCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.SOFT,
                profile.fallbackFor(zhQwertyCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.SOFT,
                profile.fallbackFor(zhT9Caps),
            )
        }
    }

    @Test
    fun forceAsciiUsesSoftFallbackOnTextAndRawNullAndHardFallbackOnNumeric() {
        val forceAscii = EditorInfo.IME_FLAG_FORCE_ASCII
        val textCases = listOf(
            InputType.TYPE_CLASS_TEXT,
            InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            InputType.TYPE_NULL,
        )
        for (inputType in textCases) {
            val profile = EditorFieldProfile.from(inputType, forceAscii)
            assertTrue(profile.isForceAscii)
            assertTrue(profile.allowsChinese)
            assertEquals(
                EditorFieldProfile.EnglishFallback.NONE,
                profile.fallbackFor(enCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.SOFT,
                profile.fallbackFor(zhQwertyCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.SOFT,
                profile.fallbackFor(zhT9Caps),
            )
        }

        // Numeric + FORCE_ASCII: every non-ASCII pack (QWERTY and T9) unconditionally
        // HARD-falls back to the English QWERTY number page.
        val numericForceAscii = EditorFieldProfile.from(InputType.TYPE_CLASS_NUMBER, forceAscii)
        assertFalse(numericForceAscii.allowsChinese)
        assertEquals(
            EditorFieldProfile.EnglishFallback.NONE,
            numericForceAscii.fallbackFor(enCaps),
        )
        assertEquals(
            EditorFieldProfile.EnglishFallback.HARD,
            numericForceAscii.fallbackFor(zhQwertyCaps),
        )
        assertEquals(
            EditorFieldProfile.EnglishFallback.HARD,
            numericForceAscii.fallbackFor(zhT9Caps),
        )
    }

    @Test
    fun emailUriAndPhoneticVariationsFollowContract() {
        val email = EditorFieldProfile.from(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        )
        val webEmail = EditorFieldProfile.from(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
        )
        for (profile in listOf(email, webEmail)) {
            assertTrue(profile.isEmail)
            assertFalse(profile.showsEnglishSuggestions)
            assertFalse(profile.allowsEnglishLearning)
            assertTrue(profile.allowsPersonalizedLearning)
            assertTrue(profile.allowsChinese)
            assertEquals(
                EditorFieldProfile.EnglishFallback.SOFT,
                profile.fallbackFor(zhQwertyCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.SOFT,
                profile.fallbackFor(zhT9Caps),
            )
        }

        val uri = EditorFieldProfile.from(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        )
        assertTrue(uri.isUri)
        assertFalse(uri.showsEnglishSuggestions)
        assertFalse(uri.allowsEnglishLearning)
        assertTrue(uri.allowsChinese)
        assertEquals(
            EditorFieldProfile.EnglishFallback.NONE,
            uri.fallbackFor(zhQwertyCaps),
        )
        assertEquals(
            EditorFieldProfile.EnglishFallback.NONE,
            uri.fallbackFor(zhT9Caps),
        )

        val phonetic = EditorFieldProfile.from(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PHONETIC,
        )
        assertTrue(phonetic.isPhonetic)
        assertFalse(phonetic.showsEnglishSuggestions)
        assertFalse(phonetic.allowsEnglishLearning)
        assertTrue(phonetic.allowsChinese)
        assertEquals(
            EditorFieldProfile.EnglishFallback.NONE,
            phonetic.fallbackFor(zhQwertyCaps),
        )
    }

    @Test
    fun numericPhoneDateTimeAndNumericPasswordMapToNumbersPlaneAndModes() {
        val numNormal = InputType.TYPE_CLASS_NUMBER
        val numDecimal = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val numPassword = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val phone = InputType.TYPE_CLASS_PHONE
        val dateTime = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME

        for (inputType in listOf(numNormal, numDecimal, numPassword, phone, dateTime)) {
            val profile = EditorFieldProfile.from(inputType)
            assertEquals(EditorFieldProfile.FieldKind.NUMERIC, profile.kind)
            assertEquals(Plane.NUMBERS, profile.initialPlane)
            assertFalse(profile.allowsChinese)
            assertFalse(profile.showsEnglishSuggestions)
            assertFalse(profile.allowsAutoCaps)
            assertFalse(profile.isRawKeyInput)
            assertEquals(
                EditorFieldProfile.EnglishFallback.NONE,
                profile.fallbackFor(enCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.HARD,
                profile.fallbackFor(zhQwertyCaps),
            )
            assertEquals(
                EditorFieldProfile.EnglishFallback.HARD,
                profile.fallbackFor(zhT9Caps),
            )
        }

        val numPasswordProfile = EditorFieldProfile.from(numPassword)
        assertTrue(numPasswordProfile.isPassword)
        assertTrue(numPasswordProfile.isHiddenPassword)
        assertFalse(numPasswordProfile.allowsPersonalizedLearning)
        assertFalse(numPasswordProfile.allowsClipboardCapsule)

        // TYPE_NUMBER_FLAG_SIGNED (0x1000) shares the bit with TYPE_TEXT_FLAG_CAP_CHARACTERS
        // and must not leak as a text capitalization or multiline flag on numeric fields.
        val signedNumber = EditorFieldProfile.from(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL,
        )
        assertFalse(signedNumber.hasCapCharactersFlag)
        assertFalse(signedNumber.hasCapFlags)
        assertFalse(signedNumber.hasMultiLineFlag)
    }

    @Test
    fun noPersonalizedLearningFlagDisablesLearningWithoutAffectingSuggestions() {
        val noLearning = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        val normal = EditorFieldProfile.from(InputType.TYPE_CLASS_TEXT, noLearning)
        assertTrue(normal.showsEnglishSuggestions)
        assertFalse(normal.allowsPersonalizedLearning)
        assertFalse(normal.allowsEnglishLearning)
        assertTrue(normal.allowsChinese)

        val filterNoSuggestions = EditorFieldProfile.from(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_FILTER or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            noLearning,
        )
        assertTrue(filterNoSuggestions.showsEnglishSuggestions)
        assertFalse(filterNoSuggestions.allowsEnglishLearning)
    }

    @Test
    fun unknownClassFailsClosedForLearningYetNeverLocksOutChinese() {
        val unknown = EditorFieldProfile.from(0x0000000f)
        assertEquals(EditorFieldProfile.FieldKind.UNKNOWN_CLASS, unknown.kind)
        assertFalse(unknown.showsEnglishSuggestions)
        assertFalse(unknown.allowsPersonalizedLearning)
        assertFalse(unknown.allowsEnglishLearning)
        assertFalse(unknown.allowsAutoCaps)
        assertFalse(unknown.isRawKeyInput)
        assertEquals(Plane.LETTERS, unknown.initialPlane)
        assertTrue(unknown.allowsChinese)
        assertFalse(unknown.showsChinesePredictions)
        for (caps in allCaps) {
            assertEquals(EditorFieldProfile.EnglishFallback.NONE, unknown.fallbackFor(caps))
        }
    }
}
