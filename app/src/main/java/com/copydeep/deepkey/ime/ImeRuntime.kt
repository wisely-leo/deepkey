package com.copydeep.deepkey.ime

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.EmojiData
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.core.spi.PackInputDriver
import com.copydeep.deepkey.core.spi.PackSurfaceState
import com.copydeep.deepkey.ime.chinese.ChineseDriverHost
import com.copydeep.deepkey.ime.chinese.PendingChineseEngine
import com.copydeep.deepkey.ime.clipboard.ClipboardCoordinator
import com.copydeep.deepkey.ime.clipboard.ClipboardPeekCoordinator
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.prediction.ChineseLearningTracker
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import com.copydeep.deepkey.ime.prediction.Suggestion
import com.copydeep.deepkey.keyboard.KeyboardUiState
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.clipboard.CapsuleInsetsCoordinator
import com.copydeep.deepkey.keyboard.clipboard.ClipboardCapsuleView
import com.copydeep.deepkey.keyboard.clipboard.ImeContainerLayout
import com.copydeep.deepkey.keyboard.pack.HostKeyboardPackRegistry
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.QuickPasteStyle
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode
import com.copydeep.deepkey.keyboard.theme.KeyboardBackdrop
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import com.copydeep.deepkey.packs.enqwerty.EnInputDriver
import com.copydeep.deepkey.packs.zhqwerty.ZhQwertyInputDriver
import com.copydeep.deepkey.packs.zht9.ZhT9InputDriver

/**
 * Pure Composition Root for [DeepKeyService]: wires engines, stores, pack
 * drivers, and dedicated coordinators ([ImeLifecycleCoordinator],
 * [ImeEventRouter], [ImeResourceCoordinator]) in topological order once per
 * service lifetime with zero `lateinit var` and zero pack-specific UI logic.
 */
