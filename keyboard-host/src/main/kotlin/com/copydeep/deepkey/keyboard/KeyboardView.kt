package com.copydeep.deepkey.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.RectF
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.annotation.VisibleForTesting
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.EmojiCategory
import com.copydeep.deepkey.core.model.EmojiData
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.KeyboardPackDescriptor
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.core.spi.ClipboardViewGateway
import com.copydeep.deepkey.core.spi.GlobalImeEvent
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.PackCustomEvent
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.core.spi.PackSurfaceState
import com.copydeep.deepkey.core.spi.PageSwitchRequest
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.candidate.CandidateLayoutStore
import com.copydeep.deepkey.keyboard.candidate.CandidateTouchController
import com.copydeep.deepkey.keyboard.candidate.QuickTypeFadeController
import com.copydeep.deepkey.keyboard.candidate.StripMode
import com.copydeep.deepkey.keyboard.clipboard.CapsuleHostSurface
import com.copydeep.deepkey.keyboard.clipboard.ClipboardFullPage
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageController
import com.copydeep.deepkey.keyboard.clipboard.ClipboardPageLayout
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.core.KeySoundPlayerFactory
import com.copydeep.deepkey.keyboard.core.KeySoundPlayers
import com.copydeep.deepkey.keyboard.core.KeyboardFeedback
import com.copydeep.deepkey.keyboard.core.SpaceHintController
import com.copydeep.deepkey.keyboard.core.TrackpadFadeAnimator
import com.copydeep.deepkey.keyboard.emoji.EmojiFullPage
import com.copydeep.deepkey.keyboard.emoji.EmojiPageController
import com.copydeep.deepkey.keyboard.emoji.EmojiPageLayout
import com.copydeep.deepkey.keyboard.fullpage.FullPageGlobePolicy
import com.copydeep.deepkey.keyboard.fullpage.FullPageHost
import com.copydeep.deepkey.keyboard.gesture.DeleteHoldController
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import com.copydeep.deepkey.keyboard.gesture.KeyGestureCoordinator
import com.copydeep.deepkey.keyboard.gesture.ModalGesture
import com.copydeep.deepkey.keyboard.gesture.PlaneSwitchController
import com.copydeep.deepkey.keyboard.gesture.ShiftController
import com.copydeep.deepkey.keyboard.gesture.SpaceTrackpadController
import com.copydeep.deepkey.keyboard.kit.QwertyGridKit
import com.copydeep.deepkey.keyboard.kit.QwertySymbolKit
import com.copydeep.deepkey.keyboard.overlay.SharedOverlayHost
import com.copydeep.deepkey.keyboard.pack.HostKeyboardPack
import com.copydeep.deepkey.keyboard.pack.HostKeyboardPackRegistry
import com.copydeep.deepkey.keyboard.pack.HostPageBuildContext
import com.copydeep.deepkey.keyboard.pack.PackAuxiliaryPanelFacet
import com.copydeep.deepkey.keyboard.pack.PackGridGestureFacet
import com.copydeep.deepkey.keyboard.pack.PackLayoutFacet
import com.copydeep.deepkey.keyboard.pack.PackRenderFacet
import com.copydeep.deepkey.keyboard.pack.PackSurfaceExtension
import com.copydeep.deepkey.keyboard.pack.PackSurfaceHost
import com.copydeep.deepkey.keyboard.popup.KeyboardToastPopup
import com.copydeep.deepkey.keyboard.popup.LanguageMenuController
import com.copydeep.deepkey.keyboard.popup.PopupController
import com.copydeep.deepkey.keyboard.render.KeyLabels
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyboardPaints
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/** Fraction of a key's height the delete finger must travel to pick a hold action. */
private const val DELETE_HOLD_SLIDE_RATIO = 0.75f

