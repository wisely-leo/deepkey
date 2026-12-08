package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.ime.prediction.Capitalization
import com.copydeep.deepkey.ime.prediction.SuggestionEligibility
import com.copydeep.deepkey.keyboard.InputMode
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.tuning.InputTuning

/**
 * Keeps the keyboard's QuickType/Chinese candidate bar, Return key and
 * auto-capitalization in sync with the editor. The service forwards lifecycle
 * and input events; this coordinator owns the field/suggestion rules.
 */
class SuggestionCoordinator(
    private val viewProvider: () -> KeyboardView?,
    private val sessionProvider: () -> InputSession?,
    private val editorInfoProvider: () -> EditorInfo?,
    private val inputModeProvider: () -> InputMode,
    private val connectionProvider: () -> InputConnection?,
    private val inputTuning: InputTuning = InputTuning(),
) {

    fun onEditorInfoChanged(info: EditorInfo) {
        sessionProvider()?.updateLearningPolicy(info)
        val view = viewProvider() ?: return
        view.setSuggestionBarVisible(isSuggestionBarEligible(info))
    }

    fun refresh(newInput: Boolean = false, refreshAutoCaps: Boolean = true) {
        val view = viewProvider() ?: return
        // A full-page picker (emoji or clipboard) owns the whole keyboard;
        // update the strip/Return key again when the page closes.
        if (view.isEmojiPageActive || view.isClipboardPageActive) return
        val info = editorInfoProvider()
        val session = sessionProvider()
        val chinese = inputModeProvider() == InputMode.CHINESE_PINYIN

        // Fetch text-before-cursor at most once per refresh and share it
        // between AutoCaps and English QuickType (halving per-keystroke IPCs).
        val englishEligible = !chinese && info != null &&
            SuggestionEligibility.isEligible(info.inputType)
        val needAutoCaps = refreshAutoCaps && !chinese && info != null
        val needEnglishContext = englishEligible && session != null
        val sharedBefore: CharSequence? = if (needAutoCaps || needEnglishContext) {
            val chars = when {
                needAutoCaps && needEnglishContext ->
                    maxOf(inputTuning.beforeContextChars, inputTuning.autoCapsContextChars)
                needEnglishContext -> inputTuning.beforeContextChars
                else -> inputTuning.autoCapsContextChars
            }
            connectionProvider()?.getTextBeforeCursor(chars, 0)
        } else {
            null
        }

        if (refreshAutoCaps) {
            if (chinese) {
                view.setAutoCaps(false)
            } else if (info != null && sharedBefore != null) {
                view.setAutoCaps(AutoCaps.shouldCapitalize(info.inputType, sharedBefore))
            }
        }

        val composing = chinese && info != null && session?.chineseComposing != null
        // The view owns the letters-page-only input state; set it before the
        // Return label so 确认 can override the field's action label.
        view.setChineseComposing(composing)
        updateReturnKey(info, view)
        if (info == null) {
            if (chinese) {
                view.setChineseCandidates(emptyList())
            } else {
                view.setSuggestions(emptyList())
            }
            return
        }

        if (chinese) {
            val eligible = SuggestionEligibility.allowsChinese(info.inputType)
            view.setSuggestionBarVisible(eligible)
            // Keep the strip visible so the keyboard height stays stable; it
            // is empty until the pinyin engine has candidates.
            view.setChineseCandidates(
                if (eligible) {
                    session?.chineseComposing?.candidates.orEmpty()
                } else {
                    emptyList()
                },
            )
            return
        }

        view.setSuggestionBarVisible(englishEligible)
        if (!englishEligible || session == null) {
            view.setSuggestions(emptyList())
            return
        }
        val capitalization = when (view.shiftState) {
            ShiftState.CAPS -> Capitalization.CAPS
            ShiftState.SHIFT -> Capitalization.SHIFT
            ShiftState.OFF -> Capitalization.OFF
        }
        if (newInput) {
            session.startInput(info, sharedBefore, null, capitalization)
        } else {
            session.updateContext(sharedBefore, null, capitalization)
        }
        view.setSuggestions(session.suggestions.map { it.label })
    }

    private fun updateReturnKey(info: EditorInfo?, view: KeyboardView) {
        val chinese = inputModeProvider() == InputMode.CHINESE_PINYIN
        val state = ReturnKey.resolve(info, chinese = chinese)
        view.setReturnKey(state.label, state.active, state.action)
    }

    private fun isSuggestionBarEligible(info: EditorInfo): Boolean =
        if (inputModeProvider() == InputMode.CHINESE_PINYIN) {
            SuggestionEligibility.allowsChinese(info.inputType)
        } else {
            SuggestionEligibility.isEligible(info.inputType)
        }
}
