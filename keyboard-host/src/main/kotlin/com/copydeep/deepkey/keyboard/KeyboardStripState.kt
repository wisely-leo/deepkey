package com.copydeep.deepkey.keyboard
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.core.spi.PackSurfaceState
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.candidate.StripMode
import com.copydeep.deepkey.keyboard.core.ClipboardPeek
import com.copydeep.deepkey.keyboard.core.FeedbackEvent

/**
 * Owns candidate strip mode/ownership state, Return key label/action override
 * state, composing flag, and strip-item dispatch for [KeyboardView].
 */
internal class KeyboardStripState(
    private val view: KeyboardView,
) {
    private enum class StripOwner { NONE, KAOMOJI, PACK_PUNCTUATION }

    var returnLabel: String? = null
        private set
    var returnActive: Boolean = false
        private set

    /** Field-level Return state before the composing 确认 override. */
    private var baseReturnLabel: String? = null
    private var baseReturnActive: Boolean = false

    var suggestionBarVisible: Boolean = false
        private set
    var suggestions: List<String> = emptyList()
        private set
    var stripMode: StripMode = StripMode.QUICKTYPE
        private set

    private var stripOwner: StripOwner = StripOwner.NONE
    /** Real strip items; the clipboard chip temporarily replaces them. */
    private var baseItems: List<String> = emptyList()
    /** Short one-line label of the newest copy, or null while nothing is parked. */
    private var clipboardPeekText: String? = null
    /** True while [clipboardPeekText] owns the strip instead of [baseItems]. */
    var clipboardPeekVisible: Boolean = false
        private set
    val kaomojiActive: Boolean get() = stripOwner == StripOwner.KAOMOJI
    val packPunctuationStripActive: Boolean get() = stripOwner == StripOwner.PACK_PUNCTUATION

    /** True while the active composing pack has an active composition. */
    var chineseComposingActive: Boolean = false
        private set

    var preserveExpandedPanelOnNextUpdate: Boolean = false
    private var expectingCandidateExtension: Boolean = false

    fun resetForEditor() {
        chineseComposingActive = false
        stripOwner = StripOwner.NONE
        preserveExpandedPanelOnNextUpdate = false
        expectingCandidateExtension = false
        view.activePackExtension?.onEditorReset()
        baseItems = emptyList()
        suggestions = emptyList()
        stripMode = defaultStripMode()
        view.candidateLayouts.invalidate()
        view.candidates.onItemsChanged(selectFirst = false, changed = true)
    }

    fun resetForInputMode() {
        chineseComposingActive = false
        stripOwner = StripOwner.NONE
        preserveExpandedPanelOnNextUpdate = false
        expectingCandidateExtension = false
        view.activePackExtension?.onEditorReset()
        resetReturnKey()
        baseItems = emptyList()
        suggestions = emptyList()
        stripMode = defaultStripMode()
        view.candidateLayouts.invalidate()
        view.candidates.onItemsChanged(selectFirst = false, changed = true)
    }

    private fun defaultStripMode(): StripMode =
        if (view.activePack.capabilities.usesComposingEngine) {
            StripMode.CHINESE
        } else {
            StripMode.QUICKTYPE
        }

    fun setReturnKey(label: String, active: Boolean) {
        if (baseReturnLabel == label && baseReturnActive == active) return
        baseReturnLabel = label
        baseReturnActive = active
        applyReturnState()
    }

    fun resetReturnKey() {
        baseReturnLabel = KeyboardStrings.locale(view.chromeLanguageTag).returnDefault
        baseReturnActive = false
        applyReturnState()
    }

    /**
     * Composing input state replaces the field's Return label with the active
     * chrome locale's composing confirm label in the normal, non-highlighted
     * colour. The field's action label and colour come back once composing ends.
     */
    fun applyReturnState() {
        val inputState = isChineseInputState()
        val label = if (inputState) {
            KeyboardStrings.locale(view.chromeLanguageTag).composingConfirm
        } else {
            baseReturnLabel
        }
        val active = !inputState && baseReturnActive
        if (returnLabel == label && returnActive == active) return
        returnLabel = label
        returnActive = active
        view.invalidate()
    }

    /** True while the active pack uses a composing engine and has an active composition. */
    fun isChineseInputState(): Boolean =
        view.activePack.capabilities.usesComposingEngine && chineseComposingActive

    /** True when idle next-word predictions may populate the candidate strip on the current page. */
    fun showsChinesePredictions(): Boolean =
        stripOwner == StripOwner.NONE && view.activePack.showsIdlePredictions(view.pageId)

    /** Notifies the host listener that the user expanded or scrolled near the end of Chinese candidates. */
    fun requestCandidateExpansion() {
        if (stripMode != StripMode.CHINESE || suggestions.isEmpty()) return
        val callback = view.onExpandCandidatesRequested ?: return
        expectingCandidateExtension = true
        callback.invoke()
    }

    fun setPackPunctuationStrip(candidates: List<String>?, statePayload: PackSurfaceState? = null) {
        if (statePayload != null) {
            view.activePackExtension?.onStateUpdate(statePayload)
        }
        if (candidates != null && !view.isFullPageActive) {
            stripOwner = StripOwner.PACK_PUNCTUATION
            setStripItems(StripMode.PACK_AUXILIARY, candidates)
        } else {
            val wasActive = stripOwner == StripOwner.PACK_PUNCTUATION
            if (wasActive) stripOwner = StripOwner.NONE
            @Suppress("DEPRECATION")
            if (wasActive && (stripMode == StripMode.PACK_AUXILIARY || stripMode == StripMode.T9_PUNCTUATION)) {
                val fallbackMode = if (view.activePack.capabilities.usesComposingEngine) {
                    StripMode.CHINESE_PREDICTION
                } else {
                    StripMode.QUICKTYPE
                }
                clearStripItemsOnOwnerRelease(fallbackMode)
            }
        }
        view.invalidate()
    }

    fun onCandidatePanelExpandedChanged(expanded: Boolean) {
        if (!expanded) {
            preserveExpandedPanelOnNextUpdate = false
        }
        if (packPunctuationStripActive) {
            view.activePackExtension?.onCandidatePanelExpandedChanged(expanded)
        }
    }

    fun setSuggestionBarVisible(visible: Boolean) {
        if (suggestionBarVisible == visible) return
        if (view.isFullPageActive) {
            suggestionBarVisible = visible
            return
        }
        view.candidates.stopScrollAnimations()
        if (!visible) {
            view.candidates.cancelTouch()
            view.quickTypeFade.reset()
            view.candidates.collapsePanel(syncStripScroll = false)
            // The chip is only meaningful while the strip is on screen.
            clipboardPeekVisible = false
        }
        suggestionBarVisible = visible
        // Re-applying on show restores the chip if it is still pending; the
        // service clears the text as soon as the user types, so a dismissed
        // chip never comes back.
        if (visible) applyStripItems(stripMode)
        view.activePackExtension?.onSuggestionBarVisibilityChanged(visible)
        if (!view.geometry.usesTopSuggestionBar) {
            // Packs without a top suggestion strip (e.g. landscape T9) toggle
            // embedded panel content without resizing the keyboard frame.
            view.invalidate()
            return
        }
        view.geometry.recomputeMetrics(rebuildKeys = true)
        view.requestLayout()
        view.invalidate()
    }

    fun setKaomojiCandidates(list: List<String>) {
        if (view.isFullPageActive) return
        if (!suggestionBarVisible) setSuggestionBarVisible(true)
        stripOwner = StripOwner.KAOMOJI
        setStripItems(StripMode.KAOMOJI, list)
    }

    fun exitKaomoji(notify: Boolean = true) {
        if (stripOwner != StripOwner.KAOMOJI) return
        stripOwner = StripOwner.NONE
        clearStripItemsOnOwnerRelease(defaultStripMode())
        if (notify) view.listener?.onPackEvent(PackKeyEvent.KaomojiClosed)
    }

    private fun clearStripItemsOnOwnerRelease(fallbackMode: StripMode) {
        if (!view.isFullPageActive) {
            setStripItems(fallbackMode, emptyList())
            return
        }
        preserveExpandedPanelOnNextUpdate = false
        view.candidates.collapsePanel(syncStripScroll = false)
        stripMode = fallbackMode
        suggestions = emptyList()
        view.candidateLayouts.invalidate()
        view.quickTypeFade.reset()
        view.activePackExtension?.onStripItemsChanged()
        view.candidates.onItemsChanged(
            selectFirst = false,
            changed = true,
            keepPanelExpanded = false,
        )
    }

    fun setChineseComposing(active: Boolean) {
        val next = active && view.activePack.capabilities.usesComposingEngine
        if (chineseComposingActive == next) return
        chineseComposingActive = next
        if (!next) expectingCandidateExtension = false
        view.geometry.rebuildKeys()
        applyReturnState()
        view.invalidate()
    }

    @Suppress("DEPRECATION")
    fun setStripItems(mode: StripMode, list: List<String>) {
        baseItems = list
        applyStripItems(mode)
    }
    /**
     * Parks the most recently copied text at the head of the candidate strip.
     * It stays there until the service clears it, a newer copy replaces it, or
     * the strip is unavailable (non-letter plane, password field, full-page
     * picker). The full text is owned by the service; only a short one-line
     * label is drawn here.
     */
    fun setClipboardPeek(text: String?) {
        val label = ClipboardPeek.label(text)
        if (label == clipboardPeekText) return
        clipboardPeekText = label
        applyStripItems(stripMode)
    }
    /** True while the clipboard chip owns the strip instead of the candidates. */
    val hasClipboardPeek: Boolean get() = clipboardPeekVisible
    /** Hit-test for the lone clipboard chip, ignoring the per-cell layout. */
    internal fun clipboardChipIndexAt(x: Float, scrollPx: Float): Int =
        view.candidateLayouts.clipboardChipIndexAt(
            x = x,
            metrics = view.metrics,
            stripMode = stripMode,
            suggestions = suggestions,
            scrollPx = scrollPx,
        )
    private fun canShowClipboardPeek(mode: StripMode): Boolean =
        clipboardPeekText != null &&
            suggestionBarVisible &&
            !view.isFullPageActive &&
            view.plane == Plane.LETTERS &&
            !packPunctuationStripActive &&
            mode != StripMode.KAOMOJI
    /**
     * Rebuilds [suggestions] from [baseItems] plus the optional clipboard chip.
     * The chip takes the whole strip: the base candidates are kept aside and
     * only come back once the chip is dismissed, so the snippet is never mixed
     * with (or scrolled past) normal candidates.
     */
    private fun applyStripItems(mode: StripMode) {
        if (view.isFullPageActive) return
        if (stripOwner == StripOwner.KAOMOJI && mode != StripMode.KAOMOJI) return
        if (stripOwner == StripOwner.PACK_PUNCTUATION &&
            mode != StripMode.PACK_AUXILIARY &&
            mode != StripMode.T9_PUNCTUATION
        ) {
            return
        }
        if (mode == StripMode.KAOMOJI) stripOwner = StripOwner.KAOMOJI
        val peek = clipboardPeekText.takeIf { canShowClipboardPeek(mode) }
        val effective = if (peek == null) baseItems else listOf(peek)
        clipboardPeekVisible = peek != null
        val changed = stripMode != mode || suggestions != effective
        val isPrefixExtension = changed &&
            expectingCandidateExtension &&
            mode == StripMode.CHINESE &&
            stripMode == StripMode.CHINESE &&
            isStrictPrefix(suggestions, effective)
        if (changed || mode != StripMode.CHINESE) {
            expectingCandidateExtension = false
        }
        val keepPanel = (preserveExpandedPanelOnNextUpdate || isPrefixExtension) && mode == StripMode.CHINESE
        if (changed || mode != StripMode.CHINESE) {
            preserveExpandedPanelOnNextUpdate = false
        }
        if (changed) {
            val previousMode = stripMode
            val previousList = suggestions
            if (!keepPanel) view.candidates.collapsePanel(syncStripScroll = false)
            stripMode = mode
            suggestions = effective
            view.candidateLayouts.invalidate()
            view.activePackExtension?.onStripItemsChanged(preserveScroll = isPrefixExtension)
            if (mode == StripMode.QUICKTYPE &&
                previousMode == StripMode.QUICKTYPE &&
                suggestionBarVisible
            ) {
                view.quickTypeFade.onSuggestionsChanged(previousList, effective)
            } else {
                view.quickTypeFade.reset()
            }
            if (mode == StripMode.QUICKTYPE) {
                view.candidateLayouts.prepareQuickType(
                    metrics = view.metrics,
                    suggestions = effective,
                    previousSuggestions = view.quickTypeFade.previousSuggestions,
                )
            }
        } else {
            view.quickTypeFade.clearArm()
            if (mode == StripMode.QUICKTYPE && suggestionBarVisible) {
                view.quickTypeFade.consumeSuppression()
            }
            if (mode == StripMode.QUICKTYPE) {
                view.candidateLayouts.prepareQuickType(
                    metrics = view.metrics,
                    suggestions = effective,
                    previousSuggestions = view.quickTypeFade.previousSuggestions,
                )
            }
            view.activePackExtension?.syncAuxiliaryLayouts()
        }
        view.candidates.onItemsChanged(
            // The chip is not a Chinese candidate: never let it become the
            // highlighted (space-committed) first item.
            selectFirst = mode == StripMode.CHINESE && peek == null,
            changed = changed,
            keepPanelExpanded = keepPanel,
            preserveScroll = isPrefixExtension,
        )
        if (peek != null) {
            // Nothing in the strip is committable while the chip owns it.
            view.candidates.clearSelectedChineseCandidate()
        }
    }

    private fun isStrictPrefix(prefix: List<String>, full: List<String>): Boolean {
        if (prefix.isEmpty() || full.size <= prefix.size) return false
        for (i in prefix.indices) {
            if (prefix[i] != full[i]) return false
        }
        return true
    }

    fun dispatchQuickTypeSuggestion(index: Int) {
        view.quickTypeFade.armSelection(index, suggestions)
        view.listener?.onPackEvent(PackKeyEvent.SuggestionSelected(index))
    }

    @Suppress("DEPRECATION")
    fun dispatchStripItemSelected(mode: StripMode, index: Int, text: String) {
        when (mode) {
            StripMode.KAOMOJI -> view.listener?.onPackEvent(PackKeyEvent.KaomojiSelected(text))
            StripMode.CHINESE_PREDICTION -> {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onPackEvent(PackKeyEvent.PredictionSelected(text))
            }
            StripMode.PACK_AUXILIARY,
            StripMode.T9_PUNCTUATION,
            -> {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.activeAuxiliaryFacet?.onPackStripCandidateSelected(text)
            }
            StripMode.QUICKTYPE -> dispatchQuickTypeSuggestion(index)
            StripMode.CHINESE -> {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onPackEvent(PackKeyEvent.CandidateSelected(index))
            }
        }
    }

    fun dispatchPackCandidate(index: Int) {
        if (index !in suggestions.indices) return
        dispatchStripItemSelected(stripMode, index, suggestions[index])
    }
}
