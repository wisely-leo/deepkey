package com.copydeep.deepkey.keyboard.style

import com.copydeep.deepkey.core.model.KeyboardPackId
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
 * 26-key keyboard layout style. [FULLSCREEN] mirrors the iOS fullscreen layout
 * (emoji key on the bottom row plus bare globe / dismiss icons in the bottom
 * accessory area); it never applies to the T9 pack.
 */
enum class KeyboardLayoutMode {
    STANDARD,
    FULLSCREEN,
}

/**
 * Presentation style for the quick-paste offer. [CANDIDATE_STRIP] keeps the
 * fork's one-shot chip at the head of the candidate strip; [CAPSULE] uses the
 * upstream floating capsule above the keyboard. Only the presentation differs:
 * both share the upstream pending-clip state and freshness window.
 */
enum class QuickPasteStyle {
    CANDIDATE_STRIP,
    CAPSULE,
}

/** Which system API paints the keyboard backdrop blur. */
enum class BlurBackend {
    /** Prefer the ColorOS private API when available, otherwise native window blur. */
    AUTO,

    /** ColorOS private `ViewRootManager` blur drawable (view-scoped bounds). */
    COLOROS,

    /** AOSP `Window.setBackgroundBlurRadius` (API 31+, region pinned to the keyboard view). */
    NATIVE_WINDOW,
}

/** Built-in Simplified Chinese keyboard layouts selectable alongside English. */
enum class ChineseLayout {
    QWERTY,
    T9;

    val packId: KeyboardPackId
        get() = when (this) {
            QWERTY -> KeyboardPackId.ZH_QWERTY
            T9 -> KeyboardPackId.ZH_T9
        }
}

/**
 * Specification for a percentage-based relative scale slider (e.g. font size
 * `80%..120%` or portrait key height `90%..115%`, step `5%`, default `100%`).
 */
data class PercentScaleSpec(
    val minPercent: Int,
    val maxPercent: Int,
    val stepPercent: Int = 5,
    val defaultPercent: Int = 100,
) {
    val minScale: Float get() = minPercent / 100f
    val maxScale: Float get() = maxPercent / 100f
    val defaultScale: Float get() = defaultPercent / 100f
    val progressMax: Int get() = (maxPercent - minPercent) / stepPercent

    fun clamp(scale: Float): Float {
        if (!scale.isFinite()) return defaultScale
        return scale.coerceIn(minScale, maxScale)
    }

    fun progressToPercent(progress: Int): Int =
        (minPercent + progress * stepPercent).coerceIn(minPercent, maxPercent)

    fun progressToScale(progress: Int): Float = progressToPercent(progress) / 100f

    fun scaleToPercent(scale: Float): Int =
        (clamp(scale) * 100f).roundToInt().coerceIn(minPercent, maxPercent)

    fun scaleToProgress(scale: Float): Int {
        val percent = scaleToPercent(scale)
        return ((percent - minPercent + stepPercent / 2) / stepPercent)
            .coerceIn(0, progressMax)
    }

    fun isCustomized(scale: Float?): Boolean =
        scale?.let { scaleToPercent(it) != defaultPercent } == true
}

/**
 * User-adjustable keyboard preferences. Null appearance fields use the built-in
 * default (or automatic policy for bottom blank areas) so "reset to default"
 * and future default tuning stay exact.
 *
 * English QWERTY is always enabled; Simplified Chinese layouts ([ChineseLayout.QWERTY]
 * and [ChineseLayout.T9]) may be independently enabled in any combination (0–2).
 *
 * Pure Kotlin (no Android imports) so clamping and SeekBar step conversions
 * can be unit-tested on the JVM.
 */
