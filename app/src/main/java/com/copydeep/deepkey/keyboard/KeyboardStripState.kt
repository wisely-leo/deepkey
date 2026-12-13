package com.copydeep.deepkey.keyboard

import com.copydeep.deepkey.keyboard.core.ClipboardPeek
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.t9.T9Page
import com.copydeep.deepkey.keyboard.tuning.KeyboardStrings

/**
 * Owns the candidate strip mode/ownership state, Return key label/action
 * override state, Chinese composing flag, and strip-item dispatch for
 * [KeyboardView].
 */
internal class KeyboardStripState(
    private val view: KeyboardView,
) {
    private enum class StripOwner { NONE, KAOMOJI, T9_PUNCTUATION }

    var returnLabel: String? = null
        private set
    var returnActive: Boolean = false
        private set
    var returnAction: Boolean = false
        private set

    /** Field-level Return state before the letters-page input override. */
    private var baseReturnLabel: String? = null
    private var baseReturnActive: Boolean = false
    private var baseReturnAction: Boolean = false

    var suggestionBarVisible: Boolean = false
        private set
    var suggestions: List<String> = emptyList()
        private set
    var stripMode: KeyboardView.StripMode = KeyboardView.StripMode.QUICKTYPE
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
    val t9PunctuationStripActive: Boolean get() = stripOwner == StripOwner.T9_PUNCTUATION

    var t9ActivePunctKeyId: String? = null
        private set

    /** True while the Chinese engine has an active pinyin composition. */
    var chineseComposingActive: Boolean = false
        private set

    var preserveExpandedPanelOnNextUpdate: Boolean = false

    fun resetForEditor() {
        chineseComposingActive = false
        stripOwner = StripOwner.NONE
        t9ActivePunctKeyId = null
        view.t9PinyinBar.setOptions(emptyList(), -1, null)
        baseItems = emptyList()
        stripMode = if (view.inputMode.isChinese) {
            KeyboardView.StripMode.CHINESE
        } else {
            KeyboardView.StripMode.QUICKTYPE
        }
        applyStripItems(stripMode)
        view.t9LandscapePanel.onCandidatesChanged()
    }

    fun resetForInputMode() {
        chineseComposingActive = false
        stripOwner = StripOwner.NONE
        t9ActivePunctKeyId = null
        view.t9PinyinBar.setOptions(emptyList(), -1, null)
        resetReturnKey()
        baseItems = emptyList()
        applyStripItems(stripMode)
        view.t9LandscapePanel.onCandidatesChanged()
    }

    fun setReturnKey(label: String, active: Boolean, action: Boolean) {
        if (baseReturnLabel == label &&
            baseReturnActive == active &&
            baseReturnAction == action
        ) {
            return
        }
        baseReturnLabel = label
        baseReturnActive = active
        baseReturnAction = action
        applyReturnState()
    }

    fun resetReturnKey() {
        baseReturnLabel = KeyboardStrings.returnLabel(view.inputMode.isChinese)
        baseReturnActive = false
        baseReturnAction = false
        applyReturnState()
    }

    /**
     * Chinese letters-page input state replaces the field's Return label with
     * 确认 in the normal, non-highlighted colour. The field's action label
     * and colour come back once composing ends.
     */
    fun applyReturnState() {
        val inputState = isChineseInputState()
        val label = if (inputState) KeyboardStrings.CONFIRM_ZH else baseReturnLabel
        val active = !inputState && baseReturnActive
        val action = !inputState && baseReturnAction
        if (returnLabel == label && returnActive == active && returnAction == action) return
        returnLabel = label
        returnActive = active
        returnAction = action
        view.invalidate()
    }

    /** The letters-page-only input state from the iOS Chinese keyboard. */
    fun isChineseInputState(): Boolean =
        view.inputMode.isChinese &&
            (if (view.inputMode.isT9) view.t9Page == T9Page.LETTERS else view.plane == Plane.LETTERS) &&
            chineseComposingActive

    /** True when idle Chinese next-word predictions should populate the candidate strip. */
    fun showsChinesePredictions(): Boolean =
        if (view.inputMode.isT9) view.t9Page.isGridPage else view.plane == Plane.LETTERS

    fun setT9PinyinOptions(options: List<String>, selectedIndex: Int) {
        if (view.isFullPageActive) return
        val optionsChanged = view.t9PinyinBar.options != options
        view.t9PinyinBar.setOptions(options, selectedIndex, if (view.isPortraitT9) view.t9Metrics else null)
        view.t9LandscapePanel.onPinyinOptionsChanged(
            optionsChanged = optionsChanged,
            selectedIndex = selectedIndex,
            optionCount = options.size,
            panel = view.t9Metrics?.landscapePanel,
        )
    }

    fun setT9PunctuationState(activeKeyId: String?, candidates: List<String>?) {
        t9ActivePunctKeyId = activeKeyId
        if (candidates != null && !view.isFullPageActive) {
            stripOwner = StripOwner.T9_PUNCTUATION
            setStripItems(KeyboardView.StripMode.T9_PUNCTUATION, candidates)
        } else {
            val wasActive = stripOwner == StripOwner.T9_PUNCTUATION
            if (wasActive) stripOwner = StripOwner.NONE
            if (wasActive && stripMode == KeyboardView.StripMode.T9_PUNCTUATION) {
                setStripItems(
                    if (view.inputMode.isChinese) {
                        KeyboardView.StripMode.CHINESE_PREDICTION
                    } else {
                        KeyboardView.StripMode.QUICKTYPE
                    },
                    emptyList(),
                )
            }
        }
        view.invalidate()
    }

    fun onCandidatePanelExpandedChanged(expanded: Boolean) {
        if (t9PunctuationStripActive) {
            view.listener?.onT9PunctuationPanelExpandedChanged(expanded)
        }
    }

    fun setSuggestionBarVisible(visible: Boolean) {
        if (suggestionBarVisible == visible) return
        if (view.isFullPageActive) {
            // Keep the field current; closing the picker recomputes the normal
            // metrics when returning to the regular keyboard.
            suggestionBarVisible = visible
            return
        }
        view.candidates.stopScrollAnimations()
        if (!visible) {
            view.candidates.cancelTouch()
            view.t9PinyinBar.cancel()
            view.quickTypeFade.reset()
            view.candidates.collapsePanel()
            // The chip is only meaningful while the strip is on screen.
            clipboardPeekVisible = false
        }
        suggestionBarVisible = visible
        // Re-applying on show restores the chip if it is still pending; the
        // service clears the text as soon as the user types, so a dismissed
        // chip never comes back.
        if (visible) applyStripItems(stripMode)
        if (view.isLandscapeT9) {
            // Landscape T9 has no top suggestion strip; eligibility only toggles
            // left-panel content without resizing the constant 521px frame.
            view.t9LandscapePanel.onCandidatesChanged()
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
        t9ActivePunctKeyId = null
        setStripItems(KeyboardView.StripMode.KAOMOJI, list)
    }

    fun exitKaomoji(notify: Boolean = true) {
        if (stripOwner != StripOwner.KAOMOJI) return
        stripOwner = StripOwner.NONE
        setStripItems(
            if (view.inputMode.isChinese) {
                KeyboardView.StripMode.CHINESE
            } else {
                KeyboardView.StripMode.QUICKTYPE
            },
            emptyList(),
        )
        if (notify) view.listener?.onKaomojiClosed()
    }

    fun setChineseComposing(active: Boolean) {
        val next = active && view.inputMode.isChinese
        if (chineseComposingActive == next) return
        chineseComposingActive = next
        view.geometry.rebuildKeys()
        applyReturnState()
        view.invalidate()
    }

    fun setStripItems(mode: KeyboardView.StripMode, list: List<String>) {
        if (view.isFullPageActive) return
        // While the kaomoji picker or T9 punctuation cycle owns the strip,
        // normal candidate updates must not replace it.
        if (stripOwner == StripOwner.KAOMOJI && mode != KeyboardView.StripMode.KAOMOJI) return
        if (stripOwner == StripOwner.T9_PUNCTUATION && mode != KeyboardView.StripMode.T9_PUNCTUATION) return
        if (mode == KeyboardView.StripMode.KAOMOJI) stripOwner = StripOwner.KAOMOJI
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

    private fun canShowClipboardPeek(mode: KeyboardView.StripMode): Boolean =
        clipboardPeekText != null &&
            suggestionBarVisible &&
            !view.isFullPageActive &&
            view.plane == Plane.LETTERS &&
            !t9PunctuationStripActive &&
            mode != KeyboardView.StripMode.KAOMOJI

    /**
     * Rebuilds [suggestions] from [baseItems] plus the optional clipboard chip.
     * The chip takes the whole strip: the base candidates are kept aside and
     * only come back once the chip is dismissed, so the snippet is never mixed
     * with (or scrolled past) normal candidates.
     */
    private fun applyStripItems(mode: KeyboardView.StripMode) {
        val peek = clipboardPeekText.takeIf { canShowClipboardPeek(mode) }
        val effective = if (peek == null) baseItems else listOf(peek)
        val keepPanel = preserveExpandedPanelOnNextUpdate && mode == KeyboardView.StripMode.CHINESE
        preserveExpandedPanelOnNextUpdate = false
        val changed = stripMode != mode || suggestions != effective
        if (changed) {
            val previousMode = stripMode
            val previousList = suggestions
            // Collapse against the old list before replacing it (unless updating
            // candidates live from a portrait T9 pinyin-bar selection).
            if (!keepPanel) view.candidates.collapsePanel()
            stripMode = mode
            suggestions = effective
            view.candidateLayouts.invalidate()
            view.t9LandscapePanel.onCandidatesChanged()
            if (mode == KeyboardView.StripMode.QUICKTYPE &&
                previousMode == KeyboardView.StripMode.QUICKTYPE &&
                suggestionBarVisible
            ) {
                view.quickTypeFade.onSuggestionsChanged(previousList, effective)
            } else {
                view.quickTypeFade.reset()
            }
        } else if (mode == KeyboardView.StripMode.QUICKTYPE && suggestionBarVisible) {
            view.quickTypeFade.consumeSuppression()
            view.quickTypeFade.clearArm()
        }
        clipboardPeekVisible = peek != null
        view.candidates.onItemsChanged(
            // The chip is not a Chinese candidate: never let it become the
            // highlighted (space-committed) first item.
            selectFirst = mode == KeyboardView.StripMode.CHINESE && peek == null,
            changed = changed,
            keepPanelExpanded = keepPanel,
        )
        if (peek != null) {
            // Nothing in the strip is committable while the chip owns it.
            view.candidates.clearSelectedChineseCandidate()
        }
    }

    fun dispatchQuickTypeSuggestion(index: Int) {
        view.quickTypeFade.armSelection(index, suggestions)
        view.listener?.onSuggestion(index)
    }

    fun dispatchStripItemSelected(mode: KeyboardView.StripMode, index: Int, text: String) {
        when (mode) {
            KeyboardView.StripMode.KAOMOJI -> view.listener?.onKaomojiSelected(text)
            KeyboardView.StripMode.CHINESE_PREDICTION -> {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onChinesePredictionSelected(text)
            }
            KeyboardView.StripMode.T9_PUNCTUATION -> {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onT9PunctuationCandidateSelected(text)
            }
            KeyboardView.StripMode.QUICKTYPE -> dispatchQuickTypeSuggestion(index)
            KeyboardView.StripMode.CHINESE -> {
                view.feedback(FeedbackEvent.CANDIDATE_COMMIT)
                view.listener?.onCandidate(index)
            }
        }
    }

    fun dispatchT9LandscapeCandidate(index: Int) {
        if (index !in suggestions.indices) return
        dispatchStripItemSelected(stripMode, index, suggestions[index])
    }
}
