package com.copydeep.deepkey.ime

import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.ime.chinese.PendingChineseEngine
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.ime.chinese.T9Pinyin
import com.copydeep.deepkey.ime.clipboard.ClipboardCoordinator
import com.copydeep.deepkey.ime.clipboard.ClipboardEntry
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.ime.emoji.EmojiData
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.emoji.EmojiRepository
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiRepository
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import com.copydeep.deepkey.ime.prediction.ChineseAssetLexicon
import com.copydeep.deepkey.ime.prediction.ChineseHistorySnapshot
import com.copydeep.deepkey.ime.prediction.ChineseLearningTracker
import com.copydeep.deepkey.ime.prediction.ChinesePredictor
import com.copydeep.deepkey.ime.prediction.EnglishHistorySnapshot
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import com.copydeep.deepkey.ime.prediction.SuggestionEligibility
import com.copydeep.deepkey.keyboard.InputMode
import com.copydeep.deepkey.keyboard.KeyboardTheme
import com.copydeep.deepkey.keyboard.KeyboardUiState
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import java.io.File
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
    private var inputMode = InputMode.ENGLISH
    private lateinit var chineseInput: ChineseInputController
    private lateinit var suggestions: SuggestionCoordinator
    private lateinit var navigation: NavigationStateController
    private lateinit var inputModeStore: InputModeStore
    private lateinit var settingsStore: KeyboardSettingsStore
    private var currentSettings: KeyboardSettings = KeyboardSettings.Default

    // Nine-key Chinese (T9): the digits typed on the keypad, the pinyin
    // readings they expand to, and which reading `选拼音` is currently showing.
    private val t9Digits = StringBuilder()
    private var t9Spellings: List<String> = emptyList()
    private var t9SpellingIndex = 0

    /** Readings as shown in the strip: the selected one first, so it is highlighted. */
    private var t9StripReadings: List<String> = emptyList()

    /** Digits covered by the reading currently shown (a prefix while typing). */
    private var t9ReadingDigits = 0

    private companion object {
        /** Cap on the T9 digit buffer so a held key cannot grow it forever. */
        const val MAX_T9_DIGITS = 24
    }

    private val settingsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (KeyboardSettingsStore.isSettingsKey(key)) {
                applySettings(settingsStore.load())
            }
        }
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
    private var kaomoji: List<String>? = null
    private var destroyed = false
    private var keyboardShown = false
    private val userDataHook = object : UserDataManager.LiveServiceHook {
        override fun englishSnapshot(): EnglishHistorySnapshot =
            englishHistory.snapshot()

        override fun chineseHistorySnapshot(): ChineseHistorySnapshot =
            chineseHistory.snapshot()

        override fun emojiSnapshot(): List<Pair<String, Int>> =
            emojiHistory.snapshot()

        override fun kaomojiSnapshot(): List<Pair<String, Int>> =
            kaomojiHistory.snapshot()

        override fun clipboardSnapshot(): List<ClipboardEntry> =
            clipboard.entriesSnapshot()

        override fun clearEnglish(onComplete: (Boolean) -> Unit) {
            UserDataManager.runIo(
                task = { englishHistory.clearAndConfirm() },
                onComplete = { ok ->
                    if (!destroyed) {
                        suggestions.refresh(refreshAutoCaps = false)
                    }
                    onComplete(ok)
                },
            )
        }

        override fun clearChinese(userDbDir: File, onComplete: (Boolean) -> Unit) {
            chineseLearning.reset()
            chineseInput.commitTypedLetters()
            chineseInput.reset()
            inputSession?.replaceChineseEngine(PendingChineseEngine())
            suggestions.refresh(refreshAutoCaps = false)
            UserDataManager.runIo(
                task = { chineseHistory.clearAndConfirm() },
                onComplete = { historyOk ->
                    if (!destroyed && inputMode.isChinese && keyboardShown) {
                        suggestions.refresh(refreshAutoCaps = false)
                    }
                    rime.resetUserDb(
                        userDbDir = userDbDir,
                        restartAfter = inputMode.isChinese,
                        onComplete = { rimeOk -> onComplete(historyOk && rimeOk) },
                    )
                },
            )
        }

        override fun clearEmoji(onComplete: (Boolean) -> Unit) {
            UserDataManager.runIo(
                task = { emojiHistory.clear() },
                onComplete = { ok ->
                    if (!destroyed && ::keyboardView.isInitialized) {
                        keyboardView.setEmojiHistory(emptyList())
                    }
                    onComplete(ok)
                },
            )
        }

        override fun clearKaomoji(onComplete: (Boolean) -> Unit) {
            UserDataManager.runIo(
                task = { kaomojiHistory.clear() },
                onComplete = { ok ->
                    if (!destroyed && ::keyboardView.isInitialized && keyboardView.isKaomojiActive) {
                        val list = kaomojiList()
                        if (list.isNotEmpty()) keyboardView.setKaomojiCandidates(list)
                    }
                    onComplete(ok)
                },
            )
        }

        override fun clearClipboard(onComplete: (Boolean) -> Unit) {
            clipboard.clearAllAsync(onComplete)
        }

        override fun clearAll(userDbDir: File, onComplete: (Boolean) -> Unit) {
            chineseLearning.reset()
            chineseInput.commitTypedLetters()
            chineseInput.reset()
            inputSession?.replaceChineseEngine(PendingChineseEngine())
            suggestions.refresh(refreshAutoCaps = false)
            UserDataManager.runIo(
                task = {
                    val englishOk = englishHistory.clearAndConfirm()
                    val chineseHistoryOk = chineseHistory.clearAndConfirm()
                    val emojiOk = emojiHistory.clear()
                    val kaomojiOk = kaomojiHistory.clear()
                    val clipboardOk = clipboard.clearAllSync()
                    englishOk && chineseHistoryOk && emojiOk && kaomojiOk && clipboardOk
                },
                onComplete = { localOk ->
                    if (!destroyed) {
                        clipboard.onClearedAllOnMain()
                        if (::keyboardView.isInitialized) {
                            keyboardView.setEmojiHistory(emptyList())
                            if (keyboardView.isKaomojiActive) {
                                val list = kaomojiList()
                                if (list.isNotEmpty()) keyboardView.setKaomojiCandidates(list)
                            }
                        }
                        suggestions.refresh(refreshAutoCaps = false)
                    }
                    rime.resetUserDb(
                        userDbDir = userDbDir,
                        restartAfter = inputMode.isChinese,
                        onComplete = { chineseOk -> onComplete(localOk && chineseOk) },
                    )
                },
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        inputModeStore = InputModeStore(this)
        settingsStore = KeyboardSettingsStore(this).apply {
            registerListener(settingsListener)
        }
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
        )
        suggestions = SuggestionCoordinator(
            viewProvider = { if (::keyboardView.isInitialized) keyboardView else null },
            sessionProvider = { inputSession },
            editorInfoProvider = { editorInfo },
            inputModeProvider = { inputMode },
            connectionProvider = { currentInputConnection },
            inputTuning = tuning.input,
            chinesePredictorProvider = { chinesePredictor },
            punctPickerActive = { punctPickerOpen },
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
                    if (!destroyed && ::keyboardView.isInitialized && keyboardView.isKaomojiActive) {
                        val list = kaomojiList()
                        if (list.isNotEmpty()) keyboardView.setKaomojiCandidates(list)
                    }
                }
            },
        )
        clipboard = ClipboardCoordinator(
            context = this,
            handler = handler,
            ioExecutor = HistorySaveScheduler::execute,
            viewProvider = { if (::keyboardView.isInitialized) keyboardView else null },
            isKeyboardShown = { keyboardShown },
        ).apply { attach() }
        rime = RimeController(
            context = this,
            handler = handler,
            appVersionName = ::appVersionName,
            isActive = { !destroyed },
            onReady = { engine ->
                val buffered = inputSession?.chineseComposing?.text
                inputSession?.replaceChineseEngine(engine)
                chineseInput.onEngineReady(buffered)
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
        // Warm up prebuilt extraction and librime right on service creation
        // when Chinese is enabled so the first Chinese switch is immediate.
        syncSettingsAndMode(settingsStore.load(), persistResolved = true, refreshView = false)
        if (currentSettings.chineseEnabled) {
            rime.ensureAssets()
            if (inputMode.isChinese) {
                rime.prepare()
                ensureChinesePredictor()
            }
        }
        UserDataManager.attach(userDataHook)
    }

    override fun onCreateInputView(): View {
        extendWindowIntoCutout()
        syncSettingsAndMode(settingsStore.load(), persistResolved = true, refreshView = false)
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
            rime.prepare()
            ensureChinesePredictor()
        }
        return keyboardView
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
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
        keyboardShown = true
        chineseInput.onStartInputView(fieldKey)
        resetT9()

        suggestions.onEditorInfoChanged(info)
        if (!::keyboardView.isInitialized) return
        keyboardView.exitKaomoji(notify = false)
        // A new field never inherits the punctuation candidate picker.
        keyboardView.dismissPunctCandidates()
        keyboardView.onEditorInfo(info)
        keyboardView.theme = KeyboardTheme.from(this)
        syncSettingsAndMode(settingsStore.load(), persistResolved = true, refreshView = true)
        ensurePredictor()
        // Retry an earlier failed install/start on the next field focus.
        if (currentSettings.chineseEnabled && inputMode.isChinese) {
            rime.prepare()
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
        inputController.onSelectionChanged(newSelStart, newSelEnd)
        // Do not reset composing on candidatesStart < 0: replacing a prefix
        // commits with commitText and immediately starts a new composing span,
        // and the transient callback would wipe the remaining candidates.
        suggestions.refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboardShown = false
        chineseInput.onFinishInputView()
        resetT9()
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
        // Capture rotation-sensitive state before the framework resets or
        // rebuilds the input view inside super.onConfigurationChanged().
        if (::navigation.isInitialized) navigation.onConfigurationChanged()
        if (::chineseInput.isInitialized) chineseInput.onConfigurationChanged()
        super.onConfigurationChanged(newConfig)
        extendWindowIntoCutout()
        if (::keyboardView.isInitialized) {
            keyboardView.theme = KeyboardTheme.from(this)
        }
    }

    override fun onFinishInput() {
        inputController.resetSelection()
        if (::chineseLearning.isInitialized) chineseLearning.reset()
        if (::chineseInput.isInitialized) chineseInput.onFinishInput()
        super.onFinishInput()
    }

    override fun onDestroy() {
        destroyed = true
        UserDataManager.detach(userDataHook)
        if (::settingsStore.isInitialized) {
            settingsStore.unregisterListener(settingsListener)
        }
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

    override fun onChar(text: String) {
        keyboardView.exitKaomoji(notify = false)
        if (chineseInput.inputChar(text)) {
            suggestions.refresh()
            return
        }
        chineseLearning.reset()
        resetT9()
        inputController.commit(text)
        suggestions.refresh()
    }

    override fun onAccentChar(text: String) {
        keyboardView.exitKaomoji(notify = false)
        if (inputMode.isChinese) {
            // A tone-marked letter keeps the typed pinyin as literal text;
            // punctuation variants keep the existing "commit candidate first"
            // rule used by the punctuation and symbol keys.
            if (text.any { it.isLetter() }) {
                chineseInput.commitTypedLetters()
            } else {
                chineseInput.commitPending()
            }
        }
        chineseLearning.reset()
        inputController.commit(text)
        suggestions.refresh()
    }

    override fun onDelete(): Boolean {
        keyboardView.exitKaomoji(notify = false)
        // Nine-key Chinese: dropping a digit re-expands the whole reading.
        if (t9Digits.isNotEmpty()) {
            t9Digits.setLength(t9Digits.length - 1)
            applyT9Digits()
            return true
        }
        if (chineseInput.delete()) {
            suggestions.refresh()
            return true
        }
        chineseLearning.reset()
        val deleted = inputController.delete()
        suggestions.refresh()
        return deleted
    }

    override fun onSpace() {
        keyboardView.exitKaomoji(notify = false)
        resetT9()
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
        keyboardView.exitKaomoji(notify = false)
        resetT9()
        chineseLearning.reset()
        // The Chinese letters-page input state is iOS's 确认 key: commit only
        // the typed letters. No candidate, no editor action, no newline. On
        // other planes a normal Return still keeps the typed letters first.
        if (keyboardView.isChineseInputState()) {
            if (chineseInput.commitTypedLetters()) {
                suggestions.refresh()
                return
            }
        } else {
            chineseInput.commitTypedLetters()
        }
        inputController.performReturn(editorInfo)
        suggestions.refresh()
    }

    override fun onLanguageSwitch() {
        val next = currentSettings.toggledInputMode(inputMode) ?: return
        switchInputMode(next)
    }

    private fun applySettings(newSettings: KeyboardSettings) {
        val chineseTurnedOn = !currentSettings.chineseEnabled && newSettings.chineseEnabled
        syncSettingsAndMode(newSettings, persistResolved = true, refreshView = true)
        if (chineseTurnedOn) {
            rime.ensureAssets()
        }
    }

    private fun syncSettingsAndMode(
        newSettings: KeyboardSettings,
        persistResolved: Boolean,
        refreshView: Boolean,
    ) {
        currentSettings = newSettings
        if (refreshView && ::keyboardView.isInitialized) {
            keyboardView.setSettings(newSettings)
        }
        val baseMode = if (refreshView) inputMode else inputModeStore.load()
        val resolved = newSettings.resolveInputMode(baseMode)
        if (refreshView) {
            if (resolved != inputMode) {
                switchInputMode(resolved)
            }
        } else {
            inputMode = resolved
            if (persistResolved && resolved != baseMode) {
                inputModeStore.save(resolved)
            }
        }
    }

    private fun switchInputMode(next: InputMode) {
        if (::keyboardView.isInitialized) {
            keyboardView.exitKaomoji(notify = false)
        }
        // Same rule as Return: the letters the user typed go to the editor,
        // the unselected candidate is discarded.
        if (::chineseLearning.isInitialized) chineseLearning.reset()
        if (::chineseInput.isInitialized) {
            chineseInput.commitTypedLetters()
            chineseInput.reset()
        }
        resetT9()
        inputMode = next
        inputModeStore.save(next)
        if (::keyboardView.isInitialized) {
            keyboardView.setInputMode(next)
        }
        if (next.isChinese) {
            rime.clearError()
            rime.prepare()
            ensureChinesePredictor()
        }
        if (::suggestions.isInitialized && ::keyboardView.isInitialized) {
            suggestions.refresh()
        }
    }

    override fun onEmojiMenuSelected() {
        keyboardView.exitKaomoji(notify = false)
        resetT9()
        // The emoji page has no composing/candidate UI. Commit the typed
        // letters exactly like the Chinese 确认 key: no candidate, no newline.
        chineseInput.commitTypedLetters()
        suggestions.refresh()
        keyboardView.showEmojiPage()
        emoji.ensureLoaded { data -> keyboardView.setEmojiData(data) }
    }

    override fun onClipboardMenuSelected() {
        keyboardView.exitKaomoji(notify = false)
        // The clipboard page has no composing UI; keep the same 确认 rule as
        // the emoji page so the typed pinyin is not lost.
        chineseInput.commitTypedLetters()
        suggestions.refresh()
        clipboard.syncEntriesToView()
        keyboardView.showClipboardPage()
    }

    override fun onHideKeyboardMenuSelected() {
        keyboardView.exitKaomoji(notify = false)
        resetT9()
        chineseInput.commitTypedLetters()
        suggestions.refresh()
        requestHideSelf(0)
    }

    /**
     * Globe long-press menu: flip the letters plane between the simple nine-key
     * grid and the ten-column QWERTY layout. Persisted, so the choice survives
     * keyboard restarts; the preference listener applies it to the live view.
     */
    override fun onNineKeyToggle() {
        resetT9()
        settingsStore.saveNineKeyEnabled(!currentSettings.nineKeyEnabled)
    }

    /**
     * Nine-key Chinese: appends one keypad digit and re-expands the buffer into
     * pinyin spellings, driving the rime engine with the shortest reading.
     */
    override fun onT9Digit(digit: String) {
        if (!keyboardView.isNineKeyActive || !inputMode.isChinese) return
        if (digit.isEmpty() || t9Digits.length >= MAX_T9_DIGITS) return
        t9Digits.append(digit)
        applyT9Digits()
    }

    /** `选拼音`: cycle to the next pinyin reading of the same digit buffer. */
    override fun onT9NextSpelling() {
        if (t9Spellings.size <= 1) return
        t9SpellingIndex = (t9SpellingIndex + 1) % t9Spellings.size
        pushT9Spelling()
    }

    /** Picks one reading from the strip (the readings are listed before candidates). */
    private fun selectT9Reading(reading: String) {
        val index = t9Spellings.indexOf(reading)
        if (index < 0 || index == t9SpellingIndex) return
        t9SpellingIndex = index
        pushT9Spelling()
    }

    private fun applyT9Digits() {
        val readings = T9Pinyin.readings(t9Digits.toString())
        t9Spellings = readings.map { it.first }
        // While the last syllable is unfinished only a prefix segments, so the
        // reading covers fewer digits than the buffer; a commit keeps the tail.
        t9ReadingDigits = readings.firstOrNull()?.second ?: 0
        t9SpellingIndex = 0
        if (t9Spellings.isEmpty()) {
            // No pinyin matches yet (e.g. a lone incompatible digit): keep the
            // buffer and drop the composition so the next digit can match.
            t9StripReadings = emptyList()
            keyboardView.setPinyinReadings(emptyList())
            chineseInput.setPinyin("")
            suggestions.refresh()
            return
        }
        pushT9Spelling()
    }

    private fun pushT9Spelling() {
        val spelling = t9Spellings.getOrNull(t9SpellingIndex) ?: return
        // The readings keep the order the expander produced; the row highlights
        // the selected one, scrolls it into view and tapping another switches.
        t9StripReadings = t9Spellings
        keyboardView.setPinyinReadings(t9StripReadings, t9SpellingIndex)
        chineseInput.setPinyin(spelling)
        suggestions.refresh()
    }

    private fun resetT9() {
        t9Digits.setLength(0)
        t9Spellings = emptyList()
        t9SpellingIndex = 0
        t9ReadingDigits = 0
        t9StripReadings = emptyList()
        keyboardView.setPinyinReadings(emptyList())
    }

    override fun onEmoji(text: String) {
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

    override fun onClipboardEntry(text: String) {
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
        chineseInput.commitPending()
        val list = kaomojiList()
        if (list.isEmpty()) return
        keyboardView.setKaomojiCandidates(list)
        suggestions.refresh()
    }

    override fun onKaomojiSelected(text: String) {
        // Picking a candidate ends the nine-key multi-tap run.
        keyboardView.resetNineKeyTap()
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
        keyboardView.exitKaomoji(notify = false)
        chineseLearning.reset()
        val committedPinyin = chineseInput.commitTypedLetters()
        val moved = inputController.moveCursor(direction, editorInfo)
        if (committedPinyin || moved) {
            suggestions.refresh()
        }
    }

    override fun onTrackpadEnded() {
        suggestions.refresh()
    }

    override fun onSuggestion(index: Int) {
        keyboardView.resetNineKeyTap()
        if (inputMode != InputMode.ENGLISH) return
        val session = inputSession ?: return
        val suggestion = session.takeSuggestion(index) ?: return
        inputController.commitSuggestion(suggestion)
        suggestion.learnWord?.let { session.recordCommitted(it, suggestion.previousWord) }
        suggestions.refresh()
    }

    /** True while the `,。?!` picker owns the candidate strip. */
    private var punctPickerOpen = false

    /**
     * The nine-key `,。?!` key handed its four marks to the candidate strip. The
     * picker owns the strip until a mark is committed or the user moves on, so
     * `suggestions.refresh()` leaves it alone (see [punctPickerOpen]).
     */
    override fun onPunctPicker(marks: List<String>, selected: Int) {
        if (marks.isEmpty()) return
        punctPickerOpen = true
        if (!keyboardView.suggestionBarVisible) keyboardView.setSuggestionBarVisible(true)
        keyboardView.setChineseCandidates(marks)
        keyboardView.selectStripCandidate(selected)
    }

    override fun onPunctPickerDismissed() {
        if (!punctPickerOpen) return
        punctPickerOpen = false
        suggestions.refresh()
    }

    override fun onPinyinSelected(index: Int) {
        keyboardView.resetNineKeyTap()
        val reading = t9StripReadings.getOrNull(index) ?: return
        selectT9Reading(reading)
    }
    override fun onCandidate(index: Int) {
        keyboardView.resetNineKeyTap()
        if (index < 0) return
        if (!chineseInput.selectCandidate(index)) return
        // A partially typed syllable only matched its prefix: keep the tail so
        // the next digits continue the same word instead of restarting.
        val remaining = if (t9ReadingDigits in 1 until t9Digits.length) {
            t9Digits.substring(t9ReadingDigits)
        } else {
            ""
        }
        resetT9()
        if (remaining.isNotEmpty()) {
            t9Digits.append(remaining)
            applyT9Digits()
        }
        suggestions.refresh()
    }

    override fun onChinesePredictionSelected(text: String) {
        if (!inputMode.isChinese) return
        keyboardView.resetNineKeyTap()
        keyboardView.exitKaomoji(notify = false)
        resetT9()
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
        if (destroyed || inputSession != null) return
        prediction.ensureLoaded { predictor ->
            if (destroyed) {
                predictor.close()
                return@ensureLoaded
            }
            val session = InputSession(
                predictor,
                rime.engine ?: PendingChineseEngine(),
            )
            editorInfo?.let(session::updateEditorPolicy)
            inputSession = session
            suggestions.refresh(refreshAutoCaps = false)
        }
    }

    private fun rimeErrorText(error: RimeAssets.Error): String = when (error) {
        RimeAssets.Error.NO_SPACE -> "存储空间不足，无法准备中文引擎（需要约 80MB）"
        RimeAssets.Error.UNSUPPORTED -> "当前设备不支持中文引擎"
        RimeAssets.Error.VERSION_MISMATCH -> "中文引擎资源版本不匹配，请更新应用"
        RimeAssets.Error.EXTRACT_FAILED -> "中文引擎初始化失败，请稍后重试"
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
        editorInfo?.let { SuggestionEligibility.allowsChinese(it.inputType) } == true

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