internal class ImeRuntime(
    private val service: InputMethodService,
    private val tuning: KeyboardTuning = KeyboardTuning.Default,
    private val packRegistry: HostKeyboardPackRegistry = DefaultKeyboardPacks.registry(),
) {
    val handler = Handler(Looper.getMainLooper())
    private val mainScheduler = HandlerMainScheduler(handler)
    val inputController = InputController(service)

    var currentView: KeyboardView? = null
        private set

    @Volatile
    var destroyed: Boolean = false
        private set

    private var inputSession: InputSession? = null
    private var appliedFuzzyPinyin: Boolean? = null
    private var appliedPinyinCorrection: Boolean? = null
    private var appliedMixedEnglish: Boolean? = null

    val lifecycle: ImeLifecycleCoordinator = ImeLifecycleCoordinator(
        host = createLifecycleHost(),
        scheduler = mainScheduler,
        settleMs = tuning.input.configurationSettleMs,
    )

    private val composingSpan: ComposingSpanTracker get() = lifecycle.composingSpan
    private val editorContext: EditorContext? get() = lifecycle.editorContext
    private val editorInfo: EditorInfo? get() = editorContext?.info
    private val keyboardShown: Boolean get() = lifecycle.keyboardShown

    val activePackId: KeyboardPackId get() = modeManager.activePackId
    val activeCapabilities: KeyboardCapabilities get() = modeManager.activeCapabilities
    val currentSettings: KeyboardSettings get() = modeManager.currentSettings

    val capsuleInsets = CapsuleInsetsCoordinator(
        isDestroyed = { destroyed },
        isKeyboardShown = { keyboardShown },
        isCapsuleSettingEnabled = ::isCapsulePresentationEnabled,
        isEditorCapsuleAllowed = {
            editorContext?.fieldConfig?.allowsClipboardCapsule ?: true
        },
        pendingCapsuleText = { clipboard.pendingCapsuleText() },
        consumePendingCapsule = { clipboard.consumePendingCapsule() },
    )
    val modeManager: InputModeManager = InputModeManager(
        settingsStore = KeyboardSettingsStore(service),
        inputModeStore = InputModeStore(service),
        host = createModeManagerHost(),
        registry = packRegistry.coreRegistry,
        settingsScheduler = mainScheduler,
    )

    val chineseInput: ChineseInputController = ChineseInputController(
        editor = inputController,
        onClearCandidates = { currentView?.setChineseCandidates(emptyList()) },
        sessionProvider = { inputSession },
        scheduler = mainScheduler,
        settleMs = tuning.input.configurationSettleMs,
        isChineseMode = { activeCapabilities.usesComposingEngine },
        canCompose = { chineseEligible() },
        textBeforeCursor = inputController::textBeforeCursor,
        onWordCommitted = { committed, contextBefore ->
            chineseLearning.onChineseCommitted(
                committed = committed,
                contextBeforeWord = contextBefore,
                fromPrediction = false,
                learningAllowed = allowsPersonalizedLearning(),
            )
        },
        isLearningAllowed = ::allowsPersonalizedLearning,
        onComposingSpanEnded = composingSpan::reset,
        rawKeyInput = { editorContext?.profile?.isRawKeyInput == true },
        onCandidatesChanged = { suggestions.showChineseCandidates() },
    )

    val suggestions: SuggestionCoordinator = SuggestionCoordinator(
        viewProvider = { currentView },
        sessionProvider = { inputSession },
        editorContextProvider = { editorContext },
        capabilitiesProvider = { activeCapabilities },
        connectionProvider = { service.currentInputConnection },
        inputTuning = tuning.input,
        chinesePredictorProvider = { resources.chinesePredictor },
        onComposingStateSynced = { state -> activeDriver().onComposingStateChanged(state) },
        chineseCaretPreviewProvider = { chineseInput.caretPreviewCandidates },
        onFullRefreshCompleted = inputController::armCommitSelectionEcho,
    )

    val englishHistory: FileUserHistory = FileUserHistory.loadAsync(
        file = StoragePaths.predictionHistoryFile(service),
        executor = HistorySaveScheduler::execute,
        onLoaded = {
            handler.post {
                if (!destroyed && keyboardShown && inputSession != null && !activeCapabilities.usesComposingEngine) {
                    suggestions.refresh(refreshAutoCaps = false)
                }
            }
        },
    )

    val chineseHistory: FileChineseUserHistory = FileChineseUserHistory.loadAsync(
        file = StoragePaths.chinesePredictionHistoryFile(service),
        executor = HistorySaveScheduler::execute,
        onLoaded = {
            handler.post {
                if (!destroyed && activeCapabilities.usesComposingEngine && keyboardShown) {
                    suggestions.refresh(refreshAutoCaps = false)
                }
            }
        },
    )

    val chineseLearning: ChineseLearningTracker = ChineseLearningTracker(
        history = chineseHistory,
        matchedHeadProvider = { before -> resources.chinesePredictor?.matchedHead(before) },
    )

    val emojiHistory: EmojiHistoryStore = EmojiHistoryStore.loadAsync(
        file = StoragePaths.emojiHistoryFile(service),
        executor = HistorySaveScheduler::execute,
        onLoaded = {
            handler.post {
                if (!destroyed) currentView?.setEmojiHistory(emojiHistory.sorted())
            }
        },
    )

    val kaomojiHistory: KaomojiHistoryStore = KaomojiHistoryStore.loadAsync(
        file = StoragePaths.kaomojiHistoryFile(service),
        executor = HistorySaveScheduler::execute,
        onLoaded = {
            handler.post {
                if (!destroyed) resources.refreshKaomojiIfActive()
            }
        },
    )

    val clipboardPeek: ClipboardPeekCoordinator = ClipboardPeekCoordinator(
        scheduler = mainScheduler,
        target = object : ClipboardPeekCoordinator.Target {
            override fun setClipboardPeek(text: String?): Boolean {
                val view = currentView ?: return false
                view.setClipboardPeek(text)
                return true
            }
        },
        isKeyboardShown = { keyboardShown },
        isEligible = ::clipboardPeekEligible,
        isDestroyed = { destroyed },
    )

    private val trackpadCursor: TrackpadCursorController = TrackpadCursorController(
        object : TrackpadCursorController.Host {
            override val dragMode: TrackpadDragMode get() = currentSettings.trackpadDragMode
            override val connection: InputConnection? get() = service.currentInputConnection
            override val chineseComposing: Boolean get() = chineseInput.isComposing
            override val trackpadCursorEnabled: Boolean
                get() = currentView?.trackpadCursorEnabled ?: true
            override val cursorIndex: Int get() = inputController.cursorIndex
            override val hasSelection: Boolean get() = inputController.hasSelection
            override val overlayHost: View? get() = currentView
            override val accentColor: Int
            get() = currentView?.theme?.accentSelected ?: KeyboardTheme.DEFAULT_ACCENT
            override fun post(runnable: Runnable) {
                handler.post(runnable)
            }
            override fun postDelayed(runnable: Runnable, delayMs: Long) {
                handler.postDelayed(runnable, delayMs)
            }
            override fun removeCallbacks(runnable: Runnable) = handler.removeCallbacks(runnable)
            override fun applyOffset(anchor: PreviewCursorAnchor, offset: Int, refresh: Boolean) =
                applyPreviewCursorOffset(anchor, offset, refresh)
            override fun scrollCaretTo(offset: Int, direction: CursorEdgeDirection): Boolean =
                scrollCaretForAutoScroll(offset, direction)
            override fun onBoundsUnsupported() {
                currentView?.trackpadCursorEnabled = false
            }
        },
    )

    val clipboard: ClipboardCoordinator = ClipboardCoordinator(
        context = service,
        handler = handler,
        ioExecutor = HistorySaveScheduler::execute,
        viewProvider = { currentView },
        isKeyboardShown = { keyboardShown },
        isCapsuleEnabled = { currentSettings.clipboardCapsuleEnabled },
        onNewClip = ::onNewClipCaptured,
        onCapsuleInvalidated = ::onPendingCapsuleInvalidated,
    )

    val rime: RimeController = RimeController(
        context = service,
        handler = handler,
        appVersionName = { StoragePaths.appVersionName(service, fallback = "0") },
        isActive = { !destroyed },
        onAsyncStateUpdated = { state ->
            if (!destroyed && keyboardShown && activeCapabilities.usesComposingEngine && chineseInput.isComposing) {
                chineseInput.onAsyncComposingUpdated(state)
                suggestions.refresh(refreshAutoCaps = false)
            }
        },
        onReady = { engine ->
            val buffered = inputSession?.chineseComposing
            val targetSchema = if (activeCapabilities.usesComposingEngine) {
                activeCapabilities.chineseSchema
            } else {
                engine.schema
            }
            val schemaOk = engine.configure(
                targetSchema,
                currentSettings.fuzzyPinyinEnabled,
                currentSettings.pinyinCorrectionEnabled,
                currentSettings.mixedEnglishEnabled,
            )
            inputSession?.replaceChineseEngine(engine)
            if (schemaOk) {
                chineseInput.onEngineReady(buffered?.rawBuffer, buffered?.lockedPinyin)
            } else {
                composingSpan.reset()
                if (buffered != null) inputController.finishComposing()
                chineseInput.reset()
            }
            if (keyboardShown) suggestions.refresh(refreshAutoCaps = false)
        },
        onError = { error ->
            val view = currentView
            if (!destroyed && keyboardShown && activeCapabilities.usesComposingEngine && view != null) {
                view.showToast(resources.rimeErrorText(error))
                true
            } else {
                false
            }
        },
        onRuntimeRevoked = {
            if (!destroyed) {
                chineseInput.commitTypedLetters()
                driversByPackId.values.forEach { it.onReset() }
                composingSpan.reset()
                inputSession?.replaceChineseEngine(PendingChineseEngine(activeCapabilities.chineseSchema))
                if (keyboardShown) {
                    suggestions.refresh(refreshAutoCaps = false)
                    if (currentSettings.chineseEnabled && activeCapabilities.usesComposingEngine) {
                        resources.prepareChineseResources()
                    }
                }
            }
        },
    )

    private val resources: ImeResourceCoordinator = ImeResourceCoordinator(
        context = service,
        handler = handler,
        englishHistory = englishHistory,
        chineseHistory = chineseHistory,
        kaomojiHistory = kaomojiHistory,
        rime = rime,
        host = createResourceHost(),
    )

    private val enDriver = EnInputDriver(createEnDriverHost())

    private val driversByPackId: Map<KeyboardPackId, PackInputDriver> = mapOf(
        KeyboardPackId.EN_QWERTY to enDriver,
        KeyboardPackId.ZH_QWERTY to ZhQwertyInputDriver(
            object : SharedChineseDriverSupport(), ZhQwertyInputDriver.Host {},
        ),
        KeyboardPackId.ZH_T9 to ZhT9InputDriver(
            object : SharedChineseDriverSupport(), ZhT9InputDriver.Host {
                override val scheduler: MainScheduler get() = mainScheduler
                override val punctCycleTimeoutMs: Long get() = tuning.gestures.t9PunctCycleTimeoutMs
                override fun setComposingText(text: String) = inputController.setComposingText(text)
                override fun finishComposing() = inputController.finishComposing()
                override fun clearComposing() = inputController.clearComposing()
                override fun onComposingSpanEnded() = composingSpan.reset()
                override fun updatePackState(state: PackSurfaceState) {
                    currentView?.updatePackState(state)
                }
                override fun setPackPunctuationStrip(
                    candidates: List<String>?,
                    statePayload: PackSurfaceState?,
                ) {
                    currentView?.setPackPunctuationStrip(candidates, statePayload)
                }
                override fun onPunctTimeoutConfirmed() {
                    if (!destroyed && keyboardShown) suggestions.refresh(refreshAutoCaps = false)
                }
            },
        ),
    )

    val eventRouter: ImeEventRouter = ImeEventRouter(createEventRouterHost())

    private val userDataBridge = UserDataServiceBridge(
        englishHistory = englishHistory,
        chineseHistory = chineseHistory,
        emojiHistory = emojiHistory,
        kaomojiHistory = kaomojiHistory,
        clipboard = clipboard,
        rime = rime,
        host = createUserDataBridgeHost(),
    )

    /** Activates listeners, creates the initial [InputSession], and warms up Chinese assets if enabled. */
    fun start() {
        modeManager.register()
        clipboard.attach()
        modeManager.syncFromStore(persistResolved = true, refreshView = false)
        inputSession = InputSession(
            predictor = null,
            chinese = PendingChineseEngine(activeCapabilities.chineseSchema),
        )
        if (currentSettings.chineseEnabled) {
            rime.ensureAssets()
            if (activeCapabilities.usesComposingEngine) {
                resources.prepareChineseResources()
            }
        }
        UserDataManager.attach(userDataBridge)
    }

    /** Creates the [KeyboardView] that serves as the IME's input view. */
    fun createInputView(): View {
        modeManager.syncForViewCreation()
        val targetPackId = activePackId
        val view = KeyboardView(
            context = service,
            tuning = tuning,
            packRegistry = packRegistry,
            initialPackId = targetPackId,
            initialSettings = currentSettings,
            initialTheme = KeyboardTheme.from(service),
        ).apply {
            listener = eventRouter
            onBeforeShowToast = { capsuleInsets.onBeforeShowToast(isFullPageActive) }
            onMetricsUpdated = { capsuleInsets.updateLayout(this) }
            onExpandCandidatesRequested = {
                if (!destroyed && activeCapabilities.usesComposingEngine && chineseInput.expandCandidates()) {
                    this@ImeRuntime.suggestions.refresh(refreshAutoCaps = false)
                }
            }
        }
        currentView = view
        val capsuleView = ClipboardCapsuleView(service, tuning).apply {
            onPaste = eventRouter::onClipboardCapsulePaste
            onDismiss = eventRouter::onClipboardCapsuleDismiss
            onFeedback = { event -> view.feedback(event) }
            onTouchableBoundsChanged = capsuleInsets::requestRelayoutIfIdle
        }
        val container = ImeContainerLayout(service, view, capsuleView) {
            isCapsulePresentationEnabled()
        }
        capsuleInsets.attachViews(container, capsuleView)
        resources.ensurePredictor()
        view.setEmojiHistory(emojiHistory.sorted())
        if (currentSettings.chineseEnabled && activeCapabilities.usesComposingEngine) {
            resources.prepareChineseResources()
        }
        return container
    }

    /** Routes content-top/touchable insets so the floating capsule can extend above the keyboard. */
    fun computeInsets(outInsets: InputMethodService.Insets) {
        capsuleInsets.computeInsets(outInsets = outInsets, surface = currentView)
    }

    fun destroy() {
        destroyed = true
        trackpadCursor.discard()
        resources.destroy()
        modeManager.unregister()
        driversByPackId.values.forEach { it.onReset() }
        chineseInput.onDestroy()
        lifecycle.onDestroy()
        handler.removeCallbacksAndMessages(null)
        inputSession?.close()
        inputSession = null
        // Enqueue final async disk flushes on HistorySaveScheduler BEFORE
        // detaching from UserDataManager so any subsequent offline inspect on
        // the same single-thread scheduler observes the flushed state.
        englishHistory.close(async = true)
        chineseHistory.close(async = true)
        emojiHistory.close(async = true)
        kaomojiHistory.close(async = true)
        clipboard.close(async = true)
        UserDataManager.detach(userDataBridge)
        rime.close()
        currentView = null
    }

    private fun activeDriver(): PackInputDriver =
        driversByPackId[activePackId] ?: enDriver

    private fun chineseEligible(): Boolean = editorContext?.profile?.allowsChinese == true

    private fun allowsPersonalizedLearning(): Boolean =
        editorContext?.profile?.allowsPersonalizedLearning == true

    /** True when the focused field may show text candidates at all. */
    /** True when quick-paste is on and shown as the floating capsule rather than the strip chip. */
    private fun isCapsulePresentationEnabled(): Boolean =
        currentSettings.clipboardCapsuleEnabled &&
            KeyboardBackdrop.effectiveQuickPasteStyle(currentSettings) == QuickPasteStyle.CAPSULE

    /** Routes a fresh copy to the configured presenter: strip chip (fork) or floating capsule (upstream). */
    private fun onNewClipCaptured(text: String) {
        when (KeyboardBackdrop.effectiveQuickPasteStyle(currentSettings)) {
            QuickPasteStyle.CAPSULE -> capsuleInsets.onNewClip(text, currentView)
            QuickPasteStyle.CANDIDATE_STRIP -> clipboardPeek.onCopied(text)
        }
    }

    /** The pending quick-paste offer became stale (clipboard cleared/replaced): clear both presenters. */
    private fun onPendingCapsuleInvalidated() {
        capsuleInsets.hide()
        clipboardPeek.dismiss()
    }

    private fun clipboardPeekEligible(): Boolean {
        if (!currentSettings.clipboardCapsuleEnabled ||
            KeyboardBackdrop.effectiveQuickPasteStyle(currentSettings) != QuickPasteStyle.CANDIDATE_STRIP
        ) {
            return false
        }
        val profile = editorContext?.profile ?: return false
        return if (activeCapabilities.usesComposingEngine) {
            profile.allowsChinese
        } else {
            profile.showsEnglishSuggestions
        }
    }

    /** Forwards Android's cursor anchor updates to the active trackpad drag. */
    fun onCursorAnchorInfo(info: CursorAnchorInfo?) {
        trackpadCursor.onCursorAnchor(info)
    }

    /**
     * One edge auto-scroll step. Vertical steps land the caret just outside
     * the visible range so the editor scrolls exactly one line; horizontal
     * steps advance one grapheme past the text at the edge. Neither sends a
     * key event, so a step can never move focus out of the editor. Returns
     * false at the text boundary.
     */
    private fun scrollCaretForAutoScroll(
        offset: Int,
        direction: CursorEdgeDirection,
    ): Boolean {
        if (chineseInput.isComposing) return false
        if (!inputController.setCursorAt(offset)) return false
        if (direction.isVertical) return true
        return inputController.moveCursor(direction.step, editorInfo)
    }

    /**
     * Applies a spacebar-trackpad drop to the pinyin caret when it lands inside
     * the marked text, otherwise to the editor caret.
     */
    private fun applyPreviewCursorOffset(
        anchor: PreviewCursorAnchor,
        offset: Int,
        refresh: Boolean = true,
    ) {
        val composingStart = anchor.composingStart
        val composingLength = anchor.composingLength
        val insideComposing = composingStart >= 0 &&
            composingLength > 0 &&
            offset in composingStart..(composingStart + composingLength)
        if (insideComposing && chineseInput.isComposing) {
            val displayOffset = offset - composingStart
            if (chineseInput.setComposingCaretAtDisplayOffset(displayOffset)) {
                if (refresh) suggestions.refresh()
                return
            }
        }
        var target = offset
        if (chineseInput.isComposing) {
            target = offsetAfterComposingCommit(anchor, offset)
            eventRouter.finishTransientInput(
                chineseCommit = ImeEventRouter.ChineseCommit.TYPED_LETTERS,
                resetLearning = true,
            )
        }
        if (inputController.setCursorAt(target)) {
            if (refresh) suggestions.refresh()
        }
    }

    /**
     * Re-maps [offset] after `commitTypedLetters` rewrites the marked text as
     * plain letters (dropping syllable separators), so the inserted text's
     * length change does not leave the selection off by the separators.
     */
    private fun offsetAfterComposingCommit(anchor: PreviewCursorAnchor, offset: Int): Int {
        val start = anchor.composingStart
        val length = anchor.composingLength
        if (start < 0 || length <= 0) return offset
        val text = anchor.composingText
        val plain = text.count { it in 'a'..'z' }
        val end = start + length
        return when {
            offset < start -> offset
            offset >= end -> offset - (length - plain)
            else -> start + text.substring(0, offset - start).count { it in 'a'..'z' }
        }
    }

    private fun createEnDriverHost(): EnInputDriver.Host = object : EnInputDriver.Host {
        override val beforeContextChars: Int get() = tuning.input.beforeContextChars
        override fun session(): InputSession? = inputSession
        override fun isLearningAllowed(): Boolean = allowsPersonalizedLearning()
        override fun textBeforeCursor(maxChars: Int): CharSequence? =
            service.currentInputConnection?.getTextBeforeCursor(maxChars, 0)
        override fun commit(text: String) = inputController.commit(text)
        override fun commitSuggestion(suggestion: Suggestion) = inputController.commitSuggestion(suggestion)
        override fun delete(isRepeat: Boolean): Boolean = inputController.delete(editorInfo, isRepeat = isRepeat)
        override fun space() = inputController.space()
        override fun performReturn() = inputController.performReturn(editorInfo)
        override fun moveCursor(direction: Int): Boolean = inputController.moveCursor(direction, editorInfo)
        override fun onBeforeNonChineseInput() {
            eventRouter.finishTransientInput(resetLearning = true)
        }
        override fun refreshSuggestions(refreshAutoCaps: Boolean) {
            suggestions.refresh(refreshAutoCaps = refreshAutoCaps)
        }
    }

    private open inner class SharedChineseDriverSupport : ChineseDriverHost {
        override val chineseInput: ChineseInputController get() = this@ImeRuntime.chineseInput
        override fun canCompose(): Boolean = chineseEligible()
        override fun isLearningAllowed(): Boolean = allowsPersonalizedLearning()
        override fun textBeforeCursor(maxChars: Int): CharSequence? =
            service.currentInputConnection?.getTextBeforeCursor(maxChars, 0)
        override fun commit(text: String) = inputController.commit(text)
        override fun delete(isRepeat: Boolean): Boolean = inputController.delete(editorInfo, isRepeat = isRepeat)
        override fun space() = inputController.space()
        override fun performReturn() = inputController.performReturn(editorInfo)
        override fun moveCursor(direction: Int): Boolean = inputController.moveCursor(direction, editorInfo)
        override fun resetLearning() = chineseLearning.reset()
        override fun onPredictionCommitted(text: String, contextBefore: CharSequence?) {
            chineseLearning.onChineseCommitted(
                committed = text,
                contextBeforeWord = contextBefore,
                fromPrediction = true,
                learningAllowed = allowsPersonalizedLearning(),
            )
        }
        override fun exitKaomoji() = resources.exitKaomojiTransient()
        override fun openKaomojiStrip(): Boolean = resources.openKaomojiStripAsync()
        override fun recordKaomoji(text: String) = kaomojiHistory.record(text)
        override fun refreshSuggestions(refreshAutoCaps: Boolean) {
            suggestions.refresh(refreshAutoCaps = refreshAutoCaps)
        }
    }

    private fun createResourceHost(): ImeResourceCoordinator.Host = object : ImeResourceCoordinator.Host {
        override val isDestroyed: Boolean get() = destroyed
        override val isKeyboardShown: Boolean get() = keyboardShown
        override val isFullPageActive: Boolean get() = currentView?.isFullPageActive == true
        override val isKaomojiActive: Boolean get() = currentView?.isKaomojiActive == true
        override val isDriverComposing: Boolean get() = activeDriver().isComposing
        override val activeCapabilities: KeyboardCapabilities get() = this@ImeRuntime.activeCapabilities
        override val currentSettings: KeyboardSettings get() = this@ImeRuntime.currentSettings
        override val chineseEligible: Boolean get() = this@ImeRuntime.chineseEligible()

        override fun inputSession(): InputSession? = inputSession
        override fun hasAttachedView(): Boolean = currentView != null
        override fun onEnglishPredictorReady(predictor: EnglishPredictor) {
            val session = inputSession ?: return
            session.setPredictor(predictor)
            editorContext?.profile?.let(session::updateEditorPolicy)
            if (keyboardShown) suggestions.refresh(refreshAutoCaps = false)
        }
        override fun onChinesePredictorReady() {
            if (activeCapabilities.usesComposingEngine && keyboardShown) {
                suggestions.refresh(refreshAutoCaps = false)
            }
        }
        override fun onEmojiDataReady(data: EmojiData) {
            currentView?.setEmojiData(data)
        }
        override fun setKaomojiCandidates(items: List<String>) {
            currentView?.setKaomojiCandidates(items)
        }
        override fun exitKaomojiInView() {
            currentView?.exitKaomoji(notify = false)
        }
    }

    private fun createEventRouterHost(): ImeEventRouter.Host = object : ImeEventRouter.Host {
        override val isDestroyed: Boolean get() = destroyed
        override val isKeyboardShown: Boolean get() = keyboardShown

        override fun activeDriver(): PackInputDriver = this@ImeRuntime.activeDriver()
        override fun switchNextKeyboard() = modeManager.onLanguageSwitch()
        override fun hideCapsule() = capsuleInsets.hide()
        override fun syncCapsuleVisibility(animate: Boolean) =
            capsuleInsets.syncVisibility(currentView, animate = animate)
        override fun showFullPage(pageId: FullPageId) {
            when (pageId) {
                FullPageId.EMOJI -> currentView?.showEmojiPage()
                FullPageId.CLIPBOARD -> currentView?.showClipboardPage()
            }
        }
        override fun ensureEmojiDataLoaded() = resources.ensureEmojiDataLoaded()
        override fun syncClipboardEntriesToView() = clipboard.syncEntriesToView()
        override fun requestHideSelf() = service.requestHideSelf(0)
        override fun onEmojiSelected(text: String) {
            clipboardPeek.onTyping()
            chineseLearning.reset()
            if (allowsPersonalizedLearning()) {
                emojiHistory.record(text)
                currentView?.setEmojiHistory(emojiHistory.sorted())
            }
            inputController.commit(text)
        }
        override fun onClipboardEntrySelected(text: String) {
            clipboardPeek.dismiss()
            chineseLearning.reset()
            inputController.commit(text)
        }
        override fun onClipboardClear(tab: ClipboardTab) = clipboard.clearTab(tab)
        override fun onClipboardDelete(tab: ClipboardTab, text: String) = clipboard.deleteItem(tab, text)
        override fun onClipboardFavorite(text: String) = clipboard.addFavorite(text)
        override fun onClipboardMoveFavorite(text: String, delta: Int) = clipboard.moveFavorite(text, delta)
        override fun consumePendingCapsule() = clipboard.consumePendingCapsule()
        override fun commitDirect(text: String) = inputController.commit(text)
        override fun invalidateKaomojiRequest() = resources.invalidateKaomojiRequest()
        override fun exitKaomojiTransient() = resources.exitKaomojiTransient()
        override fun resetLearning() = chineseLearning.reset()
        override fun refreshSuggestions() = suggestions.refresh()
        override fun onClearText() {
            clipboardPeek.onTyping()
            resources.exitKaomojiTransient()
            chineseInput.reset()
            inputController.clearAll()
            suggestions.refresh()
        }
        override fun onUndoDelete() {
            clipboardPeek.onTyping()
            resources.exitKaomojiTransient()
            chineseInput.reset()
            if (inputController.undoDelete()) suggestions.refresh()
        }
        override fun onTrackpadPending() = trackpadCursor.onPending()
        override fun onTrackpadStarted() = trackpadCursor.onStarted()
        override fun onTrackpadDrag(x: Float, y: Float) {
            trackpadCursor.onDrag(x, y)
        }
        override fun onTrackpadStopped() = trackpadCursor.onStopped()
        override fun onClipboardPeekSelected() {
            val text = clipboardPeek.takeSelection() ?: return
            resources.exitKaomojiTransient()
            chineseLearning.reset()
            chineseInput.reset()
            inputController.commit(text)
            suggestions.refresh()
        }
        override fun onTypingActivity() = clipboardPeek.onTyping()
    }

    private fun createLifecycleHost(): ImeLifecycleCoordinator.Host = object : ImeLifecycleCoordinator.Host {
        override val hasAttachedView: Boolean get() = currentView != null
        override val isDriverComposing: Boolean get() = activeDriver().isComposing

        override fun onSelectionChanged(selStart: Int, selEnd: Int) =
            inputController.onSelectionChanged(selStart, selEnd)
        override fun onSelectionUpdated(
            selStart: Int,
            selEnd: Int,
            candidatesStart: Int,
            candidatesEnd: Int,
        ) = inputController.onSelectionChanged(selStart, selEnd, candidatesStart, candidatesEnd)
        override fun onChineseEditorSelection(
            selStart: Int,
            candidatesStart: Int,
            candidatesEnd: Int,
        ): Boolean = chineseInput.onEditorSelection(selStart, candidatesStart, candidatesEnd)
        override fun resetSelection() = inputController.resetSelection()
        override fun consumeExpectedSelectionEcho(
            selStart: Int,
            selEnd: Int,
            candidatesStart: Int,
            candidatesEnd: Int,
        ): Boolean = inputController.consumeExpectedSelectionEcho(
            selStart,
            selEnd,
            candidatesStart,
            candidatesEnd,
        )
        override fun resetChineseLearning() = chineseLearning.reset()
        override fun confirmAuxiliaryTransient() {
            activeDriver().onConfirmAuxiliaryTransient()
        }
        override fun resetAuxiliaryTransient() {
            activeDriver().onResetAuxiliaryTransient()
        }
        override fun syncModeAndSuggestionsForEditor(context: EditorContext) {
            inputController.clearExpectedSelectionEcho()
            modeManager.syncForEditor(context)
            suggestions.onEditorContextChanged(context)
        }
        override fun onChineseInputStartView(fieldKey: EditorFieldKey, restarting: Boolean) =
            chineseInput.onStartInputView(fieldKey, restarting)
        override fun prepareViewForEditor(fieldConfig: KeyboardFieldConfig) {
            val view = currentView ?: return
            resources.exitKaomojiTransient()
            view.theme = KeyboardTheme.from(service)
            view.onEditorField(fieldConfig)
            // Probe API34 text bounds again for the newly focused editor.
            view.trackpadCursorEnabled = true
        }
        override fun ensureInputResources() {
            resources.ensurePredictor()
            if (currentSettings.chineseEnabled && activeCapabilities.usesComposingEngine) {
                resources.prepareChineseResources()
            }
        }
        override fun syncClipboardEntriesToView() = clipboard.syncEntriesToView()
        override fun snapshotUiState(): KeyboardUiState? = currentView?.snapshotUiState()
        override fun restoreUiState(state: KeyboardUiState) {
            currentView?.restoreUiState(state)
        }
        override fun ensureEmojiDataLoaded() = resources.ensureEmojiDataLoaded()
        override fun refreshSuggestions() = suggestions.refresh()
        override fun refreshSuggestionsFromSelectionUpdate() =
            suggestions.refresh(fromSelectionUpdate = true)
        override fun restoreShift(state: ShiftState, manual: Boolean) {
            currentView?.restoreShift(state, manual)
        }
        override fun restoreKaomojiStripIfEligible() = resources.restoreKaomojiStripIfEligible()
        override fun syncClipboardFromSystem() {
            clipboard.syncFromSystem(fromListener = false)
            clipboardPeek.onViewShown()
            currentView?.let { capsuleInsets.syncVisibility(it, animate = false) }
        }
        override fun cancelExternalComposing() {
            activeDriver().onReset()
        }
        override fun onChineseInputFinishView() = chineseInput.onFinishInputView()
        override fun teardownTransientViewUi() {
            capsuleInsets.hide()
            trackpadCursor.discard()
            resources.invalidateKaomojiRequest()
            currentView?.let { view ->
                view.dismissToast()
                view.clearSpaceHint()
                view.exitKaomoji(notify = false)
                view.closeEmojiPage(notify = false)
                view.closeClipboardPage(notify = false)
                view.cancelTouch()
            }
        }
        override fun onChineseInputConfigurationChanged() {
            trackpadCursor.discard()
            chineseInput.onConfigurationChanged()
        }
        override fun refreshThemeLayout() {
            val view = currentView ?: return
            view.theme = KeyboardTheme.from(service)
            capsuleInsets.updateLayout(view)
        }
        override fun onFinishInputCleanup() {
            trackpadCursor.discard()
            resources.exitKaomojiTransient()
            activeDriver().onReset()
            activeDriver().onResetAuxiliaryTransient()
            chineseLearning.reset()
            chineseInput.onFinishInput()
        }
    }

    private fun createModeManagerHost(): InputModeManager.Host = object : InputModeManager.Host {
        override fun currentEditorContext(): EditorContext? = editorContext

        override fun applySettingsToView(settings: KeyboardSettings, commitTransient: Boolean) {
            currentView?.setSettings(settings)
            val fuzzyChanged = appliedFuzzyPinyin != null &&
                appliedFuzzyPinyin != settings.fuzzyPinyinEnabled
            appliedFuzzyPinyin = settings.fuzzyPinyinEnabled
            val correctionChanged = appliedPinyinCorrection != null &&
                appliedPinyinCorrection != settings.pinyinCorrectionEnabled
            appliedPinyinCorrection = settings.pinyinCorrectionEnabled
            val mixedEnglishChanged = appliedMixedEnglish != null &&
                appliedMixedEnglish != settings.mixedEnglishEnabled
            appliedMixedEnglish = settings.mixedEnglishEnabled
            val activeSchemaAffected = fuzzyChanged ||
                ((correctionChanged || mixedEnglishChanged) && activeCapabilities.supportsPinyinCorrection)
            if (activeSchemaAffected && chineseInput.isComposing) {
                if (commitTransient) {
                    eventRouter.finishTransientInput(chineseCommit = ImeEventRouter.ChineseCommit.TYPED_LETTERS)
                } else {
                    resources.exitKaomojiTransient()
                    activeDriver().onReset()
                }
            }
            inputSession?.let { session ->
                val targetSchema = if (activeCapabilities.usesComposingEngine) {
                    activeCapabilities.chineseSchema
                } else {
                    session.chineseSchema
                }
                session.configureChinese(
                    targetSchema,
                    settings.fuzzyPinyinEnabled,
                    settings.pinyinCorrectionEnabled,
                    settings.mixedEnglishEnabled,
                )
            }
            if (activeSchemaAffected && keyboardShown && activeCapabilities.usesComposingEngine) {
                suggestions.refresh(refreshAutoCaps = false)
            }
            clipboard.onCapsuleSettingChanged(settings.clipboardCapsuleEnabled)
            val useCapsule = settings.clipboardCapsuleEnabled &&
                KeyboardBackdrop.effectiveQuickPasteStyle(settings) == QuickPasteStyle.CAPSULE
            capsuleInsets.onSettingChanged(useCapsule)
            when {
                !settings.clipboardCapsuleEnabled -> {
                    clipboardPeek.dismiss()
                    capsuleInsets.hide()
                }
                useCapsule -> {
                    clipboardPeek.dismiss()
                    capsuleInsets.syncVisibility(currentView, animate = true)
                }
                else -> capsuleInsets.hide()
            }
        }

        override fun onChineseEnabledTurnedOn() {
            rime.ensureAssets()
        }

        override fun onPackResolvedSilently(packId: KeyboardPackId) {
            val caps = modeManager.capabilitiesOf(packId)
            if (caps.usesComposingEngine) {
                inputSession?.setChineseSchema(caps.chineseSchema)
            }
        }

        override fun onBeforePackSwitch(commitTransient: Boolean) {
            if (commitTransient) {
                // Same rule as Return: typed letters go to the editor,
                // unselected candidate is discarded.
                eventRouter.finishTransientInput(
                    chineseCommit = ImeEventRouter.ChineseCommit.TYPED_LETTERS,
                    resetLearning = true,
                )
            } else {
                // Focus switched to another editor: discard old in-memory
                // transient state without writing to the new field's InputConnection.
                resources.exitKaomojiTransient()
            }
            activeDriver().onReset()
        }

        override fun onAfterPackSwitch(
            packId: KeyboardPackId,
            refreshSuggestions: Boolean,
            showSpaceHint: Boolean,
        ) {
            inputController.clearExpectedSelectionEcho()
            suggestions.invalidateSelectionSnapshot()
            currentView?.setPack(packId, showSpaceHint = showSpaceHint)
            val caps = modeManager.capabilitiesOf(packId)
            if (caps.usesComposingEngine) {
                inputSession?.configureChinese(
                    caps.chineseSchema,
                    currentSettings.fuzzyPinyinEnabled,
                    currentSettings.pinyinCorrectionEnabled,
                    currentSettings.mixedEnglishEnabled,
                )
                rime.clearError()
                resources.prepareChineseResources()
            }
            if (refreshSuggestions && currentView != null) {
                suggestions.refresh()
            }
        }
    }

    private fun createUserDataBridgeHost(): UserDataServiceBridge.Host = object : UserDataServiceBridge.Host {
        override val isDestroyed: Boolean get() = destroyed
        override val isKeyboardShown: Boolean get() = keyboardShown
        override val activeCapabilities: KeyboardCapabilities get() = this@ImeRuntime.activeCapabilities
        override val fuzzyPinyinEnabled: Boolean get() = currentSettings.fuzzyPinyinEnabled
        override val pinyinCorrectionEnabled: Boolean get() = currentSettings.pinyinCorrectionEnabled
        override val mixedEnglishEnabled: Boolean get() = currentSettings.mixedEnglishEnabled

        override fun prepareChineseEngineReset() {
            chineseInput.commitTypedLetters()
            driversByPackId.values.forEach { it.onReset() }
            composingSpan.reset()
            rime.cancelPending()
            inputSession?.replaceChineseEngine(PendingChineseEngine(activeCapabilities.chineseSchema))
            suggestions.refresh(refreshAutoCaps = false)
        }

        override fun refreshSuggestions() = suggestions.refresh(refreshAutoCaps = false)
        override fun clearEmojiHistoryInView() {
            currentView?.setEmojiHistory(emptyList())
        }
        override fun refreshKaomojiIfActive() = resources.refreshKaomojiIfActive()
    }
}
