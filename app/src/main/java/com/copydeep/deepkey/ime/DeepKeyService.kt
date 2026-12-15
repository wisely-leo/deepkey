package com.copydeep.deepkey.ime

import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.ime.chinese.PendingChineseEngine
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.ime.chinese.T9PunctSet
import com.copydeep.deepkey.ime.chinese.T9PunctuationCycler
import com.copydeep.deepkey.ime.clipboard.ClipboardCoordinator
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.ime.emoji.EmojiData
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.emoji.EmojiRepository
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiRepository
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import com.copydeep.deepkey.ime.prediction.ChineseAssetLexicon
import com.copydeep.deepkey.ime.prediction.ChineseLearningTracker
import com.copydeep.deepkey.ime.prediction.ChinesePredictor
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import com.copydeep.deepkey.ime.prediction.SuggestionEligibility
import com.copydeep.deepkey.keyboard.InputMode
import com.copydeep.deepkey.keyboard.core.ClipboardPeek
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.KeyboardUiState
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import com.copydeep.deepkey.keyboard.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class DeepKeyService : InputMethodService(), KeyboardView.Listener {

    private lateinit var keyboardView: KeyboardView
    private val tuning = KeyboardTuning.Default
    private val inputController by lazy { InputController(this) }
    private var editorInfo: EditorInfo? = null

    private val handler = Handler(Looper.getMainLooper())
    private var background: ExecutorService? = null
    private var inputSession: InputSession? = null
    private lateinit var modeManager: InputModeManager
    private lateinit var chineseInput: ChineseInputController
    private lateinit var t9PunctCycler: T9PunctuationCycler
    private var t9PunctTimeout: Runnable? = null
    private lateinit var suggestions: SuggestionCoordinator
    private lateinit var navigation: NavigationStateController
    private lateinit var prediction: AsyncResourceLoader<EnglishPredictor>
    private lateinit var chinesePrediction: AsyncResourceLoader<ChinesePredictor>
    private var chinesePredictor: ChinesePredictor? = null
    private lateinit var englishHistory: FileUserHistory
    private lateinit var chineseHistory: FileChineseUserHistory
    private lateinit var chineseLearning: ChineseLearningTracker
    private lateinit var emoji: AsyncResourceLoader<EmojiData>
    private lateinit var emojiHistory: EmojiHistoryStore
    private lateinit var kaomojiHistory: KaomojiHistoryStore
    private lateinit var clipboard: ClipboardCoordinator
    private lateinit var rime: RimeController
    private lateinit var userDataBridge: UserDataServiceBridge
    private var kaomoji: List<String>? = null
    @Volatile
    private var destroyed = false
    private var keyboardShown = false
    private var composingObservedInEditor = false

    /** Owns the space-trackpad cursor gesture: drag mode, anchors, overlay. */
    private val trackpadCursor: TrackpadCursorController by lazy {
        TrackpadCursorController(object : TrackpadCursorController.Host {
            override val dragMode: TrackpadDragMode
                get() = currentSettings.trackpadDragMode
            override val connection: InputConnection?
                get() = currentInputConnection
            override val chineseComposing: Boolean
                get() = ::chineseInput.isInitialized && chineseInput.isComposing
            override val cursorIndex: Int
                get() = inputController.cursorIndex
            override val overlayHost: View?
                get() = if (::keyboardView.isInitialized) keyboardView else null
            override val accentColor: Int
                get() = if (::keyboardView.isInitialized) keyboardView.theme.accentSelected else 0
            override fun post(runnable: Runnable) {
                handler.post(runnable)
            }
            override fun postDelayed(runnable: Runnable, delayMs: Long) {
                handler.postDelayed(runnable, delayMs)
            }
            override fun removeCallbacks(runnable: Runnable) {
                handler.removeCallbacks(runnable)
            }
            override fun applyOffset(anchor: PreviewCursorAnchor, offset: Int, refresh: Boolean) {
                applyPreviewCursorOffset(anchor, offset, refresh)
            }
        })
    }

    /**
     * Newest copied text parked at the head of the candidate strip. The full
     * text lives here; the view only draws a short one-line label.
     */
    private var clipboardPeekText: String? = null

    /** Copy time + 15s: the chip is only offered inside this window. */
    private var clipboardPeekDeadlineMs = 0L

    /** The current copy has already been shown once; focus must not re-park it. */
    private var clipboardPeekShown = false

    /** The user typed, pasted or the window elapsed; never restore this copy. */
    private var clipboardPeekDismissed = false

    /** Invalidates the pending expiry runnable when a new copy or dismissal wins. */
    private var clipboardPeekGeneration = 0

    private val inputMode: InputMode get() = modeManager.inputMode
    private val currentSettings: KeyboardSettings get() = modeManager.currentSettings
    /** Space-bar trackpad drag style chosen in settings (off by default). */
    private val trackpadDragMode: TrackpadDragMode
        get() = currentSettings.trackpadDragMode

    override fun onCreate() {
        super.onCreate()
        modeManager = InputModeManager(
            settingsStore = KeyboardSettingsStore(this),
            inputModeStore = InputModeStore(this),
            host = createModeManagerHost(),
        ).apply { register() }

        chineseInput = ChineseInputController(
            editor = inputController,
            viewProvider = { if (::keyboardView.isInitialized) keyboardView else null },
            sessionProvider = { inputSession },
            handler = handler,
            settleMs = tuning.input.configurationSettleMs,
            isChineseMode = { inputMode.isChinese },
            canCompose = { chineseEligible() },
            textBeforeCursor = { length ->
                currentInputConnection?.getTextBeforeCursor(length, 0)
            },
            onWordCommitted = { committed, contextBefore ->
                chineseLearning.onChineseCommitted(
                    committed = committed,
                    contextBeforeWord = contextBefore,
                    fromPrediction = false,
                    learningAllowed = allowsPersonalizedLearning(),
                )
            },
            onComposingSpanEnded = { composingObservedInEditor = false },
            // Terminals and games (`TYPE_NULL`) cannot host a caret inside
            // marked text: keep the in-pinyin editing off so a cursor move
            // falls back to finishing the composition and sending DPAD.
            rawKeyInput = { InputController.isRawKeyInput(editorInfo) },
            // The in-pinyin caret swaps the bar for the prefix candidates even
            // while the trackpad keeps refresh() from running.
            onCandidatesChanged = { suggestions.showChineseCandidates() },
        )
        t9PunctCycler = T9PunctuationCycler(
            host = createT9PunctCyclerHost(),
            timeoutMs = tuning.gestures.t9PunctCycleTimeoutMs,
        )
        suggestions = SuggestionCoordinator(
            viewProvider = { if (::keyboardView.isInitialized) keyboardView else null },
            sessionProvider = { inputSession },
            editorInfoProvider = { editorInfo },
            inputModeProvider = { inputMode },
            connectionProvider = { currentInputConnection },
            inputTuning = tuning.input,
            chinesePredictorProvider = { chinesePredictor },
            chineseCaretPreviewProvider = { chineseInput.caretPreviewCandidates },
        )
        navigation = NavigationStateController(
            host = object : NavigationStateController.Host {
                override fun currentFieldKey(): EditorFieldKey? =
                    editorInfo?.let(EditorFieldKey::from)

                override fun snapshotUiState(): KeyboardUiState? =
                    if (::keyboardView.isInitialized) keyboardView.snapshotUiState() else null

                override fun restoreUiState(state: KeyboardUiState) {
                    if (::keyboardView.isInitialized) keyboardView.restoreUiState(state)
                }

                override fun postDelayed(runnable: Runnable, delayMs: Long) {
                    handler.postDelayed(runnable, delayMs)
                }

                override fun removeCallbacks(runnable: Runnable) {
                    handler.removeCallbacks(runnable)
                }
            },
            settleMs = tuning.input.configurationSettleMs,
        )
        initAsyncStoresAndLoaders()
        // Warm up prebuilt extraction and librime right on service creation
        // when Chinese is enabled so the first Chinese switch is immediate.
        modeManager.syncFromStore(persistResolved = true, refreshView = false)
        // Create InputSession immediately with PendingChineseEngine so Chinese
        // typing buffers cleanly from the very first keystroke without waiting
        // for the 32k English lexicon to finish parsing.
        inputSession = InputSession(
            predictor = null,
            chinese = PendingChineseEngine(inputMode.chineseSchema),
        )
        if (currentSettings.chineseEnabled) {
            rime.ensureAssets()
            if (inputMode.isChinese) {
                rime.prepare(inputMode.chineseSchema)
                ensureChinesePredictor()
            }
        }
        userDataBridge = UserDataServiceBridge(
            englishHistory = englishHistory,
            chineseHistory = chineseHistory,
            emojiHistory = emojiHistory,
            kaomojiHistory = kaomojiHistory,
            clipboard = clipboard,
            rime = rime,
            host = createUserDataBridgeHost(),
        )
        UserDataManager.attach(userDataBridge)
    }

    private fun initAsyncStoresAndLoaders() {
        englishHistory = FileUserHistory.loadAsync(
            file = StoragePaths.predictionHistoryFile(this),
            executor = HistorySaveScheduler::execute,
            onLoaded = {
                handler.post {
                    if (!destroyed && inputSession != null && !inputMode.isChinese) {
                        suggestions.refresh(refreshAutoCaps = false)
                    }
                }
            },
        )
        prediction = AsyncResourceLoader(
            context = this,
            handler = handler,
            executor = ::backgroundExecutor,
            isActive = { !destroyed },
            logTag = "PredictionLoader",
            onDiscard = { it.close() },
            load = { app -> EnglishPredictor(AssetLexicon.load(app), englishHistory) },
        )
        chineseHistory = FileChineseUserHistory.loadAsync(
            file = StoragePaths.chinesePredictionHistoryFile(this),
            executor = HistorySaveScheduler::execute,
            onLoaded = {
                handler.post {
                    if (!destroyed && inputMode.isChinese && keyboardShown) {
                        suggestions.refresh(refreshAutoCaps = false)
                    }
                }
            },
        )
        chineseLearning = ChineseLearningTracker(
            history = chineseHistory,
            matchedHeadProvider = { before -> chinesePredictor?.matchedHead(before) },
        )
        chinesePrediction = AsyncResourceLoader(
            context = this,
            handler = handler,
            executor = ::backgroundExecutor,
            isActive = { !destroyed },
            logTag = "ChinesePredictionLoader",
            cacheResult = true,
            shouldCache = { it.isReady },
            load = { app -> ChinesePredictor(ChineseAssetLexicon.load(app), chineseHistory) },
        )
        emoji = AsyncResourceLoader(
            context = this,
            handler = handler,
            executor = ::backgroundExecutor,
            isActive = { !destroyed },
            logTag = "EmojiLoader",
            cacheResult = true,
            shouldCache = { it.sections.isNotEmpty() },
            load = EmojiRepository::load,
        )
        emojiHistory = EmojiHistoryStore.loadAsync(
            file = StoragePaths.emojiHistoryFile(this),
            executor = HistorySaveScheduler::execute,
            onLoaded = {
                handler.post {
                    if (!destroyed && ::keyboardView.isInitialized) {
                        keyboardView.setEmojiHistory(emojiHistory.sorted())
                    }
                }
            },
        )
        kaomojiHistory = KaomojiHistoryStore.loadAsync(
            file = StoragePaths.kaomojiHistoryFile(this),
            executor = HistorySaveScheduler::execute,
            onLoaded = {
                handler.post {
                    if (!destroyed) refreshKaomojiIfActive()
                }
            },
        )
        clipboard = ClipboardCoordinator(
            context = this,
            handler = handler,
            ioExecutor = HistorySaveScheduler::execute,
            viewProvider = { if (::keyboardView.isInitialized) keyboardView else null },
            isKeyboardShown = { keyboardShown },
            onCopied = ::onClipboardTextCopied,
        ).apply { attach() }
        rime = RimeController(
            context = this,
            handler = handler,
            appVersionName = ::appVersionName,
            isActive = { !destroyed },
            onAsyncStateUpdated = { state ->
                if (!destroyed && keyboardShown && inputMode.isChinese && chineseInput.isComposing) {
                    chineseInput.onAsyncComposingUpdated(state)
                    suggestions.refresh(refreshAutoCaps = false)
                }
            },
            onReady = { engine ->
                val buffered = inputSession?.chineseComposing
                val schemaOk = engine.setSchema(inputMode.chineseSchema)
                inputSession?.replaceChineseEngine(engine)
                if (schemaOk) {
                    chineseInput.onEngineReady(buffered?.rawBuffer, buffered?.lockedPinyin)
                } else {
                    chineseInput.reset()
                }
                suggestions.refresh(refreshAutoCaps = false)
            },
            onError = { error ->
                if (!destroyed && keyboardShown && inputMode.isChinese && ::keyboardView.isInitialized) {
                    keyboardView.showToast(rimeErrorText(error))
                    true
                } else {
                    false
                }
            },
        )
    }

    override fun onCreateInputView(): View {
        trackpadCursor.discard()
        extendWindowIntoCutout()
        modeManager.syncFromStore(persistResolved = true, refreshView = false)
        keyboardView = KeyboardView(this, tuning = tuning).apply {
            listener = this@DeepKeyService
            // Qualify: inside apply, an unqualified read would resolve to the
            // view's own inputMode and the restored mode would be dropped.
            setInputMode(this@DeepKeyService.inputMode)
            theme = KeyboardTheme.from(this@DeepKeyService)
            setSettings(currentSettings)
        }
        ensurePredictor()
        emoji.ensureLoaded { data -> keyboardView.setEmojiData(data) }
        keyboardView.setEmojiHistory(emojiHistory.sorted())
        if (currentSettings.chineseEnabled && inputMode.isChinese) {
            rime.prepare(inputMode.chineseSchema)
            ensureChinesePredictor()
        }
        return keyboardView
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        trackpadCursor.discard()
        // Capture the old view before super/onEditorInfo resets or rebuilds it.
        val previousFieldKey = editorInfo?.let(EditorFieldKey::from)
        val fieldKey = EditorFieldKey.from(info)
        val preResetState =
            if (::keyboardView.isInitialized) keyboardView.snapshotUiState() else null
        val restorePreReset = restarting && previousFieldKey == fieldKey

        super.onStartInputView(info, restarting)
        editorInfo = info
        inputController.onSelectionChanged(info.initialSelStart, info.initialSelEnd)
        chineseLearning.reset()
        composingObservedInEditor = false
        keyboardShown = true
        t9PunctCycler.confirm()
        chineseInput.onStartInputView(fieldKey)

        // Resolve settings and any temporary English fallback before updating
        // editor policy, KeyboardView, and suggestion bar visibility so every
        // downstream step sees the final InputMode in a single pass.
        modeManager.syncForEditor(info, fieldKey)
        suggestions.onEditorInfoChanged(info)
        if (!::keyboardView.isInitialized) return
        keyboardView.exitKaomoji(notify = false)
        keyboardView.theme = KeyboardTheme.from(this)
        keyboardView.onEditorInfo(info)
        ensurePredictor()
        // Retry an earlier failed install/start on the next field focus.
        if (currentSettings.chineseEnabled && inputMode.isChinese) {
            rime.prepare(inputMode.chineseSchema)
            ensureChinesePredictor()
        }
        // The rotation snapshot is applied after onEditorInfo() has reset the
        // new view; clipboard entries are reloaded first so a restored
        // clipboard page has its records.
        clipboard.syncEntriesToView()
        var restored = navigation.restore(fieldKey)
        if (restored == null && restorePreReset && preResetState != null) {
            // The service can see onStartInputView before onConfigurationChanged
            // (or the view may be rebuilt during super). Fall back to the
            // snapshot taken before this method reset anything.
            keyboardView.restoreUiState(preResetState)
            restored = preResetState
        }
        suggestions.refresh()
        if (restored != null && restored.page == null) {
            // Shift and the kaomoji strip depend on the candidates that
            // suggestions.refresh() has just installed, so restore them after
            // it; auto-capitalization must not override the saved modifier.
            keyboardView.restoreShift(restored.shiftState, restored.shiftManual)
            if (restored.kaomojiActive &&
                inputMode.isChinese &&
                chineseEligible()
            ) {
                val list = kaomojiList()
                if (list.isNotEmpty()) keyboardView.setKaomojiCandidates(list)
            }
        }
        // Copies made while the keyboard was hidden may have been received by
        // the process-level listener; if the process was restarted, compare the
        // system clipboard with the stored history instead.
        clipboard.syncFromSystem()
        restoreClipboardPeek()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        inputController.onSelectionChanged(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // True when the pinyin text was still intact and the keyboard re-marked
        // it: the -1/-1 report is then a dropped marking, not a commit.
        val composingRescued = chineseInput.onEditorSelection(newSelStart, candidatesStart, candidatesEnd)
        val hasLocalComposing = (::chineseInput.isInitialized && chineseInput.isComposing) ||
            (::t9PunctCycler.isInitialized && t9PunctCycler.isActive)
        if (hasLocalComposing) {
            if (candidatesStart >= 0 && candidatesEnd > candidatesStart) {
                composingObservedInEditor = true
            } else if (candidatesStart < 0 && candidatesEnd < 0 && composingObservedInEditor) {
                // Editor previously acknowledged our composing span and now
                // explicitly cleared it (e.g. user tapped elsewhere in the field).
                composingObservedInEditor = false
                if (!composingRescued) {
                    if (::t9PunctCycler.isInitialized && t9PunctCycler.isActive) {
                        t9PunctCycler.reset()
                    }
                    if (::chineseInput.isInitialized && chineseInput.isComposing) {
                        chineseInput.reset()
                        chineseLearning.reset()
                    }
                }
            }
        } else {
            composingObservedInEditor = false
        }
        suggestions.refresh()
    }

    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo?) {
        trackpadCursor.onCursorAnchor(cursorAnchorInfo)
    }

    override fun onTrackpadPending() = trackpadCursor.onPending()

    override fun onTrackpadStarted() = trackpadCursor.onStarted()

    override fun onTrackpadDrag(x: Float, y: Float): Boolean = trackpadCursor.onDrag(x, y)

    override fun onTrackpadStopped() = trackpadCursor.onStopped()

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
            finishTransientInput(
                chineseCommit = ChineseCommit.TYPED_LETTERS,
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

    override fun onFinishInputView(finishingInput: Boolean) {
        trackpadCursor.discard()
        keyboardShown = false
        composingObservedInEditor = false
        t9PunctCycler.confirm()
        chineseInput.onFinishInputView()
        if (::keyboardView.isInitialized) {
            keyboardView.dismissToast()
            keyboardView.exitKaomoji(notify = false)
            keyboardView.closeEmojiPage(notify = false)
            keyboardView.closeClipboardPage(notify = false)
            keyboardView.cancelTouch()
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        trackpadCursor.discard()
        // Capture rotation-sensitive state before the framework resets or
        // rebuilds the input view inside super.onConfigurationChanged().
        if (::t9PunctCycler.isInitialized) t9PunctCycler.confirm()
        if (::navigation.isInitialized) navigation.onConfigurationChanged()
        if (::chineseInput.isInitialized) chineseInput.onConfigurationChanged()
        super.onConfigurationChanged(newConfig)
        extendWindowIntoCutout()
        if (::keyboardView.isInitialized) {
            keyboardView.theme = KeyboardTheme.from(this)
        }
    }

    override fun onFinishInput() {
        trackpadCursor.discard()
        inputController.resetSelection()
        composingObservedInEditor = false
        if (::t9PunctCycler.isInitialized) t9PunctCycler.reset()
        if (::chineseLearning.isInitialized) chineseLearning.reset()
        if (::chineseInput.isInitialized) chineseInput.onFinishInput()
        super.onFinishInput()
    }

    override fun onDestroy() {
        trackpadCursor.discard()
        destroyed = true
        if (::userDataBridge.isInitialized) UserDataManager.detach(userDataBridge)
        if (::modeManager.isInitialized) modeManager.unregister()
        if (::t9PunctCycler.isInitialized) t9PunctCycler.reset()
        if (::chineseInput.isInitialized) chineseInput.onDestroy()
        if (::navigation.isInitialized) navigation.reset()
        handler.removeCallbacksAndMessages(null)
        background?.shutdown()
        inputSession?.close()
        inputSession = null
        if (::englishHistory.isInitialized) englishHistory.close()
        if (::chineseHistory.isInitialized) chineseHistory.close()
        if (::emojiHistory.isInitialized) emojiHistory.close()
        if (::kaomojiHistory.isInitialized) kaomojiHistory.close()
        if (::clipboard.isInitialized) clipboard.close()
        if (::rime.isInitialized) rime.close()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /**
     * Let the IME window paint the keyboard background under the camera
     * cutout. The key content stays in its safe centered area; this only
     * removes the app-colored strip beside it in full-screen apps.
     */
    private fun extendWindowIntoCutout() {
        val wmWindow = window?.window ?: return
        val attrs = wmWindow.attributes
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (attrs.layoutInDisplayCutoutMode != mode) {
            attrs.layoutInDisplayCutoutMode = mode
            wmWindow.attributes = attrs
        }
    }

    private enum class ChineseCommit { NONE, TYPED_LETTERS, PENDING_CANDIDATE }

    private fun finishTransientInput(
        exitKaomoji: Boolean = true,
        confirmT9Punct: Boolean = true,
        chineseCommit: ChineseCommit = ChineseCommit.NONE,
        resetLearning: Boolean = false,
    ): Boolean {
        if (exitKaomoji && ::keyboardView.isInitialized) {
            keyboardView.exitKaomoji(notify = false)
        }
        if (confirmT9Punct && ::t9PunctCycler.isInitialized) {
            t9PunctCycler.confirm()
        }
        val committed = when (chineseCommit) {
            ChineseCommit.NONE -> false
            ChineseCommit.TYPED_LETTERS -> chineseInput.commitTypedLetters()
            ChineseCommit.PENDING_CANDIDATE -> chineseInput.commitPending()
        }
        if (resetLearning && ::chineseLearning.isInitialized) {
            chineseLearning.reset()
        }
        return committed
    }

    private fun finishComposingForOverlay() {
        finishTransientInput(chineseCommit = ChineseCommit.TYPED_LETTERS)
        suggestions.refresh()
    }

    override fun onChar(text: String) {
        dismissClipboardPeekOnTyping()
        finishTransientInput()
        if (chineseInput.inputChar(text)) {
            suggestions.refresh()
            return
        }
        chineseLearning.reset()
        inputController.commit(text)
        suggestions.refresh()
    }

    override fun onT9Token(token: Char) {
        dismissClipboardPeekOnTyping()
        finishTransientInput()
        if (chineseInput.inputT9Token(token)) {
            suggestions.refresh()
        }
    }

    override fun onT9PunctuationTap(keyId: String) {
        dismissClipboardPeekOnTyping()
        val set = T9PunctSet.forKeyId(keyId) ?: return
        finishTransientInput(
            confirmT9Punct = false,
            chineseCommit = ChineseCommit.PENDING_CANDIDATE,
            resetLearning = true,
        )
        val eligible = chineseEligible()
        t9PunctCycler.tap(set, allowComposing = eligible)
        if (!eligible) {
            suggestions.refresh()
        }
    }

    override fun onT9PunctuationCandidateSelected(text: String) {
        dismissClipboardPeekOnTyping()
        chineseLearning.reset()
        if (!t9PunctCycler.selectCandidate(text)) {
            inputController.commit(text)
        }
        suggestions.refresh()
    }

    override fun onT9PunctuationConfirm() {
        if (t9PunctCycler.confirm()) {
            suggestions.refresh(refreshAutoCaps = false)
        }
    }

    override fun onT9PunctuationPanelExpandedChanged(expanded: Boolean) {
        t9PunctCycler.setPanelExpanded(expanded)
    }

    override fun onChinesePinyinSelected(index: Int) {
        if (!inputMode.isT9) return
        if (chineseInput.selectPinyin(index)) {
            suggestions.refresh(refreshAutoCaps = false)
        }
    }

    override fun onChinesePinyinCycle() {
        if (!inputMode.isT9) return
        if (chineseInput.cyclePinyin()) {
            suggestions.refresh(refreshAutoCaps = false)
        }
    }

    override fun onAccentChar(text: String) {
        dismissClipboardPeekOnTyping()
        // Tone-marked letters keep typed pinyin as literal text; punctuation
        // variants follow the standard "commit candidate first" rule.
        val commitMode = when {
            !inputMode.isChinese -> ChineseCommit.NONE
            text.any { it.isLetter() } -> ChineseCommit.TYPED_LETTERS
            else -> ChineseCommit.PENDING_CANDIDATE
        }
        finishTransientInput(chineseCommit = commitMode, resetLearning = true)
        inputController.commit(text)
        suggestions.refresh()
    }

    override fun onDelete(): Boolean = onDelete(isRepeat = false)

    override fun onDelete(isRepeat: Boolean): Boolean {
        dismissClipboardPeekOnTyping()
        keyboardView.exitKaomoji(notify = false)
        if (t9PunctCycler.backspace()) {
            suggestions.refresh()
            return true
        }
        when (chineseInput.delete(isRepeat = isRepeat)) {
            ChineseInputController.DeleteOutcome.Handled -> {
                suggestions.refresh()
                return true
            }
            ChineseInputController.DeleteOutcome.StopRepeat -> {
                // Consumed, but nothing was removed: tell the repeat controller
                // to stop instead of spinning on a successful no-op.
                suggestions.refresh()
                return false
            }
            ChineseInputController.DeleteOutcome.NotHandled -> Unit
        }
        chineseLearning.reset()
        val deleted = inputController.delete(editorInfo, isRepeat = isRepeat)
        suggestions.refresh()
        return deleted
    }

    override fun onDeleteRepeatEnded() {
        if (destroyed || !keyboardShown) return
        chineseInput.finishDeleteRepeat()
        suggestions.refresh()
    }

    /** Held delete slid up: drop everything in the editor. */
    override fun onClearText() {
        dismissClipboardPeekOnTyping()
        keyboardView.exitKaomoji(notify = false)
        if (::t9PunctCycler.isInitialized) t9PunctCycler.reset()
        chineseInput.reset()
        inputController.clearAll()
        suggestions.refresh()
    }

    /** Held delete slid down: put the last deleted run back. */
    override fun onUndoDelete() {
        dismissClipboardPeekOnTyping()
        keyboardView.exitKaomoji(notify = false)
        if (::t9PunctCycler.isInitialized) t9PunctCycler.reset()
        chineseInput.reset()
        if (inputController.undoDelete()) suggestions.refresh()
    }
    override fun onSpace() {
        dismissClipboardPeekOnTyping()
        finishTransientInput()
        if (chineseInput.space()) {
            suggestions.refresh()
            return
        }
        chineseLearning.reset()
        // Capture the word before the space so local learning sees it.
        if (inputMode == InputMode.ENGLISH) {
            inputSession?.recordWordBefore(
                currentInputConnection?.getTextBeforeCursor(
                    tuning.input.beforeContextChars,
                    0,
                ),
            )
        }
        inputController.space()
        suggestions.refresh()
    }

    override fun onReturn() {
        dismissClipboardPeekOnTyping()
        // Capture Chinese input state before commitTypedLetters() clears composing.
        val inChineseInputState = keyboardView.isChineseInputState()
        val committedPinyin = finishTransientInput(
            chineseCommit = ChineseCommit.TYPED_LETTERS,
            resetLearning = true,
        )
        // Chinese composing state (across letters, numbers, and symbols pages)
        // turns Return into iOS's 确认 key: commit only the typed letters with no
        // candidate, no editor action, and no newline, staying on the current page.
        if (inChineseInputState && committedPinyin) {
            suggestions.refresh()
            return
        }
        inputController.performReturn(editorInfo)
        suggestions.refresh()
    }

    override fun onLanguageSwitch() {
        modeManager.onLanguageSwitch()
    }

    override fun onEmojiMenuSelected() {
        // The emoji page has no composing/candidate UI; follow the 确认 rule.
        finishComposingForOverlay()
        keyboardView.showEmojiPage()
        emoji.ensureLoaded { data -> keyboardView.setEmojiData(data) }
    }

    override fun onClipboardMenuSelected() {
        // The clipboard page has no composing UI; follow the 确认 rule.
        finishComposingForOverlay()
        clipboard.syncEntriesToView()
        keyboardView.showClipboardPage()
    }

    override fun onHideKeyboardMenuSelected() {
        finishComposingForOverlay()
        requestHideSelf(0)
    }

    override fun onEmoji(text: String) {
        dismissClipboardPeekOnTyping()
        chineseLearning.reset()
        if (allowsPersonalizedLearning()) {
            emojiHistory.record(text)
            keyboardView.setEmojiHistory(emojiHistory.sorted())
        }
        inputController.commit(text)
    }

    override fun onEmojiPageClosed() {
        suggestions.refresh()
    }

    /**
     * A fresh copy landed while the IME process is alive: start its 15-second
     * one-shot window and park a short label at the head of the strip.
     */
    private fun onClipboardTextCopied(text: String) {
        if (text.isBlank() || destroyed) return
        clipboardPeekGeneration += 1
        val generation = clipboardPeekGeneration
        clipboardPeekText = text
        clipboardPeekDeadlineMs = System.currentTimeMillis() + ClipboardPeek.TTL_MS
        clipboardPeekShown = false
        clipboardPeekDismissed = false
        handler.postDelayed(
            {
                if (clipboardPeekGeneration == generation) expireClipboardPeek()
            },
            ClipboardPeek.TTL_MS,
        )
        if (keyboardShown && ::keyboardView.isInitialized) {
            showClipboardPeekOnce()
        }
    }

    /** True when the focused field may show text candidates at all. */
    private fun clipboardPeekEligible(): Boolean {
        val info = editorInfo ?: return false
        return if (inputMode.isChinese) {
            SuggestionEligibility.allowsChinese(info.inputType)
        } else {
            SuggestionEligibility.showsSuggestions(info.inputType)
        }
    }

    /**
     * Shows the current copy at most once. The view keeps the label across
     * refreshes until [expireClipboardPeek] or [dismissClipboardPeek] clears
     * it; a focus change must not park the same copy again.
     */
    private fun showClipboardPeekOnce() {
        val text = clipboardPeekText ?: return
        if (clipboardPeekDismissed || clipboardPeekShown) return
        if (!ClipboardPeek.isWithinWindow(System.currentTimeMillis(), clipboardPeekDeadlineMs)) {
            expireClipboardPeek()
            return
        }
        if (!::keyboardView.isInitialized || !clipboardPeekEligible()) return
        clipboardPeekShown = true
        keyboardView.setClipboardPeek(text)
    }

    /** Ends the current copy's offer without letting focus re-create it. */
    private fun expireClipboardPeek() {
        clipboardPeekGeneration += 1
        clipboardPeekDismissed = true
        clipboardPeekText = null
        clipboardPeekShown = false
        clipboardPeekDeadlineMs = 0L
        if (::keyboardView.isInitialized) keyboardView.setClipboardPeek(null)
    }

    /**
     * The user started typing (or otherwise chose normal input): drop the chip
     * immediately and do not restore it for this copy.
     */
    private fun dismissClipboardPeekOnTyping() {
        if (clipboardPeekText != null || clipboardPeekShown) dismissClipboardPeek()
    }

    private fun dismissClipboardPeek() {
        clipboardPeekGeneration += 1
        clipboardPeekDismissed = true
        clipboardPeekText = null
        clipboardPeekShown = false
        clipboardPeekDeadlineMs = 0L
        if (::keyboardView.isInitialized) keyboardView.setClipboardPeek(null)
    }

    /**
     * On focus, only a copy that has not been shown yet may appear. A copy that
     * already appeared, was dismissed by typing, or is older than 15 seconds is
     * never restored.
     */
    private fun restoreClipboardPeek() {
        if (!::keyboardView.isInitialized) return
        if (clipboardPeekText == null || clipboardPeekDismissed) {
            keyboardView.setClipboardPeek(null)
            return
        }
        if (!ClipboardPeek.isWithinWindow(System.currentTimeMillis(), clipboardPeekDeadlineMs)) {
            expireClipboardPeek()
            return
        }
        if (!clipboardPeekShown) showClipboardPeekOnce()
    }

    override fun onClipboardPeekSelected() {
        val text = clipboardPeekText ?: return
        dismissClipboardPeek()
        keyboardView.exitKaomoji(notify = false)
        chineseLearning.reset()
        // Pasting a copied text replaces any half-finished T9 composition.
        if (::t9PunctCycler.isInitialized) t9PunctCycler.reset()
        chineseInput.reset()
        inputController.commit(text)
        suggestions.refresh()
    }

    override fun onClipboardEntry(text: String) {
        dismissClipboardPeek()
        chineseLearning.reset()
        // The page stays open so several records can be inserted in a row.
        inputController.commit(text)
    }

    override fun onClipboardClear(tab: ClipboardTab) {
        clipboard.clearTab(tab)
    }

    override fun onClipboardDelete(tab: ClipboardTab, text: String) {
        clipboard.deleteItem(tab, text)
    }

    override fun onClipboardFavorite(text: String) {
        clipboard.addFavorite(text)
    }

    override fun onClipboardMoveFavorite(text: String, delta: Int) {
        clipboard.moveFavorite(text, delta)
    }

    override fun onClipboardPageClosed() {
        suggestions.refresh()
    }

    override fun onKaomoji() {
        if (!inputMode.isChinese || !chineseEligible()) return
        // Entering the picker follows the punctuation jump rule: commit the
        // first candidate if composing, with no editor action or newline.
        finishTransientInput(exitKaomoji = false, chineseCommit = ChineseCommit.PENDING_CANDIDATE)
        val list = kaomojiList()
        if (list.isEmpty()) return
        keyboardView.setKaomojiCandidates(list)
        suggestions.refresh()
    }

    override fun onKaomojiSelected(text: String) {
        chineseLearning.reset()
        if (allowsPersonalizedLearning() && ::kaomojiHistory.isInitialized) {
            kaomojiHistory.record(text)
        }
        inputController.commit(text)
        keyboardView.exitKaomoji(notify = false)
        suggestions.refresh()
    }

    override fun onKaomojiClosed() {
        suggestions.refresh()
    }

    override fun onMoveCursor(direction: Int) {
        // An unfinished pinyin buffer stays editable: every step moves the
        // insertion point inside the buffer instead of the editor selection,
        // which would finish the marked text and commit the letters.
        if (chineseInput.moveComposingCaret(direction)) return
        val committedPinyin = finishTransientInput(
            chineseCommit = ChineseCommit.TYPED_LETTERS,
            resetLearning = true,
        )
        val moved = inputController.moveCursor(direction, editorInfo)
        if (committedPinyin || moved) {
            suggestions.refresh()
        }
    }

    override fun onTrackpadEnded() {
        if (destroyed || !keyboardShown) return
        suggestions.refresh()
    }

    override fun onSuggestion(index: Int) {
        if (inputMode != InputMode.ENGLISH) return
        dismissClipboardPeekOnTyping()
        val session = inputSession ?: return
        val suggestion = session.takeSuggestion(index) ?: return
        inputController.commitSuggestion(suggestion)
        suggestion.learnWord?.let { session.recordCommitted(it, suggestion.previousWord) }
        suggestions.refresh()
    }

    override fun onCandidate(index: Int) {
        // Clear editor-observed composing flag before prefix commit so any
        // transient candidatesStart = -1 callback on non-batching editors
        // cannot wipe the remaining composition.
        composingObservedInEditor = false
        dismissClipboardPeekOnTyping()
        if (!chineseInput.selectCandidate(index)) return
        suggestions.refresh()
    }

    override fun onChinesePredictionSelected(text: String) {
        if (!inputMode.isChinese) return
        dismissClipboardPeekOnTyping()
        finishTransientInput()
        val before = currentInputConnection?.getTextBeforeCursor(
            ChinesePredictor.CONTEXT_CHARS,
            0,
        )
        inputController.commit(text)
        chineseLearning.onChineseCommitted(
            committed = text,
            contextBeforeWord = before,
            fromPrediction = true,
            learningAllowed = allowsPersonalizedLearning(),
        )
        suggestions.refresh()
    }

    override fun onPlaneChanged() {
        if (inputMode.isChinese) {
            suggestions.refresh(refreshAutoCaps = false)
        }
    }

    override fun onShiftStateChanged() {
        suggestions.refresh(refreshAutoCaps = false)
    }

    /**
     * Long-press on Shift: force or remove a syllable break (`xian` -> `xi'an`).
     *
     * Twenty-six key only: the nine-key grid ships its own「分隔」key, which
     * writes the same manual separator into the raw T9 buffer, so this gesture
     * stays a no-op there instead of fighting that key.
     */
    override fun onSyllableBreak() {
        if (inputMode.isT9) return
        if (!chineseInput.toggleSyllableBreak()) return
        keyboardView.feedback(FeedbackEvent.SYLLABLE_BREAK)
        suggestions.refresh()
    }

    private fun createModeManagerHost(): InputModeManager.Host =
        object : InputModeManager.Host {
            override fun currentEditorInfo(): EditorInfo? = editorInfo

            override fun applySettingsToView(settings: KeyboardSettings) {
                if (::keyboardView.isInitialized) {
                    keyboardView.setSettings(settings)
                }
            }

            override fun onChineseEnabledTurnedOn() {
                if (::rime.isInitialized) rime.ensureAssets()
            }

            override fun onModeResolvedSilently(mode: InputMode) {
                if (mode.isChinese) {
                    inputSession?.setChineseSchema(mode.chineseSchema)
                }
            }

            override fun onBeforeModeSwitch() {
                // Same rule as Return: typed letters go to the editor,
                // unselected candidate is discarded.
                finishTransientInput(
                    chineseCommit = if (::chineseInput.isInitialized) {
                        ChineseCommit.TYPED_LETTERS
                    } else {
                        ChineseCommit.NONE
                    },
                    resetLearning = true,
                )
                if (::chineseInput.isInitialized) {
                    chineseInput.reset()
                }
            }

            override fun onAfterModeSwitch(mode: InputMode, refreshSuggestions: Boolean) {
                if (::keyboardView.isInitialized) {
                    keyboardView.setInputMode(mode)
                }
                if (mode.isChinese) {
                    inputSession?.setChineseSchema(mode.chineseSchema)
                    if (::rime.isInitialized) {
                        rime.clearError()
                        rime.prepare(mode.chineseSchema)
                    }
                    ensureChinesePredictor()
                }
                if (refreshSuggestions && ::suggestions.isInitialized && ::keyboardView.isInitialized) {
                    suggestions.refresh()
                }
            }
        }

    private fun createUserDataBridgeHost(): UserDataServiceBridge.Host =
        object : UserDataServiceBridge.Host {
            override val isDestroyed: Boolean get() = destroyed
            override val isKeyboardShown: Boolean get() = keyboardShown
            override val inputMode: InputMode get() = this@DeepKeyService.inputMode

            override fun prepareChineseEngineReset() {
                chineseLearning.reset()
                chineseInput.commitTypedLetters()
                chineseInput.reset()
                composingObservedInEditor = false
                rime.cancelPending()
                inputSession?.replaceChineseEngine(PendingChineseEngine(inputMode.chineseSchema))
                suggestions.refresh(refreshAutoCaps = false)
            }

            override fun refreshSuggestions() {
                suggestions.refresh(refreshAutoCaps = false)
            }

            override fun clearEmojiHistoryInView() {
                if (::keyboardView.isInitialized) {
                    keyboardView.setEmojiHistory(emptyList())
                }
            }

            override fun refreshKaomojiIfActive() {
                this@DeepKeyService.refreshKaomojiIfActive()
            }
        }

    private fun createT9PunctCyclerHost(): T9PunctuationCycler.Host =
        object : T9PunctuationCycler.Host {
            override fun scheduleTimeout(delayMs: Long, action: () -> Unit) {
                cancelTimeout()
                val runnable = Runnable {
                    t9PunctTimeout = null
                    action()
                    if (!destroyed && keyboardShown && ::suggestions.isInitialized) {
                        suggestions.refresh(refreshAutoCaps = false)
                    }
                }
                t9PunctTimeout = runnable
                handler.postDelayed(runnable, delayMs)
            }

            override fun cancelTimeout() {
                t9PunctTimeout?.let(handler::removeCallbacks)
                t9PunctTimeout = null
            }

            override fun setComposingPunctuation(text: String) {
                inputController.setComposingText(text)
            }

            override fun commitReplacement(text: String) {
                composingObservedInEditor = false
                inputController.commit(text)
            }

            override fun finishComposingPunctuation() {
                composingObservedInEditor = false
                inputController.finishComposing()
            }

            override fun clearComposingPunctuation() {
                composingObservedInEditor = false
                inputController.clearComposing()
            }

            override fun onStateChanged(activeKeyId: String?, stripCandidates: List<String>?) {
                if (::keyboardView.isInitialized) {
                    keyboardView.setT9PunctuationState(activeKeyId, stripCandidates)
                }
            }
        }

    private fun refreshKaomojiIfActive() {
        if (::keyboardView.isInitialized && keyboardView.isKaomojiActive) {
            val list = kaomojiList()
            if (list.isNotEmpty()) keyboardView.setKaomojiCandidates(list)
        }
    }

    private fun ensureChinesePredictor() {
        if (destroyed || chinesePredictor != null) return
        chinesePrediction.ensureLoaded { predictor ->
            if (destroyed) return@ensureLoaded
            chinesePredictor = predictor
            if (inputMode.isChinese && keyboardShown) {
                suggestions.refresh(refreshAutoCaps = false)
            }
        }
    }

    private fun ensurePredictor() {
        val session = inputSession ?: return
        if (destroyed || session.hasEnglishPredictor) return
        prediction.ensureLoaded { predictor ->
            if (destroyed || !predictor.isReady) {
                predictor.close()
                return@ensureLoaded
            }
            val currentSession = inputSession
            if (currentSession == null) {
                predictor.close()
                return@ensureLoaded
            }
            currentSession.setPredictor(predictor)
            editorInfo?.let(currentSession::updateEditorPolicy)
            suggestions.refresh(refreshAutoCaps = false)
        }
    }

    private fun rimeErrorText(error: RimeAssets.Error): String = when (error) {
        RimeAssets.Error.NO_SPACE -> KeyboardStrings.rimeNoSpace(RimeAssets.requiredSpaceMb(this))
        RimeAssets.Error.UNSUPPORTED -> KeyboardStrings.RIME_UNSUPPORTED
        RimeAssets.Error.VERSION_MISMATCH -> KeyboardStrings.RIME_VERSION_MISMATCH
        RimeAssets.Error.EXTRACT_FAILED -> KeyboardStrings.RIME_EXTRACT_FAILED
    }

    private fun backgroundExecutor(): ExecutorService {
        background?.let { return it }
        return Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "engine-loader")
        }.also { background = it }
    }

    private fun appVersionName(): String =
        StoragePaths.appVersionName(this, fallback = "0")

    private fun chineseEligible(): Boolean =
        editorInfo?.let { SuggestionEligibility.allowsChinese(it.inputType, it.imeOptions) } == true

    private fun allowsPersonalizedLearning(): Boolean =
        editorInfo?.let {
            SuggestionEligibility.allowsPersonalizedLearning(it.inputType, it.imeOptions)
        } == true

    private fun kaomojiList(): List<String> {
        val catalog = kaomoji ?: KaomojiRepository.load(this).also { kaomoji = it }
        return if (::kaomojiHistory.isInitialized) {
            kaomojiHistory.orderCatalog(catalog)
        } else {
            catalog
        }
    }
}
