package com.copydeep.deepkey.ime

import android.content.Context
import android.content.SharedPreferences
import com.copydeep.deepkey.keyboard.style.ChineseLayout
import com.copydeep.deepkey.keyboard.style.FeedbackSettings
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode

/**
 * Local-only persistence for [KeyboardSettings]. Shares the `keyboard`
 * SharedPreferences file so preference changes push live to [DeepKeyService].
 */
class KeyboardSettingsStore(context: Context) {

    private val preferences: SharedPreferences =
        StoragePaths.keyboardPreferences(context)

    fun load(): KeyboardSettings = KeyboardSettings(
        chineseLayout = loadChineseLayout(),
        portraitBottomAreaPt = loadOptionalFloat(KEY_PORTRAIT_BOTTOM_PT),
        landscapeBottomAreaPt = loadOptionalFloat(KEY_LANDSCAPE_BOTTOM_PT),
        keyFontScale = loadOptionalFloat(KEY_FONT_SCALE),
        englishCandidateFontScale = loadOptionalFloat(KEY_ENGLISH_CANDIDATE_FONT_SCALE),
        chineseCandidateFontScale = loadOptionalFloat(KEY_CHINESE_CANDIDATE_FONT_SCALE),
        keySoundEnabled = loadBoolean(KEY_SOUND_ENABLED, FeedbackSettings.DEFAULT_KEY_SOUND_ENABLED),
        hapticFeedbackEnabled = loadBoolean(
            KEY_HAPTIC_FEEDBACK_ENABLED,
            FeedbackSettings.DEFAULT_HAPTIC_FEEDBACK_ENABLED,
        ),
        colorOSBlurEnabled = loadBoolean(
            KEY_BLUR_ENABLED,
            KeyboardSettings.DEFAULT_COLOROS_BLUR_ENABLED,
        ),
        trackpadDragMode = loadTrackpadDragMode(),
    ).sanitized()

    fun saveChineseLayout(layout: ChineseLayout?) {
        preferences.edit()
            .putString(KEY_CHINESE_LAYOUT, layout?.name ?: VALUE_CHINESE_NONE)
            .putBoolean(KEY_CHINESE_ENABLED, layout != null)
            .apply()
    }

    fun resetLanguageSettings() {
        preferences.edit().apply {
            for (key in LANGUAGE_KEYS) remove(key)
            remove(LEGACY_KEY_ENGLISH_ENABLED)
        }.apply()
    }

    fun resetAppearance() {
        preferences.edit().apply {
            for (key in APPEARANCE_KEYS) remove(key)
            for (key in LEGACY_KEYS) remove(key)
        }.apply()
    }

    fun savePortraitBottomAreaPt(pt: Float) {
        if (!pt.isFinite()) return
        saveFloat(KEY_PORTRAIT_BOTTOM_PT, KeyboardSettings.clampPortraitBottomPt(pt))
    }

    fun resetPortraitBottomAreaPt() = removeKey(KEY_PORTRAIT_BOTTOM_PT)

    fun saveLandscapeBottomAreaPt(pt: Float) {
        if (!pt.isFinite()) return
        saveFloat(KEY_LANDSCAPE_BOTTOM_PT, KeyboardSettings.clampLandscapeBottomPt(pt))
    }

    fun resetLandscapeBottomAreaPt() = removeKey(KEY_LANDSCAPE_BOTTOM_PT)

    fun saveKeyFontScale(scale: Float) {
        if (!scale.isFinite()) return
        saveFloat(KEY_FONT_SCALE, KeyboardSettings.clampFontScale(scale))
    }

    fun resetKeyFontScale() = removeKey(KEY_FONT_SCALE)

    fun saveEnglishCandidateFontScale(scale: Float) {
        if (!scale.isFinite()) return
        saveFloat(KEY_ENGLISH_CANDIDATE_FONT_SCALE, KeyboardSettings.clampFontScale(scale))
    }

    fun resetEnglishCandidateFontScale() = removeKey(KEY_ENGLISH_CANDIDATE_FONT_SCALE)

    fun saveChineseCandidateFontScale(scale: Float) {
        if (!scale.isFinite()) return
        saveFloat(KEY_CHINESE_CANDIDATE_FONT_SCALE, KeyboardSettings.clampFontScale(scale))
    }

    fun resetChineseCandidateFontScale() = removeKey(KEY_CHINESE_CANDIDATE_FONT_SCALE)

    fun saveKeySoundEnabled(enabled: Boolean) {
        saveBoolean(KEY_SOUND_ENABLED, enabled)
    }

    fun saveHapticFeedbackEnabled(enabled: Boolean) {
        saveBoolean(KEY_HAPTIC_FEEDBACK_ENABLED, enabled)
    }

    fun resetFeedbackSettings() {
        preferences.edit().apply {
            for (key in FEEDBACK_KEYS) remove(key)
        }.apply()
    }

    /** Backdrop blur is a feature toggle, so it survives [resetAppearance]. */
    fun saveColorOSBlurEnabled(enabled: Boolean) {
        saveBoolean(KEY_BLUR_ENABLED, enabled)
    }

    fun resetColorOSBlurEnabled() = removeKey(KEY_BLUR_ENABLED)

    /** Trackpad drag style is a feature toggle, so it survives [resetAppearance]. */
    fun saveTrackpadDragMode(mode: TrackpadDragMode) {
        preferences.edit().putString(KEY_TRACKPAD_DRAG_MODE, mode.name).apply()
    }

