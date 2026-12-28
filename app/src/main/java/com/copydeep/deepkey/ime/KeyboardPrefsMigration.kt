package com.copydeep.deepkey.ime

import android.content.Context
import android.content.SharedPreferences
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.keyboard.style.ChineseLayout
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode

/**
 * Single source of truth for declarative `keyboard` SharedPreferences schema
 * migrations. Upgrades legacy keys/values atomically once per schema version
 * so runtime stores ([KeyboardSettingsStore], [InputModeStore]) stay free of
 * legacy read/write branches.
 *
 * Non-preference storage migrations remain encapsulated in `:engine`:
 * - `ClipboardHistoryStore`: `v1 -> v2` TSV row-structure upgrade on load.
 * - `RimeAssets`: legacy `user/build` directory and `deployed-*` marker cleanup.
 */
internal object KeyboardPrefsMigration {

    const val KEY_SCHEMA_VERSION = "prefs_schema_version"
    const val CURRENT_SCHEMA_VERSION = 2

    /** Legacy v1 single-select key migrated to [KeyboardSettingsStore.KEY_CHINESE_LAYOUTS] in v2. */
    internal const val LEGACY_KEY_CHINESE_LAYOUT = "chinese_layout"
    internal const val LEGACY_VALUE_CHINESE_NONE = "NONE"

    /** Legacy `InputMode` enum token -> generalized [KeyboardPackId] string value. */
    val PACK_ID_VALUE_ALIASES: Map<String, String> = mapOf(
        "ENGLISH" to KeyboardPackId.EN_QWERTY.value,
        "CHINESE_PINYIN" to KeyboardPackId.ZH_QWERTY.value,
        "CHINESE_T9" to KeyboardPackId.ZH_T9.value,
    )

    sealed interface Rule {
        /** Maps legacy string values for [key] to canonical values. */
        data class ValueAlias(
            val key: String,
            val aliases: Map<String, String>,
        ) : Rule

        /** Converts a legacy boolean [oldKey] into a string [newKey] when [newKey] is absent. */
        data class BooleanToString(
            val oldKey: String,
            val newKey: String,
            val whenTrue: String,
            val whenFalse: String,
        ) : Rule

        /** Maps a legacy string [oldKey] into [newKey] via [mapping] when [newKey] is absent. */
        data class MapStringValue(
            val oldKey: String,
            val newKey: String,
            val mapping: Map<String, String>,
        ) : Rule

        /** Removes obsolete keys no longer read by any store. */
        data class RemoveKeys(
            val keys: Set<String>,
        ) : Rule
    }

    data class Step(
        val targetVersion: Int,
        val rules: List<Rule>,
    )

    /** Ordered versioned migration pipeline (`v0 -> CURRENT_SCHEMA_VERSION`). */
    val STEPS: List<Step> = listOf(
        Step(
            targetVersion = 1,
            rules = listOf(
                // v1.1.x: boolean chinese_enabled -> string chinese_layout.
                Rule.BooleanToString(
                    oldKey = "chinese_enabled",
                    newKey = LEGACY_KEY_CHINESE_LAYOUT,
                    whenTrue = ChineseLayout.QWERTY.name,
                    whenFalse = LEGACY_VALUE_CHINESE_NONE,
                ),
                // v1.3.x: legacy InputMode enum token -> generalized KeyboardPackId.
                Rule.ValueAlias(
                    key = InputModeStore.KEY_INPUT_MODE,
                    aliases = PACK_ID_VALUE_ALIASES,
                ),
                // Remove obsolete keys left behind by earlier releases.
                Rule.RemoveKeys(
                    keys = setOf(
                        "english_enabled",
                        "chinese_enabled",
                        "portrait_bottom_area_dp",
                        "portrait_trackpad_step_dp",
                        "landscape_trackpad_step_dp",
                    ),
                ),
            ),
        ),
        Step(
            targetVersion = 2,
            rules = listOf(
                // v1.2.x fork: boolean preview_cursor_enabled -> trackpad_drag_mode.
                Rule.BooleanToString(
                    oldKey = "preview_cursor_enabled",
                    newKey = KeyboardSettingsStore.KEY_TRACKPAD_DRAG_MODE,
                    whenTrue = TrackpadDragMode.PREVIEW.name,
                    whenFalse = KeyboardSettings.DEFAULT_TRACKPAD_DRAG_MODE.name,
                ),
                Rule.RemoveKeys(
                    keys = setOf("preview_cursor_enabled"),
                ),
                // v1.4.x -> multi-select: single chinese_layout -> comma-separated chinese_layouts.
                Rule.MapStringValue(
                    oldKey = LEGACY_KEY_CHINESE_LAYOUT,
                    newKey = KeyboardSettingsStore.KEY_CHINESE_LAYOUTS,
                    mapping = mapOf(
                        LEGACY_VALUE_CHINESE_NONE to KeyboardSettingsStore.VALUE_CHINESE_NONE,
                        ChineseLayout.QWERTY.name to ChineseLayout.QWERTY.name,
                        ChineseLayout.T9.name to ChineseLayout.T9.name,
                    ),
                ),
                Rule.RemoveKeys(keys = setOf(LEGACY_KEY_CHINESE_LAYOUT)),
            ),
        ),
    )

