package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.ime.prediction.Capitalization
import com.copydeep.deepkey.ime.prediction.ChinesePredictor
import com.copydeep.deepkey.ime.prediction.SuggestionEligibility
import com.copydeep.deepkey.keyboard.InputMode
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.Plane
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
    private val chinesePredictorProvider: () -> ChinesePredictor? = { null },
    /** True while the punctuation picker owns the candidate strip. */
    private val punctPickerActive: () -> Boolean = { false },
) {

    fun onEditorInfoChanged(info: EditorInfo) {
        sessionProvider()?.updateEditorPolicy(info)
        val view = viewProvider() ?: return
        view.setSuggestionBarVisible(isSuggestionBarEligible(info))
    }

    fun refresh(refreshAutoCaps: Boolean = true) {
        val view = viewProvider() ?: return
        // A full-page picker (emoji or clipboard) owns the whole keyboard;
        // update the strip/Return key again when the page closes.
        if (view.isEmojiPageActive || view.isClipboardPageActive) return
        val info = editorInfoProvider()
        val session = sessionProvider()
        val chinese = inputModeProvider().isChinese

        // While the spacebar trackpad is active, freeze AutoCaps and defer all
        // candidate prediction until release (onTrackpadEnded) so the strip
        // fades quietly and avoids per-step IPCs. Still sync composing/Return
        // state in case cursor movement just committed pending pinyin.
        if (view.isTrackpadActive) {
            val composing = chinese && info != null && session?.chineseComposing != null
            view.setChineseComposing(composing)
            updateReturnKey(info, view)
            return
        }

        // Fetch text-before-cursor at most once per refresh and share it
        // between AutoCaps and English QuickType (halving per-keystroke IPCs).
        val englishEligible = !chinese && info != null &&
            SuggestionEligibility.showsSuggestions(info.inputType)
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
            // The punctuation picker borrowed the strip: keep its four marks
            // instead of replacing them with candidates or predictions.
            if (punctPickerActive()) return
            if (!eligible) {
                view.setChineseCandidates(emptyList())
                return
            }
            val composingCandidates = session?.chineseComposing?.candidates
            if (composingCandidates != null) {
                // Only candidates that match the selected reading; the readings
                // themselves live on their own row above the strip.
                view.setChineseCandidates(composingCandidates)
            } else if (view.plane == Plane.LETTERS) {
                val predictor = chinesePredictorProvider()
                val predictions = if (predictor != null && predictor.isReady) {
                    val before = connectionProvider()?.getTextBeforeCursor(
                        ChinesePredictor.CONTEXT_CHARS,
                        0,
                    )
                    predictor.suggest(before)
                } else {
                    emptyList()
                }
                view.setChinesePredictions(predictions)
            } else {
                // Keep the strip blank on numbers/symbols planes while not composing.
                view.setChinesePredictions(emptyList())
            }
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
        session.updateContext(sharedBefore, capitalization)
        view.setSuggestions(session.suggestions.map { it.label })
    }

    private fun updateReturnKey(info: EditorInfo?, view: KeyboardView) {
        val chinese = inputModeProvider().isChinese
        val state = ReturnKey.resolve(info, chinese = chinese)
        view.setReturnKey(state.label, state.active, state.action)
    }

    private fun isSuggestionBarEligible(info: EditorInfo): Boolean =
        if (inputModeProvider().isChinese) {
            SuggestionEligibility.allowsChinese(info.inputType)
        } else {
            SuggestionEligibility.showsSuggestions(info.inputType)
        }
}
