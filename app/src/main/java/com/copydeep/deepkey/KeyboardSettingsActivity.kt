package com.copydeep.deepkey

import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.theme.ColorOSBlur
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.LandscapeStyle
import com.copydeep.deepkey.keyboard.style.PortraitStyle
import com.copydeep.deepkey.ui.chrome.AppLocaleActivity
import com.copydeep.deepkey.ui.chrome.IosScreenChrome
import com.copydeep.deepkey.ui.chrome.TrackpadDragDialog
import kotlin.math.roundToInt

/**
 * Secondary screen for keyboard appearance customization (portrait/landscape
 * bottom spacing and key/candidate font sizes).
 */
class KeyboardSettingsActivity : AppLocaleActivity() {

    private lateinit var settingsStore: KeyboardSettingsStore
    private val sliderSyncs = mutableListOf<(KeyboardSettings) -> Unit>()
    private lateinit var resetAllRow: View
    private lateinit var blurSwitch: IosSwitchView
    private lateinit var trackpadDragRow: View
    private lateinit var trackpadDragValue: TextView
    private var isButtonNavigation = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_keyboard_settings)

        IosScreenChrome.bindSubpageTopBar(this, R.string.keyboard_settings_title)
        IosScreenChrome.applySubpageWindowInsets(
            root = findViewById(R.id.subpage_root),
            content = findViewById(R.id.settings_content),
            includeIme = false,
        )

        settingsStore = KeyboardSettingsStore(this)
        isButtonNavigation = KeyboardEnvironment.isButtonNavigation(this)
        resetAllRow = findViewById(R.id.settings_reset_all_row)
        blurSwitch = findViewById(R.id.blur_toggle_switch)
        trackpadDragRow = findViewById(R.id.trackpad_drag_row)
        trackpadDragValue = findViewById(R.id.trackpad_drag_value)
        bindBlurToggle()
        bindTrackpadDragRow()

        bindAllSettingsSliders()
        resetAllRow.setOnClickListener {
            val current = settingsStore.load()
            if (!IosScreenChrome.hasCustomizedAppearance(this, current, isButtonNavigation)) {
                return@setOnClickListener
            }
            showManagedDialog {
                IosScreenChrome.showIosConfirmDialog(
                    context = this,
                    titleRes = R.string.settings_reset_all,
                    messageRes = R.string.settings_reset_all_confirm,
                    positiveRes = R.string.settings_reset_all_positive,
                ) {
                    settingsStore.resetAppearance()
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
            saveProgress = { progress ->
                val pt = progressToPt(progress)
                if (pt == autoDefaultPt().roundToInt()) {
                    reset()
                    null
                } else {
                    val value = pt.toFloat()
                    savePt(value)
                    value
                }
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
            saveProgress = { progress ->
                val percent = KeyboardSettings.fontProgressToPercent(progress)
                if (percent == KeyboardSettings.DEFAULT_FONT_PERCENT) {
                    reset()
                    null
                } else {
                    val scale = KeyboardSettings.fontProgressToScale(progress)
                    saveScale(scale)
                    scale
                }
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
        saveProgress: (Int) -> Float?,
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
        sliderSyncs += sync

        seekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar,
                    progress: Int,
                    fromUser: Boolean,
                ) {
                    if (!fromUser) return
                    val saved = saveProgress(progress)
                    updateLabel(saved)
                    refreshResetAllState(settingsStore.load())
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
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
        for (sync in sliderSyncs) {
            sync(settings)
        }
        refreshResetAllState(settings)
        syncBlurRow(settings)
        syncTrackpadDragRow(settings)
    }

    private fun bindTrackpadDragRow() {
        trackpadDragRow.setOnClickListener {
            TrackpadDragDialog.show(this) { syncTrackpadDragRow(settingsStore.load()) }
        }
    }

    private fun syncTrackpadDragRow(settings: KeyboardSettings) {
        trackpadDragValue.setText(TrackpadDragDialog.titleResOf(settings.trackpadDragMode))
    }

    /** Hides the blur card entirely on ROMs without the ColorOS private API. */
    private fun bindBlurToggle() {
        if (!ColorOSBlur.isSupported()) {
            findViewById<View>(R.id.settings_blur_card).visibility = View.GONE
            return
        }
        val row = findViewById<View>(R.id.blur_toggle_row)
        row.setOnClickListener { blurSwitch.toggle() }
        blurSwitch.onCheckedChangeListener = { checked ->
            if (settingsStore.load().colorOSBlurEnabled != checked) {
                settingsStore.saveColorOSBlurEnabled(checked)
            }
        }
    }

    private fun syncBlurRow(settings: KeyboardSettings) {
        if (!ColorOSBlur.isSupported()) return
        if (blurSwitch.isChecked != settings.colorOSBlurEnabled) {
            blurSwitch.isChecked = settings.colorOSBlurEnabled
        }
    }

    private fun refreshResetAllState(settings: KeyboardSettings) {
        resetAllRow.isEnabled = IosScreenChrome.hasCustomizedAppearance(
            context = this,
            settings = settings,
            isButtonNavigation = isButtonNavigation,
        )
    }
}
