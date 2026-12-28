package com.copydeep.deepkey.ime

import android.content.Context
import android.content.SharedPreferences
import com.copydeep.deepkey.keyboard.style.BlurBackend
import com.copydeep.deepkey.keyboard.style.ChineseLayout
import com.copydeep.deepkey.keyboard.style.FeedbackSettings
import com.copydeep.deepkey.keyboard.style.KeyboardLayoutMode
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.QuickPasteStyle
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode

/**
 * Local-only persistence for [KeyboardSettings]. Shares the `keyboard`
 * SharedPreferences file so preference changes push live to [DeepKeyService].
 */
class KeyboardSettingsStore(context: Context) {

    private val preferences: SharedPreferences =
        KeyboardPrefsMigration.open(context)

    fun load(): KeyboardSettings = KeyboardSettings(
        chineseLayouts = loadChineseLayouts(),
        keyboardLayoutMode = loadKeyboardLayoutMode(),
        portraitKeyHeightScale = loadOptionalFloat(KEY_PORTRAIT_KEY_HEIGHT_SCALE),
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
        clipboardCapsuleEnabled = loadBoolean(
            KEY_CLIPBOARD_CAPSULE_ENABLED,
            KeyboardSettings.DEFAULT_CLIPBOARD_CAPSULE_ENABLED,
        ),
        quickPasteStyle = loadQuickPasteStyle(),
        fuzzyPinyinEnabled = loadBoolean(
            KEY_FUZZY_PINYIN_ENABLED,
            KeyboardSettings.DEFAULT_FUZZY_PINYIN_ENABLED,
        ),
        pinyinCorrectionEnabled = loadBoolean(
            KEY_PINYIN_CORRECTION_ENABLED,
            KeyboardSettings.DEFAULT_PINYIN_CORRECTION_ENABLED,
        ),
        trackpadDragMode = loadTrackpadDragMode(),
        backdropBlurEnabled = loadBoolean(
            KEY_BACKDROP_BLUR_ENABLED,
            KeyboardSettings.DEFAULT_BACKDROP_BLUR_ENABLED,
        ),
        blurBackend = loadBlurBackend(),
        mixedEnglishEnabled = loadBoolean(
            KEY_MIXED_ENGLISH_ENABLED,
            KeyboardSettings.DEFAULT_MIXED_ENGLISH_ENABLED,
        ),
    ).sanitized()

    fun saveChineseLayouts(layouts: Set<ChineseLayout>) {
        preferences.edit()
            .putString(KEY_CHINESE_LAYOUTS, formatChineseLayouts(layouts))
            .apply()
    }

    /** Resets all feedback, feature, spacing, and typography settings to defaults, keeping keyboard layouts intact. */
    fun resetKeyboardSettings() {
        preferences.edit().apply {
            for (key in APPEARANCE_KEYS) remove(key)
            for (key in FEEDBACK_KEYS) remove(key)
            for (key in FEATURE_KEYS) remove(key)
        }.apply()
    }

    fun savePortraitKeyHeightScale(scale: Float) {
        if (!scale.isFinite()) return
        saveFloat(
            KEY_PORTRAIT_KEY_HEIGHT_SCALE,
            KeyboardSettings.clampPortraitKeyHeightScale(scale),
        )
    }

    fun resetPortraitKeyHeightScale() = removeKey(KEY_PORTRAIT_KEY_HEIGHT_SCALE)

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

    fun saveClipboardCapsuleEnabled(enabled: Boolean) {
        saveBoolean(KEY_CLIPBOARD_CAPSULE_ENABLED, enabled)
    }

    fun saveQuickPasteStyle(style: QuickPasteStyle) {
        preferences.edit().putString(KEY_QUICK_PASTE_STYLE, style.name).apply()
    }

    fun saveFuzzyPinyinEnabled(enabled: Boolean) {
        saveBoolean(KEY_FUZZY_PINYIN_ENABLED, enabled)
    }

