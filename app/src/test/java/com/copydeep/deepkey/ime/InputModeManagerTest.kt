package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.KeyboardPackRegistry
import com.copydeep.deepkey.core.model.MultiSelectLayoutPolicy
import com.copydeep.deepkey.core.model.StandardDualLayoutPolicy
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
    )

    private class Harness(
        var settings: KeyboardSettings = KeyboardSettings(chineseLayout = ChineseLayout.QWERTY),
        var persistedPackId: KeyboardPackId = KeyboardPackId.ZH_QWERTY,
    ) {
        val switches = mutableListOf<SwitchEvent>()
        val appliedSettings = mutableListOf<KeyboardSettings>()
        var beforeSwitches = 0
        var silentResolutions = 0

        val manager = InputModeManager(
            loadSettings = { settings },
            registerSettingsListener = {},
            unregisterSettingsListener = {},
            loadActivePackId = { persistedPackId },
            saveActivePackId = { persistedPackId = it },
            host = object : InputModeManager.Host {
                override fun currentEditorContext(): EditorContext? = null

                override fun applySettingsToView(settings: KeyboardSettings) {
                    appliedSettings += settings
                }

                override fun onChineseEnabledTurnedOn() = Unit

                override fun onPackResolvedSilently(packId: KeyboardPackId) {
                    silentResolutions++
                }

                override fun onBeforePackSwitch() {
                    beforeSwitches++
                }

                override fun onAfterPackSwitch(packId: KeyboardPackId, refreshSuggestions: Boolean) {
                    switches += SwitchEvent(packId, refreshSuggestions)
                }
            },
        )

        init {
            manager.syncFromStore(persistResolved = true, refreshView = false)
            switches.clear()
            appliedSettings.clear()
            beforeSwitches = 0
            silentResolutions = 0
        }
    }

    private fun field(id: Int, inputType: Int): EditorFieldKey =
        EditorFieldKey(packageName = "com.example.app", inputType = inputType, fieldId = id, hint = null)

    @Test
    fun syncForEditorSwitchesInOnePassWithoutIntermediateSuggestionRefresh() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayout = ChineseLayout.QWERTY),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )
        val emailType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val normalType = InputType.TYPE_CLASS_TEXT

        // Enter email field: SOFT fallback switches once with refreshSuggestions = false,
        // without overwriting persisted Chinese pack.
        h.manager.syncForEditor(emailType, 0, field(1, emailType))
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.persistedPackId)
        assertEquals(listOf(SwitchEvent(KeyboardPackId.EN_QWERTY, refreshSuggestions = false)), h.switches)
        assertEquals(1, h.beforeSwitches)

        // Move to normal text field: restores Chinese in a single pass.
        h.switches.clear()
        h.manager.syncForEditor(normalType, 0, field(2, normalType))
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertEquals(listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = false)), h.switches)
    }

    @Test
    fun settingsChangeCombinedWithFallbackFieldProducesSingleTransition() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayout = ChineseLayout.QWERTY),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )
        // User switches Chinese layout to T9 in settings, then focuses a password field.
        h.settings = KeyboardSettings(chineseLayout = ChineseLayout.T9)
        val passwordType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        h.manager.syncForEditor(passwordType, 0, field(1, passwordType))
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
        assertEquals(KeyboardPackId.ZH_T9, h.persistedPackId)
        // Must jump directly from ZH_QWERTY -> EN_QWERTY (not ZH_QWERTY -> ZH_T9 -> EN_QWERTY).
        assertEquals(listOf(SwitchEvent(KeyboardPackId.EN_QWERTY, refreshSuggestions = false)), h.switches)

        // Leaving password field restores the newly configured T9 pack.
        h.switches.clear()
        val normalType = InputType.TYPE_CLASS_TEXT
        h.manager.syncForEditor(normalType, 0, field(2, normalType))
        assertEquals(KeyboardPackId.ZH_T9, h.manager.activePackId)
        assertEquals(listOf(SwitchEvent(KeyboardPackId.ZH_T9, refreshSuggestions = false)), h.switches)
    }

    @Test
    fun consecutiveFallbackFieldsPreserveSavedChineseModeUntilNormalField() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayout = ChineseLayout.QWERTY),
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
    }

    @Test
    fun manualSoftOverrideSurvivesSameFieldRestartAndHardFieldBlocksGlobe() {
        val h = Harness(
            settings = KeyboardSettings(chineseLayout = ChineseLayout.QWERTY),
            persistedPackId = KeyboardPackId.ZH_QWERTY,
        )
        val emailType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val emailField = field(1, emailType)

        h.manager.syncForEditor(emailType, 0, emailField)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)

        // Manual Globe tap overrides SOFT fallback and triggers suggestion refresh.
        h.switches.clear()
        h.manager.onLanguageSwitch(emailType, 0, emailField)
        assertEquals(KeyboardPackId.ZH_QWERTY, h.manager.activePackId)
        assertEquals(listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = true)), h.switches)

        // Same-field restart / rotation keeps the manual override.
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
            settings = KeyboardSettings(chineseLayout = ChineseLayout.QWERTY),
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
            assertEquals(listOf(SwitchEvent(KeyboardPackId.ZH_QWERTY, refreshSuggestions = true)), h.switches)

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
            settings = KeyboardSettings(chineseLayout = ChineseLayout.T9),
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
        h.settings = KeyboardSettings(chineseLayout = null)
        h.manager.syncFromStore(persistResolved = true, refreshView = true)
        assertEquals(KeyboardPackId.EN_QWERTY, h.persistedPackId)
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)

        h.settings = KeyboardSettings(chineseLayout = ChineseLayout.T9)
        h.manager.syncForViewCreation()
        assertEquals(KeyboardPackId.EN_QWERTY, h.manager.activePackId)
    }

    @Test
    fun parseChineseLayoutMapsStoredTokens() {
        assertEquals(ChineseLayout.T9, KeyboardSettingsStore.parseChineseLayout("T9"))
        assertEquals(ChineseLayout.QWERTY, KeyboardSettingsStore.parseChineseLayout("QWERTY"))
        assertEquals(null, KeyboardSettingsStore.parseChineseLayout("NONE"))
    }

    @Test
    fun packSelectionMigrationBuildsNormalizedDualConfigFromLegacySettings() {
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
    }

    @Test
    fun multiSelectPolicyCyclesAcrossThreeEnabledPacksAndSkipsHardBlockedOnNumeric() {
        var persisted = KeyboardPackId.EN_QWERTY
        val manager = InputModeManager(
            loadSettings = { KeyboardSettings(chineseLayout = ChineseLayout.QWERTY) },
            registerSettingsListener = {},
            unregisterSettingsListener = {},
            loadActivePackId = { persisted },
            saveActivePackId = { persisted = it },
            host = object : InputModeManager.Host {
                override fun currentEditorContext(): EditorContext? = null
                override fun applySettingsToView(settings: KeyboardSettings) = Unit
                override fun onChineseEnabledTurnedOn() = Unit
                override fun onPackResolvedSilently(packId: KeyboardPackId) = Unit
                override fun onBeforePackSwitch() = Unit
                override fun onAfterPackSwitch(packId: KeyboardPackId, refreshSuggestions: Boolean) = Unit
            },
            registry = DefaultKeyboardPacks.coreRegistry,
            policy = MultiSelectLayoutPolicy,
            enabledPacksProvider = {
                listOf(KeyboardPackId.EN_QWERTY, KeyboardPackId.ZH_QWERTY, KeyboardPackId.ZH_T9)
            },
        )
        manager.syncFromStore(persistResolved = true, refreshView = false)
        assertEquals(KeyboardPackId.EN_QWERTY, manager.activePackId)

        val normalType = InputType.TYPE_CLASS_TEXT
        val normalField = field(1, normalType)
        manager.onLanguageSwitch(normalType, 0, normalField)
        assertEquals(KeyboardPackId.ZH_QWERTY, manager.activePackId)
        manager.onLanguageSwitch(normalType, 0, normalField)
        assertEquals(KeyboardPackId.ZH_T9, manager.activePackId)
        manager.onLanguageSwitch(normalType, 0, normalField)
        assertEquals(KeyboardPackId.EN_QWERTY, manager.activePackId)

        // Numeric field blocks ZH_QWERTY (HARD) but permits ZH_T9 -> skips ZH_QWERTY cleanly.
        val numericType = InputType.TYPE_CLASS_NUMBER
        val numericField = field(2, numericType)
        manager.onLanguageSwitch(numericType, 0, numericField)
        assertEquals(KeyboardPackId.ZH_T9, manager.activePackId)
    }

    @Test
    fun settingsDefaultAndMetadataMatchContract() {
        val defaults = KeyboardSettings.Default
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

        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_CLIPBOARD_CAPSULE_ENABLED))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_FUZZY_PINYIN_ENABLED))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_PINYIN_CORRECTION_ENABLED))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_MIXED_ENGLISH_ENABLED))
    }
}
