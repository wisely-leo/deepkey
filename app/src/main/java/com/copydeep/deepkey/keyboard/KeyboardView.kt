package com.copydeep.deepkey.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.RectF
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.ime.AutoCaps
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.ime.emoji.EmojiData
import com.copydeep.deepkey.ime.emoji.EmojiSection
import com.copydeep.deepkey.ime.prediction.SuggestionEligibility
import com.copydeep.deepkey.keyboard.candidate.CandidateLayoutStore
import com.copydeep.deepkey.keyboard.candidate.CandidateTouchController
import com.copydeep.deepkey.keyboard.candidate.QuickTypeFadeController
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageController
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.core.KeyboardFeedback
import com.copydeep.deepkey.keyboard.core.TrackpadFadeAnimator
import com.copydeep.deepkey.keyboard.emoji.EmojiPageController
import com.copydeep.deepkey.keyboard.emoji.EmojiPageLayout
import com.copydeep.deepkey.keyboard.gesture.DeleteHoldController
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import com.copydeep.deepkey.keyboard.gesture.KeyGestureCoordinator
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.gesture.ShiftController
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.gesture.SpaceTrackpadController
import com.copydeep.deepkey.keyboard.popup.KeyboardToastPopup
import com.copydeep.deepkey.keyboard.popup.LanguageMenuController
import com.copydeep.deepkey.keyboard.popup.PopupController
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.t9.T9CrossPopupSelection
import com.copydeep.deepkey.keyboard.t9.T9FlickOption
import com.copydeep.deepkey.keyboard.t9.T9GestureController
import com.copydeep.deepkey.keyboard.t9.T9LandscapePanelController
import com.copydeep.deepkey.keyboard.t9.T9Metrics
import com.copydeep.deepkey.keyboard.t9.T9Page
import com.copydeep.deepkey.keyboard.t9.T9PinyinBarController
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyLabels
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/** Fraction of a key height the finger must travel to pick a hold action. */
private const val DELETE_HOLD_SLIDE_RATIO = 0.75f

