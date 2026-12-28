package com.copydeep.deepkey.keyboard.candidate

/**
 * Display and interaction mode of the top candidate strip.
 */
enum class StripMode {
    QUICKTYPE,
    CHINESE,
    CHINESE_PREDICTION,
    KAOMOJI,
    /** Pack-owned scrollable auxiliary strip (e.g. T9 punctuation expansion). */
    PACK_AUXILIARY,
    @Deprecated("Use PACK_AUXILIARY.", ReplaceWith("PACK_AUXILIARY"))
    T9_PUNCTUATION,
    ;

    @Suppress("DEPRECATION")
    val isScrollable: Boolean
        get() = this == CHINESE ||
            this == CHINESE_PREDICTION ||
            this == KAOMOJI ||
            this == PACK_AUXILIARY ||
            this == T9_PUNCTUATION
}
