package com.copydeep.deepkey.core.model

/** Standard 3-plane QWERTY page enum (also mapped to [KeyPageId] by QWERTY packs). */
enum class Plane {
    LETTERS,
    NUMBERS,
    SYMBOLS,
}

/**
 * Active page within Chinese 9-key (T9) mode.
 */
enum class T9Page {
    LETTERS,
    NUMBERS,
    NUMBERS_MORE,
    SYMBOLS_PRIMARY,
    SYMBOLS_SECONDARY,
}

/** Shift / Caps Lock state shared by the keyboard host and input drivers. */
enum class ShiftState { OFF, SHIFT, CAPS }

/** Semantic sound/haptic role of a key type. */
enum class KeyFeedbackRole {
    STANDARD,
    MODIFIER,
    DELETE,
}

/**
 * Declarative key type with all static visual, feedback, and gesture traits
 * co-located so adding a new key type is compiler-checked instead of requiring
 * error-prone edits across scattered policy sets.
 */
enum class KeyType(
    val isModifierCap: Boolean,
    val feedbackRole: KeyFeedbackRole,
    val isPlainSlideTarget: Boolean,
    val isIsolatedAction: Boolean,
    val isPlaneSwitchSlideExcluded: Boolean,
    val isPlaneSwitchChordBlocked: Boolean,
    val isShiftSlideTarget: Boolean,
) {
    CHAR(
        isModifierCap = false,
        feedbackRole = KeyFeedbackRole.STANDARD,
        isPlainSlideTarget = true,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = false,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = true,
    ),
    SHIFT(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),
    DELETE(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.DELETE,
        isPlainSlideTarget = false,
        isIsolatedAction = true,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),
    SPACE(
        isModifierCap = false,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = true,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = false,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = true,
    ),
    RETURN(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = true,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),
    SWITCH_NUMBERS(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = false,
        isPlaneSwitchChordBlocked = true,
        isShiftSlideTarget = false,
    ),
    SWITCH_SYMBOLS(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = true,
        isShiftSlideTarget = false,
    ),
    SWITCH_ALPHA(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = false,
        isPlaneSwitchChordBlocked = true,
        isShiftSlideTarget = false,
    ),

    /** Toggles / cycles active keyboard packs; occupies the iOS globe/emoji slot. */
    LANGUAGE(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = true,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = true,
        isShiftSlideTarget = false,
    ),
    /** iOS fullscreen-layout emoji key: opens the emoji full page. */
    EMOJI(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = true,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = true,
        isShiftSlideTarget = false,
    ),
    /** iOS fullscreen-layout dismiss key (replaces the dictation mic). */
    HIDE_KEYBOARD(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = true,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = true,
        isShiftSlideTarget = false,
    ),

    /** Chinese symbols-page kaomoji key; opens the candidate strip. */
    KAOMOJI(
        isModifierCap = false,
        feedbackRole = KeyFeedbackRole.STANDARD,
        isPlainSlideTarget = true,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = false,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),

    /** T9 letter key (`ABC`..`WXYZ`): sends digit `2`–`9` to T9 composing. */
    T9_LETTER(
        isModifierCap = false,
        feedbackRole = KeyFeedbackRole.STANDARD,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = false,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),

    /** T9 punctuation cycling key (`,。?!` on letters, `.,:` on numbers). */
    T9_PUNCT_CYCLE(
        isModifierCap = false,
        feedbackRole = KeyFeedbackRole.STANDARD,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = false,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),

    /** T9「选拼音」key: cycles locked first-syllable pinyin options. */
    T9_PINYIN_SELECT(
        isModifierCap = false,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),

    /** T9「分隔」key (replaces `^^` while composing): sends `'` delimiter. */
    T9_DELIMITER(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = false,
        isShiftSlideTarget = false,
    ),

    /** T9「更多」key on numbers page: toggles digits vs extra math/currency symbols. */
    T9_MORE(
        isModifierCap = true,
        feedbackRole = KeyFeedbackRole.MODIFIER,
        isPlainSlideTarget = false,
        isIsolatedAction = false,
        isPlaneSwitchSlideExcluded = true,
        isPlaneSwitchChordBlocked = true,
        isShiftSlideTarget = false,
    ),
}

/**
 * A fixed long-press candidate row anchored over a key.
 */
data class AccentRow(
    val anchor: String = "",
    val left: List<String> = emptyList(),
    val right: List<String> = emptyList(),
    /** Show the small gray 半/全 width hint in the popup's key cell. */
    val showWidthBadge: Boolean = false,
) {
    val size: Int get() = left.size + 1 + right.size
}

/**
 * A key before pixel layout. [xRef]/[widthRef] are in reference points.
 */
data class KeySpec(
    val id: String,
    val type: KeyType,
    /**
     * Display label. Required for keys without [chars]. CHAR keys normally
     * derive their face from [chars]; a non-empty label can still override it
     * for display without changing the committed value.
     */
    val label: String = "",
    val chars: List<String> = emptyList(),
    val xRef: Float,
    val widthRef: Float,
    val row: Int,
    /** Number of rows spanned vertically (`2` for T9 double-height Globe / Return). */
    val rowSpan: Int = 1,
    /** Optional cap-style override (e.g. T9 `^^` sits in the modifier column). */
    val modifierCap: Boolean? = null,
    /**
     * Bare icon key painted without a key cap / shadow (used by the iOS
     * fullscreen layout's bottom globe and dismiss icons).
     */
    val bareIcon: Boolean = false,
    /** Fixed candidate rows keyed by the exact base character (case-sensitive). */
    val accentRows: Map<String, AccentRow> = emptyMap(),
)

/**
 * Legacy shared T9 punctuation cycling constants retained for SPI source
 * compatibility. Canonical definitions now live inside `:packs:zh-t9` ([T9FlickSpec]).
 */
@Deprecated("Moved to T9FlickSpec inside :packs:zh-t9.")
object T9PunctuationSpecs {
    const val KEY_PUNCT_ZH = "t9:punct_zh"
    const val KEY_PUNCT_NUM = "t9:punct_num"
    const val DEFAULT_CYCLE_TIMEOUT_MS = 850L

    val ZH_PUNCT_CYCLE: List<String> = listOf("，", "。", "？", "！")
    val NUM_PUNCT_CYCLE: List<String> = listOf(".", ",", ":")
}