/**
 * Single-Canvas microkernel keyboard host view. Completely pack-agnostic:
 * concrete keyboard packs (`:packs:en-qwerty`, `:packs:zh-qwerty`,
 * `:packs:zh-t9`, or custom third-party packs) plug in via
 * [HostKeyboardPackRegistry] and optional [PackSurfaceExtension].
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    val tuning: KeyboardTuning = KeyboardTuning.Default,
    soundPlayerFactory: KeySoundPlayerFactory = KeySoundPlayers::createDefault,
    packRegistry: HostKeyboardPackRegistry = HostKeyboardPackRegistry(listOf(FallbackAsciiPack)),
    initialPackId: KeyboardPackId? = null,
    initialSettings: KeyboardSettings = KeyboardSettings.Default,
    initialTheme: KeyboardTheme? = null,
) : View(context, attrs), ClipboardViewGateway, CapsuleHostSurface {

    /**
     * Unified two-channel event listener separating pack-specific input events
     * ([PackKeyEvent]) from pack-independent host/full-page events ([GlobalImeEvent]).
     */
    interface Listener {
        fun onPackEvent(event: PackKeyEvent): Boolean = false
        fun onGlobalEvent(event: GlobalImeEvent) {}
    }

    var listener: Listener? = null
    /** Invoked right before showing a floating capsule toast so co-located overlays can yield. */
    var onBeforeShowToast: (() -> Unit)? = null
    /** Invoked when window width or screen cutout offset updates [metrics] without a parent relayout. */
    var onMetricsUpdated: (() -> Unit)? = null

    /** Invoked when the user expands or scrolls near the tail of Chinese candidates for lazy pagination. */
    var onExpandCandidatesRequested: (() -> Unit)? = null

    var theme: KeyboardTheme = initialTheme ?: KeyboardTheme.from(context)
        set(value) {
            if (field == value) return
            field = value
            touch.syncPackOverlay()
            syncBackdrop()
            invalidate()
        }

    private var registry: HostKeyboardPackRegistry = packRegistry
    private val packExtensions = HashMap<KeyboardPackId, PackSurfaceExtension?>()

    var activePack: HostKeyboardPack = initialPackId?.let(packRegistry::packOf) ?: packRegistry.defaultPack()
        private set

    val activePackId: KeyboardPackId
        get() = activePack.id

    var activePackExtension: PackSurfaceExtension? = null
        private set

    internal val activeLayoutFacet: PackLayoutFacet? get() = activePackExtension
    internal val activeAuxiliaryFacet: PackAuxiliaryPanelFacet? get() = activePackExtension
    internal val activeGridGestureFacet: PackGridGestureFacet? get() = activePackExtension
    internal val activeRenderFacet: PackRenderFacet? get() = activePackExtension

    var pageId: KeyPageId = activePack.defaultPageId
        private set

    val plane: Plane
        get() = activePack.effectivePlane(pageId)

    /** Whether the current editor allows Chinese composing (gates symbol/return fallbacks). */
    internal var chineseInputAllowed: Boolean = true
        private set

    /**
     * Whether the IME's drag cursor owns space-trackpad drags for the focused
     * editor. The IME clears it when that editor does not support the API34
     * text bounds the cursor needs; trackpad drags then fall back to the
     * built-in step-by-step cursor movement.
     */
    var trackpadCursorEnabled: Boolean = true

    private var editorFieldConfig: KeyboardFieldConfig = KeyboardFieldConfig.Default

    internal val geometry = KeyboardGeometryStore(this, initialSettings)
    internal val strip = KeyboardStripState(this)
    private val renderer = KeyboardCanvasRenderer(this)
    private val touch = KeyboardTouchHost(this)

    internal val candidateLayouts = CandidateLayoutStore(renderer.paints)
    internal val handler = Handler(Looper.getMainLooper())
    internal val overlayHost = SharedOverlayHost(this)

    internal val emojiFullPage = EmojiFullPage(
        paints = renderer.paints,
        hostView = this,
        handler = handler,
        tuning = tuning,
        metricsProvider = { metrics },
        moveSlopPxProvider = { moveSlopPx },
        createDeleteRepeatHost = ::createDeleteRepeatHost,
        feedback = ::feedback,
        invalidate = ::invalidate,
        onEmojiSelected = { emoji -> listener?.onGlobalEvent(GlobalImeEvent.EmojiSelected(emoji)) },
        onCloseRequested = { closeEmojiPage() },
        fullscreenStripProvider = { geometry.showsFullscreen26BottomStrip() },
        onSwitchKeyboard = { onFullPageGlobe(FullPageId.EMOJI) },
        onHideKeyboard = { listener?.onGlobalEvent(GlobalImeEvent.HideKeyboard) },
    )
    internal val clipboardFullPage = ClipboardFullPage(
        paints = renderer.paints,
        hostView = this,
        overlayHost = overlayHost,
        handler = handler,
        tuning = tuning,
        metricsProvider = { metrics },
        themeProvider = { theme },
        moveSlopPxProvider = { moveSlopPx },
        languageTagProvider = { chromeLanguageTag },
        feedback = ::feedback,
        invalidate = ::invalidate,
        onEntrySelected = { text -> listener?.onGlobalEvent(GlobalImeEvent.ClipboardEntrySelected(text)) },
        onClearTab = { tab -> listener?.onGlobalEvent(GlobalImeEvent.ClipboardClear(tab)) },
        onDeleteItem = { tab, text -> listener?.onGlobalEvent(GlobalImeEvent.ClipboardDelete(tab, text)) },
        onFavoriteItem = { text -> listener?.onGlobalEvent(GlobalImeEvent.ClipboardFavorite(text)) },
        onMoveFavoriteItem = { text, delta -> listener?.onGlobalEvent(GlobalImeEvent.ClipboardMoveFavorite(text, delta)) },
        onCloseRequested = { closeClipboardPage() },
        fullscreenStripProvider = { geometry.showsFullscreen26BottomStrip() },
        onSwitchKeyboard = { onFullPageGlobe(FullPageId.CLIPBOARD) },
        onHideKeyboard = { listener?.onGlobalEvent(GlobalImeEvent.HideKeyboard) },
    )
    internal val fullPageHost = FullPageHost(listOf(emojiFullPage, clipboardFullPage))

    @get:VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    val emojiPage: EmojiPageController get() = emojiFullPage.controller

    @get:VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    val clipboardPage: ClipboardPageController get() = clipboardFullPage.controller

    internal val activePage: KeyboardPage? get() = fullPageHost.activePageId

    internal val gesture = KeyGestureCoordinator(touch.createKeyGestureHost())
    internal val languageMenu = LanguageMenuController(
        host = touch.createLanguageMenuHost(),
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
    @get:VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    val candidates = CandidateTouchController(touch.createCandidateHost())

    @get:VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    val quickTypeFade = QuickTypeFadeController(
        selectionDurationMs = tuning.animation.quickTypeFadeMs,
        typingDurationMs = tuning.animation.quickTypeTypingFadeMs,
        invalidate = ::invalidate,
    )
    internal val shift = ShiftController(
        touch.createShiftHost(),
        { SystemClock.uptimeMillis() },
        tuning.gestures.shiftDoubleTapMs,
        tuning.gestures.longPressMs,
    )
    @get:VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    val planeSwitch = PlaneSwitchController(touch.createPlaneSwitchHost())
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
    internal val spaceHint = SpaceHintController(
        holdMs = tuning.animation.spaceHintHoldMs,
        fadeOutMs = tuning.animation.spaceHintFadeOutMs,
        gapMs = tuning.animation.spaceHintGapMs,
        fadeInMs = tuning.animation.spaceHintFadeInMs,
        handler = handler,
        invalidate = ::invalidate,
    )
    private val feedbackController = run {
        val audioManager = context.getSystemService(AudioManager::class.java)
        KeyboardFeedback(
            view = this,
            audioManager = audioManager,
            soundPlayer = soundPlayerFactory(context, audioManager),
        )
    }
    private var toastPopup: KeyboardToastPopup? = null
    @get:VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    val popupController = PopupController(
        overlayHost = overlayHost,
        tuning = tuning,
        feedback = ::feedback,
        invalidate = { invalidate() },
        isKeyStillPressed = touch::isPointerOnKeyForAccent,
        canOpenAccent = { !hasExclusiveModalGesture() && !candidates.chinesePanelExpanded },
        onAccentOpened = { pointerId ->
            cancelCompetingGestures(
                except = ModalGesture.ACCENT,
                keepPointerId = pointerId,
            )
        },
        resolveCurrentKey = { keyId -> geometry.keyRects.firstOrNull { it.key.id == keyId } },
        currentMetrics = { metrics },
        currentTheme = { theme },
        handler = handler,
    )

    private val packSurfaceHost = object : PackSurfaceHost {
        override val hostView: View get() = this@KeyboardView
        override val handler: Handler get() = this@KeyboardView.handler
        override val tuning: KeyboardTuning get() = this@KeyboardView.tuning
        override val paints: KeyboardPaints get() = renderer.paints
        override val overlayHost: SharedOverlayHost get() = this@KeyboardView.overlayHost
        override val environment: KeyboardEnvironment get() = geometry.environment
        override val metrics: KeyboardMetrics get() = this@KeyboardView.metrics
        override val theme: KeyboardTheme get() = this@KeyboardView.theme
        override val moveSlopPx: Float get() = this@KeyboardView.moveSlopPx
        override val suggestionBarVisible: Boolean get() = this@KeyboardView.suggestionBarVisible
        override val stripMode: StripMode get() = this@KeyboardView.stripMode
        override val suggestions: List<String> get() = this@KeyboardView.suggestions
        override val selectedChineseCandidate: Int get() = candidates.selectedChineseCandidate
        override val trackpadFadeProgress: Float get() = this@KeyboardView.trackpadFadeProgress
        override val isFullPageActive: Boolean get() = this@KeyboardView.isFullPageActive
        override val currentPageId: KeyPageId get() = this@KeyboardView.pageId
        override val isChinesePanelExpanded: Boolean get() = candidates.chinesePanelExpanded
        override val isPlaneSwitchActive: Boolean get() = planeSwitch.isActive
        override val planeSwitchActivePointerId: Int get() = planeSwitch.activePointerId
        override val planeSwitchMode: PlaneSwitchController.Mode? get() = planeSwitch.mode
        override val planeSwitchTargetKeyId: String?
            get() = geometry.keyRects.getOrNull(planeSwitch.targetKeyIndex)?.key?.id

        override fun hasExclusiveModalGesture(): Boolean = this@KeyboardView.hasExclusiveModalGesture()
        override fun cancelCompetingGestures(except: ModalGesture, keepPointerId: Int) =
            this@KeyboardView.cancelCompetingGestures(except, keepPointerId)
        override fun onPlaneSwitchChordInteraction() = planeSwitch.onChordInteraction()
        override fun preserveExpandedPanelOnNextUpdate() {
            strip.preserveExpandedPanelOnNextUpdate = true
        }
        override fun requestMoreCandidates() = strip.requestCandidateExpansion()
        override fun dispatchStripCandidate(index: Int) = strip.dispatchPackCandidate(index)
        override fun emitPackCustomEvent(payload: PackCustomEvent) {
            listener?.onPackEvent(PackKeyEvent.Custom(payload))
        }
        override fun emitChar(text: String) {
            listener?.onPackEvent(PackKeyEvent.CharTap(text, tapHint = null))
        }
        override fun feedback(event: FeedbackEvent) = this@KeyboardView.feedback(event)
        override fun invalidate() = this@KeyboardView.invalidate()
    }

    val shiftState: ShiftState get() = shift.state
    val isKaomojiActive: Boolean get() = strip.kaomojiActive
    internal val hasClipboardPeek: Boolean get() = strip.hasClipboardPeek
    val isTrackpadActive: Boolean get() = trackpad.isActive
    val isDeleteRepeating: Boolean get() = deleteRepeat.isRepeating
    val isEmojiPageActive: Boolean get() = fullPageHost.isActive(FullPageId.EMOJI)
    override val isClipboardPageActive: Boolean get() = fullPageHost.isActive(FullPageId.CLIPBOARD)
    override val chromeLanguageTag: String get() = activePack.capabilities.preferredLanguageTag
    override val surfaceView: View get() = this
    override val currentMetrics: KeyboardMetrics get() = metrics
    override val currentTheme: KeyboardTheme get() = theme
    override val isFullPageActive: Boolean get() = fullPageHost.isActive

    val metrics: KeyboardMetrics get() = geometry.metrics
    val emojiPageLayout: EmojiPageLayout? get() = emojiFullPage.layout
    val clipboardPageLayout: ClipboardPageLayout? get() = clipboardFullPage.layout
    val candidateStripTopPx: Float get() = geometry.candidateStripTopPx
    val candidateStripHeightPx: Float get() = geometry.candidateStripHeightPx
    internal val candidatePanelRowHeightPx: Float get() = geometry.candidatePanelRowHeightPx
    internal val candidatePanelBottomPx: Float get() = geometry.candidatePanelBottomPx
    internal val moveSlopPx: Float get() = geometry.moveSlopPx

    val suggestionBarVisible: Boolean get() = strip.suggestionBarVisible
    val suggestions: List<String> get() = strip.suggestions
    val stripMode: StripMode get() = strip.stripMode
    internal val chineseComposingActive: Boolean get() = strip.chineseComposingActive
    internal val trackpadFadeProgress: Float get() = trackpadFade.progress

    init {
        isClickable = true
        isFocusable = false
        feedbackController.updateSettings(geometry.settings.feedbackSettings)
        activePackExtension = extensionFor(activePack)
        activePackExtension?.onActivated()
        geometry.recomputeMetrics(rebuildKeys = true)
    }

    private fun extensionFor(pack: HostKeyboardPack): PackSurfaceExtension? =
        packExtensions.getOrPut(pack.id) { pack.createSurfaceExtension(packSurfaceHost) }

    fun onEditorField(fieldConfig: KeyboardFieldConfig) {
        val leavingPage = isFullPageActive
        val hadFrameOverride = activePackExtension?.frameOverride != null
        editorFieldConfig = fieldConfig
        quickTypeFade.reset()
        spaceHint.clear()
        touch.resetInteractiveState(resetCandidateEditor = true, revertPlane = false, resetTrackpadFade = true)
        fullPageHost.close(detaching = false)
        strip.resetForEditor()
        chineseInputAllowed = fieldConfig.allowsChinese
        pageId = activePack.resolveInitialPage(fieldConfig)
        strip.resetReturnKey()
        if (leavingPage || hadFrameOverride != (activePackExtension?.frameOverride != null)) {
            geometry.recomputeMetrics(rebuildKeys = true)
            requestLayout()
        } else {
            geometry.rebuildKeys()
        }
        val autoCapEnabled = activePack.capabilities.supportsAutoCaps && fieldConfig.allowsAutoCaps
        shift.resetForEditor(autoCapEnabled)
        invalidate()
    }

    /** Switches the active keyboard pack mounted in this host view. */
    fun setPack(packId: KeyboardPackId, showSpaceHint: Boolean = false) {
        val nextPack = registry.packOf(packId) ?: return
        if (activePack.id == nextPack.id) return
        val previousExtension = activePackExtension
        val hadTopSuggestionBar = geometry.usesTopSuggestionBar
        quickTypeFade.reset()
        spaceHint.clear()
        touch.resetInteractiveState(resetCandidateEditor = true, revertPlane = false, resetTrackpadFade = true)
        val leavingPage = fullPageHost.close(detaching = false) != null
        previousExtension?.onDeactivated()
        activePack = nextPack
        activePackExtension = extensionFor(nextPack)
        activePackExtension?.onActivated()
        pageId = nextPack.resolveInitialPage(editorFieldConfig)
        strip.resetForInputMode()
        val needsRecompute = leavingPage ||
            previousExtension != null ||
            activePackExtension != null ||
            hadTopSuggestionBar != geometry.usesTopSuggestionBar
        if (needsRecompute) {
            geometry.recomputeMetrics(rebuildKeys = true)
            requestLayout()
        } else {
            geometry.markPackSynced()
            geometry.rebuildKeys()
        }
        shift.reset()
        if (showSpaceHint) {
            spaceHint.show(
                hintLabel = nextPack.spaceHintLabel(pageId),
                mergedSpanKeyId = nextPack.spaceHintSpanKeyId(pageId),
            )
        }
        invalidate()
    }

    /** Clears any active transient Space-key keyboard-name hint. */
    fun clearSpaceHint() {
        spaceHint.clear()
    }

    fun setEmojiData(data: EmojiData) {
        emojiFullPage.setData(data, isActive = isEmojiPageActive)
    }

    /** Convenience overload wrapping a flat emoji list (used by tests). */
    fun setEmojiData(items: List<String>) {
        setEmojiData(EmojiData.fromFlat(items))
    }

    fun setEmojiHistory(items: List<String>) {
        emojiFullPage.setHistory(items, isActive = isEmojiPageActive)
    }

    override fun setClipboardEntries(
        recent: List<String>,
        favorites: List<String>,
    ) {
        clipboardFullPage.setEntries(recent, favorites, isActive = isClipboardPageActive)
    }

    fun showEmojiPage() = showFullPage(FullPageId.EMOJI)

    fun closeEmojiPage(notify: Boolean = true) = closeFullPage(FullPageId.EMOJI, notify)

    fun showClipboardPage() = showFullPage(FullPageId.CLIPBOARD)

    fun closeClipboardPage(notify: Boolean = true) = closeFullPage(FullPageId.CLIPBOARD, notify)

    private fun showFullPage(pageId: FullPageId) {
        if (fullPageHost.isActive(pageId)) return
        if (strip.packPunctuationStripActive) {
            activePackExtension?.onConfirmTransientInput()
        }
        quickTypeFade.reset()
        spaceHint.clear()
        cancelTouch()
        activePackExtension?.cancelAuxiliaryPanels()
        if (!fullPageHost.open(pageId, metrics)) return
        shift.reset()
        requestLayout()
        invalidate()
    }

    private fun closeFullPage(pageId: FullPageId, notify: Boolean) {
        val closed = fullPageHost.close(pageId, detaching = false) ?: return
        strip.applyReturnState()
        geometry.recomputeMetrics(rebuildKeys = true)
        shift.reset()
        requestLayout()
        invalidate()
        if (notify) {
            listener?.onGlobalEvent(GlobalImeEvent.CloseFullPage(closed))
        }
    }

    /**
     * Globe tap in the fullscreen26-key bottom strip while a full page (Emoji /
     * Clipboard) covers the keyboard. The page is not a language keyboard, so
     * the globe returns to the language keyboard that was in use instead of
     * cycling to the next pack; other layouts keep cycling the packs.
     */
    private fun onFullPageGlobe(pageId: FullPageId) {
        when (FullPageGlobePolicy.action(geometry.showsFullscreen26BottomStrip())) {
            FullPageGlobePolicy.Action.RETURN_TO_LANGUAGE_KEYBOARD ->
                closeFullPage(pageId, notify = true)
            FullPageGlobePolicy.Action.SWITCH_NEXT_PACK ->
                listener?.onGlobalEvent(GlobalImeEvent.SwitchNextKeyboard)
        }
    }

    fun snapshotUiState(): KeyboardUiState {
        val page = activePage
        val emoji = if (page == FullPageId.EMOJI) emojiFullPage.snapshot() else null
        return KeyboardUiState(
            plane = plane,
            page = page,
            emojiCategory = emoji?.category ?: EmojiCategory.SMILEYS_PEOPLE,
            emojiFirstIndex = emoji?.firstIndex ?: 0,
            clipboardTab = if (page == FullPageId.CLIPBOARD) {
                clipboardPage.activeTab
            } else {
                ClipboardTab.RECENT
            },
            kaomojiActive = isKaomojiActive,
            shiftState = shift.state,
            shiftManual = shift.manual,
            pageId = pageId,
        )
    }

    fun restoreUiState(state: KeyboardUiState) {
        val targetPageId = resolveRestoredPageId(state)
        when (state.page) {
            FullPageId.EMOJI -> {
                setPageIdInternal(targetPageId)
                showFullPage(FullPageId.EMOJI)
                emojiFullPage.restore(
                    EmojiPageController.EmojiPageSnapshot(
                        category = state.emojiCategory,
                        firstIndex = state.emojiFirstIndex,
                    ),
                )
                invalidate()
            }
            FullPageId.CLIPBOARD -> {
                setPageIdInternal(targetPageId)
                showFullPage(FullPageId.CLIPBOARD)
                clipboardFullPage.restoreTab(state.clipboardTab)
                invalidate()
            }
            null -> {
                if (pageId != targetPageId && targetPageId in activePack.pages) {
                    touch.switchPage(targetPageId, exitKaomoji = false)
                    invalidate()
                }
            }
            else -> Unit
        }
    }

    private fun resolveRestoredPageId(state: KeyboardUiState): KeyPageId =
        resolveRestoredPageId(state, activePack, chineseInputAllowed)

    internal fun setPageIdInternal(target: KeyPageId) {
        pageId = target
    }

    fun switchPage(target: KeyPageId, exitKaomoji: Boolean = true) =
        touch.switchPage(target, exitKaomoji)

    fun restoreShift(state: ShiftState, manual: Boolean) {
        shift.restore(state, manual)
    }

    fun setAutoCaps(shouldCapitalize: Boolean) {
        if (trackpad.isActive) return
        shift.setAutoCaps(shouldCapitalize)
    }

    fun setReturnKey(label: String, active: Boolean) =
        strip.setReturnKey(label, active)

    fun isChineseInputState(): Boolean = strip.isChineseInputState()

    fun showsChinesePredictions(): Boolean = strip.showsChinesePredictions()

    /** Sends a pack-private state payload to the active [PackSurfaceExtension]. */
    fun updatePackState(payload: PackSurfaceState) {
        activePackExtension?.onStateUpdate(payload)
    }

    /** Updates a pack-owned punctuation expansion strip alongside an optional surface state payload. */
    fun setPackPunctuationStrip(candidates: List<String>?, statePayload: PackSurfaceState? = null) =
        strip.setPackPunctuationStrip(candidates, statePayload)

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
    /** Parks a freshly copied text as a one-shot chip at the head of the strip. */
    fun setClipboardPeek(text: String?) = strip.setClipboardPeek(text)
    internal fun clipboardChipIndexAt(x: Float, scrollPx: Float): Int =
        strip.clipboardChipIndexAt(x, scrollPx)
    fun exitKaomoji(notify: Boolean = true) =
        strip.exitKaomoji(notify)

    fun setChineseComposing(active: Boolean) =
        strip.setChineseComposing(active)

    internal fun hasExclusiveModalGesture(): Boolean = touch.hasExclusiveModalGesture()

    internal fun cancelCompetingGestures(except: ModalGesture, keepPointerId: Int = -1) =
        touch.cancelCompetingGestures(except, keepPointerId)

    fun cancelTouch() {
        touch.resetInteractiveState(
            resetCandidateEditor = false,
            revertPlane = true,
            resetTrackpadFade = false,
        )
        invalidate()
    }

    override fun showToast(message: String) {
        onBeforeShowToast?.invoke()
        val popup = toastPopup
            ?: KeyboardToastPopup(this, handler, tuning.animation).also { toastPopup = it }
        popup.show(message, metrics, theme)
    }

    override fun dismissToast() {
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

    internal fun detachAllPackExtensions() {
        for (extension in packExtensions.values) {
            extension?.onDetached()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        geometry.environmentDirty = true
        feedbackController.attach()
        syncBackdrop()
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        toastPopup?.dismiss()
        spaceHint.clear()
        touch.resetInteractiveState(
            resetCandidateEditor = false,
            revertPlane = false,
            resetTrackpadFade = true,
            detaching = true,
        )
        feedbackController.detach()
        removeCallbacks(syncWindowPositionRunnable)
        removeCallbacks(relayoutAfterInsetsRunnable)
        handler.removeCallbacksAndMessages(null)
        KeyboardBackdrop.release(this)
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        toastPopup?.dismiss()
        spaceHint.clear()
        val wasTrackpad = trackpad.isActive
        val wasDeleteRepeating = isDeleteRepeating
        cancelTouch()
        if (wasTrackpad) onTrackpadEnded()
        if (wasDeleteRepeating) listener?.onPackEvent(PackKeyEvent.DeleteRepeatEnded)
        geometry.environmentDirty = true
        requestLayout()
        invalidate()
        syncBackdrop()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) syncBackdrop()
    }
    /** True while a blur backdrop (ColorOS or native window blur) is attached to this view. */
    internal fun backdropActive(): Boolean = KeyboardBackdrop.isActive(this)
    /** Alpha for canvas backgrounds so an active blur stays visible underneath. */
    internal fun backdropBackgroundAlpha(): Int =
        if (backdropActive()) KeyboardBackdrop.SCRIM_ALPHA else 255
    /**
     * Installs, refreshes or releases the blur layer behind the keyboard
     * according to [KeyboardSettings.backdropBlurEnabled] and
     * [KeyboardSettings.blurBackend]. A no-op on ROMs without any blur API.
     */
    private fun syncBackdrop() {
        val wasActive = backdropActive()
        val active = KeyboardBackdrop.sync(this, theme, geometry.settings)
        if (active != wasActive) invalidate()
    }
    fun setSettings(newSettings: KeyboardSettings) {
        val sanitized = newSettings.sanitized()
        val blurChanged =
            geometry.settings.backdropBlurEnabled != sanitized.backdropBlurEnabled ||
                geometry.settings.blurBackend != sanitized.blurBackend
        updateFeedbackSettings(sanitized)
        val appearanceChanged = geometry.updateSettings(sanitized)
        // Attach or drop the blur layer immediately so the toggle feels instant.
        if (blurChanged) syncBackdrop()
        if (!appearanceChanged) return
        requestLayout()
        invalidate()
    }
    @VisibleForTesting
    fun setEnvironmentOverrideForTest(override: KeyboardEnvironment?) {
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
        // Pull navigation mode and bottom system-bar inset once per measure
        // pass; the system does not always re-dispatch insets after a mode switch.
        val isButtonNav = KeyboardEnvironment.isButtonNavigation(context)
        val latestInset = currentBottomSystemBarInsetPx(isButtonNav)
        geometry.syncNavigationBarBottomInset(latestInset, isButtonNav)
        if (!geometry.matchesCachedEnvironment(width, isButtonNav, latestInset)) {
            geometry.applyEnvironment(
                windowWidthPx = width,
                windowLeftPx = geometry.environment.windowLeftPx,
                isButtonNav = isButtonNav,
            )
        }
        setMeasuredDimension(width, geometry.measuredHeightPx())
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val result = super.onApplyWindowInsets(insets)
        val isButtonNav = KeyboardEnvironment.isButtonNavigation(context)
        applyBottomSystemBarInset(bottomSystemBarInsetPx(insets, isButtonNav), isButtonNav)
        post(syncWindowPositionRunnable)
        return result
    }
    /**
     * Height of the system navigation bar / gesture strip that overlaps the
     * bottom of the edge-to-edge IME window. On Android 15+ IMEs may receive
     * this strip as captionBar insets when the system lets the IME render its
     * own navigation bar, so both sources are considered.
     */
    private fun bottomSystemBarInsetPx(insets: WindowInsets): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            return insets.systemWindowInsetBottom.coerceAtLeast(0)
        }
        var bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            bottom = maxOf(bottom, insets.getInsets(WindowInsets.Type.captionBar()).bottom)
        }
        return bottom.coerceAtLeast(0)
    }

    private fun applyBottomSystemBarInset(insetPx: Int) {
        if (!geometry.updateNavigationBarBottomInset(insetPx)) return
        requestLayout()
        invalidate()
        // An inset change can rescale the keys while the window keeps the same
        // total height, so onSizeChanged never fires; notify floating overlays
        // (the top paste capsule) directly so they stay in step with metrics.
        onMetricsUpdated?.invoke()
    }

    /**
     * Bottom system bar inset currently reported to this view's window, in
     * pixels. Falls back to the last value delivered to geometry when the view
     * is not attached yet.
     */
    internal fun currentBottomSystemBarInsetPx(): Int =
        rootWindowInsets?.let { bottomSystemBarInsetPx(it) } ?: geometry.navigationBarBottomInsetPx


    private fun applyBottomSystemBarInset(insetPx: Int, isButtonNav: Boolean) {
        val previousMeasuredHeight = geometry.measuredHeightPx()
        if (!geometry.updateNavigationBarBottomInset(insetPx, isButtonNav)) return
        val newMeasuredHeight = geometry.measuredHeightPx()
        requestLayout()
        // When onApplyWindowInsets fires after relayoutWindow() in the same
        // traversal, a synchronous requestLayout() gets measured against the
        // old window height (AT_MOST mHeight) and cleared by performLayout().
        // Post a next-frame relayout only when target height actually differs
        // so WRAP_CONTENT IME windows re-expand cleanly without adding an extra
        // layout pass on no-op gesture absorptions.
        if (newMeasuredHeight != previousMeasuredHeight || (height > 0 && newMeasuredHeight != height)) {
            removeCallbacks(relayoutAfterInsetsRunnable)
            post(relayoutAfterInsetsRunnable)
        }
        invalidate()
        // An inset change can rescale keys while the window keeps the same
        // total height (so onSizeChanged never fires); notify top floating
        // overlays directly so they stay aligned with the updated metrics.
        onMetricsUpdated?.invoke()
    }

    private val relayoutAfterInsetsRunnable = Runnable {
        if (isAttachedToWindow) requestLayout()
    }

    /**
     * Bottom system-bar inset currently reported to this view's window, in
     * pixels. Falls back to the last value recorded in [geometry] while the
     * view is detached.
     */
    internal fun currentBottomSystemBarInsetPx(
        isButtonNav: Boolean = KeyboardEnvironment.isButtonNavigation(context),
    ): Int =
        rootWindowInsets?.let { bottomSystemBarInsetPx(it, isButtonNav) }
            ?: geometry.navigationBarBottomInsetPx

    /**
     * Height of the system navigation bar / IME navigation strip overlapping
     * the bottom edge of the edge-to-edge IME window. Queries both
     * `navigationBars()` and `captionBar()` on API 30+ so the Android 13+/15+
     * IME-drawn navigation bar (`mImeDrawsImeNavBar`) is deduplicated cleanly
     * via `WindowInsets.getInsets(a | b)` component-wise max.
     *
     * In 3-button navigation on API 30+, some OEMs briefly deliver the prior
     * gesture-bar height (`> 0`) in `rootWindowInsets` right after switching
     * navigation modes while `WindowManager.currentWindowMetrics` already
     * exposes the real navigation-bar height; merging both only when
     * `bottom > 0` eliminates that stale first-frame overlap without
     * fabricating a duplicate strip on non-edge-to-edge or multi-window IMEs.
     */
    private fun bottomSystemBarInsetPx(insets: WindowInsets, isButtonNav: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            return insets.systemWindowInsetBottom.coerceAtLeast(0)
        }
        val barTypes = WindowInsets.Type.navigationBars() or WindowInsets.Type.captionBar()
        var bottom = insets.getInsets(barTypes).bottom.coerceAtLeast(0)
        if (bottom > 0 && isAttachedToWindow && isButtonNav) {
            val wmNavBottom = runCatching {
                context.getSystemService(WindowManager::class.java)
                    ?.currentWindowMetrics
                    ?.windowInsets
                    ?.getInsets(WindowInsets.Type.navigationBars())
                    ?.bottom
                    ?: 0
            }.getOrDefault(0).coerceAtLeast(0)
            bottom = maxOf(bottom, wmNavBottom)
        }
        return bottom
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (width > 0) {
            getLocationOnScreen(geometry.screenLocation)
            if (geometry.screenLocation[0].toFloat() != geometry.environment.windowLeftPx) {
                post(syncWindowPositionRunnable)
            }
        }
    }

    private val syncWindowPositionRunnable = Runnable {
        if (!isAttachedToWindow || width <= 0) return@Runnable
        getLocationOnScreen(geometry.screenLocation)
        val screenLeft = geometry.screenLocation[0].toFloat()
        if (screenLeft == geometry.environment.windowLeftPx) return@Runnable
        applyGeometryChange(width, height, screenLeft, applyEnv = true)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (languageMenu.isActive) languageMenu.cancel()
        getLocationOnScreen(geometry.screenLocation)
        val screenLeft = geometry.screenLocation[0].toFloat()
        val resized = (oldw > 0 || oldh > 0) && (w != oldw || h != oldh)
        val shifted = w > 0 && (w != metrics.widthPx || screenLeft != geometry.environment.windowLeftPx)
        if (resized || shifted) {
            applyGeometryChange(w, h, screenLeft, applyEnv = shifted)
        }
    }

    private fun applyGeometryChange(w: Int, h: Int, screenLeft: Float, applyEnv: Boolean) {
        val wasTrackpad = trackpad.isActive
        val wasDeleteRepeating = isDeleteRepeating
        touch.resetInteractiveState(
            resetCandidateEditor = false,
            revertPlane = false,
            resetTrackpadFade = false,
        )
        toastPopup?.dismiss()
        if (applyEnv) {
            geometry.applyEnvironment(
                windowWidthPx = w,
                windowLeftPx = screenLeft,
            )
        }
        onMetricsUpdated?.invoke()
        if (wasTrackpad) onTrackpadEnded()
        if (wasDeleteRepeating) listener?.onPackEvent(PackKeyEvent.DeleteRepeatEnded)
        if (applyEnv && geometry.measuredHeightPx() != h) {
            requestLayout()
        }
        invalidate()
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
        listener?.onPackEvent(PackKeyEvent.TrackpadEnded)
    }

    internal fun dispatchStripItemSelected(mode: StripMode, index: Int, text: String) =
        strip.dispatchStripItemSelected(mode, index, text)

    fun feedback(event: FeedbackEvent) {
        feedbackController.trigger(event)
    }

    internal fun previewCharKey(pointerId: Int, key: KeyRect, pressX: Float) {
        popupController.previewKey(
            pointerId,
            key,
            pressX,
            plane,
            shiftState,
            metrics,
            theme,
        )
    }

    internal fun isKeyPressed(item: KeyRect): Boolean =
        touch.isKeyPressed(item)

    internal fun labelOf(key: KeySpec): String =
        KeyLabels.labelOf(key, plane, shiftState)

    internal fun findKey(x: Float, y: Float): KeyRect? =
        geometry.findKey(x, y)

    internal fun findLetterTapHint(x: Float, y: Float, primary: KeyRect): PinyinTapHint? =
        geometry.findLetterTapHint(x, y, primary)

    internal fun createDeleteRepeatHost(
        feedbackEvent: FeedbackEvent = FeedbackEvent.KEY_DELETE,
    ): DeleteRepeatController.Host = touch.createDeleteRepeatHost(feedbackEvent)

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
            DeleteHoldController.Action.CLEAR_ALL ->
                listener?.onGlobalEvent(GlobalImeEvent.ClearText)
            DeleteHoldController.Action.UNDO_DELETE ->
                listener?.onGlobalEvent(GlobalImeEvent.UndoDelete)
            DeleteHoldController.Action.NONE -> Unit
        }
    }

    internal fun cancelDeleteGestures() {
        deleteHold.cancel()
        deleteRepeat.cancel()
    }

    // --- Host-level test inspection accessors ---

    @get:VisibleForTesting
    val keyRectsForTest: List<KeyRect> get() = geometry.keyRects

    @VisibleForTesting
    fun findKeyForTest(x: Float, y: Float): KeyRect? = findKey(x, y)

    @VisibleForTesting
    fun chinesePanelCellRectForTest(index: Int): RectF? {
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

    @VisibleForTesting
    fun chinesePanelHeaderHeightForTest(): Float =
        candidateLayouts.panelHeaderHeightPx(metrics)

    fun isChinesePanelExpanded(): Boolean = candidates.chinesePanelExpanded

    @VisibleForTesting
    fun isAccentMenuActiveForTest(): Boolean = popupController.accentActive

    @VisibleForTesting
    fun isLanguageMenuActiveForTest(): Boolean = languageMenu.isActive

    @VisibleForTesting
    fun returnLabelForTest(): String? = strip.returnLabel

    @VisibleForTesting
    fun returnActiveForTest(): Boolean = strip.returnActive

    @VisibleForTesting
    fun isQuickTypeFadeActiveForTest(): Boolean = quickTypeFade.isActive

    @VisibleForTesting
    fun trackpadFadeProgressForTest(): Float = trackpadFade.progress

    @VisibleForTesting
    fun spaceHintLabelForTest(): String? = spaceHint.label

    @VisibleForTesting
    fun spaceHintSpanKeyIdForTest(): String? = spaceHint.spanKeyId

    @VisibleForTesting
    fun spaceHintTextAlphaForTest(): Float = spaceHint.hintTextAlpha

    @VisibleForTesting
    fun spaceHintNormalAlphaForTest(): Float = spaceHint.normalLabelAlpha

    @VisibleForTesting
    fun chineseCellRectForTest(index: Int, barHeight: Float): RectF? =
        candidateLayouts.stripCellRect(
            index = index,
            barHeight = barHeight,
            scrollPx = candidates.stripScrollPx,
            metrics = metrics,
            stripMode = stripMode,
            suggestions = suggestions,
        )

    @VisibleForTesting
    fun chineseStripScrollForTest(): Float = candidates.stripScrollPx

    @VisibleForTesting
    fun chinesePanelScrollForTest(): Float = candidates.chinesePanelScrollPx

    companion object {
        fun resolveRestoredPageId(
            state: KeyboardUiState,
            pack: HostKeyboardPack,
            chineseInputAllowed: Boolean,
        ): KeyPageId {
            state.pageId?.takeIf { it in pack.pages }?.let { return it }
            val fallback = when (state.plane) {
                Plane.LETTERS -> KeyPageId.LETTERS
                Plane.NUMBERS -> KeyPageId.NUMBERS
                Plane.SYMBOLS -> KeyPageId.SYMBOLS
            }
            if (fallback in pack.pages) return fallback
            if (state.plane == Plane.SYMBOLS) {
                pack.resolvePageSwitch(
                    current = pack.defaultPageId,
                    request = PageSwitchRequest.ToSymbols,
                    chineseInputAllowed = chineseInputAllowed,
                )?.takeIf { it in pack.pages }?.let { return it }
            }
            return pack.defaultPageId
        }
    }
}

