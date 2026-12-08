package com.copydeep.deepkey.ime

import android.content.Context
import com.copydeep.deepkey.keyboard.InputMode

/**
 * Persists the selected English/Chinese mode in the shared `"keyboard"`
 * SharedPreferences file alongside [KeyboardSettingsStore].
 */
class InputModeStore(context: Context) {

    private val preferences = StoragePaths.keyboardPreferences(context)

    fun load(): InputMode {
        val stored = preferences.getString(KEY_INPUT_MODE, InputMode.ENGLISH.name)
        return InputMode.entries.firstOrNull { it.name == stored } ?: InputMode.ENGLISH
    }

    fun save(mode: InputMode) {
        preferences.edit().putString(KEY_INPUT_MODE, mode.name).apply()
    }

    private companion object {
        const val KEY_INPUT_MODE = "input_mode"
    }
}
