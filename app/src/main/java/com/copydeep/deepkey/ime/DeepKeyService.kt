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
import com.copydeep.deepkey.ime.clipboard.ClipboardCoordinator
import com.copydeep.deepkey.ime.clipboard.ClipboardEntry
import com.copydeep.deepkey.ime.clipboard.ClipboardTab
import com.copydeep.deepkey.ime.emoji.EmojiCoordinator
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiRepository
import com.copydeep.deepkey.ime.prediction.EnglishHistorySnapshot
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
    private val settingsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (KeyboardSettingsStore.isSettingsKey(key)) {
                applySettings(settingsStore.load())
            }
        }
    private lateinit var prediction: PredictionCoordinator
    private lateinit var emoji: EmojiCoordinator
    private lateinit var emojiHistory: EmojiHistoryStore
    private lateinit var kaomojiHistory: KaomojiHistoryStore
    private lateinit var clipboard: ClipboardCoordinator
    private lateinit var rime: RimeController
    private var kaomoji: List<String>? = null
    private var destroyed = false
    private var keyboardShown = false
    private val userDataHook = object : UserDataManager.LiveServiceHook {
        override fun englishSnapshot(): EnglishHistorySnapshot? =
            inputSession?.englishHistorySnapshot()

        override fun emojiSnapshot(): List<Pair<String, Int>> =
            if (::emojiHistory.isInitialized) emojiHistory.snapshot() else emptyList()

        override fun kaomojiSnapshot(): List<Pair<String, Int>> =
            if (::kaomojiHistory.isInitialized) kaomojiHistory.snapshot() else emptyList()

        override fun clipboardSnapshot(): List<ClipboardEntry> =
            if (::clipboard.isInitialized) clipboard.entriesSnapshot() else emptyList()

        override fun clearEnglish(onComplete: (Boolean) -> Unit) {
            val session = inputSession
            UserDataManager.runIo(
                task = {
                    session?.clearEnglishHistory()
                        ?: StoragePaths.deleteFileAndTemp(StoragePaths.predictionHistoryFile(this@DeepKeyService))
                },
                onComplete = { ok ->
                    if (!destroyed && ::suggestions.isInitialized) {
                        suggestions.refresh(refreshAutoCaps = false)
                    }
                    onComplete(ok)
                },
            )
        }

        override fun clearChinese(userDbDir: File, onComplete: (Boolean) -> Unit) {
            if (::chineseInput.isInitialized) {
                chineseInput.commitTypedLetters()
                chineseInput.reset()
            }
            inputSession?.replaceChineseEngine(PendingChineseEngine(), closePrevious = false)
            if (::suggestions.isInitialized) {
                suggestions.refresh(refreshAutoCaps = false)
            }
            if (::rime.isInitialized) {
                rime.resetUserDb(
                    userDbDir = userDbDir,
                    restartAfter = inputMode == InputMode.CHINESE_PINYIN,
                    onComplete = onComplete,
                )
            } else {
                UserDataManager.runIo(
                    task = { !userDbDir.exists() || userDbDir.deleteRecursively() },
                    onComplete = onComplete,
                )
            }
        }

        override fun clearEmoji(onComplete: (Boolean) -> Unit) {
            val initialized = ::emojiHistory.isInitialized
            UserDataManager.runIo(
                task = {
                    if (initialized) emojiHistory.clear() else true
                },
                onComplete = { ok ->
                    if (!destroyed && ::keyboardView.isInitialized) {
                        keyboardView.setEmojiHistory(emptyList())
                    }
                    onComplete(ok)
                },
            )
        }

        override fun clearKaomoji(onComplete: (Boolean) -> Unit) {
            val initialized = ::kaomojiHistory.isInitialized
            UserDataManager.runIo(
                task = {
                    if (initialized) kaomojiHistory.clear() else true
                },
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
            if (::clipboard.isInitialized) {
                clipboard.clearAllAsync(onComplete)
            } else {
                onComplete(true)
            }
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
            isChineseMode = { inputMode == InputMode.CHINESE_PINYIN },
            canCompose = { chineseEligible() },
            textBeforeCursor = { length ->
                currentInputConnection?.getTextBeforeCursor(length, 0)
            },
        )
        suggestions = SuggestionCoordinator(
            viewProvider = { if (::keyboardView.isInitialized) keyboardView else null },
            sessionProvider = { inputSession },
            editorInfoProvider = { editorInfo },
            inputModeProvider = { inputMode },
            connectionProvider = { currentInputConnection },
            inputTuning = tuning.input,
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
        prediction = PredictionCoordinator(
            context = this,
            handler = handler,
            executor = ::backgroundExecutor,
            isActive = { !destroyed },
        )
        emoji = EmojiCoordinator(
            context = this,
            handler = handler,
            executor = ::backgroundExecutor,
            isActive = { !destroyed },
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
                inputSession?.replaceChineseEngine(engine, closePrevious = true)
                chineseInput.onEngineReady(buffered)
                suggestions.refresh(refreshAutoCaps = false)
            },
            onError = { error ->
                if (!destroyed && keyboardShown && ::keyboardView.isInitialized) {
                    keyboardView.showToast(rimeErrorText(error))
                    true
                } else {
                    false
                }
            },
        )
        // Warm up prebuilt extraction and librime right on service creation
        // (on Rime's dedicated thread) so the first Chinese switch is immediate.
        val initialSettings = settingsStore.load()
        inputMode = initialSettings.resolveInputMode(inputModeStore.load())
        rime.ensureAssets()
        if (inputMode == InputMode.CHINESE_PINYIN) {
            rime.prepare()
        }
        UserDataManager.attach(userDataHook)
    }

    override fun onCreateInputView(): View {
        extendWindowIntoCutout()
        val settings = settingsStore.load()
        val storedMode = inputModeStore.load()
        val initialMode = settings.resolveInputMode(storedMode)
        inputMode = initialMode
        if (initialMode != storedMode) {
            inputModeStore.save(initialMode)
        }
        keyboardView = KeyboardView(this, tuning = tuning).apply {
            listener = this@DeepKeyService
            // Qualify: inside apply, an unqualified read would resolve to the
            // view's own inputMode and the restored mode would be dropped.
            setInputMode(this@DeepKeyService.inputMode)
            theme = KeyboardTheme.from(this@DeepKeyService)
            setSettings(settings)
        }
        ensurePredictor()
        // Extract the prebuilt rime tree even in English mode, so switching to
        // Chinese later only has to start librime.
        rime.ensureAssets()
        emoji.ensureLoaded { data -> keyboardView.setEmojiData(data) }
        keyboardView.setEmojiHistory(emojiHistory.sorted())
        if (inputMode == InputMode.CHINESE_PINYIN) rime.prepare()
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
        keyboardShown = true
        chineseInput.onStartInputView(fieldKey)

        suggestions.onEditorInfoChanged(info)
        if (!::keyboardView.isInitialized) return
        keyboardView.exitKaomoji(notify = false)
        keyboardView.onEditorInfo(info)
        val settings = settingsStore.load()
        keyboardView.theme = KeyboardTheme.from(this)
        keyboardView.setSettings(settings)
        val resolvedMode = settings.resolveInputMode(inputMode)
        if (resolvedMode != inputMode) {
            inputMode = resolvedMode
            inputModeStore.save(resolvedMode)
            keyboardView.setInputMode(resolvedMode)
        }
        ensurePredictor()
        // Retry an earlier failed install/start on the next field focus.
        if (inputMode == InputMode.CHINESE_PINYIN) rime.prepare()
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
        suggestions.refresh(newInput = true)
        if (restored != null && restored.page == null) {
            // Shift and the kaomoji strip depend on the candidates that
            // suggestions.refresh() has just installed, so restore them after
            // it; auto-capitalization must not override the saved modifier.
            keyboardView.restoreShift(restored.shiftState, restored.shiftManual)
            if (restored.kaomojiActive &&
                inputMode == InputMode.CHINESE_PINYIN &&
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
        // Do not reset composing on candidatesStart < 0: replacing a prefix
        // commits with commitText and immediately starts a new composing span,
        // and the transient callback would wipe the remaining candidates.
        suggestions.refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboardShown = false
        navigation.onFinishInputView()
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
        if (::navigation.isInitialized) navigation.onFinishInput()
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
        inputController.commit(text)
        suggestions.refresh()
    }

    override fun onAccentChar(text: String) {
        keyboardView.exitKaomoji(notify = false)
        if (inputMode == InputMode.CHINESE_PINYIN) {
            // A tone-marked letter keeps the typed pinyin as literal text;
            // punctuation variants keep the existing "commit candidate first"
            // rule used by the punctuation and symbol keys.
            if (text.any { it.isLetter() }) {
                chineseInput.commitTypedLetters()
            } else {
                chineseInput.commitPending()
            }
        }
        inputController.commit(text)
        suggestions.refresh()
    }

    override fun onDelete(): Boolean {
        keyboardView.exitKaomoji(notify = false)
        if (chineseInput.delete()) {
            suggestions.refresh()
            return true
        }
        val deleted = inputController.delete()
        suggestions.refresh()
        return deleted
    }

    override fun onSpace() {
        keyboardView.exitKaomoji(notify = false)
        if (chineseInput.space()) {
            suggestions.refresh()
            return
        }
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
        val next = settingsStore.load().toggledInputMode(inputMode) ?: return
        switchInputMode(next)
    }

    private fun applySettings(newSettings: KeyboardSettings) {
        if (::keyboardView.isInitialized) {
            keyboardView.setSettings(newSettings)
        }
        val resolved = newSettings.resolveInputMode(inputMode)
        if (resolved != inputMode) {
            switchInputMode(resolved)
        }
    }

    private fun switchInputMode(next: InputMode) {
        if (::keyboardView.isInitialized) {
            keyboardView.exitKaomoji(notify = false)
        }
        // Same rule as Return: the letters the user typed go to the editor,
        // the unselected candidate is discarded.
        if (::chineseInput.isInitialized) {
            chineseInput.commitTypedLetters()
            chineseInput.reset()
        }
        inputMode = next
        inputModeStore.save(next)
        if (::keyboardView.isInitialized) {
            keyboardView.setInputMode(next)
        }
        if (next == InputMode.CHINESE_PINYIN) {
            rime.clearError()
            rime.prepare()
        }
        // Re-run startInput: the session may have been created while Chinese
        // was active, which skips the English eligibility initialisation.
        if (::suggestions.isInitialized && ::keyboardView.isInitialized) {
            suggestions.refresh(newInput = true)
        }
    }

    override fun onEmojiMenuSelected() {
        keyboardView.exitKaomoji(notify = false)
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
        chineseInput.commitTypedLetters()
        suggestions.refresh()
        requestHideSelf(0)
    }

    override fun onEmoji(text: String) {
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
        if (inputMode != InputMode.CHINESE_PINYIN) return
        val info = editorInfo ?: return
        if (!SuggestionEligibility.allowsChinese(info.inputType)) return
        // Entering the picker follows the punctuation jump rule: commit the
        // first candidate if composing, with no editor action or newline.
        chineseInput.commitPending()
        val list = kaomojiList()
        if (list.isEmpty()) return
        keyboardView.setKaomojiCandidates(list)
        suggestions.refresh()
    }

    override fun onKaomojiSelected(text: String) {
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
        chineseInput.commitTypedLetters()
        inputController.moveCursor(direction)
        suggestions.refresh()
    }

    override fun onSuggestion(index: Int) {
        if (inputMode != InputMode.ENGLISH) return
        val session = inputSession ?: return
        val suggestion = session.takeSuggestion(index) ?: return
        inputController.commitSuggestion(suggestion)
        suggestion.learnWord?.let { session.recordCommitted(it, suggestion.previousWord) }
        suggestions.refresh()
    }

    override fun onCandidate(index: Int) {
        if (!chineseInput.selectCandidate(index)) return
        suggestions.refresh()
    }

    override fun onShiftStateChanged() {
        suggestions.refresh(refreshAutoCaps = false)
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
            editorInfo?.let(session::updateLearningPolicy)
            inputSession = session
            suggestions.refresh(newInput = true, refreshAutoCaps = false)
        }
    }

    private fun rimeErrorText(error: RimeAssets.Error): String = when (error) {
        RimeAssets.Error.NO_SPACE -> "存储空间不足，无法准备中文引擎（需要约 80MB）"
        RimeAssets.Error.UNSUPPORTED -> "当前设备不支持中文引擎"
        RimeAssets.Error.VERSION_MISMATCH -> "中文引擎资源版本不匹配，请更新应用"
        RimeAssets.Error.EXTRACT_FAILED -> "中文引擎初始化失败，暂用内置候选"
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
