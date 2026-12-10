package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.keyboard.InputMode
import kotlin.math.roundToInt

/**
 * User-adjustable haptic and audio feedback preferences. Pure Kotlin so the
 * feedback dispatcher can be unit-tested on the JVM.
 */
data class FeedbackSettings(
    /** Whether key-press sound effects are enabled (default off). */
    val keySoundEnabled: Boolean = DEFAULT_KEY_SOUND_ENABLED,
    /** Whether key-press haptic feedback is enabled (default on). */
    val hapticFeedbackEnabled: Boolean = DEFAULT_HAPTIC_FEEDBACK_ENABLED,
) {
    companion object {
        const val DEFAULT_KEY_SOUND_ENABLED = false
        const val DEFAULT_HAPTIC_FEEDBACK_ENABLED = true

        val Default = FeedbackSettings()
    }
}

/**
 * User-adjustable keyboard preferences. Null fields use the built-in default
 * (or automatic policy for bottom blank areas) so "reset to default" and
 * future default tuning stay exact.
 *
 * Pure Kotlin (no Android imports) so clamping and SeekBar step conversions
 * can be unit-tested on the JVM.
 */
data class KeyboardSettings(
    /** Whether the English keyboard layout is enabled for language switching. */
    val englishEnabled: Boolean = true,
    /** Whether the Chinese Pinyin keyboard layout is enabled for language switching. */
    val chineseEnabled: Boolean = true,
    /** Portrait bottom blank area in reference pt (0..96); null = automatic. */
    val portraitBottomAreaPt: Float? = null,
    /** Landscape bottom blank area in reference pt (0..44); null = automatic. */
    val landscapeBottomAreaPt: Float? = null,
    /** Key cap, callout, accent and function-key text scale (0.80..1.20); null = 1.0. */
    val keyFontScale: Float? = null,
    /** English QuickType candidate strip text scale (0.80..1.20); null = 1.0. */
    val englishCandidateFontScale: Float? = null,
    /** Chinese and kaomoji candidate strip/panel text scale (0.80..1.20); null = 1.0. */
    val chineseCandidateFontScale: Float? = null,
    /** Whether key-press sound effects are enabled (default off). */
    val keySoundEnabled: Boolean = FeedbackSettings.DEFAULT_KEY_SOUND_ENABLED,
    /** Whether key-press haptic feedback is enabled (default on). */
    val hapticFeedbackEnabled: Boolean = FeedbackSettings.DEFAULT_HAPTIC_FEEDBACK_ENABLED,
    /**
     * Whether the ColorOS private backdrop blur is enabled behind the keyboard,
     * candidate panel, emoji page and clipboard page. Silently no-ops on other ROMs.
     */
    val colorOSBlurEnabled: Boolean = true,

    /**
     * Replaces the ten-column QWERTY letters plane with the simple nine-key
     * (T9-style multi-tap) grid. Toggled from the globe long-press menu.
     */
    val nineKeyEnabled: Boolean = false,

) {
    val canSwitchLanguage: Boolean
        get() = englishEnabled && chineseEnabled

    fun isModeEnabled(mode: InputMode): Boolean = when (mode) {
        InputMode.ENGLISH -> englishEnabled
        InputMode.CHINESE_PINYIN -> chineseEnabled
    }

    /** Returns [current] if still enabled, or the sole remaining enabled language. */
    fun resolveInputMode(current: InputMode): InputMode {
        val safe = sanitized()
        return when {
            safe.isModeEnabled(current) -> current
            safe.englishEnabled -> InputMode.ENGLISH
            else -> InputMode.CHINESE_PINYIN
        }
    }

    /** Returns the toggled language mode when both are enabled, or null when switching is locked. */
    fun toggledInputMode(current: InputMode): InputMode? {
        val safe = sanitized()
        if (!safe.canSwitchLanguage) return null
        return if (current == InputMode.ENGLISH) {
            InputMode.CHINESE_PINYIN
        } else {
            InputMode.ENGLISH
        }
    }

    val effectiveKeyFontScale: Float
        get() = clampFontScale(keyFontScale ?: DEFAULT_FONT_SCALE)

    val effectiveEnglishCandidateFontScale: Float
        get() = clampFontScale(englishCandidateFontScale ?: DEFAULT_FONT_SCALE)

    val effectiveChineseCandidateFontScale: Float
        get() = clampFontScale(chineseCandidateFontScale ?: DEFAULT_FONT_SCALE)

    val feedbackSettings: FeedbackSettings
        get() = FeedbackSettings(
            keySoundEnabled = keySoundEnabled,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )

    /**
     * True when all geometry- and typography-affecting fields match [other].
     * Toggling language or feedback preferences alone does not require a
     * metrics recompute or view relayout.
     */
    fun hasSameAppearance(other: KeyboardSettings): Boolean =
        portraitBottomAreaPt == other.portraitBottomAreaPt &&
            landscapeBottomAreaPt == other.landscapeBottomAreaPt &&
            keyFontScale == other.keyFontScale &&
            englishCandidateFontScale == other.englishCandidateFontScale &&
            chineseCandidateFontScale == other.chineseCandidateFontScale

    /** True when either key-press feedback toggle differs from its built-in default. */
    fun hasCustomizedFeedback(): Boolean =
        keySoundEnabled != FeedbackSettings.DEFAULT_KEY_SOUND_ENABLED ||
            hapticFeedbackEnabled != FeedbackSettings.DEFAULT_HAPTIC_FEEDBACK_ENABLED

    /**
     * Returns true when any appearance preference differs from its effective
     * built-in default (values manually dragged back to default count as default).
     */
    fun hasCustomizedAppearance(isButtonNavigation: Boolean): Boolean {
        val portraitDefaultPt = PortraitStyle.autoBottomAreaPt(isButtonNavigation).roundToInt()
        val landscapeDefaultPt = LandscapeStyle.autoBottomAreaPt().roundToInt()
        val portraitCustom = portraitBottomAreaPt?.roundToInt()?.let { it != portraitDefaultPt } == true
        val landscapeCustom = landscapeBottomAreaPt?.roundToInt()?.let { it != landscapeDefaultPt } == true
        val keyFontCustom = keyFontScale?.let {
            fontScaleToPercent(it) != DEFAULT_FONT_PERCENT
        } == true
        val enFontCustom = englishCandidateFontScale?.let {
            fontScaleToPercent(it) != DEFAULT_FONT_PERCENT
        } == true
        val zhFontCustom = chineseCandidateFontScale?.let {
            fontScaleToPercent(it) != DEFAULT_FONT_PERCENT
        } == true
        return portraitCustom || landscapeCustom || keyFontCustom || enFontCustom || zhFontCustom
    }

    fun sanitized(): KeyboardSettings {
        val bothDisabled = !englishEnabled && !chineseEnabled
        return copy(
            englishEnabled = if (bothDisabled) true else englishEnabled,
            chineseEnabled = if (bothDisabled) true else chineseEnabled,
            portraitBottomAreaPt = portraitBottomAreaPt?.takeIf { it.isFinite() }?.let(::clampPortraitBottomPt),
            landscapeBottomAreaPt = landscapeBottomAreaPt?.takeIf { it.isFinite() }?.let(::clampLandscapeBottomPt),
            keyFontScale = keyFontScale?.takeIf { it.isFinite() }?.let(::clampFontScale),
            englishCandidateFontScale = englishCandidateFontScale?.takeIf { it.isFinite() }?.let(::clampFontScale),
            chineseCandidateFontScale = chineseCandidateFontScale?.takeIf { it.isFinite() }?.let(::clampFontScale),
        )
    }

    companion object {
        val Default = KeyboardSettings()

        // Unified bottom blank area in reference pt (step 2 pt).
        const val MIN_BOTTOM_PT = 0
        const val STEP_BOTTOM_PT = 2
        const val MAX_PORTRAIT_BOTTOM_PT = AdaptivePolicy.MAX_PORTRAIT_BOTTOM_AREA_PT.toInt()
        const val MAX_LANDSCAPE_BOTTOM_PT = AdaptivePolicy.MAX_LANDSCAPE_BOTTOM_AREA_PT.toInt()
        const val PORTRAIT_BOTTOM_PROGRESS_MAX =
            (MAX_PORTRAIT_BOTTOM_PT - MIN_BOTTOM_PT) / STEP_BOTTOM_PT
        const val LANDSCAPE_BOTTOM_PROGRESS_MAX =
            (MAX_LANDSCAPE_BOTTOM_PT - MIN_BOTTOM_PT) / STEP_BOTTOM_PT

        // Relative typography scale (80%..120%, 5% step).
        const val MIN_FONT_PERCENT = 80
        const val MAX_FONT_PERCENT = 120
        const val STEP_FONT_PERCENT = 5
        const val DEFAULT_FONT_PERCENT = 100
        const val MIN_FONT_SCALE = MIN_FONT_PERCENT / 100f
        const val MAX_FONT_SCALE = MAX_FONT_PERCENT / 100f
        const val DEFAULT_FONT_SCALE = DEFAULT_FONT_PERCENT / 100f
        const val FONT_PROGRESS_MAX = (MAX_FONT_PERCENT - MIN_FONT_PERCENT) / STEP_FONT_PERCENT

        fun clampBottomPt(pt: Float, maxPt: Int): Float {
            if (!pt.isFinite()) return MIN_BOTTOM_PT.toFloat()
            return pt.coerceIn(MIN_BOTTOM_PT.toFloat(), maxPt.toFloat())
        }

        fun clampPortraitBottomPt(pt: Float): Float = clampBottomPt(pt, MAX_PORTRAIT_BOTTOM_PT)

        fun clampLandscapeBottomPt(pt: Float): Float = clampBottomPt(pt, MAX_LANDSCAPE_BOTTOM_PT)

        fun clampFontScale(scale: Float): Float {
            if (!scale.isFinite()) return DEFAULT_FONT_SCALE
            return scale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
        }

        /** Converts a bottom-spacing SeekBar progress to reference pt within `[0, maxPt]`. */
        fun bottomProgressToPt(progress: Int, maxPt: Int): Int =
            (MIN_BOTTOM_PT + progress * STEP_BOTTOM_PT).coerceIn(MIN_BOTTOM_PT, maxPt)

        /** Converts a bottom-spacing pt value to the nearest SeekBar progress. */
        fun bottomPtToProgress(pt: Float, maxPt: Int): Int {
            val maxProgress = (maxPt - MIN_BOTTOM_PT) / STEP_BOTTOM_PT
            return ((clampBottomPt(pt, maxPt) - MIN_BOTTOM_PT + STEP_BOTTOM_PT / 2f) / STEP_BOTTOM_PT)
                .toInt()
                .coerceIn(0, maxProgress)
        }

        fun portraitBottomProgressToPt(progress: Int): Int =
            bottomProgressToPt(progress, MAX_PORTRAIT_BOTTOM_PT)

        fun portraitBottomPtToProgress(pt: Float): Int =
            bottomPtToProgress(pt, MAX_PORTRAIT_BOTTOM_PT)

        fun landscapeBottomProgressToPt(progress: Int): Int =
            bottomProgressToPt(progress, MAX_LANDSCAPE_BOTTOM_PT)

        fun landscapeBottomPtToProgress(pt: Float): Int =
            bottomPtToProgress(pt, MAX_LANDSCAPE_BOTTOM_PT)

        /** Converts a font-scale SeekBar progress (0..8) to a scale factor (0.80..1.20). */
        fun fontProgressToScale(progress: Int): Float =
            fontProgressToPercent(progress) / 100f

        /** Converts a font-scale SeekBar progress (0..8) to a percentage (80..120). */
        fun fontProgressToPercent(progress: Int): Int =
            (MIN_FONT_PERCENT + progress * STEP_FONT_PERCENT)
                .coerceIn(MIN_FONT_PERCENT, MAX_FONT_PERCENT)

        /** Converts a font scale factor to the nearest SeekBar progress. */
        fun fontScaleToProgress(scale: Float): Int {
            val percent = fontScaleToPercent(scale)
            return ((percent - MIN_FONT_PERCENT + STEP_FONT_PERCENT / 2) / STEP_FONT_PERCENT)
                .coerceIn(0, FONT_PROGRESS_MAX)
        }

        /** Converts a font scale factor to a rounded percentage (80..120). */
        fun fontScaleToPercent(scale: Float): Int =
            (clampFontScale(scale) * 100f).roundToInt()
                .coerceIn(MIN_FONT_PERCENT, MAX_FONT_PERCENT)
    }
}