class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    internal val tuning: KeyboardTuning = KeyboardTuning.Default,
) : View(context, attrs) {

    interface Listener {
        fun onChar(text: String)
        /**
         * An accent selected from a long-press menu. Chinese mode uses this to
         * keep the typed pinyin instead of committing the first candidate.
         */
        fun onAccentChar(text: String) {
            onChar(text)
        }
        fun onDelete(): Boolean
        /**
         * Delete key press (`isRepeat = false`) or hold-repeat tick
         * (`isRepeat = true`). Defaults to [onDelete] for listeners that do not
         * distinguish initial presses from repeat ticks.
         */
        fun onDelete(isRepeat: Boolean): Boolean = onDelete()
        /** Called once when a press-and-hold delete repeat finishes or cancels. */
        fun onDeleteRepeatEnded() {}


        /** Long-press on Delete, slid up: wipe the whole editor. */
        fun onClearText() {}

        /** Long-press on Delete, slid down: restore the last deleted run. */
        fun onUndoDelete() {}
        fun onSpace()
        fun onReturn()
        fun onLanguageSwitch()
        /** Clipboard was chosen from the globe long-press menu. */
        fun onClipboardMenuSelected() {}
        /** Emoji was chosen from the globe long-press menu. */
        fun onEmojiMenuSelected() {}
        /** Hide was chosen from the globe long-press menu. */
        fun onHideKeyboardMenuSelected() {}
        /** Long-press on Shift: force or remove a syllable break in the pinyin. */
        fun onSyllableBreak() {}
        /** Inserts one emoji from the emoji page. */
        fun onEmoji(text: String) {}
        /** The emoji page returned to the letters page. */
        fun onEmojiPageClosed() {}
        /** Inserts one entry from the clipboard page. */
        fun onClipboardEntry(text: String) {}
        /** The clipboard page returned to the letters page. */
        fun onClipboardPageClosed() {}
        /** Clears every record on [tab] (Recent or Favorites). */
        fun onClipboardClear(tab: ClipboardTab) {}
        /** Deletes one record from [tab] via its long-press context menu. */
        fun onClipboardDelete(tab: ClipboardTab, text: String) {}
        /** Copies one recent record into the independent Favorites page. */
        fun onClipboardFavorite(text: String) {}
        /** Moves one favorite record earlier (`delta < 0`) or later (`delta > 0`). */
        fun onClipboardMoveFavorite(text: String, delta: Int) {}
        /** Chinese symbols-page kaomoji key. */
        fun onKaomoji() {}
        /** One kaomoji selected from the candidate strip. */
        fun onKaomojiSelected(text: String) {}
        /** The kaomoji strip was dismissed by a normal key or plane switch. */
        fun onKaomojiClosed() {}
        fun onMoveCursor(direction: Int)
        /** Space was pressed and may still become the trackpad after a long press. */
        fun onTrackpadPending() {}
        /** The spacebar trackpad became active; the listener may draw its own preview cursor. */
        fun onTrackpadStarted() {}
        /**
         * One spacebar-trackpad drag sample in view-local pixels. Returning
         * true means the listener owns cursor movement for this gesture (a
         * preview overlay or a direct caret move), so the step-by-step
         * cursor moves are skipped.
         */
        fun onTrackpadDrag(x: Float, y: Float): Boolean = false
        /** The spacebar trackpad deactivated (released or cancelled). */
        fun onTrackpadStopped() {}
        /** The spacebar trackpad ended after moving or holding the cursor. */
        fun onTrackpadEnded() {}
        fun onSuggestion(index: Int)
        fun onCandidate(index: Int)
        /** One Chinese next-word prediction selected while not composing. */
        fun onChinesePredictionSelected(text: String) {}
        /** The parked clipboard chip was tapped: commit the copied text. */
        fun onClipboardPeekSelected() {}
        /** T9 composing token (`2`–`9`, flicked `a`–`z`, or `'` delimiter). */
        fun onT9Token(token: Char) {}
        /** User tapped pinyin option [index] in the portrait T9 pinyin bar. */
        fun onChinesePinyinSelected(index: Int) {}
        /** User tapped the T9「选拼音」key to cycle locked first-syllable pinyin. */
        fun onChinesePinyinCycle() {}
        /** User tapped `,。?!` or `.,:` on T9 to start/advance punctuation tap cycling. */
        fun onT9PunctuationTap(keyId: String) {}
        /** User picked a mark from the T9 punctuation expansion strip/panel. */
        fun onT9PunctuationCandidateSelected(text: String) {}
        /** View requests confirming any active T9 punctuation cycle (page switch / trackpad). */
        fun onT9PunctuationConfirm() {}
        /** Expanded candidate panel opened or closed while in T9 punctuation cycling. */
        fun onT9PunctuationPanelExpandedChanged(expanded: Boolean) {}
        /** The active keyboard plane (letters / numbers / symbols) changed. */
        fun onPlaneChanged() {}
        fun onShiftStateChanged()
    }

    internal enum class StripMode {
        QUICKTYPE,
        CHINESE,
        CHINESE_PREDICTION,
        KAOMOJI,
        T9_PUNCTUATION,
        ;

        val isScrollable: Boolean
            get() = this == CHINESE ||
                this == CHINESE_PREDICTION ||
                this == KAOMOJI ||
                this == T9_PUNCTUATION
    }

    internal enum class ModalGesture {
        LANGUAGE_MENU,
        ACCENT,
        TRACKPAD,
        PLANE_SWITCH,
        CANDIDATE_PANEL,
        T9_CROSS_POPUP,
        DELETE_REPEAT,
    }

    internal sealed interface SwitchPage {
        data class Qwerty(val plane: Plane) : SwitchPage
        data class T9(val page: T9Page) : SwitchPage
    }

    var listener: Listener? = null

    var theme: KeyboardTheme = KeyboardTheme.from(context)
        set(value) {
            field = value
            touch.syncT9PopupOverlay()
            syncBackdrop()
            invalidate()
        }

    var plane: Plane = Plane.LETTERS
        private set

    var t9Page: T9Page = T9Page.LETTERS
        private set

    /** Whether the current editor allows Chinese composing (gates T9 letter/symbol guards). */
    internal var chineseInputAllowed: Boolean = true
        private set

    var inputMode: InputMode = InputMode.ENGLISH
        private set

    /** Plane chosen for the current field; language switches preserve it. */
    private var editorInitialPlane = Plane.LETTERS

    internal var activePage: KeyboardPage? = null
        private set

    internal var emojiSections: List<EmojiSection> = emptyList()
        private set
    internal var emojiHistory: List<String> = emptyList()
        private set
    private var emojiHistoryDirty = false

    internal var clipboardRecentEntries: List<String> = emptyList()
        private set
    internal var clipboardFavoriteEntries: List<String> = emptyList()
        private set

    internal val geometry = KeyboardGeometryStore(this)
    internal val strip = KeyboardStripState(this)
    private val renderer = KeyboardCanvasRenderer(this)
    private val touch = KeyboardTouchHost(this)

    internal val candidateLayouts = CandidateLayoutStore(renderer.paints)
    internal val t9PinyinBar = T9PinyinBarController(renderer.paints, ::invalidate)
    internal val handler = Handler(Looper.getMainLooper())
    internal val t9LandscapePanel = T9LandscapePanelController(
        view = this,
        handler = handler,
        tuning = tuning,
        paints = renderer.paints,
        invalidate = ::invalidate,
    )

    internal val emojiPage = EmojiPageController(this)
    internal val clipboardPage = ClipboardPageController(this)
    internal val gesture = KeyGestureCoordinator(this)
    internal val t9Gesture = T9GestureController(
        host = touch.createT9GestureHost(),
        longPressMs = tuning.gestures.longPressMs,
    )
    internal val languageMenu = LanguageMenuController(
        view = this,
        tuning = tuning,
        isKeyStillPressed = gesture::isPressedBy,
        canOpen = { !hasExclusiveModalGesture() && !candidates.chinesePanelExpanded },
        onOpened = { pointerId ->
            cancelCompetingGestures(
                except = ModalGesture.LANGUAGE_MENU,
                keepPointerId = pointerId,
            )
        },
    )
    internal val candidates = CandidateTouchController(this)
    internal val quickTypeFade = QuickTypeFadeController(
        selectionDurationMs = tuning.animation.quickTypeFadeMs,
        typingDurationMs = tuning.animation.quickTypeTypingFadeMs,
        invalidate = ::invalidate,
    )
    internal val shift = ShiftController(
        touch.createShiftHost(),
        { SystemClock.uptimeMillis() },
        tuning.gestures.shiftDoubleTapMs,
    )
    internal val planeSwitch = PlaneSwitchController(touch.createPlaneSwitchHost())
    internal val deleteRepeat = DeleteRepeatController(createDeleteRepeatHost(), tuning.deleteRepeat)

    /** Long-press delete bubble and its up/down slide. */
    internal val deleteHold = DeleteHoldController()

    /** How far the finger must travel before the hold turns destructive. */
    internal val deleteHoldSlidePx: Float
        get() = metrics.keyHeightPx * DELETE_HOLD_SLIDE_RATIO

    internal val trackpad = SpaceTrackpadController(touch.createSpaceTrackpadHost(), tuning.gestures)
    private val trackpadFade = TrackpadFadeAnimator(
        durationMs = tuning.animation.trackpadFadeMs,
        invalidate = ::invalidate,
    )
    private val feedbackController =
        KeyboardFeedback(this, context.getSystemService(AudioManager::class.java))
    private var toastPopup: KeyboardToastPopup? = null
    internal val popupController = PopupController(
        hostView = this,
        tuning = tuning,
        feedback = ::feedback,
        invalidate = { invalidate() },
        isKeyStillPressed = touch::isPointerOnKeyForAccent,
        canOpenAccent = { !hasExclusiveModalGesture() && !candidates.chinesePanelExpanded },
        onAccentOpened = { pointerId ->
            // An open accent menu is exclusive: cancel any competing pending
            // long-press timers or candidate-strip drag from other fingers.
            cancelCompetingGestures(
                except = ModalGesture.ACCENT,
                keepPointerId = pointerId,
            )
        },
        handler = handler,
    )

    val shiftState: ShiftState get() = shift.state
    val isKaomojiActive: Boolean get() = strip.kaomojiActive
    val isTrackpadActive: Boolean get() = trackpad.isActive
    val isDeleteRepeating: Boolean get() = deleteRepeat.isRepeating
    val isEmojiPageActive: Boolean get() = activePage == KeyboardPage.EMOJI
    val isClipboardPageActive: Boolean get() = activePage == KeyboardPage.CLIPBOARD
    internal val isFullPageActive: Boolean get() = activePage != null

    internal val metrics: KeyboardMetrics get() = geometry.metrics
    internal val t9Metrics: T9Metrics? get() = geometry.t9Metrics
    internal val emojiPageLayout: EmojiPageLayout? get() = geometry.emojiPageLayout
    internal val clipboardPageLayout: ClipboardPageLayout? get() = geometry.clipboardPageLayout
    internal val isT9Active: Boolean get() = geometry.isT9Active
    internal val isPortraitT9: Boolean get() = geometry.isPortraitT9
    internal val isLandscapeT9: Boolean get() = geometry.isLandscapeT9
    internal val isT9Grid: Boolean get() = geometry.isT9Grid
    internal val isPortraitT9Grid: Boolean get() = geometry.isPortraitT9Grid
    internal val isLandscapeT9Grid: Boolean get() = geometry.isLandscapeT9Grid
    internal val candidateStripTopPx: Float get() = geometry.candidateStripTopPx
    internal val candidateStripHeightPx: Float get() = geometry.candidateStripHeightPx
    internal val candidatePanelRowHeightPx: Float get() = geometry.candidatePanelRowHeightPx
    internal val candidatePanelBottomPx: Float get() = geometry.candidatePanelBottomPx
    internal val moveSlopPx: Float get() = geometry.moveSlopPx

    internal val suggestionBarVisible: Boolean get() = strip.suggestionBarVisible
    internal val hasClipboardPeek: Boolean get() = strip.hasClipboardPeek
    internal val suggestions: List<String> get() = strip.suggestions
    internal val stripMode: StripMode get() = strip.stripMode
    internal val chineseComposingActive: Boolean get() = strip.chineseComposingActive
    internal val trackpadFadeProgress: Float get() = trackpadFade.progress

    init {
        isClickable = true
        isFocusable = false
        geometry.rebuildKeys()
    }

    fun onEditorInfo(info: EditorInfo) {
        val leavingPage = isFullPageActive
        val wasT9Active = isT9Active
        activePage = null
        quickTypeFade.reset()
        touch.resetInteractiveState(resetCandidateEditor = true, revertPlane = false, resetTrackpadFade = true)
        strip.resetForEditor()
        val inputType = info.inputType
        chineseInputAllowed = SuggestionEligibility.allowsChinese(inputType, info.imeOptions)
        editorInitialPlane = PlanePolicy.initialPlane(inputType)
        plane = editorInitialPlane
        t9Page = initialT9PageFor(editorInitialPlane)
        strip.resetReturnKey()
        val autoCapEnabled = !inputMode.isChinese && AutoCaps.isEligible(inputType)
        shift.resetForEditor(autoCapEnabled)
        if (leavingPage || wasT9Active != isT9Active) {
            geometry.recomputeMetrics(rebuildKeys = true)
            requestLayout()
        } else {
            geometry.rebuildKeys()
        }
        invalidate()
    }

    /**
     * Switches the keyboard between the English and Chinese layouts. The
     * service owns the user-facing language switch; this only changes the
     * layout, long-press rows and localized labels.
     */
    fun setInputMode(mode: InputMode) {
        if (inputMode == mode) return
        val wasT9Active = isT9Active
        quickTypeFade.reset()
        touch.resetInteractiveState(resetCandidateEditor = true, revertPlane = false, resetTrackpadFade = true)
        inputMode = mode
        plane = editorInitialPlane
        t9Page = initialT9PageFor(editorInitialPlane)
        shift.reset()
        strip.resetForInputMode()
        if (wasT9Active != isT9Active) {
            geometry.recomputeMetrics(rebuildKeys = true)
            requestLayout()
        } else {
            geometry.rebuildKeys()
        }
        invalidate()
    }

    private fun initialT9PageFor(initialPlane: Plane): T9Page =
        if (initialPlane == Plane.NUMBERS) T9Page.NUMBERS else T9Page.LETTERS

    fun setEmojiData(data: EmojiData) {
        val anchor = if (isEmojiPageActive) emojiPage.currentAnchor() else null
        emojiSections = data.sections
        if (isEmojiPageActive) {
            geometry.rebuildEmojiLayout()
            emojiPage.onLayoutChanged(anchor ?: (EmojiCategory.SMILEYS_PEOPLE to 0))
            invalidate()
        } else {
            geometry.emojiPageLayout = null
        }
    }

    /** Convenience overload wrapping a flat emoji list (used by tests). */
    fun setEmojiData(items: List<String>) {
        setEmojiData(EmojiData.fromFlat(items))
    }

    fun setEmojiHistory(items: List<String>) {
        emojiHistory = items
        if (isEmojiPageActive) {
            if (items.isNotEmpty() && emojiPage.isViewingHistory() && emojiPageLayout != null) {
                emojiHistoryDirty = true
                return
            }
            emojiHistoryDirty = false
            val anchor = emojiPage.currentAnchor()
            geometry.rebuildEmojiLayout()
            emojiPage.onLayoutChanged(anchor)
            invalidate()
        } else {
            emojiHistoryDirty = false
            geometry.emojiPageLayout = null
        }
    }

    internal fun onEmojiActiveCategoryUpdated(category: EmojiCategory) {
        if (!emojiHistoryDirty || category == EmojiCategory.HISTORY) return
        emojiHistoryDirty = false
        geometry.rebuildEmojiLayout()
    }

    fun setClipboardEntries(
        recent: List<String>,
        favorites: List<String> = emptyList(),
    ) {
        val changed = clipboardRecentEntries != recent || clipboardFavoriteEntries != favorites
        clipboardRecentEntries = recent
        clipboardFavoriteEntries = favorites
        if (isClipboardPageActive) {
            geometry.rebuildClipboardLayout()
            if (changed) clipboardPage.onEntriesChanged() else invalidate()
        } else {
            geometry.clipboardPageLayout = null
        }
    }

    internal fun clipboardViewerMaxScrollPx(text: String, layout: ClipboardPageLayout): Float =
        renderer.clipboardViewerMaxScrollPx(text, layout)

    fun showEmojiPage() {
        showFullPage(KeyboardPage.EMOJI)
    }

    internal fun closeEmojiPage(notify: Boolean = true) {
        closeFullPage(KeyboardPage.EMOJI, notify)
    }

    fun showClipboardPage() {
        showFullPage(KeyboardPage.CLIPBOARD)
    }

    internal fun closeClipboardPage(notify: Boolean = true) {
        closeFullPage(KeyboardPage.CLIPBOARD, notify)
    }

    private fun showFullPage(page: KeyboardPage) {
        if (activePage == page) return
        if (strip.t9PunctuationStripActive) listener?.onT9PunctuationConfirm()
        quickTypeFade.reset()
        cancelTouch()
        activePage = page
        t9PinyinBar.cancel()
        t9LandscapePanel.cancel()
        shift.reset()
        when (page) {
            KeyboardPage.EMOJI -> {
                emojiHistoryDirty = false
                geometry.rebuildEmojiLayout()
                emojiPage.resetForEntry()
            }
            KeyboardPage.CLIPBOARD -> {
                geometry.rebuildClipboardLayout()
                clipboardPage.resetForEntry()
            }
        }
        requestLayout()
        invalidate()
    }

    private fun closeFullPage(page: KeyboardPage, notify: Boolean) {
        if (activePage != page) return
        activePage = null
        when (page) {
            KeyboardPage.EMOJI -> emojiPage.cancel()
            KeyboardPage.CLIPBOARD -> clipboardPage.cancel()
        }
        shift.reset()
        strip.applyReturnState()
        geometry.recomputeMetrics(rebuildKeys = true)
        requestLayout()
        invalidate()
        if (notify) {
            when (page) {
                KeyboardPage.EMOJI -> listener?.onEmojiPageClosed()
                KeyboardPage.CLIPBOARD -> listener?.onClipboardPageClosed()
            }
        }
    }

    internal fun snapshotUiState(): KeyboardUiState {
        val page = activePage
        val emoji = if (page == KeyboardPage.EMOJI) emojiPage.snapshot() else null
        return KeyboardUiState(
            plane = plane,
            page = page,
            emojiCategory = emoji?.category ?: EmojiCategory.SMILEYS_PEOPLE,
            emojiFirstIndex = emoji?.firstIndex ?: 0,
            clipboardTab = if (page == KeyboardPage.CLIPBOARD) {
                clipboardPage.activeTab
            } else {
                ClipboardTab.RECENT
            },
            kaomojiActive = isKaomojiActive,
            shiftState = shift.state,
            shiftManual = shift.manual,
            t9Page = t9Page,
        )
    }

    internal fun restoreUiState(state: KeyboardUiState) {
        when (state.page) {
            KeyboardPage.EMOJI -> {
                restoreSourcePage(state)
                showFullPage(KeyboardPage.EMOJI)
                emojiPage.restore(
                    EmojiPageController.EmojiPageSnapshot(
                        category = state.emojiCategory,
                        firstIndex = state.emojiFirstIndex,
                    ),
                )
                invalidate()
            }
            KeyboardPage.CLIPBOARD -> {
                restoreSourcePage(state)
                showFullPage(KeyboardPage.CLIPBOARD)
                clipboardPage.resetForEntry(state.clipboardTab)
                invalidate()
            }
            null -> {
                if (inputMode.isT9) {
                    if (t9Page != state.t9Page) {
                        touch.switchT9Page(state.t9Page, exitKaomoji = false)
                        invalidate()
                    }
                } else if (plane != state.plane) {
                    touch.switchPlane(state.plane, exitKaomoji = false)
                    invalidate()
                }
            }
        }
    }

    private fun restoreSourcePage(state: KeyboardUiState) {
        if (inputMode.isT9) {
            setT9PageInternal(state.t9Page)
        } else {
            plane = state.plane
        }
    }

    internal fun setPlaneInternal(target: Plane) {
        plane = target
    }

    internal fun setT9PageInternal(target: T9Page) {
        t9Page = target
        plane = when (target) {
            T9Page.LETTERS -> Plane.LETTERS
            T9Page.NUMBERS, T9Page.NUMBERS_MORE, T9Page.SYMBOLS_PRIMARY -> Plane.NUMBERS
            T9Page.SYMBOLS_SECONDARY -> Plane.SYMBOLS
        }
    }

    internal fun restoreShift(state: ShiftState, manual: Boolean) {
        shift.restore(state, manual)
    }

    fun setAutoCaps(shouldCapitalize: Boolean) {
        if (trackpad.isActive) return
        shift.setAutoCaps(shouldCapitalize)
    }

    fun setReturnKey(label: String, active: Boolean) =
        strip.setReturnKey(label, active)

    internal fun isChineseInputState(): Boolean = strip.isChineseInputState()

    internal fun showsChinesePredictions(): Boolean = strip.showsChinesePredictions()

    internal fun setT9PinyinOptions(options: List<String>, selectedIndex: Int) =
        strip.setT9PinyinOptions(options, selectedIndex)

    internal fun setT9PunctuationState(activeKeyId: String?, candidates: List<String>?) =
        strip.setT9PunctuationState(activeKeyId, candidates)

    internal fun onCandidatePanelExpandedChanged(expanded: Boolean) =
        strip.onCandidatePanelExpandedChanged(expanded)

    fun setSuggestionBarVisible(visible: Boolean) =
        strip.setSuggestionBarVisible(visible)

    fun setSuggestions(list: List<String>) =
        strip.setStripItems(StripMode.QUICKTYPE, list)

    fun setChineseCandidates(list: List<String>) =
        strip.setStripItems(StripMode.CHINESE, list)

    fun setChinesePredictions(list: List<String>) =
        strip.setStripItems(StripMode.CHINESE_PREDICTION, list)

    fun setKaomojiCandidates(list: List<String>) =
        strip.setKaomojiCandidates(list)

    fun exitKaomoji(notify: Boolean = true) =
        strip.exitKaomoji(notify)

    internal fun setChineseComposing(active: Boolean) =
        strip.setChineseComposing(active)


    internal fun hasExclusiveModalGesture(): Boolean = touch.hasExclusiveModalGesture()

    internal fun cancelCompetingGestures(except: ModalGesture, keepPointerId: Int = -1) =
        touch.cancelCompetingGestures(except, keepPointerId)

    internal fun switchT9Page(target: T9Page, exitKaomoji: Boolean = true) =
        touch.switchT9Page(target, exitKaomoji)

    fun cancelTouch() {
        touch.resetInteractiveState(
            resetCandidateEditor = false,
            revertPlane = true,
            resetTrackpadFade = false,
        )
        invalidate()
    }

    fun showToast(message: String) {
        val popup = toastPopup
            ?: KeyboardToastPopup(this, handler, tuning.animation).also { toastPopup = it }
        popup.show(message, metrics, theme)
    }

    fun dismissToast() {
        toastPopup?.dismiss()
    }

    internal fun updateFeedbackSettings(newSettings: KeyboardSettings) {
        feedbackController.updateSettings(newSettings.feedbackSettings)
    }

    internal fun animateTrackpadFade(target: Float) {
        trackpadFade.animateTo(target)
    }

    internal fun resetTrackpadFade() {
        trackpadFade.reset()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        geometry.environmentDirty = true
        feedbackController.attach()
        syncBackdrop()
    }

    override fun onDetachedFromWindow() {
        toastPopup?.dismiss()
        touch.resetInteractiveState(
            resetCandidateEditor = false,
            revertPlane = false,
            resetTrackpadFade = true,
            detaching = true,
        )
        feedbackController.detach()
        handler.removeCallbacksAndMessages(null)
        KeyboardBackdrop.release(this)
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        toastPopup?.dismiss()
        cancelTouch()
        geometry.environmentDirty = true
        requestLayout()
        invalidate()
        syncBackdrop()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) syncBackdrop()
    }

    /** True while the ColorOS backdrop blur layer is attached to this view. */
    internal fun backdropActive(): Boolean = KeyboardBackdrop.isActive(this)

    /** Alpha for canvas backgrounds so an active blur stays visible underneath. */
    internal fun backdropBackgroundAlpha(): Int =
        if (backdropActive()) KeyboardBackdrop.SCRIM_ALPHA else 255

    /**
     * Installs, refreshes or releases the blur layer behind the keyboard.
     * A no-op on ROMs that do not expose the ColorOS private API.
     */
    private fun syncBackdrop() {
        if (!geometry.settings.colorOSBlurEnabled) {
            KeyboardBackdrop.release(this)
            return
        }
        KeyboardBackdrop.sync(this, theme)
    }

    fun setSettings(newSettings: KeyboardSettings) {
        val blurToggled =
            geometry.settings.colorOSBlurEnabled != newSettings.sanitized().colorOSBlurEnabled
        val relayout = geometry.updateSettings(newSettings)
        // Attach or drop the blur layer immediately so the toggle feels instant.
        if (blurToggled) syncBackdrop()
        if (!relayout) return
        requestLayout()
        invalidate()
    }

    internal fun setEnvironmentOverrideForTest(override: KeyboardEnvironment?) {
        geometry.setEnvironmentOverride(override)
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            geometry.environment.displayWidthPx
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        if (!geometry.matchesCachedEnvironment(width)) {
            geometry.applyEnvironment(
                windowWidthPx = width,
                windowLeftPx = geometry.environment.windowLeftPx,
            )
        }
        setMeasuredDimension(width, geometry.measuredHeightPx())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (languageMenu.isActive) languageMenu.cancel()
        getLocationOnScreen(geometry.screenLocation)
        val screenLeft = geometry.screenLocation[0].toFloat()
        if (w > 0 && (w != metrics.widthPx || screenLeft != geometry.environment.windowLeftPx)) {
            touch.resetInteractiveState(
                resetCandidateEditor = false,
                revertPlane = false,
                resetTrackpadFade = false,
            )
            toastPopup?.dismiss()
            geometry.applyEnvironment(
                windowWidthPx = w,
                windowLeftPx = screenLeft,
            )
            if (geometry.measuredHeightPx() != h) {
                requestLayout()
            }
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        renderer.draw(canvas)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean =
        touch.onTouchEvent(event)

    internal fun onTrackpadEnded() {
        quickTypeFade.suppressNextTransition()
        listener?.onTrackpadEnded()
    }

    internal fun dispatchQuickTypeSuggestion(index: Int) =
        strip.dispatchQuickTypeSuggestion(index)

    internal fun dispatchStripItemSelected(mode: StripMode, index: Int, text: String) =
        strip.dispatchStripItemSelected(mode, index, text)

    private var syllableBreakAnchor: RectF? = null
    /**
     * True while the Shift hint bubble is up. The renderer draws it with the
     * same DeleteHoldBubblePainter the held Delete key uses, so both
     * long-press hints share one look.
     */
    internal var syllableBreakHintVisible = false
        private set
    private val showSyllableBreakHint = Runnable {
        if (syllableBreakAnchor == null) return@Runnable
        syllableBreakHintVisible = true
        invalidate()
    }
    /** The key the hint bubble points at, or null while the gesture is not armed. */
    internal fun syllableBreakHintAnchor(): RectF? = syllableBreakAnchor
    /** Arms the hint; it appears once Shift has been held long enough to segment. */
    fun armSyllableBreakHint(keyRect: RectF) {
        syllableBreakAnchor = RectF(keyRect)
        syllableBreakHintVisible = false
        handler.removeCallbacks(showSyllableBreakHint)
        handler.postDelayed(showSyllableBreakHint, tuning.gestures.longPressMs)
    }
    /** Hides the hint when the Shift finger lifts, slides away or is cancelled. */
    fun disarmSyllableBreakHint() {
        handler.removeCallbacks(showSyllableBreakHint)
        syllableBreakAnchor = null
        if (syllableBreakHintVisible) {
            syllableBreakHintVisible = false
            invalidate()
        }
    }
    /** Parks the newest copied text at the head of the strip, or clears it. */
    fun setClipboardPeek(text: String?) = strip.setClipboardPeek(text)

    internal fun clipboardChipIndexAt(x: Float, scrollPx: Float): Int =
        strip.clipboardChipIndexAt(x, scrollPx)

    internal fun feedback(event: FeedbackEvent) {
        feedbackController.trigger(event)
    }

    internal fun previewCharKey(pointerId: Int, key: KeyRect, pressX: Float, pressY: Float) {
        popupController.previewKey(
            pointerId,
            key,
            pressX,
            pressY,
            plane,
            shiftState,
            metrics,
            theme,
        )
    }

    internal fun commitAccentText(text: String, baseKey: String = "") =
        touch.commitAccentText(text, baseKey)

    internal fun commitAccentIfActive(pointerId: Int): Boolean =
        touch.commitAccentIfActive(pointerId)

    internal fun isKeyPressed(item: KeyRect): Boolean =
        touch.isKeyPressed(item)

    internal fun labelOf(key: KeySpec): String =
        KeyLabels.labelOf(key, plane, shiftState)

    internal fun performKey(item: KeyRect, pendingChar: String? = null) =
        touch.performKey(item, pendingChar)

    internal fun findKey(x: Float, y: Float): KeyRect? =
        geometry.findKey(x, y)

    internal fun planeForSwitch(type: KeyType): Plane? =
        touch.planeForSwitch(type)

    internal fun switchTargetFor(type: KeyType): SwitchPage? =
        touch.switchTargetFor(type)

    internal fun createDeleteRepeatHost(
        feedbackEvent: FeedbackEvent = FeedbackEvent.KEY_DELETE,
    ): DeleteRepeatController.Host = touch.createDeleteRepeatHost(feedbackEvent)

    /** Records the press that may raise the hold bubble. */
    internal fun beginDeleteHold(pointerId: Int, anchor: RectF, downY: Float) {
        deleteHold.begin(pointerId, anchor.left, anchor.top, anchor.right, anchor.bottom, downY)
    }

    /** Long press reached: open the bubble above the key. */
    internal fun revealDeleteHold() {
        if (deleteHold.reveal()) invalidate()
    }

    /**
     * Moves the held delete finger. Returns true while the bubble owns the
     * pointer, so sliding may not hand it to another key.
     */
    internal fun moveDeleteHold(y: Float): Boolean {
        if (!deleteHold.isBubbleVisible) return false
        if (deleteHold.update(y, deleteHoldSlidePx)) invalidate()
        return true
    }

    /** Executes what the highlighted row promised. */
    internal fun applyDeleteHoldAction(action: DeleteHoldController.Action) {
        when (action) {
            DeleteHoldController.Action.CLEAR_ALL -> listener?.onClearText()
            DeleteHoldController.Action.UNDO_DELETE -> listener?.onUndoDelete()
            DeleteHoldController.Action.NONE -> Unit
        }
    }

    internal fun cancelDeleteGestures() {
        deleteHold.cancel()
        deleteRepeat.cancel()
    }

    // --- Test accessors ---

    internal fun findKeyForTest(x: Float, y: Float): KeyRect? = findKey(x, y)

    internal fun chinesePanelCellRectForTest(index: Int): RectF? {
        if (!candidates.chinesePanelExpanded) return null
        if (candidateLayouts.panelLayout == null) {
            candidateLayouts.rebuildPanel(
                metrics = metrics,
                suggestionBarVisible = suggestionBarVisible,
                stripMode = stripMode,
                suggestions = suggestions,
                headerHeightPx = candidateStripHeightPx,
                rowHeightPx = candidatePanelRowHeightPx,
                panelHeightPx = (candidatePanelBottomPx - candidateStripTopPx).coerceAtLeast(0f),
            )
        }
        return candidateLayouts.panelCellRect(index, candidates.chinesePanelScrollPx)
    }

    internal fun chinesePanelHeaderHeightForTest(): Float =
        candidateLayouts.panelHeaderHeightPx(metrics)

    internal fun isChinesePanelExpanded(): Boolean = candidates.chinesePanelExpanded
    internal fun isAccentMenuActiveForTest(): Boolean = popupController.accentActive
    internal fun isLanguageMenuActiveForTest(): Boolean = languageMenu.isActive
    internal fun returnLabelForTest(): String? = strip.returnLabel
    internal fun returnActiveForTest(): Boolean = strip.returnActive
    internal fun isQuickTypeFadeActiveForTest(): Boolean = quickTypeFade.isActive
    internal fun trackpadFadeProgressForTest(): Float = trackpadFade.progress
    internal fun isT9CrossPopupActiveForTest(): Boolean = t9Gesture.isCrossPopupActive
    internal fun t9CrossPopupSelectedForTest(): T9CrossPopupSelection? = t9Gesture.crossPopupState?.selection
    internal fun t9FlickBubbleOptionForTest(): T9FlickOption? = t9Gesture.flickBubbleState?.option
    internal fun t9ActivePunctKeyIdForTest(): String? = strip.t9ActivePunctKeyId
    internal fun isT9KeyHighlightedForTest(keyId: String): Boolean =
        t9Gesture.isKeyHighlighted(keyId) || strip.t9ActivePunctKeyId == keyId

    internal fun t9LandscapeCandidateRectForTest(index: Int): RectF? {
        val panel = t9Metrics?.landscapePanel ?: return null
        if (!isLandscapeT9Grid || !suggestionBarVisible) return null
        return t9LandscapePanel.candidateCellRectForTest(index, panel, metrics, stripMode, suggestions)
    }

    internal fun t9LandscapePinyinRectForTest(index: Int): RectF? {
        val panel = t9Metrics?.landscapePanel ?: return null
        if (!isLandscapeT9Grid || !suggestionBarVisible) return null
        return t9LandscapePanel.pinyinCellRectForTest(index, panel, t9PinyinBar.options.size)
    }

    internal fun t9LandscapeCandidateScrollForTest(): Float = t9LandscapePanel.candidateScrollPx
    internal fun t9LandscapePinyinScrollForTest(): Float = t9LandscapePanel.pinyinScrollPx

    internal fun chineseCellRectForTest(index: Int, barHeight: Float): RectF? =
        candidateLayouts.stripCellRect(
            index = index,
            barHeight = barHeight,
            scrollPx = candidates.stripScrollPx,
            metrics = metrics,
            stripMode = stripMode,
            suggestions = suggestions,
        )

    internal fun chineseStripScrollForTest(): Float = candidates.stripScrollPx
    internal fun chinesePanelScrollForTest(): Float = candidates.chinesePanelScrollPx
}
