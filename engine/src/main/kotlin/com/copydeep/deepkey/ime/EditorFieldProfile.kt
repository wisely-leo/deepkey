package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig

/**
 * Single source of truth normalizing raw Android `EditorInfo` (`inputType` +
 * `imeOptions`) into a semantic field profile shared by mode fallback,
 * Chinese composing, English QuickType, personalized learning, clipboard
 * capsule gating, AutoCaps, Return key multiline dispatch, raw-key deletion /
 * cursor movement, and initial keyboard plane selection.
 *
 * Design principles:
 * - **Privacy fails closed**: any password variation (hidden, visible, web,
 *   numeric, or classless compat such as Termux `0x00080090`), unknown class,
 *   or `IME_FLAG_NO_PERSONALIZED_LEARNING` disables local learning; password
 *   fields also hide QuickType, AutoCaps, and the clipboard paste capsule.
 * - **Language switching fails open**: only hidden-text passwords (`PASSWORD` /
 *   `WEB_PASSWORD`) and numeric/phone/datetime classes (across every non-ASCII
 *   pack, including both Chinese QWERTY and T9) use [EnglishFallback.HARD] to
 *   lock out Chinese and unify numeric input onto the English QWERTY number
 *   page. Fields that prefer English on entry yet may legitimately accept
 *   Chinese or suffer third-party misuse (email, `VISIBLE_PASSWORD`,
 *   `IME_FLAG_FORCE_ASCII`) use [EnglishFallback.SOFT] so the user always
 *   retains manual Globe control.
 * - **Malformed classless text normalization**: apps that set text-exclusive
 *   flags without `TYPE_CLASS_TEXT` (e.g. `TYPE_TEXT_FLAG_MULTI_LINE` =
 *   `0x20000`) are classified as [FieldKind.IMPLICIT_TEXT] and treated
 *   consistently across every downstream module.
 */
