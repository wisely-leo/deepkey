package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.KeyboardPackDescriptor
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.KeyboardPackRegistry
import com.copydeep.deepkey.core.model.MultiSelectLayoutPolicy
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.keyboard.style.ChineseLayout
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputModeManagerTest {

    private data class SwitchEvent(
        val packId: KeyboardPackId,
        val refreshSuggestions: Boolean,
        val showSpaceHint: Boolean = false,
    )

    private class Harness(
        var settings: KeyboardSettings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY)),
        var persistedPackId: KeyboardPackId = KeyboardPackId.ZH_QWERTY,
        var currentContext: EditorContext? = null,
    ) {
        val switches = mutableListOf<SwitchEvent>()
        val appliedSettings = mutableListOf<KeyboardSettings>()
        val applyCommitFlags = mutableListOf<Boolean>()
        val beforeSwitchCommitFlags = mutableListOf<Boolean>()
        var beforeSwitches = 0
        var silentResolutions = 0
        var settingsListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

        val manager = InputModeManager(
            loadSettings = { settings },
            registerSettingsListener = { settingsListener = it },
            unregisterSettingsListener = { settingsListener = null },
            loadActivePackId = { persistedPackId },
            saveActivePackId = { persistedPackId = it },
            host = object : InputModeManager.Host {
                override fun currentEditorContext(): EditorContext? = currentContext

                override fun applySettingsToView(settings: KeyboardSettings, commitTransient: Boolean) {
                    appliedSettings += settings
                    applyCommitFlags += commitTransient
                }

                override fun onChineseEnabledTurnedOn() = Unit

                override fun onPackResolvedSilently(packId: KeyboardPackId) {
                    silentResolutions++
                }

                override fun onBeforePackSwitch(commitTransient: Boolean) {
                    beforeSwitches++
                    beforeSwitchCommitFlags += commitTransient
                }

                override fun onAfterPackSwitch(
                    packId: KeyboardPackId,
                    refreshSuggestions: Boolean,
                    showSpaceHint: Boolean,
                ) {
                    switches += SwitchEvent(packId, refreshSuggestions, showSpaceHint)
                }
            },
        )

        init {
            manager.syncFromStore(persistResolved = true, refreshView = false)
            switches.clear()
            appliedSettings.clear()
            applyCommitFlags.clear()
            beforeSwitchCommitFlags.clear()
            beforeSwitches = 0
            silentResolutions = 0
        }
    }

    private fun field(id: Int, inputType: Int): EditorFieldKey =
        EditorFieldKey(packageName = "com.example.app", inputType = inputType, fieldId = id, hint = null)

    @Test
    fun syncForEditorSwitchesInOnePassWithoutIntermediateSuggestionRefreshOrSpaceHint() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY)),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )
        val emailType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val normalType = InputType.TYPE_CLASS_TEXT

        // Enter email field: SOFT fallback switches once with refreshSuggestions = false and showSpaceHint = false,
        // without overwriting persisted Chinese pack or committing old composing text to new field.
        h.manager.syncForEditor(emailType, 0, field(1, emailType))
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.persistedPackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.EN_QWERTY, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )
        assertEquals(1, h.beforeSwitches)
        assertEquals(listOf(false), h.applyCommitFlags)
        assertEquals(listOf(false), h.beforeSwitchCommitFlags)

        // Manual Globe tap inside the same field commits transient text and shows space hint.
        h.switches.clear()
        h.beforeSwitchCommitFlags.clear()
        h.manager.onLanguageSwitch(emailType, 0, field(1, emailType))
        assertEquals(listOf(true), h.beforeSwitchCommitFlags)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = true, showSpaceHint = true)),
            h.switches,
        )

        // Move back to email/normal text field: passive fallback reset passes commitTransient = false and no hint.
        h.switches.clear()
        h.beforeSwitchCommitFlags.clear()
        h.manager.syncForEditor(emailType, 0, field(3, emailType))
        assertEquals(listOf(false), h.beforeSwitchCommitFlags)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.EN_QWERTY, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )
        h.switches.clear()
        h.manager.syncForEditor(normalType, 0, field(2, normalType))
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )
    }

    @Test
    fun settingsChangeCombinedWithFallbackFieldProducesSingleTransition() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY)),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )
        // User switches Chinese layout to T9 in settings, then focuses a password field.
        h.settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.T9))
        val passwordType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        h.manager.syncForEditor(passwordType, 0, field(1, passwordType))
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_T9, h.persistedPackId)
        // Must jump directly from ZH_QWERTY -> EN_QWERTY (not ZH_QWERTY -> ZH_T9 -> EN_QWERTY).
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.EN_QWERTY, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )

        // Leaving password field restores the newly configured T9 pack without space hint.
        h.switches.clear()
        val normalType = InputType.TYPE_CLASS_TEXT
        h.manager.syncForEditor(normalType, 0, field(2, normalType))
        assertEquals(KeyboardPackId.ZH_T9, h.manager.activePackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.ZH_T9, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )
    }

    @Test
    fun consecutiveFallbackFieldsPreserveSavedChineseModeUntilNormalField() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY)),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )
        val emailType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val passwordType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val numberType = InputType.TYPE_CLASS_NUMBER
        val normalType = InputType.TYPE_CLASS_TEXT

        h.manager.syncForEditor(emailType, 0, field(1, emailType))
        h.manager.syncForEditor(passwordType, 0, field(2, passwordType))
        h.manager.syncForEditor(numberType, 0, field(3, numberType))
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(1, h.switches.size)

        h.manager.syncForEditor(normalType, 0, field(4, normalType))
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertEquals(2, h.switches.size)
        assertTrue(h.switches.none { it.showSpaceHint })
    }

    @Test
    fun manualSoftOverrideSurvivesSameFieldRestartAndHardFieldBlocksGlobe() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY)),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )
        val emailType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val emailField = field(1, emailType)

        h.manager.syncForEditor(emailType, 0, emailField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)

        // Manual Globe tap overrides SOFT fallback, triggers suggestion refresh, and shows space hint.
        h.switches.clear()
        h.manager.onLanguageSwitch(emailType, 0, emailField)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = true, showSpaceHint = true)),
            h.switches,
        )

        // Same-field restart / rotation keeps the manual override without firing switches.
        h.switches.clear()
        h.manager.syncForEditor(emailType, 0, emailField)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertTrue(h.switches.isEmpty())

        // HARD fallback field blocks manual Globe switching back to Chinese.
        val passwordType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val passwordField = field(2, passwordType)
        h.manager.syncForEditor(passwordType, 0, passwordField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        h.switches.clear()
        h.manager.onLanguageSwitch(passwordType, 0, passwordField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertTrue(h.switches.isEmpty())
    }

    @Test
    fun malformedClasslessMultilineKeepsChineseAndVisiblePasswordAndForceAsciiAllowSoftOverride() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY)),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )

        // Douyin livestream comment (inputType=0x20000, imeOptions=0x10000004) keeps Chinese and allows switching.
        val douyinType = InputType.TYPE_TEXT_FLAG_MULTI_LINE
        val douyinImeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_SEND
        val douyinField = EditorFieldKey("com.ss.android.ugc.aweme", douyinType, -1, null, douyinImeOptions)
        h.manager.syncForEditor(douyinType, douyinImeOptions, douyinField)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertTrue(h.switches.isEmpty())
        h.manager.onLanguageSwitch(douyinType, douyinImeOptions, douyinField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        h.manager.onLanguageSwitch(douyinType, douyinImeOptions, douyinField)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)

        // VISIBLE_PASSWORD, Termux 0x00080090, and IME_FLAG_FORCE_ASCII use SOFT fallback:
        // default to English on entry, allow manual Globe switch back to Chinese, and restore on leave.
        val softCases = listOf(
            Triple(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0, 10),
            Triple(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0, 11),
            Triple(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_FORCE_ASCII, 12),
        )
        for ((inputType, imeOptions, id) in softCases) {
            val softField = EditorFieldKey("com.example.app", inputType, id, null, imeOptions)
            h.manager.syncForEditor(inputType, imeOptions, softField)
            assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)

            h.switches.clear()
            h.manager.onLanguageSwitch(inputType, imeOptions, softField)
            assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
            assertEquals(
                listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = true, showSpaceHint = true)),
                h.switches,
            )

            // Same-field restart keeps manual override.
            h.switches.clear()
            h.manager.syncForEditor(inputType, imeOptions, softField)
            assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
            assertTrue(h.switches.isEmpty())
        }
    }

    @Test
    fun viewRecreationDuringPasswordFallbackKeepsEnglishAndSyncsChineseToggle() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.T9)),
            persistedPackId = KeyboardPackId.ZH_T9,
        )
        val passwordType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        h.manager.syncForEditor(passwordType, 0, field(1, passwordType))
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)

        // Rotation recreates the input view while still in password fallback:
        // must stay EN_QWERTY instead of briefly jumping back to ZH_T9.
        h.manager.syncForViewCreation()
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_T9, h.persistedPackId)

        // Disabling Chinese while in password fallback clears persisted Chinese pack
        // so re-enabling and rotating does not unexpectedly resurrect Chinese.
        h.settings = KeyboardSettings(chineseLayouts = emptySet())
        h.manager.syncFromStore(persistResolved = true, refreshView = true)
        assertEquals(KeyboardPackId.EN_QWERTY, h.persistedPackId)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)

        h.settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.T9))
        h.manager.syncForViewCreation()
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
    }

    @Test
    fun parseAndFormatChineseLayoutsRoundTripsAllCombinations() {
        assertEquals(setOf(ChineseLayout.QWERTY), KeyboardSettingsStore.parseChineseLayouts(null))
        assertEquals(emptySet<ChineseLayout>(), KeyboardSettingsStore.parseChineseLayouts(""))
        assertEquals(emptySet<ChineseLayout>(), KeyboardSettingsStore.parseChineseLayouts("  "))
        assertEquals(emptySet<ChineseLayout>(), KeyboardSettingsStore.parseChineseLayouts("NONE"))
        assertEquals(setOf(ChineseLayout.QWERTY), KeyboardSettingsStore.parseChineseLayouts("QWERTY"))
        assertEquals(setOf(ChineseLayout.T9), KeyboardSettingsStore.parseChineseLayouts("T9"))
        assertEquals(
            setOf(ChineseLayout.QWERTY, ChineseLayout.T9),
            KeyboardSettingsStore.parseChineseLayouts("T9, QWERTY"),
        )
        assertEquals(setOf(ChineseLayout.QWERTY), KeyboardSettingsStore.parseChineseLayouts("CORRUPTED"))

        assertEquals("", KeyboardSettingsStore.formatChineseLayouts(emptySet()))
        assertEquals("QWERTY", KeyboardSettingsStore.formatChineseLayouts(setOf(ChineseLayout.QWERTY)))
        assertEquals("T9", KeyboardSettingsStore.formatChineseLayouts(setOf(ChineseLayout.T9)))
        assertEquals(
            "QWERTY,T9",
            KeyboardSettingsStore.formatChineseLayouts(linkedSetOf(ChineseLayout.T9, ChineseLayout.QWERTY)),
        )
    }

    @Test
    fun packSelectionMigrationBuildsNormalizedConfigFromSingleAndMultiLayouts() {
        val legacyT9 = PackSelectionMigration.fromLegacy(
            chineseLayout = ChineseLayout.T9,
            activePackId = KeyboardPackId.ZH_T9,
        )
        assertEquals(listOf(KeyboardPackId.EN_QWERTY, KeyboardPackId.ZH_T9), legacyT9.enabledPackIds)
        assertEquals(KeyboardPackId.ZH_T9, legacyT9.activePackId)

        val englishOnly = PackSelectionMigration.fromLegacy(
            chineseLayout = null,
            activePackId = KeyboardPackId.ZH_QWERTY,
        )
        assertEquals(listOf(KeyboardPackId.EN_QWERTY), englishOnly.enabledPackIds)
        assertEquals(KeyboardPackId.EN_QWERTY, englishOnly.activePackId)

        val allThree = PackSelectionMigration.fromChineseLayouts(
            chineseLayouts = linkedSetOf(ChineseLayout.T9, ChineseLayout.QWERTY),
            activePackId = KeyboardPackId.ZH_T9,
        )
        assertEquals(
            listOf(KeyboardPackId.EN_QWERTY, KeyboardPackId.ZH_QWERTY, KeyboardPackId.ZH_T9),
            allThree.enabledPackIds,
        )
        assertEquals(KeyboardPackId.ZH_T9, allThree.activePackId)
    }

    @Test
    fun defaultMultiSelectPolicyCyclesAllThreePacksInFixedOrderAndHardBlocksAllChineseOnNumeric() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY, ChineseLayout.T9)),
            persistedPackId = KeyboardPackId.EN_QWERTY,
        )
        assertEquals(
            listOf(KeyboardPackId.EN_QWERTY, KeyboardPackId.ZH_QWERTY, KeyboardPackId.ZH_T9),
            h.manager.selection.enabledPackIds,
        )
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)

        val normalType = InputType.TYPE_CLASS_TEXT
        val normalField = field(1, normalType)
        h.manager.onLanguageSwitch(normalType, 0, normalField)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        h.manager.onLanguageSwitch(normalType, 0, normalField)
        assertEquals(KeyboardPackId.ZH_T9, h.manager.activePackId)
        h.manager.onLanguageSwitch(normalType, 0, normalField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(
            listOf(
                SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = true, showSpaceHint = true),
                SwitchEvent(KeyboardPackId.ZH_T9, refreshSuggestions = true, showSpaceHint = true),
                SwitchEvent(KeyboardPackId.EN_QWERTY, refreshSuggestions = true, showSpaceHint = true),
            ),
            h.switches,
        )

        // Numeric field unconditionally HARD-blocks both ZH_QWERTY and ZH_T9:
        // entering from ZH_T9 falls back to EN_QWERTY, Globe stays locked, and leaving restores ZH_T9.
        h.manager.onLanguageSwitch(normalType, 0, normalField) // -> ZH_QWERTY
        h.manager.onLanguageSwitch(normalType, 0, normalField) // -> ZH_T9
        assertEquals(KeyboardPackId.ZH_T9, h.manager.activePackId)
        h.switches.clear()

        val numericType = InputType.TYPE_CLASS_NUMBER
        val numericField = field(2, numericType)
        h.manager.syncForEditor(numericType, 0, numericField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_T9, h.persistedPackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.EN_QWERTY, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )

        h.switches.clear()
        h.manager.onLanguageSwitch(numericType, 0, numericField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertTrue(h.switches.isEmpty())

        h.manager.syncForEditor(normalType, 0, field(3, normalType))
        assertEquals(KeyboardPackId.ZH_T9, h.manager.activePackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.ZH_T9, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )

        // Disabling active ZH_T9 while ZH_QWERTY remains enabled falls back within GROUP_ZH_CN without space hint.
        h.switches.clear()
        h.settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY))
        h.manager.syncFromStore(persistResolved = true, refreshView = true)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.persistedPackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = true, showSpaceHint = false)),
            h.switches,
        )
    }

    @Test
    fun settingsDefaultAndMetadataMatchContract() {
        val defaults = KeyboardSettings.Default
        assertEquals(setOf(ChineseLayout.QWERTY), defaults.chineseLayouts)
        assertTrue(defaults.clipboardCapsuleEnabled)
        assertTrue(defaults.fuzzyPinyinEnabled)
        assertTrue(defaults.pinyinCorrectionEnabled)
        assertTrue(defaults.mixedEnglishEnabled)
        assertFalse(defaults.hasCustomizedFeatures())
        assertFalse(defaults.hasCustomizedInteraction())
        assertFalse(defaults.hasCustomizedSettings(isButtonNavigation = false))

        val capsuleOff = defaults.copy(clipboardCapsuleEnabled = false)
        assertTrue(defaults.hasSameAppearance(capsuleOff))
        assertTrue(capsuleOff.hasCustomizedFeatures())
        assertTrue(capsuleOff.hasCustomizedInteraction())
        assertTrue(capsuleOff.hasCustomizedSettings(isButtonNavigation = false))

        val fuzzyOff = defaults.copy(fuzzyPinyinEnabled = false)
        assertTrue(defaults.hasSameAppearance(fuzzyOff))
        assertTrue(fuzzyOff.hasCustomizedFeatures())
        assertTrue(fuzzyOff.hasCustomizedInteraction())
        assertTrue(fuzzyOff.hasCustomizedSettings(isButtonNavigation = false))

        val correctionOff = defaults.copy(pinyinCorrectionEnabled = false)
        assertTrue(defaults.hasSameAppearance(correctionOff))
        assertTrue(correctionOff.hasCustomizedFeatures())
        assertTrue(correctionOff.hasCustomizedInteraction())
        assertTrue(correctionOff.hasCustomizedSettings(isButtonNavigation = false))

        val mixedEnglishOff = defaults.copy(mixedEnglishEnabled = false)
        assertTrue(defaults.hasSameAppearance(mixedEnglishOff))
        assertTrue(mixedEnglishOff.hasCustomizedFeatures())
        assertTrue(mixedEnglishOff.hasCustomizedInteraction())
        assertTrue(mixedEnglishOff.hasCustomizedSettings(isButtonNavigation = false))

        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_CHINESE_LAYOUTS))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_CLIPBOARD_CAPSULE_ENABLED))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_FUZZY_PINYIN_ENABLED))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_PINYIN_CORRECTION_ENABLED))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_MIXED_ENGLISH_ENABLED))
    }

    @Test
    fun liveLayoutSwitchRespectsNumericFieldFallbackAndDeduplicatesRepeatedSettingsCallbacks() {
        val numericInfo = EditorInfo().apply {
            packageName = "com.example.app"
            fieldId = 42
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val numericContext = EditorContext.from(numericInfo)
        val h = Harness(
            settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.T9)),
            persistedPackId = KeyboardPackId.ZH_T9,
            currentContext = numericContext,
        )
        h.manager.register()
        h.manager.syncForEditor(numericContext)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_T9, h.persistedPackId)
        h.switches.clear()

        // Switching T9 -> QWERTY while focused on NUMERIC stays in HARD fallback (EN_QWERTY)
        // while updating the persisted pack to ZH_QWERTY for when the user returns to a text field.
        h.settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY))
        h.settingsListener!!.onSharedPreferenceChanged(null, KeyboardSettingsStore.KEY_CHINESE_LAYOUTS)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.persistedPackId)
        assertTrue(h.switches.isEmpty())

        // Switching back QWERTY -> T9 on NUMERIC stays in HARD fallback (EN_QWERTY)
        // and updates the persisted pack to ZH_T9; leaving NUMERIC restores ZH_T9.
        h.settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.T9))
        h.settingsListener!!.onSharedPreferenceChanged(null, KeyboardSettingsStore.KEY_CHINESE_LAYOUTS)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_T9, h.persistedPackId)
        assertTrue(h.switches.isEmpty())

        val textType = InputType.TYPE_CLASS_TEXT
        h.manager.syncForEditor(textType, 0, field(43, textType))
        assertEquals(KeyboardPackId.ZH_T9, h.manager.activePackId)
        assertEquals(
            listOf(SwitchEvent(KeyboardPackId.ZH_T9, refreshSuggestions = false, showSpaceHint = false)),
            h.switches,
        )

        // Burst of 12 identical resetKeyboardSettings() callbacks applies settings only once.
        h.appliedSettings.clear()
        h.settings = KeyboardSettings.Default.copy(
            chineseLayouts = setOf(ChineseLayout.T9),
            fuzzyPinyinEnabled = false,
        )
        repeat(12) {
            h.settingsListener!!.onSharedPreferenceChanged(null, KeyboardSettingsStore.KEY_FUZZY_PINYIN_ENABLED)
        }
        assertEquals(1, h.appliedSettings.size)
    }

    @Test
    fun settingsSchedulerCoalescesResetBurstIntoSingleLoadAndCancelsOnUnregister() {
        var loadCount = 0
        var settings = KeyboardSettings(chineseLayouts = setOf(ChineseLayout.QWERTY))
        val applied = mutableListOf<KeyboardSettings>()
        val queued = mutableListOf<Runnable>()
        var listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null
        val scheduler = object : MainScheduler {
            override fun post(runnable: Runnable) {
                queued += runnable
            }
            override fun postDelayed(runnable: Runnable, delayMs: Long) {
                queued += runnable
            }
            override fun removeCallbacks(runnable: Runnable) {
                queued.remove(runnable)
            }
        }
        val manager = InputModeManager(
            loadSettings = {
                loadCount++
                settings
            },
            registerSettingsListener = { listener = it },
            unregisterSettingsListener = { listener = null },
            loadActivePackId = { KeyboardPackId.ZH_QWERTY },
            saveActivePackId = {},
            host = object : InputModeManager.Host {
                override fun currentEditorContext(): EditorContext? = null
                override fun applySettingsToView(settings: KeyboardSettings, commitTransient: Boolean) {
                    applied += settings
                }
                override fun onChineseEnabledTurnedOn() = Unit
                override fun onPackResolvedSilently(packId: KeyboardPackId) = Unit
                override fun onBeforePackSwitch(commitTransient: Boolean) = Unit
                override fun onAfterPackSwitch(
                    packId: KeyboardPackId,
                    refreshSuggestions: Boolean,
                    showSpaceHint: Boolean,
                ) = Unit
            },
            policy = MultiSelectLayoutPolicy,
            settingsScheduler = scheduler,
        )
        manager.register()
        manager.syncFromStore(persistResolved = false, refreshView = false)
        loadCount = 0
        applied.clear()

        // Simulate resetKeyboardSettings() removing 12 preference keys synchronously.
        settings = KeyboardSettings.Default.copy(
            chineseLayouts = setOf(ChineseLayout.QWERTY),
            fuzzyPinyinEnabled = false,
        )
        repeat(12) {
            listener!!.onSharedPreferenceChanged(null, KeyboardSettingsStore.KEY_FUZZY_PINYIN_ENABLED)
        }
        assertEquals("All 12 callbacks must coalesce into 1 queued runnable", 1, queued.size)
        assertEquals(0, loadCount)

        queued.removeAt(0).run()
        assertEquals("Coalesced burst must load settings exactly once", 1, loadCount)
        assertEquals(1, applied.size)

        // Pending coalesced callback is cancelled on unregister().
        settings = settings.copy(fuzzyPinyinEnabled = true)
        listener!!.onSharedPreferenceChanged(null, KeyboardSettingsStore.KEY_FUZZY_PINYIN_ENABLED)
        assertEquals(1, queued.size)
        manager.unregister()
        assertTrue(queued.isEmpty())
    }

    @Test
    fun packSelectionMigrationUsesRegistryFallbackSafePackId() {
        val customSafeId = KeyboardPackId("de_qwerty")
        val customRegistry = KeyboardPackRegistry(
            listOf(
                KeyboardPackDescriptor(
                    id = customSafeId,
                    group = KeyboardPackDescriptor.GROUP_ENGLISH,
                    capabilities = KeyboardCapabilities(
                        isAsciiSafe = true,
                        supportsAutoCaps = true,
                        usesComposingEngine = false,
                        preferredLanguageTag = "de",
                    ),
                ),
            ),
        )
        val migrated = PackSelectionMigration.fromLegacy(
            chineseLayout = null,
            activePackId = customSafeId,
            registry = customRegistry,
        )
        assertEquals(listOf(customSafeId), migrated.enabledPackIds)
        assertEquals(customSafeId, migrated.activePackId)
    }
}
