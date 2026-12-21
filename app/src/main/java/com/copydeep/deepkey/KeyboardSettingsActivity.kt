package com.copydeep.deepkey

import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.LandscapeStyle
import com.copydeep.deepkey.keyboard.style.PortraitStyle
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.ui.chrome.AppLocaleActivity
import com.copydeep.deepkey.ui.chrome.IosScreenChrome
import com.copydeep.deepkey.ui.chrome.KeyboardLayoutDialog
import com.copydeep.deepkey.ui.chrome.QuickPasteStyleDialog
import com.copydeep.deepkey.ui.chrome.TrackpadDragDialog
import kotlin.math.roundToInt

/**
 * Secondary screen for keyboard settings (interaction toggles, portrait and
 * landscape bottom spacing, and key/candidate font sizes).
 */
class KeyboardSettingsActivity : AppLocaleActivity() {

    private lateinit var settingsStore: KeyboardSettingsStore
    private val settingsSyncs = mutableListOf<(KeyboardSettings) -> Unit>()
    private lateinit var resetAllRow: View
    private var isButtonNavigation = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_keyboard_settings)

        IosScreenChrome.bindSubpageTopBar(this, R.string.keyboard_settings_title)
        IosScreenChrome.applySubpageWindowInsets(
            root = findViewById(R.id.subpage_root),
            content = findViewById(R.id.settings_content),
        )

        settingsStore = KeyboardSettingsStore(this)
        isButtonNavigation = KeyboardEnvironment.isButtonNavigation(this)
        resetAllRow = findViewById(R.id.settings_reset_all_row)

        bindInteractionToggles()
        bindAllSettingsSliders()
        resetAllRow.setOnClickListener {
            val current = settingsStore.load()
            if (!IosScreenChrome.hasCustomizedKeyboardSettings(this, current, isButtonNavigation)) {
                return@setOnClickListener
            }
            showManagedDialog {
                IosScreenChrome.showIosConfirmDialog(
                    context = this,
                    titleRes = R.string.settings_reset_all,
                    messageRes = R.string.settings_reset_all_confirm,
                    positiveRes = R.string.settings_reset_all_positive,
                ) {
                    settingsStore.resetKeyboardSettings()
                    syncSettingsUi()
                    Toast.makeText(this, R.string.settings_reset_all_done, Toast.LENGTH_SHORT).show()
                }
            }
        }
        syncSettingsUi()
    }

    override fun onResume() {
        super.onResume()
        if (isRecreatingForLocale) return
        isButtonNavigation = KeyboardEnvironment.isButtonNavigation(this)
        syncSettingsUi()
    }

    private fun bindInteractionToggles() {
        bindToggleRow(
            rowId = R.id.setting_key_sound_row,
            titleId = R.id.setting_key_sound_title,
            checkId = R.id.setting_key_sound_check,
            read = { it.keySoundEnabled },
            save = { settingsStore.saveKeySoundEnabled(it) },
        )
        bindToggleRow(
            rowId = R.id.setting_haptic_feedback_row,
            titleId = R.id.setting_haptic_feedback_title,
            checkId = R.id.setting_haptic_feedback_check,
            read = { it.hapticFeedbackEnabled },
            save = { settingsStore.saveHapticFeedbackEnabled(it) },
        )
        bindToggleRow(
            rowId = R.id.setting_quick_paste_row,
            titleId = R.id.setting_quick_paste_title,
            checkId = R.id.setting_quick_paste_check,
            read = { it.clipboardCapsuleEnabled },
            save = { settingsStore.saveClipboardCapsuleEnabled(it) },
        )
        val quickPasteStyleRow = findViewById<View>(R.id.setting_quick_paste_style_row)
        val quickPasteStyleValue = findViewById<TextView>(R.id.setting_quick_paste_style_value)
        quickPasteStyleRow.setOnClickListener {
            QuickPasteStyleDialog.show(this) {
                val updated = settingsStore.load()
                quickPasteStyleValue.setText(
                    QuickPasteStyleDialog.titleResOf(updated.quickPasteStyle),
                )
                refreshResetAllState(updated)
            }
        }
        settingsSyncs += { settings ->
            quickPasteStyleValue.setText(
                QuickPasteStyleDialog.titleResOf(settings.quickPasteStyle),
            )
        }
        bindToggleRow(
            rowId = R.id.setting_fuzzy_pinyin_row,
            titleId = R.id.setting_fuzzy_pinyin_title,
            checkId = R.id.setting_fuzzy_pinyin_check,
            read = { it.fuzzyPinyinEnabled },
            save = { settingsStore.saveFuzzyPinyinEnabled(it) },
        )
        bindToggleRow(
            rowId = R.id.setting_pinyin_correction_row,
            titleId = R.id.setting_pinyin_correction_title,
            checkId = R.id.setting_pinyin_correction_check,
            read = { it.pinyinCorrectionEnabled },
            save = { settingsStore.savePinyinCorrectionEnabled(it) },
        )
        // Hides the blur card entirely on ROMs without the ColorOS private API.
        if (!KeyboardBackdrop.isSupported()) {
            findViewById<View>(R.id.settings_blur_section).visibility = View.GONE
            findViewById<View>(R.id.settings_blur_card).visibility = View.GONE
        } else {
            bindToggleRow(
                rowId = R.id.setting_coloros_blur_row,
                titleId = R.id.setting_coloros_blur_title,
                checkId = R.id.setting_coloros_blur_check,
                read = { it.colorOSBlurEnabled },
                save = { settingsStore.saveColorOSBlurEnabled(it) },
            )
        }
        val trackpadDragRow = findViewById<View>(R.id.trackpad_drag_row)
        val trackpadDragValue = findViewById<TextView>(R.id.trackpad_drag_value)
        trackpadDragRow.setOnClickListener {
            TrackpadDragDialog.show(this) {
                val updated = settingsStore.load()
                trackpadDragValue.setText(
                    TrackpadDragDialog.titleResOf(updated.trackpadDragMode),
                )
                refreshResetAllState(updated)
            }
        }
        settingsSyncs += { settings ->
            trackpadDragValue.setText(TrackpadDragDialog.titleResOf(settings.trackpadDragMode))
        }
        val keyboardLayoutRow = findViewById<View>(R.id.keyboard_layout_row)
        val keyboardLayoutValue = findViewById<TextView>(R.id.keyboard_layout_value)
        keyboardLayoutRow.setOnClickListener {
            KeyboardLayoutDialog.show(this) {
                val updated = settingsStore.load()
                keyboardLayoutValue.setText(
                    KeyboardLayoutDialog.titleResOf(updated.keyboardLayoutMode),
                )
                refreshResetAllState(updated)
            }
        }
        settingsSyncs += { settings ->
            keyboardLayoutValue.setText(
                KeyboardLayoutDialog.titleResOf(settings.keyboardLayoutMode),
            )
        }
    }

    private fun bindToggleRow(
        rowId: Int,
        titleId: Int,
        checkId: Int,
        read: (KeyboardSettings) -> Boolean,
        save: (Boolean) -> Unit,
    ) {
        val row = findViewById<View>(rowId)
        val title = findViewById<TextView>(titleId)
        val check = findViewById<TextView>(checkId)
        var isChecked = false

        fun applyChecked(checked: Boolean) {
            isChecked = checked
            row.isSelected = checked
            title.typeface = if (checked) IosScreenChrome.MEDIUM_TYPEFACE else Typeface.DEFAULT
            title.setTextColor(getColor(if (checked) R.color.ios_accent else R.color.ios_text_primary))
            check.visibility = if (checked) View.VISIBLE else View.INVISIBLE
        }

        ViewCompat.setAccessibilityDelegate(
            row,
            object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = CheckBox::class.java.name
                    info.isCheckable = true
                    info.setChecked(
                        if (isChecked) {
                            AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
                        } else {
                            AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
                        },
                    )
                }
            },
        )

        val sync: (KeyboardSettings) -> Unit = { settings -> applyChecked(read(settings)) }
        settingsSyncs += sync

        row.setOnClickListener {
            save(!read(settingsStore.load()))
            val updated = settingsStore.load()
            sync(updated)
            refreshResetAllState(updated)
        }
    }

    private fun bindAllSettingsSliders() {
        bindBottomSpacingSlider(
            titleRes = R.string.bottom_spacing_title,
            valueId = R.id.bottom_spacing_value,
            seekBarId = R.id.bottom_spacing_seekbar,
            resetId = R.id.bottom_spacing_reset,
            maxProgress = KeyboardSettings.PORTRAIT_BOTTOM_PROGRESS_MAX,
            autoDefaultPt = { PortraitStyle.autoBottomAreaPt(isButtonNavigation) },
            readOverride = { it.portraitBottomAreaPt },
            toProgress = KeyboardSettings::portraitBottomPtToProgress,
            progressToPt = KeyboardSettings::portraitBottomProgressToPt,
            savePt = { settingsStore.savePortraitBottomAreaPt(it) },
            reset = { settingsStore.resetPortraitBottomAreaPt() },
        )

        bindBottomSpacingSlider(
            titleRes = R.string.landscape_bottom_spacing_title,
            valueId = R.id.landscape_bottom_spacing_value,
            seekBarId = R.id.landscape_bottom_spacing_seekbar,
            resetId = R.id.landscape_bottom_spacing_reset,
            maxProgress = KeyboardSettings.LANDSCAPE_BOTTOM_PROGRESS_MAX,
            autoDefaultPt = { LandscapeStyle.autoBottomAreaPt() },
            readOverride = { it.landscapeBottomAreaPt },
            toProgress = KeyboardSettings::landscapeBottomPtToProgress,
            progressToPt = KeyboardSettings::landscapeBottomProgressToPt,
            savePt = { settingsStore.saveLandscapeBottomAreaPt(it) },
            reset = { settingsStore.resetLandscapeBottomAreaPt() },
        )

        bindFontScaleSlider(
            titleRes = R.string.key_font_scale_title,
            valueId = R.id.key_font_scale_value,
            seekBarId = R.id.key_font_scale_seekbar,
            resetId = R.id.key_font_scale_reset,
            readOverride = { it.keyFontScale },
            saveScale = { settingsStore.saveKeyFontScale(it) },
            reset = { settingsStore.resetKeyFontScale() },
        )

        bindFontScaleSlider(
            titleRes = R.string.en_candidate_font_scale_title,
            valueId = R.id.en_candidate_font_scale_value,
            seekBarId = R.id.en_candidate_font_scale_seekbar,
            resetId = R.id.en_candidate_font_scale_reset,
            readOverride = { it.englishCandidateFontScale },
            saveScale = { settingsStore.saveEnglishCandidateFontScale(it) },
            reset = { settingsStore.resetEnglishCandidateFontScale() },
        )

        bindFontScaleSlider(
            titleRes = R.string.zh_candidate_font_scale_title,
            valueId = R.id.zh_candidate_font_scale_value,
            seekBarId = R.id.zh_candidate_font_scale_seekbar,
            resetId = R.id.zh_candidate_font_scale_reset,
            readOverride = { it.chineseCandidateFontScale },
            saveScale = { settingsStore.saveChineseCandidateFontScale(it) },
            reset = { settingsStore.resetChineseCandidateFontScale() },
        )
    }

    private fun bindBottomSpacingSlider(
        titleRes: Int,
        valueId: Int,
        seekBarId: Int,
        resetId: Int,
        maxProgress: Int,
        autoDefaultPt: () -> Float,
        readOverride: (KeyboardSettings) -> Float?,
        toProgress: (Float) -> Int,
        progressToPt: (Int) -> Int,
        savePt: (Float) -> Unit,
        reset: () -> Unit,
    ) {
        bindSlider(
            titleRes = titleRes,
            valueId = valueId,
            seekBarId = seekBarId,
            resetId = resetId,
            maxProgress = maxProgress,
            readOverride = readOverride,
            isDefault = { it.roundToInt() == autoDefaultPt().roundToInt() },
            toProgress = { override -> toProgress(override ?: autoDefaultPt()) },
            formatLabel = { override ->
                if (override == null) {
                    getString(R.string.bottom_spacing_auto, autoDefaultPt().roundToInt())
                } else {
                    getString(R.string.bottom_spacing_custom, override.roundToInt())
                }
            },
            progressToOverride = { progress ->
                val pt = progressToPt(progress)
                if (pt == autoDefaultPt().roundToInt()) null else pt.toFloat()
            },
            saveOverride = { override ->
                if (override == null) reset() else savePt(override)
            },
            reset = reset,
        )
    }

    private fun bindFontScaleSlider(
        titleRes: Int,
        valueId: Int,
        seekBarId: Int,
        resetId: Int,
        readOverride: (KeyboardSettings) -> Float?,
        saveScale: (Float) -> Unit,
        reset: () -> Unit,
    ) {
        bindSlider(
            titleRes = titleRes,
            valueId = valueId,
            seekBarId = seekBarId,
            resetId = resetId,
            maxProgress = KeyboardSettings.FONT_PROGRESS_MAX,
            readOverride = readOverride,
            isDefault = {
                KeyboardSettings.fontScaleToPercent(it) == KeyboardSettings.DEFAULT_FONT_PERCENT
            },
            toProgress = { override ->
                KeyboardSettings.fontScaleToProgress(override ?: KeyboardSettings.DEFAULT_FONT_SCALE)
            },
            formatLabel = { override ->
                if (override == null) {
                    getString(R.string.font_scale_default, KeyboardSettings.DEFAULT_FONT_PERCENT)
                } else {
                    getString(R.string.font_scale_custom, KeyboardSettings.fontScaleToPercent(override))
                }
            },
            progressToOverride = { progress ->
                val percent = KeyboardSettings.fontProgressToPercent(progress)
                if (percent == KeyboardSettings.DEFAULT_FONT_PERCENT) {
                    null
                } else {
                    KeyboardSettings.fontProgressToScale(progress)
                }
            },
            saveOverride = { override ->
                if (override == null) reset() else saveScale(override)
            },
            reset = reset,
        )
    }

    private fun bindSlider(
        titleRes: Int,
        valueId: Int,
        seekBarId: Int,
        resetId: Int,
        maxProgress: Int,
        readOverride: (KeyboardSettings) -> Float?,
        isDefault: (Float) -> Boolean,
        toProgress: (Float?) -> Int,
        formatLabel: (Float?) -> String,
        progressToOverride: (Int) -> Float?,
        saveOverride: (Float?) -> Unit,
        reset: () -> Unit,
    ) {
        val valueView = findViewById<TextView>(valueId)
        val seekBar = findViewById<SeekBar>(seekBarId)
        val resetAction = findViewById<View>(resetId)
        val titleText = getString(titleRes)
        seekBar.max = maxProgress
        seekBar.contentDescription = titleText
        resetAction.contentDescription = getString(R.string.settings_reset_item_a11y, titleText)

        fun updateLabel(override: Float?) {
            val effective = override?.takeUnless(isDefault)
            resetAction.isEnabled = effective != null
            valueView.text = formatLabel(effective)
        }

        val sync: (KeyboardSettings) -> Unit = { settings ->
            val override = readOverride(settings)?.takeUnless(isDefault)
            seekBar.progress = toProgress(override)
            updateLabel(override)
        }
        settingsSyncs += sync

        var tracking = false
        seekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar,
                    progress: Int,
                    fromUser: Boolean,
                ) {
                    if (!fromUser) return
                    val override = progressToOverride(progress)
                    updateLabel(override)
                    if (!tracking) {
                        saveOverride(override)
                        refreshResetAllState(settingsStore.load())
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    tracking = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    tracking = false
                    val override = progressToOverride(seekBar.progress)
                    updateLabel(override)
                    saveOverride(override)
                    refreshResetAllState(settingsStore.load())
                }
            },
        )
        resetAction.setOnClickListener {
            reset()
            val updated = settingsStore.load()
            sync(updated)
            refreshResetAllState(updated)
        }
    }

    private fun syncSettingsUi() {
        val settings = settingsStore.load()
        for (sync in settingsSyncs) {
            sync(settings)
        }
        refreshResetAllState(settings)
    }

    private fun refreshResetAllState(settings: KeyboardSettings) {
        resetAllRow.isEnabled = IosScreenChrome.hasCustomizedKeyboardSettings(
            context = this,
            settings = settings,
            isButtonNavigation = isButtonNavigation,
        )
    }
}