data class EditorFieldProfile(
    val kind: FieldKind,
    val isHiddenPassword: Boolean,
    val isVisiblePassword: Boolean,
    val isEmail: Boolean,
    val isUri: Boolean,
    val isPhonetic: Boolean,
    val isForceAscii: Boolean,
    val noPersonalizedLearning: Boolean,
    val hasMultiLineFlag: Boolean,
    val hasCapFlags: Boolean,
    val hasCapCharactersFlag: Boolean,
) {
    enum class FieldKind {
        /** Standard `TYPE_CLASS_TEXT` editor. */
        STANDARD_TEXT,

        /**
         * Non-password editor omitting `TYPE_CLASS_TEXT` (`TYPE_MASK_CLASS == 0`)
         * while carrying text-exclusive flags such as `TYPE_TEXT_FLAG_MULTI_LINE`
         * (`0x20000`).
         */
        IMPLICIT_TEXT,

        /**
         * Bare `TYPE_NULL` (`0x0`) or non-password classless editor without
         * text-exclusive flags (e.g. Termux default, games, raw custom views).
         */
        RAW_NULL,

        /**
         * Classless (`TYPE_NULL`) compatibility field carrying a text password
         * variation (e.g. Termux `enforce-char-based-input` `0x00080090`).
         */
        CLASSLESS_PASSWORD,

        /** Numeric, phone, or date/time input class (including numeric passwords). */
        NUMERIC,

        /** Unrecognized or future `TYPE_MASK_CLASS` value (5..15). */
        UNKNOWN_CLASS,
    }

    /**
     * Temporary English QWERTY fallback policy when the user's active keyboard
     * mode is Chinese:
     * - [NONE]: stay in the current Chinese mode.
     * - [SOFT]: switch temporarily to English QWERTY on field entry, allow
     *   manual Globe switching back to Chinese, and restore on leave.
     * - [HARD]: switch temporarily to English QWERTY, block Globe from
     *   switching back to Chinese in this field, and restore on leave.
     */
    enum class EnglishFallback {
        NONE,
        SOFT,
        HARD,
    }

    /** True for any hidden, visible, numeric, or classless-compat password field. */
    val isPassword: Boolean
        get() = isHiddenPassword || isVisiblePassword

    fun toKeyboardFieldConfig(): KeyboardFieldConfig = KeyboardFieldConfig(
        allowsChinese = allowsChinese,
        initialPlane = initialPlane,
        allowsAutoCaps = allowsAutoCaps,
        showsEnglishSuggestions = showsEnglishSuggestions,
        allowsPersonalizedLearning = allowsPersonalizedLearning,
        isPassword = isPassword,
        allowsClipboardCapsule = allowsClipboardCapsule,
    )

    /** True for standard or implicit (malformed classless) text editors. */
    val isTextLike: Boolean
        get() = kind == FieldKind.STANDARD_TEXT || kind == FieldKind.IMPLICIT_TEXT

    /**
     * True when the IME may record local usage history (RIME user dictionary,
     * Chinese/English frequency, emoji/kaomoji history) for this field.
     */
    val allowsPersonalizedLearning: Boolean
        get() = !isPassword && !noPersonalizedLearning && kind != FieldKind.UNKNOWN_CLASS

    /** True when the floating clipboard paste capsule may be shown for this field. */
    val allowsClipboardCapsule: Boolean
        get() = !isPassword

    /**
     * True when English QuickType suggestions are shown. Stays out of
     * passwords, non-text/raw fields, URI, email, and phonetic fields;
     * `TYPE_TEXT_FLAG_NO_SUGGESTIONS` and `TYPE_TEXT_VARIATION_FILTER` remain
     * eligible because DeepKey never performs automatic text replacement.
     */
    val showsEnglishSuggestions: Boolean
        get() = isTextLike && !isPassword && !isEmail && !isUri && !isPhonetic

    /** True when English word/bigram history may learn from this field. */
    val allowsEnglishLearning: Boolean
        get() = showsEnglishSuggestions && allowsPersonalizedLearning

    /** True when English auto-capitalization is enabled for this field. */
    val allowsAutoCaps: Boolean
        get() = isTextLike && hasCapFlags && !isPassword && !isEmail && !isUri

    /** True when this field requests unconditional all-caps auto-capitalization. */
    val isAllCaps: Boolean
        get() = allowsAutoCaps && hasCapCharactersFlag

    /** True when plain Return should commit `"\n"` rather than send `KEYCODE_ENTER`. */
    val isMultilineText: Boolean
        get() = isTextLike && hasMultiLineFlag

    /**
     * True when backspace and spacebar trackpad should dispatch raw virtual
     * `KeyEvent`s (`KEYCODE_DEL` / `DPAD`) without probing `InputConnection`
     * text context (e.g. Termux `TYPE_NULL` and `0x00080090`).
     */
    val isRawKeyInput: Boolean
        get() = kind == FieldKind.RAW_NULL || kind == FieldKind.CLASSLESS_PASSWORD

    /** Initial keyboard plane when focusing this field. */
    val initialPlane: Plane
        get() = if (kind == FieldKind.NUMERIC) Plane.NUMBERS else Plane.LETTERS

    /**
     * True when Chinese composing and the Chinese candidate strip are allowed.
     * Hidden passwords and numeric/phone/datetime classes disallow Chinese;
     * [EnglishFallback.SOFT] fields (`EMAIL`, `VISIBLE_PASSWORD`,
     * `IME_FLAG_FORCE_ASCII`) keep this true so manual Globe overrides work
     * cleanly while [allowsPersonalizedLearning] still guards sensitive fields.
     */
    val allowsChinese: Boolean
        get() = !isHiddenPassword && kind != FieldKind.NUMERIC

    /**
     * True when idle Chinese next-word predictions may read preceding editor
     * context via `getTextBeforeCursor()`. Excludes passwords (even when a
     * `VISIBLE_PASSWORD` field is manually overridden to Chinese) and unknown
     * classes so sensitive text is never fed into offline/user prediction.
     */
    val showsChinesePredictions: Boolean
        get() = allowsChinese && !isPassword && kind != FieldKind.UNKNOWN_CLASS

    /**
     * Resolves whether a pack with [capabilities] should temporarily fall back
     * to an ASCII-safe keyboard for this field. Numeric/phone/datetime fields
     * and hidden passwords unconditionally [EnglishFallback.HARD]-fall back
     * every non-ASCII pack to the ASCII-safe pack.
     */
    fun fallbackFor(capabilities: KeyboardCapabilities): EnglishFallback {
        if (capabilities.isAsciiSafe) return EnglishFallback.NONE
        if (kind == FieldKind.NUMERIC || isHiddenPassword) return EnglishFallback.HARD
        if (isVisiblePassword || isForceAscii || isEmail) return EnglishFallback.SOFT
        return EnglishFallback.NONE
    }

    companion object {
        private const val CAP_FLAGS =
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

        /**
         * Flags exclusive to `TYPE_CLASS_TEXT` with zero bit overlap against
         * numeric/datetime flags and absent from raw-key `TYPE_NULL` hacks
         * (such as Termux `0x00080090` or standalone `NO_SUGGESTIONS`).
         */
        private const val TEXT_EXCLUSIVE_FLAGS =
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
                InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE

        fun from(info: EditorInfo): EditorFieldProfile =
            from(info.inputType, info.imeOptions)

        fun from(inputType: Int, imeOptions: Int = 0): EditorFieldProfile {
            val inputClass = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION

            val isTextHiddenPassword = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            val isTextVisiblePassword = variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            val isTextPassword = isTextHiddenPassword || isTextVisiblePassword

            val kind = when (inputClass) {
                InputType.TYPE_CLASS_TEXT -> FieldKind.STANDARD_TEXT
                InputType.TYPE_NULL -> when {
                    isTextPassword -> FieldKind.CLASSLESS_PASSWORD
                    (inputType and TEXT_EXCLUSIVE_FLAGS) != 0 -> FieldKind.IMPLICIT_TEXT
                    else -> FieldKind.RAW_NULL
                }
                InputType.TYPE_CLASS_NUMBER,
                InputType.TYPE_CLASS_PHONE,
                InputType.TYPE_CLASS_DATETIME,
                -> FieldKind.NUMERIC
                else -> FieldKind.UNKNOWN_CLASS
            }

            val isHiddenPassword = when (inputClass) {
                InputType.TYPE_CLASS_TEXT,
                InputType.TYPE_NULL,
                -> isTextHiddenPassword
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
            val isVisiblePassword = when (inputClass) {
                InputType.TYPE_CLASS_TEXT,
                InputType.TYPE_NULL,
                -> isTextVisiblePassword
                else -> false
            }

            val textLike = kind == FieldKind.STANDARD_TEXT || kind == FieldKind.IMPLICIT_TEXT
            val isEmail = textLike && (
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                )
            val isUri = textLike && variation == InputType.TYPE_TEXT_VARIATION_URI
            val isPhonetic = textLike && variation == InputType.TYPE_TEXT_VARIATION_PHONETIC

            return EditorFieldProfile(
                kind = kind,
                isHiddenPassword = isHiddenPassword,
                isVisiblePassword = isVisiblePassword,
                isEmail = isEmail,
                isUri = isUri,
                isPhonetic = isPhonetic,
                isForceAscii = (imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII) != 0,
                noPersonalizedLearning = (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0,
                hasMultiLineFlag = textLike && (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0,
                hasCapFlags = textLike && (inputType and CAP_FLAGS) != 0,
                hasCapCharactersFlag = textLike && (inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0,
            )
        }
    }
}