/** Minimal ASCII-safe fallback pack used only when [KeyboardView] is inflated with no registry. */
private object FallbackAsciiPack : HostKeyboardPack {
    override val id: KeyboardPackId = KeyboardPackId.EN_QWERTY
    override val group: String = KeyboardPackDescriptor.GROUP_ENGLISH
    override val capabilities: KeyboardCapabilities = KeyboardCapabilities(
        isAsciiSafe = true,
        supportsAutoCaps = true,
        usesComposingEngine = false,
        preferredLanguageTag = "en",
    )
    override val defaultPageId: KeyPageId = KeyPageId.LETTERS

    override val pages: Set<KeyPageId> = setOf(
        KeyPageId.LETTERS,
        KeyPageId.NUMBERS,
        KeyPageId.SYMBOLS,
    )

    override fun resolveInitialPage(fieldConfig: KeyboardFieldConfig): KeyPageId =
        if (fieldConfig.initialPlane == Plane.NUMBERS) KeyPageId.NUMBERS else KeyPageId.LETTERS

    override fun resolvePageSwitch(current: KeyPageId, request: PageSwitchRequest): KeyPageId? =
        when (request) {
            PageSwitchRequest.ToLetters -> KeyPageId.LETTERS
            PageSwitchRequest.ToNumbers -> KeyPageId.NUMBERS
            PageSwitchRequest.ToSymbols -> KeyPageId.SYMBOLS
            PageSwitchRequest.ToggleMore -> null
            is PageSwitchRequest.Explicit -> request.target.takeIf { it in pages }
        }

    override fun buildKeyRects(
        pageId: KeyPageId,
        context: HostPageBuildContext,
        extension: PackSurfaceExtension?,
    ): List<KeyRect> {
        val layout = context.metrics.layout
        val rows = when (pageId) {
            KeyPageId.NUMBERS -> QwertySymbolKit.asciiNumberRows(layout)
            KeyPageId.SYMBOLS -> QwertySymbolKit.asciiSymbolRows(layout)
            else -> QwertyGridKit.standardQwertyLetterRows(
                spec = layout,
                spaceLabel = KeyboardStrings.SPACE_EN,
                returnLabel = KeyboardStrings.RETURN_EN,
            )
        }
        return QwertyGridKit.projectKeys(rows, context.metrics)
    }
}
