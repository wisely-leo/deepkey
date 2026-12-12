package com.copydeep.deepkey.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.RectF
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.ime.emoji.EmojiData
import com.copydeep.deepkey.ime.emoji.EmojiSection
import com.copydeep.deepkey.keyboard.gesture.DeleteHoldController
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.gesture.ShiftController
import com.copydeep.deepkey.keyboard.gesture.ShiftState
import com.copydeep.deepkey.keyboard.gesture.SpaceTrackpadController
import com.copydeep.deepkey.keyboard.layout.MultiTapCycle
import com.copydeep.deepkey.keyboard.layout.PinyinRowLayout
import com.copydeep.deepkey.keyboard.emoji.EmojiPageLayout
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.render.CandidateStripPainter
import com.copydeep.deepkey.keyboard.render.ChinesePanelPainter
import com.copydeep.deepkey.keyboard.render.ClipboardPagePainter
import com.copydeep.deepkey.keyboard.render.ClipboardRenderState
import com.copydeep.deepkey.keyboard.render.ComposingCaretBubblePainter
import com.copydeep.deepkey.keyboard.render.DeleteHoldBubblePainter
import com.copydeep.deepkey.keyboard.render.EmojiPagePainter
import com.copydeep.deepkey.keyboard.render.KeyLabels
import com.copydeep.deepkey.keyboard.render.KeyPainter
import com.copydeep.deepkey.keyboard.render.KeyRenderState
import com.copydeep.deepkey.keyboard.appearance.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.render.KeyboardPaints
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/** How long a nine-key digit keeps cycling its letter group after a tap. */
private const val NINE_KEY_TAP_MS = 800L