    private val migrationLock = Any()

    /** Opens the shared `keyboard` preferences and applies any pending schema migration. */
    fun open(context: Context): SharedPreferences =
        StoragePaths.keyboardPreferences(context).also(::migrateIfNeeded)

    /** Applies any pending [STEPS] atomically in a single [SharedPreferences.Editor] commit. */
    fun migrateIfNeeded(
        prefs: SharedPreferences,
        steps: List<Step> = STEPS,
        targetVersion: Int = CURRENT_SCHEMA_VERSION,
    ) {
        if (readSchemaVersion(prefs) >= targetVersion) return
        synchronized(migrationLock) {
            val storedVersion = readSchemaVersion(prefs)
            if (storedVersion >= targetVersion) return

            val state = HashMap<String, Any?>(prefs.all)
            val result = applySteps(
                state = state,
                fromVersion = storedVersion,
                targetVersion = targetVersion,
                steps = steps,
            )
            prefs.edit().apply {
                for (key in result.removedKeys) {
                    remove(key)
                }
                for ((key, value) in result.updatedValues) {
                    putAny(key, value)
                }
                putInt(KEY_SCHEMA_VERSION, result.newVersion)
            }.apply()
        }
    }

    internal data class MigrationResult(
        val newVersion: Int,
        val updatedValues: Map<String, Any>,
        val removedKeys: Set<String>,
    )

    /**
     * Pure-JVM migration executor operating on a mutable preference snapshot.
     * Mutates [state] in place so later steps observe earlier steps' outputs,
     * and returns only the net key changes to flush in a single transaction.
     */
    internal fun applySteps(
        state: MutableMap<String, Any?>,
        fromVersion: Int = (state[KEY_SCHEMA_VERSION] as? Int) ?: 0,
        targetVersion: Int = CURRENT_SCHEMA_VERSION,
        steps: List<Step> = STEPS,
    ): MigrationResult {
        if (fromVersion >= targetVersion) {
            return MigrationResult(
                newVersion = fromVersion,
                updatedValues = emptyMap(),
                removedKeys = emptySet(),
            )
        }
        val updated = LinkedHashMap<String, Any>()
        val removed = LinkedHashSet<String>()

        fun setValue(key: String, value: Any) {
            state[key] = value
            updated[key] = value
            removed.remove(key)
        }

        fun removeKey(key: String) {
            if (state.containsKey(key)) {
                state.remove(key)
                updated.remove(key)
                removed.add(key)
            }
        }

        for (step in steps) {
            if (step.targetVersion <= fromVersion || step.targetVersion > targetVersion) continue
            for (rule in step.rules) {
                when (rule) {
                    is Rule.ValueAlias -> {
                        val raw = (state[rule.key] as? String)?.trim() ?: continue
                        val mapped = rule.aliases[raw] ?: continue
                        if (state[rule.key] != mapped) {
                            setValue(rule.key, mapped)
                        }
                    }
                    is Rule.BooleanToString -> {
                        if (!state.containsKey(rule.newKey) && state.containsKey(rule.oldKey)) {
                            val flag = state[rule.oldKey] as? Boolean
                            if (flag != null) {
                                setValue(rule.newKey, if (flag) rule.whenTrue else rule.whenFalse)
                            }
                        }
                    }
                    is Rule.MapStringValue -> {
                        if (!state.containsKey(rule.newKey) && state.containsKey(rule.oldKey)) {
                            val raw = (state[rule.oldKey] as? String)?.trim()
                            val mapped = raw?.let(rule.mapping::get)
                            if (mapped != null) {
                                setValue(rule.newKey, mapped)
                            }
                        }
                    }
                    is Rule.RemoveKeys -> {
                        for (key in rule.keys) {
                            removeKey(key)
                        }
                    }
                }
            }
        }

        state[KEY_SCHEMA_VERSION] = targetVersion
        return MigrationResult(
            newVersion = targetVersion,
            updatedValues = updated,
            removedKeys = removed,
        )
    }

    private fun readSchemaVersion(prefs: SharedPreferences): Int =
        runCatching { prefs.getInt(KEY_SCHEMA_VERSION, 0) }.getOrDefault(0)

    private fun SharedPreferences.Editor.putAny(key: String, value: Any) {
        when (value) {
            is String -> putString(key, value)
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is Float -> putFloat(key, value)
            is Long -> putLong(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }
}