data class KeyboardSettings(
    /** Enabled Simplified Chinese layouts (empty = Chinese disabled). */
    val chineseLayouts: Set<ChineseLayout> = DEFAULT_CHINESE_LAYOUTS,
    /** 26-key key layout style (standard vs iOS fullscreen); ignored by T9. */
    val keyboardLayoutMode: KeyboardLayoutMode = DEFAULT_KEYBOARD_LAYOUT_MODE,
    /** Portrait key height scale (0.90..1.15); null = 1.0 (applies to portrait QWERTY & T9). */
    val portraitKeyHeightScale: Float? = null,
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
    /** Whether quick paste (candidate-strip chip or floating capsule) is enabled (default on). */
    val clipboardCapsuleEnabled: Boolean = DEFAULT_CLIPBOARD_CAPSULE_ENABLED,
    /** How the quick-paste offer is presented (default: fork candidate strip). */
    val quickPasteStyle: QuickPasteStyle = DEFAULT_QUICK_PASTE_STYLE,
    /** Whether bidirectional Chinese fuzzy pinyin matching is enabled (default on). */
    val fuzzyPinyinEnabled: Boolean = DEFAULT_FUZZY_PINYIN_ENABLED,
    /** Whether 26-key Chinese fallback pinyin typo correction is enabled (default on). */
    val pinyinCorrectionEnabled: Boolean = DEFAULT_PINYIN_CORRECTION_ENABLED,
    /** Space-bar trackpad drag style (off by default). */
    val trackpadDragMode: TrackpadDragMode = DEFAULT_TRACKPAD_DRAG_MODE,
    /** Whether the glass blur sits behind the keyboard (default on). */
    val backdropBlurEnabled: Boolean = DEFAULT_BACKDROP_BLUR_ENABLED,
    /** Preferred backdrop blur implementation (default: automatic). */
    val blurBackend: BlurBackend = DEFAULT_BLUR_BACKEND,
    /** Whether 26-key Chinese mixed short-English word candidates are enabled (default on). */
    val mixedEnglishEnabled: Boolean = DEFAULT_MIXED_ENGLISH_ENABLED,
) {
    /** True when at least one Simplified Chinese layout is enabled. */
    val chineseEnabled: Boolean
        get() = chineseLayouts.isNotEmpty()

    /** Enabled keyboard pack IDs in fixed Globe-key cycle order (`EN_QWERTY -> ZH_QWERTY -> ZH_T9`). */
    fun enabledPackIds(): List<KeyboardPackId> = buildList(1 + chineseLayouts.size) {
        add(KeyboardPackId.EN_QWERTY)
        for (layout in ChineseLayout.entries) {
            if (layout in chineseLayouts) add(layout.packId)
        }
    }

    val effectivePortraitKeyHeightScale: Float
        get() = PORTRAIT_KEY_HEIGHT_SCALE_SPEC.clamp(
            portraitKeyHeightScale ?: PORTRAIT_KEY_HEIGHT_SCALE_SPEC.defaultScale,
        )

    val effectiveKeyFontScale: Float
        get() = FONT_SCALE_SPEC.clamp(keyFontScale ?: FONT_SCALE_SPEC.defaultScale)

    val effectiveEnglishCandidateFontScale: Float
        get() = FONT_SCALE_SPEC.clamp(englishCandidateFontScale ?: FONT_SCALE_SPEC.defaultScale)

    val effectiveChineseCandidateFontScale: Float
        get() = FONT_SCALE_SPEC.clamp(chineseCandidateFontScale ?: FONT_SCALE_SPEC.defaultScale)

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
        keyboardLayoutMode == other.keyboardLayoutMode &&
            portraitKeyHeightScale == other.portraitKeyHeightScale &&
            portraitBottomAreaPt == other.portraitBottomAreaPt &&
            landscapeBottomAreaPt == other.landscapeBottomAreaPt &&
            keyFontScale == other.keyFontScale &&
            englishCandidateFontScale == other.englishCandidateFontScale &&
            chineseCandidateFontScale == other.chineseCandidateFontScale

    /** True when either key-press feedback toggle differs from its built-in default. */
    fun hasCustomizedFeedback(): Boolean =
        keySoundEnabled != FeedbackSettings.DEFAULT_KEY_SOUND_ENABLED ||
            hapticFeedbackEnabled != FeedbackSettings.DEFAULT_HAPTIC_FEEDBACK_ENABLED

    /** True when any feature toggle (quick paste, fuzzy pinyin, pinyin correction, mixed English, trackpad, blur) differs from its default. */
    fun hasCustomizedFeatures(): Boolean =
        clipboardCapsuleEnabled != DEFAULT_CLIPBOARD_CAPSULE_ENABLED ||
            quickPasteStyle != DEFAULT_QUICK_PASTE_STYLE ||
            fuzzyPinyinEnabled != DEFAULT_FUZZY_PINYIN_ENABLED ||
            pinyinCorrectionEnabled != DEFAULT_PINYIN_CORRECTION_ENABLED ||
            mixedEnglishEnabled != DEFAULT_MIXED_ENGLISH_ENABLED ||
            trackpadDragMode != DEFAULT_TRACKPAD_DRAG_MODE ||
            backdropBlurEnabled != DEFAULT_BACKDROP_BLUR_ENABLED ||
            blurBackend != DEFAULT_BLUR_BACKEND

    /** True when any feedback or feature toggle differs from its default. */
    fun hasCustomizedInteraction(): Boolean =
        hasCustomizedFeedback() || hasCustomizedFeatures()

    /** True when any setting managed by `KeyboardSettingsActivity` differs from its default. */
    fun hasCustomizedSettings(isButtonNavigation: Boolean): Boolean =
        hasCustomizedInteraction() || hasCustomizedAppearance(isButtonNavigation)

    /**
     * Returns true when any appearance preference differs from its effective
     * built-in default (values manually dragged back to default count as default).
     */
    fun hasCustomizedAppearance(isButtonNavigation: Boolean): Boolean {
        val clean = sanitized()
        val portraitDefaultPt = PortraitStyle.autoBottomAreaPt(isButtonNavigation).roundToInt()
        val landscapeDefaultPt = LandscapeStyle.autoBottomAreaPt().roundToInt()
        val portraitKeyHeightCustom =
            PORTRAIT_KEY_HEIGHT_SCALE_SPEC.isCustomized(clean.portraitKeyHeightScale)
        val portraitCustom = clean.portraitBottomAreaPt?.roundToInt()?.let { it != portraitDefaultPt } == true
        val landscapeCustom = clean.landscapeBottomAreaPt?.roundToInt()?.let { it != landscapeDefaultPt } == true
        val keyFontCustom = FONT_SCALE_SPEC.isCustomized(clean.keyFontScale)
        val enFontCustom = FONT_SCALE_SPEC.isCustomized(clean.englishCandidateFontScale)
        val zhFontCustom = FONT_SCALE_SPEC.isCustomized(clean.chineseCandidateFontScale)
        val layoutCustom = clean.keyboardLayoutMode != DEFAULT_KEYBOARD_LAYOUT_MODE
        return portraitKeyHeightCustom || portraitCustom || landscapeCustom ||
            keyFontCustom || enFontCustom || zhFontCustom || layoutCustom
    }

    fun sanitized(): KeyboardSettings = copy(
        portraitKeyHeightScale = portraitKeyHeightScale?.takeIf { it.isFinite() }?.let(::clampPortraitKeyHeightScale),
        portraitBottomAreaPt = portraitBottomAreaPt?.takeIf { it.isFinite() }?.let(::clampPortraitBottomPt),
        landscapeBottomAreaPt = landscapeBottomAreaPt?.takeIf { it.isFinite() }?.let(::clampLandscapeBottomPt),
        keyFontScale = keyFontScale?.takeIf { it.isFinite() }?.let(::clampFontScale),
        englishCandidateFontScale = englishCandidateFontScale?.takeIf { it.isFinite() }?.let(::clampFontScale),
        chineseCandidateFontScale = chineseCandidateFontScale?.takeIf { it.isFinite() }?.let(::clampFontScale),
    )

    companion object {
        val DEFAULT_CHINESE_LAYOUTS: Set<ChineseLayout> = setOf(ChineseLayout.QWERTY)

        const val DEFAULT_CLIPBOARD_CAPSULE_ENABLED = true
        val DEFAULT_QUICK_PASTE_STYLE = QuickPasteStyle.CANDIDATE_STRIP
        const val DEFAULT_FUZZY_PINYIN_ENABLED = true
        const val DEFAULT_PINYIN_CORRECTION_ENABLED = true
        const val DEFAULT_MIXED_ENGLISH_ENABLED = true
        const val DEFAULT_BACKDROP_BLUR_ENABLED = true
        val DEFAULT_BLUR_BACKEND = BlurBackend.AUTO
        val DEFAULT_TRACKPAD_DRAG_MODE = TrackpadDragMode.NONE
        val DEFAULT_KEYBOARD_LAYOUT_MODE = KeyboardLayoutMode.STANDARD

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

        // Portrait key height scale (90%..115%, 5% step, default 100%).
        val PORTRAIT_KEY_HEIGHT_SCALE_SPEC = PercentScaleSpec(
            minPercent = (AdaptivePolicy.MIN_PORTRAIT_KEY_HEIGHT_SCALE * 100f).roundToInt(),
            maxPercent = (AdaptivePolicy.MAX_PORTRAIT_KEY_HEIGHT_SCALE * 100f).roundToInt(),
            stepPercent = 5,
            defaultPercent = (AdaptivePolicy.DEFAULT_PORTRAIT_KEY_HEIGHT_SCALE * 100f).roundToInt(),
        )

        // Relative typography scale (80%..120%, 5% step, default 100%).
        val FONT_SCALE_SPEC = PercentScaleSpec(
            minPercent = 80,
            maxPercent = 120,
            stepPercent = 5,
            defaultPercent = 100,
        )
        const val MIN_FONT_PERCENT = 80
        const val MAX_FONT_PERCENT = 120
        const val STEP_FONT_PERCENT = 5
        const val DEFAULT_FONT_PERCENT = 100
        const val MIN_FONT_SCALE = MIN_FONT_PERCENT / 100f
        const val MAX_FONT_SCALE = MAX_FONT_PERCENT / 100f
        const val DEFAULT_FONT_SCALE = DEFAULT_FONT_PERCENT / 100f
        const val FONT_PROGRESS_MAX = (MAX_FONT_PERCENT - MIN_FONT_PERCENT) / STEP_FONT_PERCENT

        fun clampPortraitKeyHeightScale(scale: Float): Float =
            PORTRAIT_KEY_HEIGHT_SCALE_SPEC.clamp(scale)

        fun clampBottomPt(pt: Float, maxPt: Int): Float {
            if (!pt.isFinite()) return MIN_BOTTOM_PT.toFloat()
            return pt.coerceIn(MIN_BOTTOM_PT.toFloat(), maxPt.toFloat())
        }

        fun clampPortraitBottomPt(pt: Float): Float = clampBottomPt(pt, MAX_PORTRAIT_BOTTOM_PT)

        fun clampLandscapeBottomPt(pt: Float): Float = clampBottomPt(pt, MAX_LANDSCAPE_BOTTOM_PT)

        fun clampFontScale(scale: Float): Float = FONT_SCALE_SPEC.clamp(scale)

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
        fun fontProgressToScale(progress: Int): Float = FONT_SCALE_SPEC.progressToScale(progress)

        /** Converts a font-scale SeekBar progress (0..8) to a percentage (80..120). */
        fun fontProgressToPercent(progress: Int): Int = FONT_SCALE_SPEC.progressToPercent(progress)

        /** Converts a font scale factor to the nearest SeekBar progress. */
        fun fontScaleToProgress(scale: Float): Int = FONT_SCALE_SPEC.scaleToProgress(scale)

        /** Converts a font scale factor to a rounded percentage (80..120). */
        fun fontScaleToPercent(scale: Float): Int = FONT_SCALE_SPEC.scaleToPercent(scale)
    }
}
