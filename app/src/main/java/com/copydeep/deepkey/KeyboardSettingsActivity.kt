package com.copydeep.deepkey

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.LandscapeStyle
import com.copydeep.deepkey.keyboard.style.PercentScaleSpec
import com.copydeep.deepkey.keyboard.style.PortraitStyle
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.ui.chrome.AppLocaleActivity
import com.copydeep.deepkey.ui.chrome.BlurBackendDialog
import com.copydeep.deepkey.ui.chrome.IosScreenChrome
import com.copydeep.deepkey.ui.chrome.KeyboardLayoutDialog
import com.copydeep.deepkey.ui.chrome.QuickPasteStyleDialog
import com.copydeep.deepkey.ui.chrome.TrackpadDragDialog
import io.github.wiselyleo.softui.Card
import io.github.wiselyleo.softui.Slider
import io.github.wiselyleo.softui.SoftUi
import kotlin.math.roundToInt

/**
 * Secondary screen for keyboard settings (interaction toggles, portrait key
 * height, portrait and landscape bottom spacing, and key/candidate font sizes).
 *
 * <p>DeepKey: 本页 UI 已切换到 vendored SoftUi（仅 UI 层，不含 SoftUi 的 settings 业务层）。
 * 数据读写仍然走 [KeyboardSettingsStore]，行为与旧版保持一致：
 * 开关即时落盘；滑块松手才落盘；逐项重置 / 全部重置可用状态由
 * [IosScreenChrome.hasCustomizedKeyboardSettings] 决定。
 */
class KeyboardSettingsActivity : AppLocaleActivity() {

    private lateinit var settingsStore: KeyboardSettingsStore
    private var isButtonNavigation = false
    private lateinit var page: View
    private var resetAllRow: View? = null
    private var backHandle: SoftUi.BackHandle? = null
    private var leaving = false
    private val settingsSyncs = mutableListOf<(KeyboardSettings) -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsStore = KeyboardSettingsStore(this)
        isButtonNavigation = KeyboardEnvironment.isButtonNavigation(this)

        // SoftUi 是进程级静态 token：每次进入页面都要重新初始化（深浅色跟随系统）。
        SoftUi.initTheme(this)
        SoftUi.setDialogLabels(
            getString(R.string.dialog_ok),
            getString(R.string.data_dialog_cancel),
            getString(R.string.data_dialog_close),
        )
        SoftUi.edgeToEdge(this)