    fun resetTrackpadDragMode() {
        preferences.edit()
            .remove(KEY_TRACKPAD_DRAG_MODE)
            .remove(KEY_LEGACY_PREVIEW_CURSOR_ENABLED)
            .apply()
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        preferences.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun loadChineseLayout(): ChineseLayout? {
        if (preferences.contains(KEY_CHINESE_LAYOUT)) {
            return parseChineseLayout(
                runCatching { preferences.getString(KEY_CHINESE_LAYOUT, null) }.getOrNull(),
            )
        }
        // Migrate legacy v1.1.x preference: chinese_enabled=true -> QWERTY, false -> off.
        val legacyEnabled = loadBoolean(KEY_CHINESE_ENABLED, true)
        return if (legacyEnabled) ChineseLayout.QWERTY else null
    }

    private fun loadBoolean(key: String, default: Boolean): Boolean =
        runCatching { preferences.getBoolean(key, default) }.getOrDefault(default)

    private fun loadTrackpadDragMode(): TrackpadDragMode {
        val stored = runCatching { preferences.getString(KEY_TRACKPAD_DRAG_MODE, null) }.getOrNull()
        if (stored != null) return parseTrackpadDragMode(stored)
        // Migrate the earlier on/off switch: on was the preview overlay, off the live move.
        return if (loadBoolean(KEY_LEGACY_PREVIEW_CURSOR_ENABLED, false)) {
            TrackpadDragMode.PREVIEW
        } else {
            KeyboardSettings.DEFAULT_TRACKPAD_DRAG_MODE
        }
    }

    private fun loadOptionalFloat(key: String): Float? {
        if (!preferences.contains(key)) return null
        val value = runCatching { preferences.getFloat(key, Float.NaN) }.getOrDefault(Float.NaN)
        return value.takeIf { it.isFinite() && it >= 0f }
    }

    private fun saveFloat(key: String, value: Float) {
        preferences.edit().putFloat(key, value).apply()
    }

    private fun saveBoolean(key: String, value: Boolean) {
        preferences.edit().putBoolean(key, value).apply()
    }

    private fun removeKey(key: String) {
        preferences.edit().remove(key).apply()
    }

    companion object {
        private const val LEGACY_KEY_ENGLISH_ENABLED = "english_enabled"
        const val KEY_CHINESE_ENABLED = "chinese_enabled"
        const val KEY_CHINESE_LAYOUT = "chinese_layout"
        const val VALUE_CHINESE_NONE = "NONE"
        const val KEY_PORTRAIT_BOTTOM_PT = "portrait_bottom_area_pt"
        const val KEY_LANDSCAPE_BOTTOM_PT = "landscape_bottom_area_pt"
        private const val LEGACY_KEY_PORTRAIT_BOTTOM_DP = "portrait_bottom_area_dp"
        const val KEY_FONT_SCALE = "key_font_scale"
        const val KEY_ENGLISH_CANDIDATE_FONT_SCALE = "english_candidate_font_scale"
        const val KEY_CHINESE_CANDIDATE_FONT_SCALE = "chinese_candidate_font_scale"
        const val KEY_SOUND_ENABLED = "key_sound_enabled"
        const val KEY_HAPTIC_FEEDBACK_ENABLED = "haptic_feedback_enabled"
        const val KEY_BLUR_ENABLED = "coloros_blur_enabled"
        const val KEY_TRACKPAD_DRAG_MODE = "trackpad_drag_mode"
        private const val KEY_LEGACY_PREVIEW_CURSOR_ENABLED = "preview_cursor_enabled"

        internal fun parseChineseLayout(stored: String?): ChineseLayout? = when (stored) {
            VALUE_CHINESE_NONE -> null
            ChineseLayout.T9.name -> ChineseLayout.T9
            ChineseLayout.QWERTY.name, null -> ChineseLayout.QWERTY
            else -> ChineseLayout.QWERTY
        }

        internal fun parseTrackpadDragMode(stored: String?): TrackpadDragMode =
            TrackpadDragMode.entries.firstOrNull { it.name == stored }
                ?: KeyboardSettings.DEFAULT_TRACKPAD_DRAG_MODE

        private val LEGACY_KEYS = setOf(
            LEGACY_KEY_PORTRAIT_BOTTOM_DP,
            "portrait_trackpad_step_dp",
            "landscape_trackpad_step_dp",
        )

        private val LANGUAGE_KEYS = setOf(
            KEY_CHINESE_ENABLED,
            KEY_CHINESE_LAYOUT,
        )

        private val APPEARANCE_KEYS = setOf(
            KEY_PORTRAIT_BOTTOM_PT,
            KEY_LANDSCAPE_BOTTOM_PT,
            KEY_FONT_SCALE,
            KEY_ENGLISH_CANDIDATE_FONT_SCALE,
            KEY_CHINESE_CANDIDATE_FONT_SCALE,
        )

        private val FEEDBACK_KEYS = setOf(
            KEY_SOUND_ENABLED,
            KEY_HAPTIC_FEEDBACK_ENABLED,
        )

        private val ALL_KEYS =
            LANGUAGE_KEYS + APPEARANCE_KEYS + FEEDBACK_KEYS +
                setOf(KEY_BLUR_ENABLED, KEY_TRACKPAD_DRAG_MODE)

        /** True when [key] belongs to this store (or prefs were cleared). */
        fun isSettingsKey(key: String?): Boolean = key == null || key in ALL_KEYS
    }
}