    fun savePinyinCorrectionEnabled(enabled: Boolean) {
        saveBoolean(KEY_PINYIN_CORRECTION_ENABLED, enabled)
    }
    fun saveTrackpadDragMode(mode: TrackpadDragMode) {
        preferences.edit().putString(KEY_TRACKPAD_DRAG_MODE, mode.name).apply()
    }

    fun saveBackdropBlurEnabled(enabled: Boolean) {
        saveBoolean(KEY_BACKDROP_BLUR_ENABLED, enabled)
    }

    fun saveBlurBackend(backend: BlurBackend) {
        preferences.edit().putString(KEY_BLUR_BACKEND, backend.name).apply()
    }
    fun saveKeyboardLayoutMode(mode: KeyboardLayoutMode) {
        preferences.edit().putString(KEY_KEYBOARD_LAYOUT_MODE, mode.name).apply()
    }
    fun resetKeyboardLayoutMode() = removeKey(KEY_KEYBOARD_LAYOUT_MODE)

    fun saveMixedEnglishEnabled(enabled: Boolean) {
        saveBoolean(KEY_MIXED_ENGLISH_ENABLED, enabled)
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        preferences.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun loadChineseLayouts(): Set<ChineseLayout> =
        parseChineseLayouts(
            runCatching { preferences.getString(KEY_CHINESE_LAYOUTS, null) }.getOrNull(),
        )

    private fun loadBoolean(key: String, default: Boolean): Boolean =
        runCatching { preferences.getBoolean(key, default) }.getOrDefault(default)
    private fun loadTrackpadDragMode(): TrackpadDragMode =
        parseTrackpadDragMode(
            runCatching { preferences.getString(KEY_TRACKPAD_DRAG_MODE, null) }.getOrNull(),
        )
    private fun loadKeyboardLayoutMode(): KeyboardLayoutMode =
        parseKeyboardLayoutMode(
            runCatching { preferences.getString(KEY_KEYBOARD_LAYOUT_MODE, null) }.getOrNull(),
        )
    private fun loadQuickPasteStyle(): QuickPasteStyle =
        parseQuickPasteStyle(
            runCatching { preferences.getString(KEY_QUICK_PASTE_STYLE, null) }.getOrNull(),
        )

    private fun loadBlurBackend(): BlurBackend =
        parseBlurBackend(
            runCatching { preferences.getString(KEY_BLUR_BACKEND, null) }.getOrNull(),
        )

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
        const val KEY_CHINESE_LAYOUTS = "chinese_layouts"
        const val VALUE_CHINESE_NONE = ""
        const val KEY_PORTRAIT_KEY_HEIGHT_SCALE = "portrait_key_height_scale"
        const val KEY_PORTRAIT_BOTTOM_PT = "portrait_bottom_area_pt"
        const val KEY_LANDSCAPE_BOTTOM_PT = "landscape_bottom_area_pt"
        const val KEY_FONT_SCALE = "key_font_scale"
        const val KEY_ENGLISH_CANDIDATE_FONT_SCALE = "english_candidate_font_scale"
        const val KEY_CHINESE_CANDIDATE_FONT_SCALE = "chinese_candidate_font_scale"
        const val KEY_SOUND_ENABLED = "key_sound_enabled"
        const val KEY_HAPTIC_FEEDBACK_ENABLED = "haptic_feedback_enabled"
        const val KEY_CLIPBOARD_CAPSULE_ENABLED = "clipboard_capsule_enabled"
        const val KEY_QUICK_PASTE_STYLE = "quick_paste_style"
        const val KEY_FUZZY_PINYIN_ENABLED = "fuzzy_pinyin_enabled"
        const val KEY_PINYIN_CORRECTION_ENABLED = "pinyin_correction_enabled"
        const val KEY_TRACKPAD_DRAG_MODE = "trackpad_drag_mode"
        /** Historical key name kept so existing installs keep their blur preference. */
        const val KEY_BACKDROP_BLUR_ENABLED = "coloros_blur_enabled"
        const val KEY_BLUR_BACKEND = "blur_backend"
        const val KEY_KEYBOARD_LAYOUT_MODE = "keyboard_layout_mode"
        const val KEY_MIXED_ENGLISH_ENABLED = "mixed_english_enabled"
        internal fun parseTrackpadDragMode(stored: String?): TrackpadDragMode =
            TrackpadDragMode.entries.firstOrNull { it.name == stored }
                ?: KeyboardSettings.DEFAULT_TRACKPAD_DRAG_MODE

        internal fun parseBlurBackend(stored: String?): BlurBackend =
            BlurBackend.entries.firstOrNull { it.name == stored }
                ?: KeyboardSettings.DEFAULT_BLUR_BACKEND
        internal fun parseKeyboardLayoutMode(stored: String?): KeyboardLayoutMode =
            KeyboardLayoutMode.entries.firstOrNull { it.name == stored }
                ?: KeyboardSettings.DEFAULT_KEYBOARD_LAYOUT_MODE
        internal fun parseQuickPasteStyle(stored: String?): QuickPasteStyle =
            QuickPasteStyle.entries.firstOrNull { it.name == stored }
                ?: KeyboardSettings.DEFAULT_QUICK_PASTE_STYLE
        internal fun parseChineseLayout(stored: String?): ChineseLayout? = when (stored) {
            VALUE_CHINESE_NONE -> null
            ChineseLayout.T9.name -> ChineseLayout.T9
            ChineseLayout.QWERTY.name, null -> ChineseLayout.QWERTY
            else -> ChineseLayout.QWERTY
        }
        internal fun formatChineseLayouts(layouts: Set<ChineseLayout>): String =
            ChineseLayout.entries
                .filter { it in layouts }
                .joinToString(separator = ",") { it.name }
        internal fun parseChineseLayouts(stored: String?): Set<ChineseLayout> {
            if (stored == null) return KeyboardSettings.DEFAULT_CHINESE_LAYOUTS
            val trimmed = stored.trim()
            if (trimmed.isEmpty() || trimmed == KeyboardPrefsMigration.LEGACY_VALUE_CHINESE_NONE) {
                return emptySet()
            }
            val parsed = LinkedHashSet<ChineseLayout>(ChineseLayout.entries.size)
            for (token in trimmed.split(',')) {
                when (token.trim()) {
                    ChineseLayout.QWERTY.name -> parsed += ChineseLayout.QWERTY
                    ChineseLayout.T9.name -> parsed += ChineseLayout.T9
                }
            }
            return if (parsed.isEmpty()) KeyboardSettings.DEFAULT_CHINESE_LAYOUTS else parsed
        }

        private val APPEARANCE_KEYS = setOf(
            KEY_KEYBOARD_LAYOUT_MODE,
            KEY_PORTRAIT_KEY_HEIGHT_SCALE,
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

        private val FEATURE_KEYS = setOf(
            KEY_CLIPBOARD_CAPSULE_ENABLED,
            KEY_QUICK_PASTE_STYLE,
            KEY_FUZZY_PINYIN_ENABLED,
            KEY_PINYIN_CORRECTION_ENABLED,
            KEY_TRACKPAD_DRAG_MODE,
            KEY_BACKDROP_BLUR_ENABLED,
            KEY_BLUR_BACKEND,
            KEY_MIXED_ENGLISH_ENABLED,
        )

        private val ALL_KEYS = setOf(KEY_CHINESE_LAYOUTS) + APPEARANCE_KEYS + FEEDBACK_KEYS + FEATURE_KEYS

        /** True when [key] belongs to this store (or prefs were cleared). */
        fun isSettingsKey(key: String?): Boolean = key == null || key in ALL_KEYS
    }
}