        buildPage(animateIn = savedInstanceState == null)
    }

    override fun onResume() {
        super.onResume()
        if (isRecreatingForLocale) return
        isButtonNavigation = KeyboardEnvironment.isButtonNavigation(this)
        syncSettingsUi()
    }

    override fun onDestroy() {
        backHandle?.unregister()
        backHandle = null
        super.onDestroy()
    }

    // API 33+ 的返回由 SoftUi.bindBack 注册的 OnBackInvokedDispatcher 接管；
    // 此重写仅在 API < 33 上作为系统返回兜底。
    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        if (SoftUi.dismissTopPanel()) return
        goBack()
    }

    /** 顶栏返回按钮 / 系统返回（API &lt; 33 与未接管预测返回时）共用：向右滑出后关闭。 */
    private fun goBack() {
        if (leaving || isFinishing || isDestroyed) return
        leaving = true
        val width = page.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        // 预测返回已经把页面滑出时，直接收尾，避免再播一次滑出动画。
        if (page.translationX >= width - 1) {
            finish()
            return
        }
        SoftUi.slideOut(page) { finish() }
    }

    private fun buildPage(animateIn: Boolean) {
        page = SoftUi.scrollingScreen(this, getString(R.string.keyboard_settings_title)) {
            goBack()
        }
        val content = SoftUi.contentOf(page) ?: return

        SoftUi.stack(
            content,
            SoftUi.card(
                this,
                softText(
                    getString(R.string.keyboard_settings_intro),
                    SoftUi.SUB_SIZE,
                    SoftUi.TEXT_SECONDARY,
                ),
            ),
        )

        // ---------- 键盘反馈 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_feedback)))
        SoftUi.stack(
            content,
            SoftUi.card(
                this,
                toggleRow(
                    titleRes = R.string.setting_key_sound_title,
                    subtitleRes = R.string.setting_key_sound_sub,
                    rowId = R.id.setting_key_sound_row,
                    read = { it.keySoundEnabled },
                    save = { settingsStore.saveKeySoundEnabled(it) },
                ),
                toggleRow(
                    titleRes = R.string.setting_haptic_feedback_title,
                    subtitleRes = R.string.setting_haptic_feedback_sub,
                    rowId = R.id.setting_haptic_feedback_row,
                    read = { it.hapticFeedbackEnabled },
                    save = { settingsStore.saveHapticFeedbackEnabled(it) },
                ),
            ),
        )

        // ---------- 功能 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_features)))
        val featureRows = mutableListOf<View>()
        featureRows += toggleRow(
            titleRes = R.string.setting_quick_paste_title,
            subtitleRes = R.string.setting_quick_paste_sub,
            rowId = View.NO_ID,
            read = { it.clipboardCapsuleEnabled },
            save = { settingsStore.saveClipboardCapsuleEnabled(it) },
        )
        featureRows += choiceRow(
            titleRes = R.string.quick_paste_style_title,
            subtitleRes = R.string.quick_paste_style_sub,
            valueOf = {
                getString(QuickPasteStyleDialog.titleResOf(KeyboardBackdrop.effectiveQuickPasteStyle(it)))
            },
            onClick = { anchor ->
                QuickPasteStyleDialog.showSoftUi(anchor) { syncSettingsUi() }
            },
        )
        featureRows += toggleRow(
            titleRes = R.string.setting_fuzzy_pinyin_title,
            subtitleRes = R.string.setting_fuzzy_pinyin_sub,
            rowId = R.id.setting_fuzzy_pinyin_row,
            read = { it.fuzzyPinyinEnabled },
            save = { settingsStore.saveFuzzyPinyinEnabled(it) },
        )
        featureRows += toggleRow(
            titleRes = R.string.setting_pinyin_correction_title,
            subtitleRes = R.string.setting_pinyin_correction_sub,
            rowId = R.id.setting_pinyin_correction_row,
            read = { it.pinyinCorrectionEnabled },
            save = { settingsStore.savePinyinCorrectionEnabled(it) },
        )
        featureRows += toggleRow(
            titleRes = R.string.setting_mixed_english_title,
            subtitleRes = R.string.setting_mixed_english_sub,
            rowId = R.id.setting_mixed_english_row,
            read = { it.mixedEnglishEnabled },
            save = { settingsStore.saveMixedEnglishEnabled(it) },
        )
        SoftUi.stack(content, SoftUi.card(this, *featureRows.toTypedArray()))

        // ---------- 效果（背景模糊 + 模糊方式） ----------
        if (KeyboardBackdrop.isSupported()) {
            content.addView(SoftUi.group(this, getString(R.string.settings_section_effects)))
            val effectRows = mutableListOf<View>()
            effectRows += toggleRow(
                titleRes = R.string.blur_toggle_title,
                subtitleRes = R.string.blur_toggle_sub,
                rowId = View.NO_ID,
                read = { it.backdropBlurEnabled },
                save = { settingsStore.saveBackdropBlurEnabled(it) },
            )
            if (BlurBackendDialog.hasChoice()) {
                effectRows += choiceRow(
                    titleRes = R.string.blur_backend_title,
                    subtitleRes = R.string.blur_backend_sub,
                    valueOf = { getString(BlurBackendDialog.titleResOf(it.blurBackend)) },
                    onClick = { anchor ->
                        BlurBackendDialog.showSoftUi(anchor) { syncSettingsUi() }
                    },
                )
            }
            SoftUi.stack(content, SoftUi.card(this, *effectRows.toTypedArray()))
        }

        // ---------- 空格拖动 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_trackpad)))
        SoftUi.stack(
            content,
            SoftUi.card(
                this,
                choiceRow(
                    titleRes = R.string.trackpad_drag_title,
                    subtitleRes = R.string.trackpad_drag_sub,
                    valueOf = { getString(TrackpadDragDialog.titleResOf(it.trackpadDragMode)) },
                    onClick = { anchor ->
                        TrackpadDragDialog.showSoftUi(anchor) { syncSettingsUi() }
                    },
                ),
            ),
        )

        // ---------- 布局 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_layout)))
        var layoutCard = SoftUi.card(
            this,
            choiceRow(
                titleRes = R.string.keyboard_layout_title,
                subtitleRes = R.string.keyboard_layout_sub,
                valueOf = { getString(KeyboardLayoutDialog.titleResOf(it.keyboardLayoutMode)) },
                onClick = { anchor ->
                    KeyboardLayoutDialog.showSoftUi(anchor) { syncSettingsUi() }
                },
            ),
        )
        layoutCard = addSliderToCard(
            layoutCard,
            percentScaleSlider(
                titleRes = R.string.portrait_key_height_title,
                subtitleRes = R.string.portrait_key_height_sub,
                seekbarId = R.id.portrait_key_height_seekbar,
                resetId = R.id.portrait_key_height_reset,
                spec = KeyboardSettings.PORTRAIT_KEY_HEIGHT_SCALE_SPEC,
                readOverride = { it.portraitKeyHeightScale },
                saveScale = { settingsStore.savePortraitKeyHeightScale(it) },
                reset = { settingsStore.resetPortraitKeyHeightScale() },
            ),
        )
        layoutCard = addSliderToCard(
            layoutCard,
            bottomSpacingSlider(
                titleRes = R.string.bottom_spacing_title,
                subtitleRes = R.string.bottom_spacing_portrait_sub,
                seekbarId = R.id.bottom_spacing_seekbar,
                resetId = R.id.bottom_spacing_reset,
                maxProgress = KeyboardSettings.PORTRAIT_BOTTOM_PROGRESS_MAX,
                autoDefaultPt = { PortraitStyle.autoBottomAreaPt(isButtonNavigation) },
                readOverride = { it.portraitBottomAreaPt },
                toProgress = KeyboardSettings::portraitBottomPtToProgress,
                progressToPt = KeyboardSettings::portraitBottomProgressToPt,
                savePt = { settingsStore.savePortraitBottomAreaPt(it) },
                reset = { settingsStore.resetPortraitBottomAreaPt() },
            ),
        )
        layoutCard = addSliderToCard(
            layoutCard,
            bottomSpacingSlider(
                titleRes = R.string.bottom_spacing_title,
                subtitleRes = R.string.bottom_spacing_landscape_sub,
                seekbarId = R.id.landscape_bottom_spacing_seekbar,
                resetId = R.id.landscape_bottom_spacing_reset,
                maxProgress = KeyboardSettings.LANDSCAPE_BOTTOM_PROGRESS_MAX,
                autoDefaultPt = { LandscapeStyle.autoBottomAreaPt() },
                readOverride = { it.landscapeBottomAreaPt },
                toProgress = KeyboardSettings::landscapeBottomPtToProgress,
                progressToPt = KeyboardSettings::landscapeBottomProgressToPt,
                savePt = { settingsStore.saveLandscapeBottomAreaPt(it) },
                reset = { settingsStore.resetLandscapeBottomAreaPt() },
            ),
        )
        SoftUi.stack(content, layoutCard)

        // ---------- 字号 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_typography)))
        var typographyCard = SoftUi.card(
            this,
            percentScaleSlider(
                titleRes = R.string.key_font_scale_title,
                subtitleRes = null,
                seekbarId = R.id.key_font_scale_seekbar,
                resetId = R.id.key_font_scale_reset,
                spec = KeyboardSettings.FONT_SCALE_SPEC,
                readOverride = { it.keyFontScale },
                saveScale = { settingsStore.saveKeyFontScale(it) },
                reset = { settingsStore.resetKeyFontScale() },
            ),
        )
        typographyCard = addSliderToCard(
            typographyCard,
            percentScaleSlider(
                titleRes = R.string.en_candidate_font_scale_title,
                subtitleRes = null,
                seekbarId = R.id.en_candidate_font_scale_seekbar,
                resetId = R.id.en_candidate_font_scale_reset,
                spec = KeyboardSettings.FONT_SCALE_SPEC,
                readOverride = { it.englishCandidateFontScale },
                saveScale = { settingsStore.saveEnglishCandidateFontScale(it) },
                reset = { settingsStore.resetEnglishCandidateFontScale() },
            ),
        )
        typographyCard = addSliderToCard(
            typographyCard,
            percentScaleSlider(
                titleRes = R.string.zh_candidate_font_scale_title,
                subtitleRes = R.string.zh_candidate_font_scale_sub,
                seekbarId = R.id.zh_candidate_font_scale_seekbar,
                resetId = R.id.zh_candidate_font_scale_reset,
                spec = KeyboardSettings.FONT_SCALE_SPEC,
                readOverride = { it.chineseCandidateFontScale },
                saveScale = { settingsStore.saveChineseCandidateFontScale(it) },
                reset = { settingsStore.resetChineseCandidateFontScale() },
            ),
        )
        SoftUi.stack(content, typographyCard)

        // ---------- 恢复默认设置 ----------
        val resetAll = SoftUi.action(this, getString(R.string.settings_reset_all), null) {
            confirmResetAll()
        }
        resetAll.id = R.id.settings_reset_all_row
        rowTitleView(resetAll)?.setTextColor(getColorStateList(R.color.text_ios_destructive))
        resetAllRow = resetAll
        SoftUi.stack(content, SoftUi.card(this, resetAll))

        // 三键导航底部占位（SoftUi 页面壳只处理状态栏 / IME）。
        val navHeight = SoftUi.navBarH(this)
        if (navHeight > 0) {
            content.addView(
                View(this),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, navHeight),
            )
        }

        setContentView(page)
        backHandle = SoftUi.bindBack(page) { goBack() }
        if (animateIn) SoftUi.slideIn(page)
        syncSettingsUi()
    }

    // ------------------------------------------------------------------
    // 行构建
    // ------------------------------------------------------------------

    private fun toggleRow(
        titleRes: Int,
        subtitleRes: Int,
        rowId: Int,
        read: (KeyboardSettings) -> Boolean,
        save: (Boolean) -> Unit,
    ): View {
        val title = getString(titleRes)
        val row = SoftUi.toggle(
            this,
            title,
            read(settingsStore.load()),
            { value ->
                save(value)
                refreshResetAllState(settingsStore.load())
            },
            0f,
        )
        row.subtitle(getString(subtitleRes))
        if (rowId != View.NO_ID) row.id = rowId
        markSwitchRowA11y(row)
        settingsSyncs += { settings -> SoftUi.setToggleChecked(row, read(settings), false) }
        return row
    }

    private fun choiceRow(
        titleRes: Int,
        subtitleRes: Int,
        valueOf: (KeyboardSettings) -> String,
        onClick: (View) -> Unit,
    ): View {
        val valueView = SoftUi.statusText(this, "")
        val row = SoftUi.actionArrow(this, getString(titleRes), valueView) { onClick(page) }
        row.subtitle(getString(subtitleRes))
        settingsSyncs += { settings -> valueView.text = valueOf(settings) }
        return row
    }

    private fun bottomSpacingSlider(
        titleRes: Int,
        subtitleRes: Int,
        seekbarId: Int,
        resetId: Int,
        maxProgress: Int,
        autoDefaultPt: () -> Float,
        readOverride: (KeyboardSettings) -> Float?,
        toProgress: (Float) -> Int,
        progressToPt: (Int) -> Int,
        savePt: (Float) -> Unit,
        reset: () -> Unit,
    ): View = sliderBlock(
        titleRes = titleRes,
        subtitleRes = subtitleRes,
        maxProgress = maxProgress,
        seekbarId = seekbarId,
        resetId = resetId,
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

    private fun percentScaleSlider(
        titleRes: Int,
        subtitleRes: Int?,
        seekbarId: Int,
        resetId: Int,
        spec: PercentScaleSpec,
        readOverride: (KeyboardSettings) -> Float?,
        saveScale: (Float) -> Unit,
        reset: () -> Unit,
    ): View = sliderBlock(
        titleRes = titleRes,
        subtitleRes = subtitleRes,
        maxProgress = spec.progressMax,
        seekbarId = seekbarId,
        resetId = resetId,
        readOverride = readOverride,
        isDefault = { spec.scaleToPercent(it) == spec.defaultPercent },
        toProgress = { override -> spec.scaleToProgress(override ?: spec.defaultScale) },
        formatLabel = { override ->
            if (override == null) {
                getString(R.string.font_scale_default, spec.defaultPercent)
            } else {
                getString(R.string.font_scale_custom, spec.scaleToPercent(override))
            }
        },
        progressToOverride = { progress ->
            val percent = spec.progressToPercent(progress)
            if (percent == spec.defaultPercent) null else spec.progressToScale(progress)
        },
        saveOverride = { override ->
            if (override == null) reset() else saveScale(override)
        },
        reset = reset,
    )

    /**
     * 滑块块（SoftUi 风格）：标题 +（可选）副标题 + 当前值文案 + 逐项重置按钮，下面是整宽滑块。
     * 拖动过程中只刷新文案，松手（ACTION_UP / ACTION_CANCEL）才落盘。
     */
    private fun sliderBlock(
        titleRes: Int,
        subtitleRes: Int?,
        maxProgress: Int,
        seekbarId: Int,
        resetId: Int,
        readOverride: (KeyboardSettings) -> Float?,
        isDefault: (Float) -> Boolean,
        toProgress: (Float?) -> Int,
        formatLabel: (Float?) -> String,
        progressToOverride: (Int) -> Float?,
        saveOverride: (Float?) -> Unit,
        reset: () -> Unit,
    ): View {
        val titleText = getString(titleRes)
        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        val vPad = SoftUi.dp(this, 8f)
        column.setPadding(0, vPad, 0, vPad)

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL

        val titleCol = LinearLayout(this)
        titleCol.orientation = LinearLayout.VERTICAL
        titleCol.addView(
            softText(titleText, SoftUi.BODY_SIZE, SoftUi.TEXT_PRIMARY),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        if (subtitleRes != null) {
            val sub = softText(getString(subtitleRes), SoftUi.SUB_SIZE, SoftUi.TEXT_SECONDARY)
            val subLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            subLp.topMargin = SoftUi.dp(this, 2f)
            titleCol.addView(sub, subLp)
        }
        header.addView(
            titleCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val valueView = softText("", SoftUi.SUB_SIZE, SoftUi.TEXT_SECONDARY)
        val valueLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        valueLp.leftMargin = SoftUi.dp(this, 8f)
        header.addView(valueView, valueLp)

        val resetView = softText(getString(R.string.settings_reset), SoftUi.SUB_SIZE, SoftUi.ACCENT)
        resetView.setTextColor(getColorStateList(R.color.text_ios_reset))
        resetView.id = resetId
        resetView.gravity = Gravity.CENTER
        resetView.setPadding(
            SoftUi.dp(this, 8f),
            SoftUi.dp(this, 4f),
            SoftUi.dp(this, 8f),
            SoftUi.dp(this, 4f),
        )
        resetView.isClickable = true
        resetView.isFocusable = true
        resetView.contentDescription = getString(R.string.settings_reset_item_a11y, titleText)
        header.addView(
            resetView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        column.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val slider = CommitSlider(this, 0f, 0f, maxProgress.toFloat())
        slider.setStep(1f)
        slider.id = seekbarId
        slider.contentDescription = titleText
        val sliderLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        sliderLp.topMargin = SoftUi.dp(this, 2f)
        column.addView(slider, sliderLp)

        fun updateLabel(override: Float?) {
            val effective = override?.takeUnless(isDefault)
            resetView.isEnabled = effective != null
            valueView.text = formatLabel(effective)
        }

        val sync: (KeyboardSettings) -> Unit = { settings ->
            val override = readOverride(settings)?.takeUnless(isDefault)
            slider.syncValue(toProgress(override).toFloat())
            updateLabel(override)
        }
        settingsSyncs += sync

        slider.setOnChange { value ->
            updateLabel(progressToOverride(value.roundToInt()))
        }
        slider.onCommit = { value ->
            val override = progressToOverride(value.roundToInt())
            updateLabel(override)
            saveOverride(override)
            refreshResetAllState(settingsStore.load())
        }
        resetView.setOnClickListener {
            reset()
            syncSettingsUi()
        }
        return column
    }

    // ------------------------------------------------------------------
    // 状态同步
    // ------------------------------------------------------------------

    private fun syncSettingsUi() {
        val settings = settingsStore.load()
        for (sync in settingsSyncs) {
            sync(settings)
        }
        refreshResetAllState(settings)
    }

    private fun refreshResetAllState(settings: KeyboardSettings) {
        val row = resetAllRow ?: return
        SoftUi.setRowEnabled(
            row,
            IosScreenChrome.hasCustomizedKeyboardSettings(
                context = this,
                settings = settings,
                isButtonNavigation = isButtonNavigation,
            ),
        )
    }

    private fun confirmResetAll() {
        val current = settingsStore.load()
        if (!IosScreenChrome.hasCustomizedKeyboardSettings(this, current, isButtonNavigation)) {
            return
        }
        val anchor = resetAllRow ?: page
        SoftUi.confirm(
            anchor,
            getString(R.string.settings_reset_all),
            getString(R.string.settings_reset_all_confirm),
            getString(R.string.settings_reset_all_positive),
            getString(R.string.data_dialog_cancel),
        ) {
            settingsStore.resetKeyboardSettings()
            syncSettingsUi()
            Toast.makeText(this, R.string.settings_reset_all_done, Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private fun softText(text: CharSequence, sizeSp: Float, color: Int): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
        }

    /** SoftUi.Row 的标题 TextView（ROW_TITLE_ID 由 Row 构造时打上）。 */
    private fun rowTitleView(row: View): TextView? =
        row.findViewById<TextView?>(SoftUi.ROW_TITLE_ID)

    /** 无障碍语义：整行按可勾选开关朗读（G8）。 */
    private fun markSwitchRowA11y(row: View) {
        ViewCompat.setAccessibilityDelegate(
            row,
            object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    info.setChecked(
                        if (SoftUi.findSwitchView(row)?.isChecked == true) {
                            AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
                        } else {
                            AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
                        },
                    )
                }
            },
        )
    }

    private fun addSliderToCard(card: Card, block: View): Card {
        card.addView(
            block,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        return card
    }

    /**
     * 只在松手（ACTION_UP / ACTION_CANCEL）并且值有变化时回调 [onCommit]；
     * 拖动过程中的值变化只走 [Slider.setOnChange]（用于刷新文案，不落盘）。
     */
    private class CommitSlider(
        context: Context,
        value: Float,
        min: Float,
        max: Float,
    ) : Slider(context, value, min, max) {

        var onCommit: ((Float) -> Unit)? = null
        private var committed: Float = value

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            setMeasuredDimension(width, SoftUi.dp(context, SoftUi.SWITCH_H))
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val handled = super.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val current = value
                    if (current != committed) {
                        committed = current
                        onCommit?.invoke(current)
                    }
                }
            }
            return handled
        }

        /** 由设置同步写回时使用：不触发 commit。 */
        fun syncValue(v: Float) {
            setValue(v)
            committed = value
        }
    }
}