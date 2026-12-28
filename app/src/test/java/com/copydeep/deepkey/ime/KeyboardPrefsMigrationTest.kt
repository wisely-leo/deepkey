package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.keyboard.style.ChineseLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardPrefsMigrationTest {

    @Test
    fun freshInstallAdvancesSchemaVersionWithoutTouchingSettings() {
        val state = mutableMapOf<String, Any?>()

        val result = KeyboardPrefsMigration.applySteps(state)

        assertEquals(KeyboardPrefsMigration.CURRENT_SCHEMA_VERSION, result.newVersion)
        assertTrue(result.updatedValues.isEmpty())
        assertTrue(result.removedKeys.isEmpty())
        assertEquals(
            mapOf<String, Any?>(
                KeyboardPrefsMigration.KEY_SCHEMA_VERSION to KeyboardPrefsMigration.CURRENT_SCHEMA_VERSION,
            ),
            state,
        )
    }

    @Test
    fun migratesLegacyV11ChineseEnabledFlagThroughV2AndCleansObsoleteKeys() {
        val disabledState = mutableMapOf<String, Any?>(
            "chinese_enabled" to false,
            "english_enabled" to true,
            "portrait_bottom_area_dp" to 48f,
            "portrait_trackpad_step_dp" to 12f,
            "landscape_trackpad_step_dp" to 10f,
            KeyboardSettingsStore.KEY_FONT_SCALE to 1.1f,
        )

        val disabledResult = KeyboardPrefsMigration.applySteps(disabledState)

        assertEquals(
            KeyboardSettingsStore.VALUE_CHINESE_NONE,
            disabledState[KeyboardSettingsStore.KEY_CHINESE_LAYOUTS],
        )
        assertEquals(1.1f, disabledState[KeyboardSettingsStore.KEY_FONT_SCALE])
        assertFalse(KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT in disabledState)
        assertFalse("chinese_enabled" in disabledState)
        assertFalse("english_enabled" in disabledState)
        assertFalse("portrait_bottom_area_dp" in disabledState)
        assertFalse("portrait_trackpad_step_dp" in disabledState)
        assertFalse("landscape_trackpad_step_dp" in disabledState)
        assertEquals(
            mapOf<String, Any>(KeyboardSettingsStore.KEY_CHINESE_LAYOUTS to KeyboardSettingsStore.VALUE_CHINESE_NONE),
            disabledResult.updatedValues,
        )
        assertTrue(
            disabledResult.removedKeys.containsAll(
                setOf(
                    "chinese_enabled",
                    "english_enabled",
                    "portrait_bottom_area_dp",
                    "portrait_trackpad_step_dp",
                    "landscape_trackpad_step_dp",
                ),
            ),
        )

        val enabledState = mutableMapOf<String, Any?>("chinese_enabled" to true)
        KeyboardPrefsMigration.applySteps(enabledState)
        assertEquals(ChineseLayout.QWERTY.name, enabledState[KeyboardSettingsStore.KEY_CHINESE_LAYOUTS])
        assertFalse(KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT in enabledState)
        assertFalse("chinese_enabled" in enabledState)
    }

    @Test
    fun migratesV1SingleChineseLayoutToV2MultiSelectLayouts() {
        val cases = listOf(
            ChineseLayout.T9.name to ChineseLayout.T9.name,
            ChineseLayout.QWERTY.name to ChineseLayout.QWERTY.name,
            KeyboardPrefsMigration.LEGACY_VALUE_CHINESE_NONE to KeyboardSettingsStore.VALUE_CHINESE_NONE,
        )
        for ((legacy, expected) in cases) {
            val state = mutableMapOf<String, Any?>(
                KeyboardPrefsMigration.KEY_SCHEMA_VERSION to 1,
                KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT to legacy,
            )
            val result = KeyboardPrefsMigration.applySteps(state)
            assertEquals(2, result.newVersion)
            assertEquals(expected, state[KeyboardSettingsStore.KEY_CHINESE_LAYOUTS])
            assertFalse(KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT in state)
            assertEquals(
                mapOf<String, Any>(KeyboardSettingsStore.KEY_CHINESE_LAYOUTS to expected),
                result.updatedValues,
            )
            assertEquals(setOf(KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT), result.removedKeys)
        }
    }

    @Test
    fun existingChineseLayoutsIsPreservedOverLegacySingleLayoutAndFlag() {
        val state = mutableMapOf<String, Any?>(
            KeyboardSettingsStore.KEY_CHINESE_LAYOUTS to "QWERTY,T9",
            KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT to ChineseLayout.T9.name,
            "chinese_enabled" to false,
        )

        val result = KeyboardPrefsMigration.applySteps(state)

        assertEquals("QWERTY,T9", state[KeyboardSettingsStore.KEY_CHINESE_LAYOUTS])
        assertFalse(KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT in state)
        assertFalse("chinese_enabled" in state)
        assertTrue(result.updatedValues.isEmpty())
        assertEquals(
            setOf("chinese_enabled", KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT),
            result.removedKeys,
        )
    }

    @Test
    fun normalizesLegacyInputModeTokensAndPreservesCanonicalAndCustomIds() {
        val cases = listOf(
            "ENGLISH" to KeyboardPackId.EN_QWERTY.value,
            "CHINESE_PINYIN" to KeyboardPackId.ZH_QWERTY.value,
            "CHINESE_T9" to KeyboardPackId.ZH_T9.value,
            "  CHINESE_T9  " to KeyboardPackId.ZH_T9.value,
        )
        for ((legacy, expected) in cases) {
            val state = mutableMapOf<String, Any?>(InputModeStore.KEY_INPUT_MODE to legacy)
            val result = KeyboardPrefsMigration.applySteps(state)
            assertEquals(expected, state[InputModeStore.KEY_INPUT_MODE])
            assertEquals(mapOf<String, Any>(InputModeStore.KEY_INPUT_MODE to expected), result.updatedValues)
        }

        for (unchanged in listOf("en_qwerty", "zh_qwerty", "zh_t9", "custom_jp")) {
            val state = mutableMapOf<String, Any?>(InputModeStore.KEY_INPUT_MODE to unchanged)
            val result = KeyboardPrefsMigration.applySteps(state)
            assertEquals(unchanged, state[InputModeStore.KEY_INPUT_MODE])
            assertTrue(result.updatedValues.isEmpty())
        }
    }

    @Test
    fun handlesCorruptedLegacyTypesWithoutThrowingAndIsIdempotent() {
        val state = mutableMapOf<String, Any?>(
            "chinese_enabled" to "not_a_boolean",
            KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT to 99,
            InputModeStore.KEY_INPUT_MODE to 42,
        )

        val first = KeyboardPrefsMigration.applySteps(state)
        assertEquals(KeyboardPrefsMigration.CURRENT_SCHEMA_VERSION, first.newVersion)
        assertNull(state[KeyboardSettingsStore.KEY_CHINESE_LAYOUTS])
        assertFalse(KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT in state)
        assertEquals(42, state[InputModeStore.KEY_INPUT_MODE])
        assertFalse("chinese_enabled" in state)

        val second = KeyboardPrefsMigration.applySteps(state)
        assertEquals(KeyboardPrefsMigration.CURRENT_SCHEMA_VERSION, second.newVersion)
        assertTrue(second.updatedValues.isEmpty())
        assertTrue(second.removedKeys.isEmpty())
    }

    @Test
    fun chainsMultiVersionStepsAtomically() {
        val state = mutableMapOf<String, Any?>(
            "chinese_enabled" to true,
            InputModeStore.KEY_INPUT_MODE to "CHINESE_PINYIN",
            "deprecated_v3_key" to "legacy",
        )
        val steps = KeyboardPrefsMigration.STEPS + KeyboardPrefsMigration.Step(
            targetVersion = 3,
            rules = listOf(
                KeyboardPrefsMigration.Rule.ValueAlias(
                    key = KeyboardSettingsStore.KEY_CHINESE_LAYOUTS,
                    aliases = mapOf(ChineseLayout.QWERTY.name to "QWERTY,T9"),
                ),
                KeyboardPrefsMigration.Rule.RemoveKeys(
                    keys = setOf("deprecated_v3_key"),
                ),
            ),
        )

        val result = KeyboardPrefsMigration.applySteps(
            state = state,
            fromVersion = 0,
            targetVersion = 3,
            steps = steps,
        )
        assertEquals(KeyboardPackId.ZH_QWERTY.value, state[InputModeStore.KEY_INPUT_MODE])
        assertFalse("chinese_enabled" in state)
        assertFalse(KeyboardPrefsMigration.LEGACY_KEY_CHINESE_LAYOUT in state)
        assertFalse("deprecated_v3_key" in state)
        assertEquals(
            mapOf<String, Any>(
                InputModeStore.KEY_INPUT_MODE to KeyboardPackId.ZH_QWERTY.value,
                KeyboardSettingsStore.KEY_CHINESE_LAYOUTS to "QWERTY,T9",
            ),
            result.updatedValues,
        )
        assertTrue("chinese_enabled" in result.removedKeys)
        assertTrue("deprecated_v3_key" in result.removedKeys)
    }

    @Test
    fun migratesLegacyPreviewCursorFlagToTrackpadDragMode() {
        val onState = mutableMapOf<String, Any?>("preview_cursor_enabled" to true)
        KeyboardPrefsMigration.applySteps(onState)
        assertEquals(
            com.copydeep.deepkey.keyboard.style.TrackpadDragMode.PREVIEW.name,
            onState[KeyboardSettingsStore.KEY_TRACKPAD_DRAG_MODE],
        )
        assertFalse("preview_cursor_enabled" in onState)

        val offState = mutableMapOf<String, Any?>("preview_cursor_enabled" to false)
        KeyboardPrefsMigration.applySteps(offState)
        assertEquals(
            com.copydeep.deepkey.keyboard.style.TrackpadDragMode.NONE.name,
            offState[KeyboardSettingsStore.KEY_TRACKPAD_DRAG_MODE],
        )
        assertFalse("preview_cursor_enabled" in offState)

        val preservedState = mutableMapOf<String, Any?>(
            "preview_cursor_enabled" to true,
            KeyboardSettingsStore.KEY_TRACKPAD_DRAG_MODE to
                com.copydeep.deepkey.keyboard.style.TrackpadDragMode.DIRECT.name,
        )
        KeyboardPrefsMigration.applySteps(preservedState)
        assertEquals(
            com.copydeep.deepkey.keyboard.style.TrackpadDragMode.DIRECT.name,
            preservedState[KeyboardSettingsStore.KEY_TRACKPAD_DRAG_MODE],
        )
        assertFalse("preview_cursor_enabled" in preservedState)
    }

    @Test
    fun schemaVersionKeyIsExcludedFromSettingsChangeFilter() {
        assertFalse(KeyboardSettingsStore.isSettingsKey(KeyboardPrefsMigration.KEY_SCHEMA_VERSION))
        assertTrue(KeyboardSettingsStore.isSettingsKey(KeyboardSettingsStore.KEY_CHINESE_LAYOUTS))
    }
}