/** `更多` on the numeric nine-key pad opens the keypad-shaped symbol page. */
private const val MORE_SYMBOLS_KEY = "more_symbols"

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
        /** Nine-key / full-keyboard switch chosen from the globe long-press menu. */
        fun onNineKeyToggle() {}

        /** Long-press on Shift: force or remove a syllable break in the pinyin. */
        fun onSyllableBreak() {}
        /** Nine-key digit committed while typing Chinese; handled by the T9 engine. */
        fun onT9Digit(digit: String) {}
        /** Nine-key `选拼音` key: cycle to the next pinyin reading of the digits. */
        fun onT9NextSpelling() {}
        /** A pinyin reading was tapped in its own row above the candidates. */
        fun onPinyinSelected(index: Int) {}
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
        /** The spacebar trackpad ended after moving or holding the cursor. */
        fun onTrackpadEnded() {}
        fun onSuggestion(index: Int)
        /**
         * A multi-tap key handed its [marks] to the candidate strip with
         * [selected] highlighted; the strip stays theirs until dismissed.
         */
        fun onPunctPicker(marks: List<String>, selected: Int) {}
        /** The picker let go of the strip, so normal candidates may return. */
        fun onPunctPickerDismissed() {}
        fun onCandidate(index: Int)
        /**
         * The clipboard chip parked at the head of the candidate strip was
         * tapped. The service owns the full copied text and commits it.
         */
        fun onClipboardPeekSelected() {}
        /** One Chinese next-word prediction selected while not composing. */
        fun onChinesePredictionSelected(text: String) {}
        /** The active keyboard plane (letters / numbers / symbols) changed. */
        fun onPlaneChanged() {}
        fun onShiftStateChanged()
    }

    var listener: Listener? = null

    var theme: KeyboardTheme = KeyboardTheme.from(context)
        set(value) {
            field = value
            invalidate()
            syncBackdrop()
        }

    var plane: Plane = Plane.LETTERS
        private set
    /** True when the symbols plane was opened by `更多` on the numeric pad. */
    private var moreSymbolsActive = false

    var inputMode: InputMode = InputMode.ENGLISH
        private set

    val shiftState: ShiftState get() = shift.state

    private var returnLabel: String? = null
    private var returnActive = false
    private var returnAction = false
    /** Field-level Return state before the letters-page input override. */
    private var baseReturnLabel: String? = null
    private var baseReturnActive = false
    private var baseReturnAction = false

    private var settings: KeyboardSettings = KeyboardSettings.Default
    private var environment: KeyboardEnvironment = KeyboardEnvironment.read(context)
    private var environmentDirty = false
    private val screenLocation = IntArray(2)
    internal var metrics: KeyboardMetrics = KeyboardMetrics.compute(environment)
        private set
    private var keyRects: List<KeyRect> = emptyList()

    internal var suggestionBarVisible = false
        private set
    /**
     * Nine-key pinyin readings, rendered on their own line above the candidate
     * strip. The service keeps the selected reading first.
     */
    internal var pinyinReadings: List<String> = emptyList()
        private set
    internal var selectedPinyinReading = 0
        private set
    internal var pressedPinyinReading = -1
    private var pinyinRowLayout: PinyinRowLayout? = null
    /** Horizontal scroll of the readings row, dragged like the candidate strip. */
    internal var pinyinRowScrollPx = 0f
        private set
    /** Re-run "show the selected reading" once the row is next drawn. */
    private var pinyinScrollDirty = true
    private val multiTap = MultiTapCycle()
    /**
     * Marks of a multi-tap key, shown in the **text candidate strip** after a
     * tap. Tapping one of them commits that mark instead of a Rime candidate.
     */
    private var punctCandidates: List<String> = emptyList()
    /** True while the picker still owns the visible candidate list. */
    internal val punctCandidatesActive: Boolean
        get() = punctCandidates.isNotEmpty() && suggestions == punctCandidates
    /** Share of the 53pt strip the readings row takes when it is showing. */
    private val pinyinRowHeightRatio = 0.4f
    internal var suggestions: List<String> = emptyList()
        private set
    internal var stripMode = StripMode.QUICKTYPE
        private set
    /**
     * Normal strip contents without the clipboard chip. Rebuilt on every
     * [setStripItems] so a copied text can be prepended without leaking into
     * candidate indexes.
     */
    private var stripBaseItems: List<String> = emptyList()
    /** Display label of the copied text parked at the head of the strip. */
    private var clipboardPeekText: String? = null
    /** True only when [suggestions] actually starts with the clipboard chip. */
    private var clipboardPeekVisible = false
    internal val hasClipboardPeek: Boolean get() = clipboardPeekVisible
    /** UI strip index -> index in [stripBaseItems]. The clipboard chip owns the
     * strip on its own, so it is the only reachable index while it is up. */
    internal fun stripBaseIndex(index: Int): Int =
        if (clipboardPeekVisible) index - 1 else index

    /** Bounds of the chip while it owns the strip; null when none is parked. */
    internal fun clipboardChipBounds(scrollPx: Float, barHeight: Float): RectF? =
        candidateLayouts.clipboardChipBounds(metrics, stripMode, suggestions, scrollPx, barHeight)

    /** Hit-test for the lone clipboard chip, ignoring [stripBaseIndex]. */
    internal fun clipboardChipIndexAt(x: Float, scrollPx: Float): Int =
        candidateLayouts.clipboardChipIndexAt(x, metrics, stripMode, suggestions, scrollPx)
    private var kaomojiActive = false
    /** Plane chosen for the current field; language switches preserve it. */
    private var editorInitialPlane = Plane.LETTERS
    /** True while the Chinese engine has an active pinyin composition. */
    private var chineseComposingActive = false

    internal enum class StripMode {
        QUICKTYPE,
        CHINESE,
        CHINESE_PREDICTION,
        KAOMOJI,
        ;

        val isScrollable: Boolean
            get() = this == CHINESE || this == CHINESE_PREDICTION || this == KAOMOJI
    }

    val isKaomojiActive: Boolean get() = kaomojiActive

    /** True while the spacebar cursor trackpad owns the keyboard. */
    val isTrackpadActive: Boolean get() = trackpad.isActive

    private val paints = KeyboardPaints()
    internal val candidateLayouts = CandidateLayoutStore(paints)
    private val keyPainter = KeyPainter(paints, tuning)
    private val isKeyPressedCallback: (KeyRect) -> Boolean = ::isKeyPressed
    private val keyRenderState = KeyRenderState(isPressed = isKeyPressedCallback)
    private val stripPainter = CandidateStripPainter(paints)
    private val deleteHoldPainter = DeleteHoldBubblePainter()
    private val deleteHoldAnchorRect = RectF()
    private val composingCaretPainter = ComposingCaretBubblePainter()
    private val composingCaretAnchorRect = RectF()
    /** Pinyin shown above Space while its insertion point is being edited. */
    private var composingCaretText: String? = null
    private var composingCaretSplit = 0
    private val panelPainter = ChinesePanelPainter(paints, stripPainter)
    private val emojiPainter = EmojiPagePainter(paints)
    private val clipboardPainter = ClipboardPagePainter(paints)
    private val clipboardRenderState = ClipboardRenderState()

    internal val handler = Handler(Looper.getMainLooper())

    private var activePage: KeyboardPage? = null

    private var emojiSections: List<EmojiSection> = emptyList()
    private var emojiHistory: List<String> = emptyList()
    private var emojiHistoryDirty = false
    internal var emojiPageLayout: EmojiPageLayout? = null
        private set
    internal val emojiPage = EmojiPageController(this)

    /** True while the emoji picker replaces the normal key layout. */
    val isEmojiPageActive: Boolean get() = activePage == KeyboardPage.EMOJI

    private var clipboardRecentEntries: List<String> = emptyList()
    private var clipboardFavoriteEntries: List<String> = emptyList()
    internal var clipboardPageLayout: ClipboardPageLayout? = null
        private set
    internal val clipboardPage = ClipboardPageController(this)

    /** True while the clipboard page replaces the normal key layout. */
    val isClipboardPageActive: Boolean get() = activePage == KeyboardPage.CLIPBOARD

    private val isFullPageActive: Boolean get() = activePage != null

    internal val gesture = KeyGestureCoordinator(this)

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
        durationMs = tuning.animation.quickTypeFadeMs,
        invalidate = ::invalidate,
    )

    internal val moveSlopPx: Float
        get() = metrics.appearance.visualPtPx * tuning.gestures.moveSlopPt

    internal val shift = ShiftController(
        ShiftHost(),
        { SystemClock.uptimeMillis() },
        tuning.gestures.shiftDoubleTapMs,
    )

    internal val planeSwitch = PlaneSwitchController(PlaneSwitchHost())

    internal val deleteRepeat = DeleteRepeatController(createDeleteRepeatHost(), tuning.deleteRepeat)

    /** Long-press delete bubble and its up/down slide. */
    internal val deleteHold = DeleteHoldController()

    /** How far the finger must travel before the hold turns destructive. */
    internal val deleteHoldSlidePx: Float
        get() = metrics.keyHeightPx * DELETE_HOLD_SLIDE_RATIO

    internal val trackpad = SpaceTrackpadController(SpaceTrackpadHost(), tuning.gestures)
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
        isKeyStillPressed = ::isPointerOnKeyForAccent,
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

    init {
        isClickable = true
        isFocusable = false
        rebuild()
    }

    fun onEditorInfo(info: EditorInfo) {
        val leavingPage = isFullPageActive
        activePage = null
        quickTypeFade.reset()
        resetInteractiveState(resetCandidateEditor = true, revertPlane = false, resetTrackpadFade = true)
        chineseComposingActive = false
        kaomojiActive = false
        val inputType = info.inputType
        editorInitialPlane = PlanePolicy.initialPlane(inputType)
        plane = editorInitialPlane
        resetReturnKey()
        val isTextField = inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
        val autoCapEnabled = !inputMode.isChinese && isTextField && (
            inputType and (
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                    InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                ) != 0
            )
        shift.resetForEditor(autoCapEnabled)
        if (leavingPage) {
            recomputeMetrics(rebuildKeys = true)
            requestLayout()
        } else {
            rebuild()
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
        quickTypeFade.reset()
        resetInteractiveState(resetCandidateEditor = true, revertPlane = false, resetTrackpadFade = true)
        inputMode = mode
        chineseComposingActive = false
        kaomojiActive = false
        resetReturnKey()
        plane = editorInitialPlane
        shift.reset()
        suggestions = emptyList()
        candidates.onItemsChanged(selectFirst = false, changed = true)
        rebuild()
        invalidate()
    }

    /**
     * Loads the categorized emoji catalog from the service. May arrive while
     * the page is already visible; the view preserves the current anchor.
     */
    fun setEmojiData(data: EmojiData) {
        val anchor = if (isEmojiPageActive) emojiPage.currentAnchor() else null
        emojiSections = data.sections
        if (isEmojiPageActive) {
            rebuildEmojiLayout()
            emojiPage.onLayoutChanged(anchor ?: (EmojiCategory.SMILEYS_PEOPLE to 0))
            invalidate()
        } else {
            emojiPageLayout = null
        }
    }

    /** Convenience overload wrapping a flat emoji list (used by tests). */
    fun setEmojiData(items: List<String>) {
        setEmojiData(EmojiData.fromFlat(items))
    }

    /**
     * Updates the recently-used emoji list. While the user is actively viewing
     * the History section, reordering is deferred until they leave History or
     * reopen the picker so consecutive taps never shift tiles under the finger.
     */
    fun setEmojiHistory(items: List<String>) {
        emojiHistory = items
        if (isEmojiPageActive) {
            if (items.isNotEmpty() && emojiPage.isViewingHistory() && emojiPageLayout != null) {
                emojiHistoryDirty = true
                return
            }
            emojiHistoryDirty = false
            val anchor = emojiPage.currentAnchor()
            rebuildEmojiLayout()
            emojiPage.onLayoutChanged(anchor)
            invalidate()
        } else {
            emojiHistoryDirty = false
            emojiPageLayout = null
        }
    }

    internal fun onEmojiActiveCategoryUpdated(category: EmojiCategory) {
        if (!emojiHistoryDirty || category == EmojiCategory.HISTORY) return
        emojiHistoryDirty = false
        rebuildEmojiLayout()
    }

    /** Replaces the clipboard page's recent and favorite lists. */
    fun setClipboardEntries(
        recent: List<String>,
        favorites: List<String> = emptyList(),
    ) {
        val changed = clipboardRecentEntries != recent || clipboardFavoriteEntries != favorites
        clipboardRecentEntries = recent
        clipboardFavoriteEntries = favorites
        if (isClipboardPageActive) {
            rebuildClipboardLayout()
            if (changed) clipboardPage.onEntriesChanged() else invalidate()
        } else {
            clipboardPageLayout = null
        }
    }

    internal fun clipboardViewerMaxScrollPx(text: String, layout: ClipboardPageLayout): Float =
        clipboardPainter.viewerMaxScrollPx(text, metrics.emojiPage, layout)

    /** Replaces the key layout with the full-page emoji picker. */
    fun showEmojiPage() {
        showFullPage(KeyboardPage.EMOJI)
    }

    /**
     * Returns from the emoji page to the letters page. [notify] is false when
     * the input view is finishing and no suggestion refresh is needed.
     */
    internal fun closeEmojiPage(notify: Boolean = true) {
        closeFullPage(KeyboardPage.EMOJI, notify)
    }

    /** Replaces the key layout with the full-page clipboard history. */
    fun showClipboardPage() {
        showFullPage(KeyboardPage.CLIPBOARD)
    }

    /**
     * Returns from the clipboard page to the letters page. Mirrors the emoji
     * page's return path without switching the input language.
     */
    internal fun closeClipboardPage(notify: Boolean = true) {
        closeFullPage(KeyboardPage.CLIPBOARD, notify)
    }

    private fun showFullPage(page: KeyboardPage) {
        if (activePage == page) return
        quickTypeFade.reset()
        cancelTouch()
        activePage = page
        plane = Plane.LETTERS
        shift.reset()
        when (page) {
            KeyboardPage.EMOJI -> {
                emojiHistoryDirty = false
                rebuildEmojiLayout()
                emojiPage.resetForEntry()
            }
            KeyboardPage.CLIPBOARD -> {
                rebuildClipboardLayout()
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
        plane = Plane.LETTERS
        shift.reset()
        recomputeMetrics(rebuildKeys = true)
        requestLayout()
        invalidate()
        if (notify) {
            when (page) {
                KeyboardPage.EMOJI -> listener?.onEmojiPageClosed()
                KeyboardPage.CLIPBOARD -> listener?.onClipboardPageClosed()
            }
        }
    }

    /**
     * Navigation state that must survive a view rebuild on rotation: the
     * current plane, a full-page picker position, the kaomoji strip and
     * Shift/Caps. The expanded candidate panel, scroll positions and transient
     * gestures are not kept.
     */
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
            kaomojiActive = kaomojiActive,
            shiftState = shift.state,
            shiftManual = shift.manual,
        )
    }

    /**
     * Applies a state captured before the input view was rebuilt. The service
     * calls this after `onEditorInfo()` has reset the new view.
     */
    internal fun restoreUiState(state: KeyboardUiState) {
        when (state.page) {
            KeyboardPage.EMOJI -> {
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
                showFullPage(KeyboardPage.CLIPBOARD)
                clipboardPage.resetForEntry(state.clipboardTab)
                invalidate()
            }
            null -> {
                if (plane != state.plane) {
                    switchPlane(state.plane, exitKaomoji = false)
                    invalidate()
                }
            }
        }
    }

    /**
     * Re-applies Shift/Caps after suggestion refresh so auto-capitalization
     * cannot overwrite the state captured before the rotation.
     */
    internal fun restoreShift(state: ShiftState, manual: Boolean) {
        shift.restore(state, manual)
    }

    private fun rebuildClipboardLayout() {
        clipboardPageLayout = ClipboardPageLayout(
            recentEntries = clipboardRecentEntries,
            favoriteEntries = clipboardFavoriteEntries,
            metrics = metrics.emojiPage,
            columns = ClipboardPageLayout.DEFAULT_COLUMNS,
        )
    }

    private fun rebuildEmojiLayout() {
        emojiPageLayout = EmojiPageLayout(emojiSections, metrics.emojiPage, emojiHistory)
    }

    /**
     * Called when the editor's text or cursor changed. Auto-capitalization only
     * overrides the state the keyboard chose itself; a manual/held shift wins,
     * and updates are deferred while the spacebar trackpad is active so Shift
     * never flickers mid-drag when sweeping past a sentence start.
     */
    fun setAutoCaps(shouldCapitalize: Boolean) {
        if (trackpad.isActive) return
        shift.setAutoCaps(shouldCapitalize)
    }

    /**
     * Updates the Return key's localized action label and blue highlight.
     * [action] distinguishes Go/Search/... from the normal return key so an
     * empty action field can keep a muted label without turning blue.
     */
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

    private fun resetReturnKey() {
        baseReturnLabel = if (inputMode.isChinese) "换行" else "return"
        baseReturnActive = false
        baseReturnAction = false
        applyReturnState()
    }

    /**
     * Chinese letters-page input state replaces the field's Return label with
     * 确认 in the normal, non-highlighted colour. The field's action label
     * and colour come back once composing ends.
     */
    private fun applyReturnState() {
        val inputState = isChineseInputState()
        val label = if (inputState) "确认" else baseReturnLabel
        val active = !inputState && baseReturnActive
        val action = !inputState && baseReturnAction
        if (returnLabel == label && returnActive == active && returnAction == action) return
        returnLabel = label
        returnActive = active
        returnAction = action
        invalidate()
    }

    /** The letters-page-only input state from the iOS Chinese keyboard. */
    internal fun isChineseInputState(): Boolean =
        inputMode.isChinese &&
            plane == Plane.LETTERS &&
            chineseComposingActive

    /**
     * Shows or hides the QuickType strip. Predictive text replaces the 8pt top
     * padding, so the key area stays anchored and the whole view grows by 45pt.
     */
    fun setSuggestionBarVisible(visible: Boolean) {
        if (suggestionBarVisible == visible) return
        if (isFullPageActive) {
            // Keep the field current; closing the picker recomputes the normal
            // metrics when returning to the regular keyboard.
            suggestionBarVisible = visible
            return
        }
        candidates.stopScrollAnimations()
        if (!visible) {
            quickTypeFade.reset()
            candidates.collapsePanel()
            // The chip is only meaningful while the strip is on screen.
            clipboardPeekVisible = false
        }
        suggestionBarVisible = visible
        // Re-applying on show restores the chip if it is still pending; the
        // service clears the text as soon as the user types, so a dismissed
        // chip never comes back.
        if (visible) applyStripItems(stripMode)
        recomputeMetrics(rebuildKeys = true)
        requestLayout()
        invalidate()
    }

    fun setSuggestions(list: List<String>) {
        if (isFullPageActive) return
        setStripItems(StripMode.QUICKTYPE, list)
    }

    /**
     * Parks the most recently copied text at the head of the candidate strip.
     * It stays there until the service clears it, a newer copy replaces it, or
     * the strip is unavailable (non-letter plane, password field, full-page
     * picker). The full text is owned by the service; only a short one-line
     * label is drawn here.
     */
    fun setClipboardPeek(text: String?) {
        val label = clipboardPeekLabel(text)
        if (label == clipboardPeekText) return
        clipboardPeekText = label
        applyStripItems(stripMode)
    }

    /** Chinese candidates use the same 53pt strip with horizontal scrolling. */
    fun setChineseCandidates(list: List<String>) {
        if (isFullPageActive) return
        setStripItems(StripMode.CHINESE, list)
    }
    /**
     * Shows the nine-key pinyin readings on their own line above the candidates
     * (the service keeps the selected reading first). An empty list collapses
     * the row and the strip takes the whole bar again.
     */
    fun setPinyinReadings(readings: List<String>, selectedIndex: Int = 0) {
        if (pinyinReadings == readings && selectedPinyinReading == selectedIndex) return
        pinyinReadings = readings
        selectedPinyinReading = selectedIndex.coerceIn(0, maxOf(0, readings.size - 1))
        pressedPinyinReading = -1
        pinyinRowLayout = null
        // Applied on the next draw, once the strip metrics are final.
        pinyinScrollDirty = true
        invalidate()
    }
    /** Height of the readings row in px; zero while it is not showing. */
    internal fun pinyinRowHeightPx(): Float {
        if (pinyinReadings.isEmpty() || !suggestionBarVisible) return 0f
        if (plane != Plane.LETTERS || !isNineKeyActive) return 0f
        // The expanded panel already owns the whole strip.
        if (candidates.chinesePanelExpanded) return 0f
        return metrics.suggestionBarHeightPx * pinyinRowHeightRatio
    }
    /** Reading under the touch, or -1 when the finger missed the readings row. */
    internal fun pinyinRowIndexAt(x: Float, y: Float): Int {
        val rowHeight = pinyinRowHeightPx()
        if (rowHeight <= 0f || y < 0f || y >= rowHeight) return -1
        if (!stripMode.isScrollable) return -1
        return pinyinLayout().indexAt(x, pinyinRowScrollPx)
    }
    internal fun markPressedPinyinReading(index: Int) {
        if (pressedPinyinReading == index) return
        pressedPinyinReading = index
        invalidate()
    }
    private fun pinyinLayout(): PinyinRowLayout =
        pinyinRowLayout
            ?: stripPainter.buildPinyinRow(metrics, pinyinReadings).also { pinyinRowLayout = it }
    /** Furthest the readings row can be pulled; zero when everything fits. */
    internal fun pinyinRowMaxScrollPx(): Float =
        if (pinyinReadings.isEmpty()) 0f else pinyinLayout().maxScrollPx
    /** Applied by the drag/fling owner, the same way the candidate strip scrolls. */
    internal fun setPinyinRowScroll(scrollPx: Float) {
        val next = scrollPx.coerceIn(0f, pinyinRowMaxScrollPx())
        if (next == pinyinRowScrollPx) return
        pinyinRowScrollPx = next
        pinyinScrollDirty = false
        invalidate()
    }
    /** Pulls the row just far enough to show the selected reading. */
    private fun showSelectedPinyinReading() {
        if (pinyinReadings.isEmpty()) {
            pinyinRowScrollPx = 0f
            pinyinScrollDirty = false
            return
        }
        pinyinRowScrollPx = pinyinLayout().scrollToShow(selectedPinyinReading, pinyinRowScrollPx)
        pinyinScrollDirty = false
    }
    /**
     * Hands the text candidate strip to the marks of a multi-tap key. Tapping
     * one of them commits that mark instead of a Rime candidate; committing,
     * deleting or pressing any other key restores the normal candidates.
     */
    private fun showPunctCandidates(chars: List<String>, committed: Int) {
        if (chars.size <= 1 || isFullPageActive) return
        // The marks keep their face order; only the highlight follows the step
        // the tap run is currently on.
        punctCandidates = chars
        listener?.onPunctPicker(chars, committed)
    }
    /** Drops the punctuation picker and its tap run so the next tap restarts. */
    internal fun dismissPunctCandidates() {
        multiTap.reset()
        if (punctCandidates.isEmpty()) return
        punctCandidates = emptyList()
        listener?.onPunctPickerDismissed()
        invalidate()
    }
    /**
     * Strip tap while the picker owns the line: replaces the mark that was just
     * committed rather than appending a second one. The delete + commit pair
     * also makes the IME refresh the strip, which brings the Chinese
     * candidates back.
     */
    /** Moves the candidate highlight without a touch (picker bookkeeping). */
    internal fun selectStripCandidate(index: Int) {
        candidates.selectChineseCandidate(index)
    }
    internal fun commitPunctCandidate(index: Int) {
        val chars = punctCandidates
        if (index < 0 || index >= chars.size) return
        dismissPunctCandidates()
        listener?.onDelete()
        listener?.onChar(chars[index])
    }

    /**
     * Idle Chinese next-word predictions reuse the scrollable Chinese strip and
     * expandable panel without highlighting a primary candidate.
     */
    fun setChinesePredictions(list: List<String>) {
        if (isFullPageActive) return
        setStripItems(StripMode.CHINESE_PREDICTION, list)
    }

    /** Kaomoji share the same scrollable strip and expandable panel layout. */
    fun setKaomojiCandidates(list: List<String>) {
        if (isFullPageActive) return
        if (!suggestionBarVisible) setSuggestionBarVisible(true)
        kaomojiActive = true
        setStripItems(StripMode.KAOMOJI, list)
    }

    /**
     * Leaves the kaomoji strip and restores the normal QuickType/Chinese
     * candidates. [notify] is used when the view dismisses the strip itself
     * (plane switch); the service then refreshes the normal strip.
     */
    fun exitKaomoji(notify: Boolean = true) {
        if (!kaomojiActive) return
        kaomojiActive = false
        setStripItems(
            if (inputMode.isChinese) StripMode.CHINESE else StripMode.QUICKTYPE,
            emptyList(),
        )
        if (notify) listener?.onKaomojiClosed()
    }

    /**
     * Tracks whether the Chinese engine is composing. On the letters page the
     * bottom row follows iOS: Space reads 选定 (commit the first candidate)
     * and Return reads 确认 (commit the typed letters without a newline).
     * Other planes keep their normal labels.
     */
    internal fun setChineseComposing(active: Boolean) {
        val next = active && inputMode.isChinese
        if (chineseComposingActive == next) return
        chineseComposingActive = next
        rebuild()
        applyReturnState()
        invalidate()
    }

    /**
     * Shows the pinyin editor chip above Space. [display] is the
     * apostrophe-separated pinyin and [caretIndex] the offset of the insertion
     * bar inside it; a null or empty [display] hides the chip.
     */
    fun setComposingCaret(display: String?, caretIndex: Int = 0) {
        val next = display?.takeIf { it.isNotEmpty() }
        val split = caretIndex.coerceIn(0, next?.length ?: 0)
        if (composingCaretText == next && composingCaretSplit == split) return
        composingCaretText = next
        composingCaretSplit = split
        invalidate()
    }

    private fun setStripItems(mode: StripMode, list: List<String>) {
        // While the kaomoji picker owns the strip, normal candidate updates
        // must not replace it; exitKaomoji() clears the flag first.
        if (kaomojiActive && mode != StripMode.KAOMOJI) return
        if (mode == StripMode.KAOMOJI) kaomojiActive = true
        stripBaseItems = list
        applyStripItems(mode)
    }

    /**
     * One-line label for the clipboard chip. Newlines would break the single
     * strip line, so they collapse to spaces. The text is kept in full: when
     * it is longer than the bar it simply scrolls, exactly like a normal
     * candidate.
     */
    private fun clipboardPeekLabel(text: String?): String? {
        val raw = text?.replace('\n', ' ')?.replace('\r', ' ')?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val collapsed = raw.replace(Regex("\\s+"), " ")
        return "\uD83D\uDCCB $collapsed"
    }

    private fun canShowClipboardPeek(mode: StripMode): Boolean =
        clipboardPeekText != null &&
            suggestionBarVisible &&
            !isFullPageActive &&
            plane == Plane.LETTERS &&
            punctCandidates.isEmpty() &&
            mode != StripMode.KAOMOJI

    /**
     * Rebuilds [suggestions] from [stripBaseItems] plus the optional clipboard
     * chip. Candidates stay at their original indexes behind the chip;
     * [stripBaseIndex] removes the one-slot offset for listeners.
     */
    private fun applyStripItems(mode: StripMode) {
        val peek = clipboardPeekText.takeIf { canShowClipboardPeek(mode) }
        // The chip takes the whole strip: the base candidates are kept aside
        // and only come back once the chip is dismissed, so the snippet is
        // never mixed with (or scrolled past) normal candidates.
        val effective = if (peek == null) stripBaseItems else listOf(peek)
        val changed = stripMode != mode || suggestions != effective
        if (changed) {
            // Collapse against the old list before replacing it.
            candidates.collapsePanel()
            stripMode = mode
            suggestions = effective
            invalidateCandidateLayouts()
            if (mode == StripMode.QUICKTYPE) {
                quickTypeFade.onSuggestionsChanged(effective)
            } else {
                quickTypeFade.reset()
            }
        }
        clipboardPeekVisible = peek != null
        candidates.onItemsChanged(
            // The chip is not a Chinese candidate: never let it become the
            // highlighted (space-committed) first item.
            selectFirst = mode == StripMode.CHINESE && peek == null,
            changed = changed,
        )
        if (peek != null) {
            // Nothing in the strip is committable while the chip owns it.
            candidates.selectChineseCandidate(-1)
        }
    }

    internal enum class ModalGesture {
        LANGUAGE_MENU,
        ACCENT,
        TRACKPAD,
        PLANE_SWITCH,
        CANDIDATE_PANEL,
    }

    /** True while an exclusive modal gesture owns the keyboard (globe menu, accent bar, or trackpad). */
    internal fun hasExclusiveModalGesture(): Boolean =
        languageMenu.isActive || popupController.accentActive || trackpad.isActive

    /**
     * Cancels every competing touch/gesture controller when a modal gesture
     * takes ownership of the keyboard, preventing stuck Shift/planeSwitch
     * states or background delete-repeat loops under multi-touch.
     */
    internal fun cancelCompetingGestures(
        except: ModalGesture,
        keepPointerId: Int = -1,
    ) {
        if (except != ModalGesture.CANDIDATE_PANEL) candidates.cancelTouch()
        if (except != ModalGesture.LANGUAGE_MENU) languageMenu.cancel()
        if (except != ModalGesture.ACCENT) popupController.dismiss()
        cancelDeleteGestures()
        if (except != ModalGesture.TRACKPAD) {
            trackpad.cancel()
        } else {
            gesture.clearLingeringPresses()
        }
        if (except != ModalGesture.PLANE_SWITCH && except != ModalGesture.ACCENT) {
            planeSwitch.cancel(revert = true)
        }
        if (except != ModalGesture.ACCENT) {
            shift.cancelHold()
            shift.cancelSlide()
            gesture.clearOtherPointers(keepPointerId)
        }
    }

    private fun resetInteractiveState(
        resetCandidateEditor: Boolean,
        revertPlane: Boolean,
        resetTrackpadFade: Boolean,
        detaching: Boolean = false,
    ) {
        when {
            detaching -> {
                quickTypeFade.reset()
                candidates.onDetached()
            }
            resetCandidateEditor -> {
                quickTypeFade.reset()
                candidates.resetForEditor()
            }
            else -> {
                quickTypeFade.clearArm()
                candidates.cancelTouch()
            }
        }
        languageMenu.cancel()
        emojiPage.cancel()
        clipboardPage.cancel()
        gesture.clear()
        planeSwitch.cancel(revert = revertPlane)
        shift.cancelSlide()
        shift.cancelHold()
        cancelDeleteGestures()
        trackpad.cancel()
        if (resetTrackpadFade) trackpadFade.reset()
        popupController.dismiss()
    }

    private fun switchPlane(
        target: Plane,
        exitKaomoji: Boolean = true,
        moreSymbols: Boolean = false,
    ) {
        if (exitKaomoji) exitKaomoji()
        val changed = plane != target
        gesture.clearLingeringPresses()
        popupController.dismissPendingCallout()
        plane = target
        // `更多` opens the extended symbol page; every other transition resets it.
        moreSymbolsActive = moreSymbols && target == Plane.SYMBOLS
        applyReturnState()
        rebuild()
        if (changed && !isFullPageActive) {
            listener?.onPlaneChanged()
        }
    }

    fun cancelTouch() {
        resetInteractiveState(
            resetCandidateEditor = false,
            revertPlane = true,
            resetTrackpadFade = false,
        )
        invalidate()
    }

    /** Shows a lightweight floating capsule toast above the keyboard window. */
    fun showToast(message: String) {
        val popup = toastPopup
            ?: KeyboardToastPopup(this, handler, tuning.animation).also { toastPopup = it }
        popup.show(message, metrics, theme)
    }

    /** Dismisses any visible keyboard capsule toast immediately. */
    fun dismissToast() {
        toastPopup?.dismiss()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        environmentDirty = true
        feedbackController.attach()
        syncBackdrop()
    }

    override fun onDetachedFromWindow() {
        toastPopup?.dismiss()
        resetInteractiveState(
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
        languageMenu.cancel()
        if (isClipboardPageActive) clipboardPage.cancel()
        environmentDirty = true
        applyEnvironment(
            windowWidthPx = if (width > 0) width else environment.windowWidthPx,
            windowLeftPx = environment.windowLeftPx,
        )
        requestLayout()
        invalidate()
        syncBackdrop()
    }

    /**
     * Applies user-adjustable keyboard settings (enabled languages, feedback
     * toggles, portrait/landscape bottom spacing, and key/candidate font
     * scales) in real time. Non-appearance updates skip geometry recomputation.
     */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) syncBackdrop()
    }

    private fun syncBackdrop() {
        if (!settings.colorOSBlurEnabled) {
            // Hide the blur layer again; ColorOSBlur restores the view's original background.
            KeyboardBackdrop.release(this)
            return
        }
        KeyboardBackdrop.sync(this, theme)
    }

    private fun backdropBackgroundAlpha(): Int =
        if (KeyboardBackdrop.isActive(this)) KeyboardBackdrop.SCRIM_ALPHA else 255

    fun setSettings(newSettings: KeyboardSettings) {
        val sanitized = newSettings.sanitized()
        if (settings == sanitized) return
        val appearanceChanged = !settings.hasSameAppearance(sanitized)
        val blurToggled = settings.colorOSBlurEnabled != sanitized.colorOSBlurEnabled
        val layoutChanged = settings.nineKeyEnabled != sanitized.nineKeyEnabled
        settings = sanitized
        feedbackController.updateSettings(sanitized.feedbackSettings)
        // Attach or release the blur layer right away so the toggle feels instant.
        if (blurToggled) syncBackdrop()
        // Nine-key vs QWERTY only changes the letters plane, so it must rebuild
        // even when no appearance metric changed.
        if (layoutChanged) {
            resetNineKeyTap()
            rebuild()
            invalidate()
        }
        if (!appearanceChanged) return
        environmentDirty = true
        applyEnvironment(
            windowWidthPx = if (width > 0) width else environment.windowWidthPx,
            windowLeftPx = environment.windowLeftPx,
        )
        requestLayout()
        invalidate()
    }

    private fun applyEnvironment(
        windowWidthPx: Int,
        windowLeftPx: Float,
    ) {
        val nextEnvironment = KeyboardEnvironment.read(
            context,
            windowWidthPx = windowWidthPx,
            windowLeftPx = windowLeftPx,
            settings = settings,
        )
        environmentDirty = false
        if (nextEnvironment == environment &&
            (isFullPageActive || metrics.suggestionBarVisible == suggestionBarVisible)
        ) {
            return
        }
        val emojiAnchor = if (isEmojiPageActive) emojiPage.currentAnchor() else null
        environment = nextEnvironment
        recomputeMetrics(rebuildKeys = true)
        refreshFullPageLayouts()
        if (emojiAnchor != null) emojiPage.onLayoutChanged(emojiAnchor)
        if (isClipboardPageActive) clipboardPage.onMetricsChanged()
    }

    private fun recomputeMetrics(rebuildKeys: Boolean) {
        metrics = KeyboardMetrics.compute(environment, suggestionBarVisible)
        invalidateCandidateLayouts()
        candidates.onMetricsChanged()
        if (rebuildKeys) rebuild()
    }

    private fun refreshFullPageLayouts() {
        if (isEmojiPageActive) rebuildEmojiLayout() else emojiPageLayout = null
        if (isClipboardPageActive) rebuildClipboardLayout() else clipboardPageLayout = null
    }

    private fun invalidateCandidateLayouts() {
        candidateLayouts.invalidate()
        // Chip x positions depend on the resolved strip metrics and font size.
        pinyinRowLayout = null
        pinyinScrollDirty = true
    }
    /** Draws the T9 readings row that shares the top of the candidate bar. */
    private fun drawPinyinRow(canvas: Canvas, rowHeightPx: Float, contentAlpha: Float) {
        val readings = pinyinReadings
        if (readings.isEmpty()) return
        if (pinyinScrollDirty) showSelectedPinyinReading()
        val layout = pinyinLayout()
        stripPainter.drawPinyinRow(
            canvas = canvas,
            metrics = metrics,
            theme = theme,
            rowHeightPx = rowHeightPx,
            layout = layout,
            readings = readings,
            selectedIndex = selectedPinyinReading,
            pressedIndex = pressedPinyinReading,
            contentAlpha = contentAlpha,
            scrollPx = pinyinRowScrollPx,
        )
    }

    private fun rebuild() {
        val result = ArrayList<KeyRect>()
        for (row in KeyboardLayout.rows(
            plane = plane,
            mode = inputMode,
            layout = metrics.layout,
            nineKey = settings.nineKeyEnabled,
            moreSymbols = moreSymbolsActive,
        )) {
            for (key in row) {
                val drawn = if (isChineseInputState() && key.type == KeyType.SPACE) {
                    key.copy(label = "选定")
                } else {
                    key
                }
                val left = metrics.contentLeftPx + key.xRef * metrics.scaleX
                val right = metrics.contentLeftPx +
                    (key.xRef + key.widthRef) * metrics.scaleX
                val top = metrics.keyAreaTopPx + key.row * metrics.rowPitchPx
                val bottom = top +
                    (key.rowSpan.coerceAtLeast(1) - 1) * metrics.rowPitchPx +
                    metrics.keyHeightPx
                result += KeyRect(drawn, RectF(left, top, right, bottom))
            }
        }

        // The bottom row includes the language (globe) key in the emoji slot;
        // the system draws the home indicator in the accessory area below it.
        keyRects = result
    }

    private fun matchesCachedEnvironment(windowWidthPx: Int): Boolean {
        if (environmentDirty) return false
        if (windowWidthPx != environment.windowWidthPx) return false
        if (!isFullPageActive && metrics.suggestionBarVisible != suggestionBarVisible) return false
        val res = resources
        val rawDensity = res.displayMetrics.density
        val currentDensity = if (rawDensity.isFinite() && rawDensity > 0f) rawDensity else 1f
        if (currentDensity != environment.density) return false
        return when (res.configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> environment.isLandscape
            Configuration.ORIENTATION_PORTRAIT -> !environment.isLandscape
            else -> true
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            environment.displayWidthPx
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        if (!matchesCachedEnvironment(width)) {
            applyEnvironment(
                windowWidthPx = width,
                windowLeftPx = environment.windowLeftPx,
            )
        }
        setMeasuredDimension(
            width,
            if (isFullPageActive) {
                metrics.emojiPage.totalHeightPx
            } else {
                metrics.totalHeightPx
            },
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (languageMenu.isActive) languageMenu.cancel()
        getLocationOnScreen(screenLocation)
        val screenLeft = screenLocation[0].toFloat()
        if (w > 0 && (w != metrics.widthPx || screenLeft != environment.windowLeftPx)) {
            popupController.dismiss()
            toastPopup?.dismiss()
            applyEnvironment(
                windowWidthPx = w,
                windowLeftPx = screenLeft,
            )
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        when (activePage) {
            KeyboardPage.EMOJI -> {
                if (emojiPageLayout == null) rebuildEmojiLayout()
                val layout = emojiPageLayout ?: return
                val chinese = inputMode.isChinese
                emojiPainter.draw(
                    canvas = canvas,
                    metrics = metrics.emojiPage,
                    theme = theme,
                    layout = layout,
                    scrollPx = emojiPage.scrollPx,
                    activeCategory = emojiPage.activeCategory(),
                    pressedHit = emojiPage.pressedHit,
                    emptyHistoryLabel = emojiPage.emptyHistoryLabel(chinese),
                    returnPressed = emojiPage.isReturnPressed,
                    deletePressed = emojiPage.isDeletePressed,
                    backgroundAlpha = backdropBackgroundAlpha(),
                )
                return
            }
            KeyboardPage.CLIPBOARD -> {
                if (clipboardPageLayout == null) rebuildClipboardLayout()
                val layout = clipboardPageLayout ?: return
                clipboardPage.fillRenderState(
                    state = clipboardRenderState,
                    layout = layout,
                    chinese = inputMode.isChinese,
                )
                clipboardPainter.draw(
                    canvas = canvas,
                    keyboardMetrics = metrics,
                    theme = theme,
                    layout = layout,
                    state = clipboardRenderState,
                    backgroundAlpha = backdropBackgroundAlpha(),
                )
                return
            }
            null -> Unit
        }
        canvas.drawColor(
            if (KeyboardBackdrop.isActive(this)) {
                KeyboardBackdrop.scrim(theme.background)
            } else {
                theme.background
            },
        )

        if (candidates.chinesePanelExpanded &&
            candidateLayouts.isPanelStrip(suggestionBarVisible, stripMode) &&
            suggestions.isNotEmpty()
        ) {
            if (candidateLayouts.panelLayout == null) {
                candidateLayouts.rebuildPanel(metrics, suggestionBarVisible, stripMode, suggestions)
            }
            val layout = candidateLayouts.panelLayout
            if (layout != null) {
                panelPainter.draw(
                    canvas = canvas,
                    metrics = metrics,
                    theme = theme,
                    layout = layout,
                    selectedIndex = candidates.selectedChineseCandidate,
                    pressedIndex = candidates.chinesePanelPressedIndex,
                    scrollPx = candidates.chinesePanelScrollPx,
                    progress = candidates.chinesePanelProgress,
                    closing = candidates.chinesePanelClosing,
                    chevronPressed = candidates.chinesePanelChevronPressed,
                    backgroundAlpha = backdropBackgroundAlpha(),
                )
            }
        } else {
            if (suggestionBarVisible) {
                val pinyinRowHeight = pinyinRowHeightPx()
                val barHeight = metrics.suggestionBarHeightPx - pinyinRowHeight
                if (barHeight > 0f) {
                    val stripContentAlpha = 1f - trackpadFade.progress.coerceIn(0f, 1f)
                    // T9 readings keep their own line; the candidates use what
                    // is left of the bar underneath them.
                    if (pinyinRowHeight > 0f) {
                        drawPinyinRow(
                            canvas = canvas,
                            rowHeightPx = pinyinRowHeight,
                            contentAlpha = stripContentAlpha,
                        )
                        canvas.save()
                        canvas.translate(0f, pinyinRowHeight)
                    }
                    // A Chinese candidate strip or the kaomoji list: both use
                    // the same scrollable strip and expandable panel layout.
                    // A parked clipboard snippet owns the strip: it is drawn
                    // alone and centered, and no normal candidate is shown
                    // while it is up.
                    if (clipboardPeekVisible) {
                        val chip = clipboardChipBounds(candidates.stripScrollPx, barHeight)
                        if (chip != null) {
                            stripPainter.drawClipboardPeek(
                                canvas = canvas,
                                metrics = metrics,
                                theme = theme,
                                barHeight = barHeight,
                                label = clipboardPeekText.orEmpty(),
                                left = chip.left,
                                width = chip.width(),
                                chinese = stripMode.isScrollable,
                                pressed = candidates.pressedSuggestion == 0,
                                contentAlpha = stripContentAlpha,
                            )
                        }
                    } else if (stripMode.isScrollable) {
                        stripPainter.drawChineseStrip(
                            canvas = canvas,
                            metrics = metrics,
                            theme = theme,
                            barHeight = barHeight,
                            layout = candidateLayouts.stripLayout(metrics, stripMode, suggestions),
                            suggestions = suggestions,
                            selectedIndex = candidates.selectedChineseCandidate,
                            pressedIndex = candidates.pressedSuggestion,
                            scrollPx = candidates.stripScrollPx,
                            chevronPressed = candidates.chineseExpandPressed,
                            contentAlpha = stripContentAlpha,
                        )
                    } else {
                        stripPainter.drawQuickType(
                            canvas = canvas,
                            metrics = metrics,
                            theme = theme,
                            barHeight = barHeight,
                            suggestions = suggestions,
                            pressedIndex = candidates.pressedSuggestion,
                            previousSuggestions = quickTypeFade.previousSuggestions,
                            fadeSnappedSlot = quickTypeFade.snappedSlot,
                            fadeProgress = quickTypeFade.progress,
                            contentAlpha = stripContentAlpha,
                        )
                    }
                    if (pinyinRowHeight > 0f) canvas.restore()
                }
}
            keyRenderState.apply {
                shiftState = this@KeyboardView.shiftState
                plane = this@KeyboardView.plane
                returnLabel = this@KeyboardView.returnLabel
                returnActive = this@KeyboardView.returnActive
                returnAction = this@KeyboardView.returnAction
                trackpadContentFade = trackpadFade.progress
                calloutKey = popupController.calloutKey
                accentKey = popupController.accentKey
                accentActive = popupController.accentActive
            }
            keyPainter.drawKeys(
                canvas = canvas,
                keys = keyRects,
                metrics = metrics,
                theme = theme,
                state = keyRenderState,
            )
        }

        // The hold bubble floats above the key caps, so it is painted after
        // the keys rather than inside the key painter.
        if (deleteHold.isBubbleVisible && deleteHold.writeAnchor(deleteHoldAnchorRect)) {
            deleteHoldPainter.draw(
                canvas = canvas,
                metrics = metrics,
                theme = theme,
                anchor = deleteHoldAnchorRect,
                action = deleteHold.action,
            )
        }

        // The pinyin editor floats above Space while an unfinished buffer has
        // an insertion point inside it. It is painted after the keys so the
        // marked text stays visible over the row underneath.
        val caretText = composingCaretText
        if (caretText != null) {
            val spaceRect = keyRects.firstOrNull { it.key.type == KeyType.SPACE }?.rect
            if (spaceRect != null) {
                composingCaretAnchorRect.set(spaceRect)
                composingCaretPainter.draw(
                    canvas = canvas,
                    metrics = metrics,
                    theme = theme,
                    anchor = composingCaretAnchorRect,
                    text = caretText,
                    caretIndex = composingCaretSplit,
                )
            }
        }
    }

    /** Visible for the touch tests; the panel is internal UI state. */
    internal fun chinesePanelCellRectForTest(index: Int): RectF? {
        if (!candidates.chinesePanelExpanded) return null
        if (candidateLayouts.panelLayout == null) {
            candidateLayouts.rebuildPanel(metrics, suggestionBarVisible, stripMode, suggestions)
        }
        return candidateLayouts.panelCellRect(index, candidates.chinesePanelScrollPx)
    }

    internal fun chinesePanelHeaderHeightForTest(): Float =
        candidateLayouts.panelHeaderHeightPx(metrics)

    /** Visible to the touch tests; the panel is internal UI state. */
    internal fun isChinesePanelExpanded(): Boolean = candidates.chinesePanelExpanded

    internal fun isAccentMenuActiveForTest(): Boolean = popupController.accentActive

    internal fun isLanguageMenuActiveForTest(): Boolean = languageMenu.isActive

    internal fun returnLabelForTest(): String? = returnLabel

    internal fun returnActiveForTest(): Boolean = returnActive

    internal fun returnActionForTest(): Boolean = returnAction

    internal fun isQuickTypeFadeActiveForTest(): Boolean = quickTypeFade.isActive

    internal fun trackpadFadeProgressForTest(): Float = trackpadFade.progress

    internal fun onTrackpadEnded() {
        listener?.onTrackpadEnded()
    }

    internal fun dispatchQuickTypeSuggestion(index: Int) {
        if (hasClipboardPeek && index == 0) {
            listener?.onClipboardPeekSelected()
            return
        }
        quickTypeFade.armSelection(index, suggestions)
        listener?.onSuggestion(stripBaseIndex(index))
    }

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

    internal fun commitAccentText(text: String, baseKey: String = "") {
        val shouldReturn = plane != Plane.LETTERS &&
            PlaneJumpRules.charReturnsToLetters(inputMode, baseKey)
        listener?.onAccentChar(text)
        // A bubble pick counts as choosing the mark: drop the picker so the
        // strip goes back to the normal Chinese candidates.
        dismissPunctCandidates()
        if (shouldReturn) returnToLetters()
        shift.onCharCommitted()
    }

    /**
     * Commits the open accent menu for [pointerId] and returns true when one
     * was active. Shared by plain key presses and the temporary Shift / plane
     * switch slides, which own the pointer before they reach the key up path.
     */
    internal fun commitAccentIfActive(pointerId: Int): Boolean {
        if (!popupController.isAccentActiveFor(pointerId)) return false
        val baseKey = popupController.accentKey?.let { labelOf(it.key) } ?: ""
        val text = popupController.accentCommitText(baseKey)
        popupController.dismiss()
        if (text.isNotEmpty()) commitAccentText(text, baseKey)
        invalidate()
        return true
    }

    /**
     * The accent timer may only open while the finger still holds the key it
     * was scheduled for. Plane-switch slides track their target outside the
     * gesture coordinator, so both owners are checked.
     */
    private fun isPointerOnKeyForAccent(pointerId: Int, key: KeyRect): Boolean {
        if (gesture.isPressedBy(pointerId, key)) return true
        if (pointerId == planeSwitch.activePointerId) {
            return keyRects.getOrNull(planeSwitch.targetKeyIndex)?.key?.id == key.key.id
        }
        return false
    }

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

    private fun isKeyPressed(item: KeyRect): Boolean {
        if (item === keyRects.getOrNull(planeSwitch.targetKeyIndex) &&
            (
                item.key.type == KeyType.CHAR ||
                    item.key.type == KeyType.SPACE ||
                    item.key.type == KeyType.KAOMOJI
                )
        ) {
            return true
        }
        return gesture.isPressed(item)
    }

    internal fun labelOf(key: KeySpec): String =
        KeyLabels.labelOf(key, plane, shiftState)

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (activePage) {
            KeyboardPage.EMOJI -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                return emojiPage.onTouchEvent(event)
            }
            KeyboardPage.CLIPBOARD -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                return clipboardPage.onTouchEvent(event)
            }
            null -> Unit
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN,
            -> {
                // While a modal gesture owns the keyboard, other fingers must
                // not press keys, touch the candidate strip, or replace popups.
                if (hasExclusiveModalGesture()) {
                    return true
                }
                if (candidates.onTouchEvent(event)) return true
                if (planeSwitch.isSliding) return true
                gesture.onPointerDown(event, event.actionIndex)
            }

            MotionEvent.ACTION_MOVE -> {
                if (candidates.chinesePanelExpanded) {
                    candidates.onTouchEvent(event)
                } else {
                    // Collapsed strip touch tracks its own pointer without
                    // starving concurrent key gestures on other fingers.
                    candidates.onTouchEvent(event)
                    gesture.onMove(event)
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                if (candidates.onTouchEvent(event)) return true
                gesture.onPointerUp(event, event.actionIndex)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                val wasTrackpad = trackpad.isActive
                cancelTouch()
                if (wasTrackpad) onTrackpadEnded()
            }
        }
        return true
    }

    /**
     * Multi-tap bookkeeping for the nine-key grid: the id of the digit key that
     * is currently cycling, its letter index and the time of the last tap.
     */
    private var nineKeyTapId: String? = null
    private var nineKeyTapCycle = 0
    private var nineKeyTapAt = 0L

    /** True while the nine-key grid replaces the QWERTY letters plane. */
    internal val isNineKeyActive: Boolean
        get() = settings.nineKeyEnabled && inputMode.isChinese

    /** Drops the pending multi-tap so the next digit tap starts at its first letter. */
    internal fun resetNineKeyTap() {
        nineKeyTapId = null
        nineKeyTapCycle = 0
        nineKeyTapAt = 0L
    }

    /**
     * Commits the next letter of [key]'s multi-tap group. A second tap on the
     * same digit inside the tap window replaces the previous letter (delete +
     * insert) so one tap group always leaves exactly one letter in the editor.
     */
    private fun commitNineKey(key: KeySpec) {
        val letters = key.chars
        if (letters.isEmpty()) return
        if (inputMode.isChinese) {
            // Nine-key Chinese: the digit feeds the T9 expander, which turns the
            // whole digit buffer into pinyin spellings and candidates.
            resetNineKeyTap()
            listener?.onT9Digit(key.id.substringAfter(':'))
            return
        }
        val now = SystemClock.uptimeMillis()
        val repeated = key.id == nineKeyTapId && now - nineKeyTapAt <= NINE_KEY_TAP_MS
        nineKeyTapCycle = if (repeated) (nineKeyTapCycle + 1) % letters.size else 0
        nineKeyTapId = key.id
        nineKeyTapAt = now
        if (repeated) listener?.onDelete()
        listener?.onChar(letters[nineKeyTapCycle])
        shift.onCharCommitted()
    }
    /**
     * Commits the next mark of a multi-tap key and mirrors the run into the
     * readings row, so the same variants can also be picked with a tap.
     */
    private fun commitTapChars(key: KeySpec) {
        val chars = key.tapChars
        if (chars.isEmpty()) return
        val result = multiTap.tap(key.id, chars.size, SystemClock.uptimeMillis())
        if (result.repeated) listener?.onDelete()
        listener?.onChar(chars[result.index])
        showPunctCandidates(chars, result.index)
        shift.onCharCommitted()
    }

    internal fun performKey(item: KeyRect, pendingChar: String? = null) {
        val key = item.key
        // Any other key ends the multi-tap run so a later digit tap cannot
        // delete committed candidates, spaces or returns.
        if (key.type != KeyType.NINE_KEY) resetNineKeyTap()
        if (key.tapChars.size <= 1) {
            // Leaving a multi-tap key drops its variant row and tap run.
            dismissPunctCandidates()
        }
        when (key.type) {
            KeyType.NINE_KEY -> commitNineKey(key)
            KeyType.T9_PINYIN -> listener?.onT9NextSpelling()
            KeyType.EMOJI_PAGE -> listener?.onEmojiMenuSelected()
            KeyType.KEYBOARD_STYLE -> listener?.onNineKeyToggle()
            KeyType.CHAR -> {
                if (key.tapChars.size > 1) {
                    commitTapChars(key)
                    invalidate()
                    return
                }
                val text = pendingChar ?: labelOf(key)
                val shouldReturn = plane != Plane.LETTERS &&
                    PlaneJumpRules.charReturnsToLetters(inputMode, text)
                listener?.onChar(text)
                if (shouldReturn) returnToLetters()
                // One-shot shift; the service may re-enable it for a new sentence.
                shift.onCharCommitted()
            }
            KeyType.SHIFT -> Unit // handled by ShiftController
            KeyType.DELETE -> listener?.onDelete()
            KeyType.SPACE -> {
                val shouldReturn = plane != Plane.LETTERS &&
                    PlaneJumpRules.spaceReturnsToLetters(inputMode)
                listener?.onSpace()
                if (shouldReturn) returnToLetters()
            }
            KeyType.RETURN -> listener?.onReturn()
            KeyType.SWITCH_NUMBERS -> switchPlane(Plane.NUMBERS)
            KeyType.SWITCH_SYMBOLS -> switchPlane(
                Plane.SYMBOLS,
                moreSymbols = key.id == MORE_SYMBOLS_KEY,
            )
            KeyType.SWITCH_ALPHA -> switchPlane(Plane.LETTERS)
            KeyType.LANGUAGE -> listener?.onLanguageSwitch()
            KeyType.KAOMOJI -> {
                listener?.onKaomoji()
                returnToLetters()
            }
        }
        invalidate()
    }

    /**
     * Returns from a numbers/symbols plane to the letters plane after an
     * auto-returning key, invalidating any held plane-switch chord so lifting
     * the switch finger later is a no-op.
     */
    private fun returnToLetters() {
        planeSwitch.cancel(revert = false)
        switchPlane(Plane.LETTERS, exitKaomoji = false)
    }

    /**
     * Never returns null inside the key area: a touch in the visual gap between
     * keys is assigned to the nearest key, so the whole key area is reachable.
     * The bottom accessory area keeps its system touch targets.
     */
    internal fun findKey(x: Float, y: Float): KeyRect? {
        for (item in keyRects) {
            if (item.rect.contains(x, y)) return item
        }

        val keyAreaBottom = metrics.keyAreaTopPx + metrics.keyAreaHeightPx
        if (y < metrics.keyAreaTopPx || y > keyAreaBottom) return null

        var best: KeyRect? = null
        var bestDistance = Float.MAX_VALUE
        for (item in keyRects) {
            val dx = when {
                x < item.rect.left -> item.rect.left - x
                x > item.rect.right -> x - item.rect.right
                else -> 0f
            }
            val dy = when {
                y < item.rect.top -> item.rect.top - y
                y > item.rect.bottom -> y - item.rect.bottom
                else -> 0f
            }
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = item
            }
        }
        return best
    }

    /** Direct hit-test access for the instrumentation tests. */
    internal fun findKeyForTest(x: Float, y: Float): KeyRect? = findKey(x, y)

    /** Maps a plane-switch modifier key type to its target [Plane]. */
    internal fun planeForSwitch(type: KeyType): Plane? = when (type) {
        KeyType.SWITCH_NUMBERS -> Plane.NUMBERS
        KeyType.SWITCH_SYMBOLS -> Plane.SYMBOLS
        KeyType.SWITCH_ALPHA -> Plane.LETTERS
        else -> null
    }

    private inner class ShiftHost : ShiftController.Host {
        override fun onStateChanged(state: ShiftState) {
            this@KeyboardView.invalidate()
            listener?.onShiftStateChanged()
        }

        override fun invalidate() {
            this@KeyboardView.invalidate()
        }

        override fun onSyllableBreak() {
            listener?.onSyllableBreak()
        }
    }

    private inner class PlaneSwitchHost : PlaneSwitchController.Host {
        override val moveSlopPx: Float
            get() = this@KeyboardView.moveSlopPx

        override val currentPlane: Plane
            get() = this@KeyboardView.plane

        override fun keyIndexAt(x: Float, y: Float): Int {
            val key = findKey(x, y) ?: return -1
            return keyRects.indexOfFirst { it === key }
        }

        override fun keyTypeAt(index: Int): KeyType =
            keyRects.getOrNull(index)?.key?.type ?: KeyType.SHIFT

        override fun dismissPopup() {
            popupController.dismiss()
        }

        override fun setPlane(plane: Plane, keyId: String?) {
            // `更多` switches plane on touch-down, so the key id has to travel
            // with the plane change or the plain symbol page wins.
            switchPlane(plane, moreSymbols = keyId == MORE_SYMBOLS_KEY)
        }

        override fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float) {
            val item = keyRects.getOrNull(keyIndex) ?: return
            this@KeyboardView.previewCharKey(pointerId, item, x, y)
        }

        override fun clearPreview(pointerId: Int) {
            this@KeyboardView.popupController.clearPreview(pointerId)
        }

        override fun performKey(keyIndex: Int) {
            val item = keyRects.getOrNull(keyIndex) ?: return
            this@KeyboardView.performKey(item)
        }

        override fun invalidate() {
            this@KeyboardView.invalidate()
        }
    }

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

    internal fun createDeleteRepeatHost(
        feedbackEvent: FeedbackEvent = FeedbackEvent.KEY_DELETE,
    ): DeleteRepeatController.Host =
        object : DeleteRepeatController.Host {
            override fun postDelayed(runnable: Runnable, delayMs: Long) {
                handler.postDelayed(runnable, delayMs)
            }

            override fun removeCallbacks(runnable: Runnable) {
                handler.removeCallbacks(runnable)
            }

            override fun onDelete(): Boolean = listener?.onDelete() == true

            override fun onHoldStarted() {
                revealDeleteHold()
            }

            override fun feedback() {
                feedbackController.trigger(feedbackEvent)
            }

            override fun invalidate() {
                this@KeyboardView.invalidate()
            }
        }

    private inner class SpaceTrackpadHost : SpaceTrackpadController.Host {
        override val stepPx: Float
            get() {
                val stepPt = if (environment.isLandscape) {
                    tuning.gestures.landscapeTrackpadStepPt
                } else {
                    tuning.gestures.portraitTrackpadStepPt
                }
                return metrics.appearance.visualPtPx * stepPt
            }

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            handler.postDelayed(runnable, delayMs)
        }

        override fun removeCallbacks(runnable: Runnable) {
            handler.removeCallbacks(runnable)
        }

        override fun setActive(active: Boolean) {
            if (active) {
                cancelCompetingGestures(
                    except = ModalGesture.TRACKPAD,
                    keepPointerId = trackpad.activePointerId,
                )
            }
            trackpadFade.animateTo(if (active) 1f else 0f)
        }

        override fun moveCursor(direction: Int) {
            listener?.onMoveCursor(direction)
        }

        override fun feedback() {
            feedbackController.trigger(FeedbackEvent.LONG_PRESS_OPEN)
        }

        override fun invalidate() {
            this@KeyboardView.invalidate()
        }
    }
}
