package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.ime.prediction.Capitalization
import com.copydeep.deepkey.ime.prediction.ChinesePredictor
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.tuning.InputTuning

/**
 * Keeps the keyboard's QuickType/Chinese candidate bar, Return key and
 * auto-capitalization in sync with the editor. The service forwards lifecycle
 * and input events; this coordinator owns the field/suggestion rules.
 */
class SuggestionCoordinator private constructor(
    private val targetProvider: () -> Target?,
    private val sessionProvider: () -> InputSession?,
    private val editorContextProvider: () -> EditorContext?,
    private val capabilitiesProvider: () -> KeyboardCapabilities,
    private val connectionProvider: () -> InputConnection?,
    private val inputTuning: InputTuning,
    private val chinesePredictorProvider: () -> ChinesePredictor?,
    private val onComposingStateSynced: (ComposingState?) -> Unit,
    /** Candidates for the pinyin before an in-pinyin caret, or null for live ones. */
    private val chineseCaretPreviewProvider: () -> List<String>?,
    @Suppress("UNUSED_PARAMETER") marker: Unit,
) {

    internal interface Target {
        val isFullPageActive: Boolean
        val isTrackpadActive: Boolean
        val isDeleteRepeating: Boolean
        val shiftState: ShiftState
        fun isChineseInputState(): Boolean
        fun showsChinesePredictions(): Boolean
        fun setSuggestionBarVisible(visible: Boolean)
        fun setAutoCaps(on: Boolean)
        fun setChineseComposing(active: Boolean)
        fun setReturnKey(label: String, active: Boolean)
        fun setChineseCandidates(list: List<String>)
        fun setChinesePredictions(list: List<String>)
        fun setSuggestions(list: List<String>)
    }

    private class KeyboardViewTarget(val view: KeyboardView) : Target {
        override val isFullPageActive: Boolean get() = view.isFullPageActive
        override val isTrackpadActive: Boolean get() = view.isTrackpadActive
        override val isDeleteRepeating: Boolean get() = view.isDeleteRepeating
        override val shiftState: ShiftState get() = view.shiftState
        override fun isChineseInputState(): Boolean = view.isChineseInputState()
        override fun showsChinesePredictions(): Boolean = view.showsChinesePredictions()
        override fun setSuggestionBarVisible(visible: Boolean) = view.setSuggestionBarVisible(visible)
        override fun setAutoCaps(on: Boolean) = view.setAutoCaps(on)
        override fun setChineseComposing(active: Boolean) = view.setChineseComposing(active)
        override fun setReturnKey(label: String, active: Boolean) = view.setReturnKey(label, active)
        override fun setChineseCandidates(list: List<String>) = view.setChineseCandidates(list)
        override fun setChinesePredictions(list: List<String>) = view.setChinesePredictions(list)
        override fun setSuggestions(list: List<String>) = view.setSuggestions(list)
    }

    private class CachedViewTargetProvider(
        private val viewProvider: () -> KeyboardView?,
    ) : () -> Target? {
        private var cached: KeyboardViewTarget? = null

        override fun invoke(): Target? {
            val view = viewProvider() ?: run {
                cached = null
                return null
            }
            val existing = cached
            if (existing != null && existing.view === view) return existing
            return KeyboardViewTarget(view).also { cached = it }
        }
    }

    constructor(
        viewProvider: () -> KeyboardView?,
        sessionProvider: () -> InputSession?,
        editorContextProvider: () -> EditorContext?,
        capabilitiesProvider: () -> KeyboardCapabilities,
        connectionProvider: () -> InputConnection?,
        inputTuning: InputTuning = InputTuning(),
        chinesePredictorProvider: () -> ChinesePredictor? = { null },
        onComposingStateSynced: (ComposingState?) -> Unit = {},
        chineseCaretPreviewProvider: () -> List<String>? = { null },
    ) : this(
        targetProvider = CachedViewTargetProvider(viewProvider),
        sessionProvider = sessionProvider,
        editorContextProvider = editorContextProvider,
        capabilitiesProvider = capabilitiesProvider,
        connectionProvider = connectionProvider,
        inputTuning = inputTuning,
        chinesePredictorProvider = chinesePredictorProvider,
        onComposingStateSynced = onComposingStateSynced,
        chineseCaretPreviewProvider = chineseCaretPreviewProvider,
        marker = Unit,
    )

    internal companion object {
        fun forTarget(
            targetProvider: () -> Target?,
            sessionProvider: () -> InputSession?,
            editorContextProvider: () -> EditorContext?,
            capabilitiesProvider: () -> KeyboardCapabilities,
            connectionProvider: () -> InputConnection?,
            inputTuning: InputTuning = InputTuning(),
            chinesePredictorProvider: () -> ChinesePredictor? = { null },
            onComposingStateSynced: (ComposingState?) -> Unit = {},
            chineseCaretPreviewProvider: () -> List<String>? = { null },
        ): SuggestionCoordinator = SuggestionCoordinator(
            targetProvider = targetProvider,
            sessionProvider = sessionProvider,
            editorContextProvider = editorContextProvider,
            capabilitiesProvider = capabilitiesProvider,
            connectionProvider = connectionProvider,
            inputTuning = inputTuning,
            chinesePredictorProvider = chinesePredictorProvider,
            onComposingStateSynced = onComposingStateSynced,
            chineseCaretPreviewProvider = chineseCaretPreviewProvider,
            marker = Unit,
        )
    }

    fun onEditorContextChanged(context: EditorContext) {
        sessionProvider()?.updateEditorPolicy(context.profile)
        val view = targetProvider() ?: return
        view.setSuggestionBarVisible(isSuggestionBarEligible(context.profile))
    }

    fun onEditorInfoChanged(info: EditorInfo) =
        onEditorContextChanged(EditorContext.from(info))

    fun refresh(refreshAutoCaps: Boolean = true) {
        val view = targetProvider() ?: return
        // A full-page picker (emoji or clipboard) owns the whole keyboard;
        // update the strip/Return key again when the page closes.
        if (view.isFullPageActive) return
        val editorContext = editorContextProvider()
        val info = editorContext?.info
        val profile = editorContext?.profile
        val session = sessionProvider()
        val capabilities = capabilitiesProvider()
        val chinese = capabilities.usesComposingEngine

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
                onComposingStateSynced(composingState)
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
        val englishEligible = !chinese && profile?.showsEnglishSuggestions == true
        val autoCapsEligible = capabilities.supportsAutoCaps && profile?.allowsAutoCaps == true
        val needAutoCapsContext = refreshAutoCaps && autoCapsEligible && profile?.isAllCaps == false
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
        if (profile == null) {
            if (chinese) {
                onComposingStateSynced(null)
                view.setChineseCandidates(emptyList())
            } else {
                view.setSuggestions(emptyList())
            }
            return
        }

        if (chinese) {
            val eligible = profile.allowsChinese
            view.setSuggestionBarVisible(eligible)
            if (!eligible) {
                onComposingStateSynced(null)
                view.setChineseCandidates(emptyList())
                return
            }
            val composingState = session?.chineseComposing
            onComposingStateSynced(composingState)
            // A caret parked inside the pinyin swaps the list for the
            // candidates of the spelling before it.
            val composingCandidates = chineseCaretPreviewProvider() ?: composingState?.candidates
            if (composingCandidates != null) {
                view.setChineseCandidates(composingCandidates)
            } else if (profile.showsChinesePredictions && view.showsChinesePredictions()) {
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
                // Keep the strip blank on planes or sensitive fields where idle predictions are hidden.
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
        val view = targetProvider() ?: return
        if (view.isFullPageActive) return
        if (!capabilitiesProvider().usesComposingEngine) return
        val profile = editorContextProvider()?.profile ?: return
        if (!profile.allowsChinese) return
        val composingState = sessionProvider()?.chineseComposing
        val candidates = chineseCaretPreviewProvider() ?: composingState?.candidates ?: return
        view.setChineseCandidates(candidates)
    }

    private fun updateReturnKey(info: EditorInfo?, view: Target) {
        val state = ReturnKey.resolve(info, languageTag = capabilitiesProvider().preferredLanguageTag)
        view.setReturnKey(state.label, state.active)
    }

    private fun isSuggestionBarEligible(profile: EditorFieldProfile): Boolean =
        if (capabilitiesProvider().usesComposingEngine) {
            profile.allowsChinese
        } else {
            profile.showsEnglishSuggestions
        }
}
