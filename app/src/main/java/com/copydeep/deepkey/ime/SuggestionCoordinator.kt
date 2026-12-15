package com.copydeep.deepkey.ime

import android.text.InputType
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
    /** Candidates for the pinyin before an in-pinyin caret, or null for live ones. */
    private val chineseCaretPreviewProvider: () -> List<String>? = { null },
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

        // During press-and-hold delete repeat, freeze candidate predictions,
        // QuickType, and AutoCaps across both Chinese and English until release
        // (iOS 18 two-update contract), avoiding per-tick IPCs and stale taps.
        if (view.isDeleteRepeating) {
            val composingState = if (chinese && info != null) session?.chineseComposing else null
            val composing = composingState != null
            val wasComposing = view.isChineseInputState()
            view.setChineseComposing(composing)
            updateReturnKey(info, view)
            if (chinese) {
                view.setT9PinyinOptions(
                    options = composingState?.pinyinOptions.orEmpty(),
                    selectedIndex = composingState?.selectedPinyinIndex ?: -1,
                )
                if (wasComposing && !composing) {
                    // Composing buffer just emptied mid-repeat: clear stale
                    // composing candidates without fetching idle predictions yet.
                    view.setChinesePredictions(emptyList())
                }
            }
            return
        }

        // Fetch text-before-cursor at most once per refresh and share it
        // between AutoCaps and English QuickType (halving per-keystroke IPCs).
        val englishEligible = !chinese && info != null &&
            SuggestionEligibility.showsSuggestions(info.inputType)
        val autoCapsEligible = !chinese && info != null && AutoCaps.isEligible(info.inputType)
        val needAutoCapsContext = refreshAutoCaps && autoCapsEligible &&
            (info!!.inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) == 0
        val needEnglishContext = englishEligible && session?.hasEnglishPredictor == true
        val sharedBefore: CharSequence? = if (needAutoCapsContext || needEnglishContext) {
            val chars = when {
                needAutoCapsContext && needEnglishContext ->
                    maxOf(inputTuning.beforeContextChars, inputTuning.autoCapsContextChars)
                needEnglishContext -> inputTuning.beforeContextChars
                else -> inputTuning.autoCapsContextChars
            }
            connectionProvider()?.getTextBeforeCursor(chars, 0)
        } else {
            null
        }

        if (refreshAutoCaps) {
            when {
                chinese || !autoCapsEligible -> view.setAutoCaps(false)
                !needAutoCapsContext -> view.setAutoCaps(true)
                sharedBefore != null -> view.setAutoCaps(AutoCaps.shouldCapitalize(info!!.inputType, sharedBefore))
            }
        }

        val composing = chinese && info != null && session?.chineseComposing != null
        // Set Chinese composing before the Return label so 确认 overrides the
        // field's action label across all planes while composing.
        view.setChineseComposing(composing)
        updateReturnKey(info, view)
        if (info == null) {
            if (chinese) {
                view.setT9PinyinOptions(emptyList(), -1)
                view.setChineseCandidates(emptyList())
            } else {
                view.setSuggestions(emptyList())
            }
            return
        }

        if (chinese) {
            val eligible = SuggestionEligibility.allowsChinese(info.inputType, info.imeOptions)
            view.setSuggestionBarVisible(eligible)
            if (!eligible) {
                view.setT9PinyinOptions(emptyList(), -1)
                view.setChineseCandidates(emptyList())
                return
            }
            val composingState = session?.chineseComposing
            view.setT9PinyinOptions(
                options = composingState?.pinyinOptions.orEmpty(),
                selectedIndex = composingState?.selectedPinyinIndex ?: -1,
            )
            // A caret parked inside the pinyin swaps the list for the
            // candidates of the spelling before it.
            val composingCandidates =
                chineseCaretPreviewProvider() ?: composingState?.candidates
            if (composingCandidates != null) {
                view.setChineseCandidates(composingCandidates)
            } else if (view.showsChinesePredictions()) {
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
                // Keep the strip blank on planes where idle predictions are hidden.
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

    /**
     * Swaps the Chinese candidate list only, for the caret moves the spacebar
     * trackpad makes while [refresh] defers candidate updates.
     */
    fun showChineseCandidates() {
        val view = viewProvider() ?: return
        if (view.isEmojiPageActive || view.isClipboardPageActive) return
        if (!inputModeProvider().isChinese) return
        val info = editorInfoProvider() ?: return
        if (!SuggestionEligibility.allowsChinese(info.inputType, info.imeOptions)) return
        val composingState = sessionProvider()?.chineseComposing
        val candidates = chineseCaretPreviewProvider() ?: composingState?.candidates ?: return
        view.setChineseCandidates(candidates)
    }
    private fun updateReturnKey(info: EditorInfo?, view: KeyboardView) {
        val chinese = inputModeProvider().isChinese
        val state = ReturnKey.resolve(info, chinese = chinese)
        view.setReturnKey(state.label, state.active)
    }

    private fun isSuggestionBarEligible(info: EditorInfo): Boolean =
        if (inputModeProvider().isChinese) {
            SuggestionEligibility.allowsChinese(info.inputType, info.imeOptions)
        } else {
            SuggestionEligibility.showsSuggestions(info.inputType)
        }
}
