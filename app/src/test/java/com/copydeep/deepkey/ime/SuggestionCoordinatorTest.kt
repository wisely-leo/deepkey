package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.ime.chinese.PendingChineseEngine
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import com.copydeep.deepkey.ime.prediction.ChineseAssetLexicon
import com.copydeep.deepkey.ime.prediction.ChinesePredictor
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.packs.enqwerty.EnQwertyPack
import com.copydeep.deepkey.packs.zhqwerty.ZhQwertyPack
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionCoordinatorTest {

    private class FakeTarget : SuggestionCoordinator.Target {
        override var isFullPageActive = false
        override var isTrackpadActive = false
        override var isDeleteRepeating = false
        override var shiftState = ShiftState.OFF

        var chineseInputState = false
        var showsChinesePredictionsFlag = true
        var barVisible = false
        var autoCaps: Boolean? = null
        var chineseComposing = false
            private set
        var returnLabel: String? = null
            private set
        var returnActive = false
            private set
        var chineseCandidates: List<String> = emptyList()
            private set
        var chinesePredictions: List<String> = emptyList()
            private set
        var englishSuggestions: List<String> = emptyList()
            private set

        var setSuggestionsCalls = 0
        var setChineseCandidatesCalls = 0
        var setChinesePredictionsCalls = 0

        override fun isChineseInputState(): Boolean = chineseInputState
        override fun showsChinesePredictions(): Boolean = showsChinesePredictionsFlag
        override fun setSuggestionBarVisible(visible: Boolean) {
            barVisible = visible
        }

        override fun setAutoCaps(on: Boolean) {
            autoCaps = on
        }

        override fun setChineseComposing(active: Boolean) {
            chineseComposing = active
        }

        override fun setReturnKey(label: String, active: Boolean) {
            returnLabel = label
            returnActive = active
        }

        override fun setChineseCandidates(list: List<String>) {
            setChineseCandidatesCalls++
            chineseCandidates = list
        }

        override fun setChinesePredictions(list: List<String>) {
            setChinesePredictionsCalls++
            chinesePredictions = list
        }

        override fun setSuggestions(list: List<String>) {
            setSuggestionsCalls++
            englishSuggestions = list
        }
    }

    private fun fakeConnection(beforeText: String, onRead: () -> Unit): InputConnection =
        Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            if (method.name == "getTextBeforeCursor") {
                onRead()
                beforeText
            } else {
                false
            }
        } as InputConnection

    private fun textEditorInfo(inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES): EditorInfo =
        EditorInfo().apply {
            this.inputType = inputType
            this.imeOptions = EditorInfo.IME_ACTION_SEND
        }

    @Test
    fun englishRefreshSharesSingleBeforeCursorIpcBetweenAutoCapsAndQuickType() {
        val target = FakeTarget()
        val lexicon = AssetLexicon.fromData(words = mapOf("hello" to 500L, "help" to 400L))
        val session = InputSession(
            predictor = EnglishPredictor(lexicon),
            chinese = PendingChineseEngine(),
        )
        val info = textEditorInfo()
        session.updateEditorPolicy(info)
        var ipcReads = 0
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { EnQwertyPack.capabilities },
            connectionProvider = { fakeConnection("Hello. ") { ipcReads++ } },
        )

        coordinator.refresh(refreshAutoCaps = true)

        assertEquals("AutoCaps + QuickType must share a single getTextBeforeCursor IPC", 1, ipcReads)
        assertTrue(target.barVisible)
        assertEquals(true, target.autoCaps)
        assertTrue(target.englishSuggestions.isNotEmpty())
    }

    @Test
    fun fullPagePickerAndTrackpadFreezeSkipPredictionIpcs() {
        val target = FakeTarget().apply { isFullPageActive = true }
        val session = InputSession(
            predictor = EnglishPredictor(AssetLexicon.fromData(words = mapOf("hi" to 100L))),
            chinese = PendingChineseEngine(),
        )
        val info = textEditorInfo()
        session.updateEditorPolicy(info)
        var ipcReads = 0
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { EnQwertyPack.capabilities },
            connectionProvider = { fakeConnection("hi") { ipcReads++ } },
        )

        coordinator.refresh()
        assertEquals(0, ipcReads)
        assertEquals(null, target.autoCaps)

        // Trackpad active updates Return/composing without reading editor text.
        target.isFullPageActive = false
        target.isTrackpadActive = true
        coordinator.refresh()
        assertEquals(0, ipcReads)
        assertEquals(null, target.autoCaps)
        assertTrue(target.returnActive)
    }

    @Test
    fun chineseIdleModeFetchesPredictionsOnlyWhenPlaneAllowsThem() {
        val target = FakeTarget()
        val chineseLexicon = ChineseAssetLexicon.fromData(
            starters = listOf("我", "你"),
            commaContinuations = emptyList(),
            table = mapOf("今天" to listOf("天气", "晚上")),
        )
        val predictor = ChinesePredictor(chineseLexicon)
        val session = InputSession(chinese = PendingChineseEngine())
        val info = textEditorInfo(InputType.TYPE_CLASS_TEXT)
        var ipcReads = 0
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { ZhQwertyPack.capabilities },
            connectionProvider = { fakeConnection("今天") { ipcReads++ } },
            chinesePredictorProvider = { predictor },
        )

        coordinator.refresh()
        assertEquals(1, ipcReads)
        assertTrue(target.barVisible)
        assertEquals(false, target.autoCaps)
        assertEquals(listOf("天气", "晚上"), target.chinesePredictions)

        // On non-letter planes where idle predictions are hidden, strip clears without IPC.
        target.showsChinesePredictionsFlag = false
        coordinator.refresh()
        assertEquals(1, ipcReads)
        assertTrue(target.chinesePredictions.isEmpty())
    }

    @Test
    fun passwordFieldHidesEnglishBarAndDisablesAutoCaps() {
        val target = FakeTarget()
        val session = InputSession(
            predictor = EnglishPredictor(AssetLexicon.fromData(words = mapOf("secret" to 100L))),
            chinese = PendingChineseEngine(),
        )
        val info = textEditorInfo(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )
        var ipcReads = 0
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { EnQwertyPack.capabilities },
            connectionProvider = { fakeConnection("sec") { ipcReads++ } },
        )

        coordinator.onEditorInfoChanged(info)
        assertFalse(target.barVisible)
        coordinator.refresh()
        assertEquals(0, ipcReads)
        assertFalse(target.barVisible)
        assertEquals(false, target.autoCaps)
        assertTrue(target.englishSuggestions.isEmpty())
    }

    @Test
    fun visiblePasswordOverrideAllowsChineseBarWithoutReadingIdlePredictionContext() {
        val target = FakeTarget()
        val chineseLexicon = ChineseAssetLexicon.fromData(
            starters = listOf("我", "你"),
            commaContinuations = emptyList(),
            table = mapOf("今天" to listOf("天气", "晚上")),
        )
        val predictor = ChinesePredictor(chineseLexicon)
        val session = InputSession(chinese = PendingChineseEngine())
        val info = textEditorInfo(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        )
        var ipcReads = 0
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { ZhQwertyPack.capabilities },
            connectionProvider = { fakeConnection("今天") { ipcReads++ } },
            chinesePredictorProvider = { predictor },
        )

        coordinator.onEditorInfoChanged(info)
        coordinator.refresh()
        assertTrue(target.barVisible)
        assertEquals(0, ipcReads)
        assertTrue(target.chinesePredictions.isEmpty())
    }

    @Test
    fun implicitClasslessMultilineShowsBothChineseIdlePredictionsAndEnglishQuickType() {
        val target = FakeTarget()
        val chineseLexicon = ChineseAssetLexicon.fromData(
            starters = listOf("我"),
            commaContinuations = emptyList(),
            table = mapOf("今天" to listOf("天气")),
        )
        val englishLexicon = AssetLexicon.fromData(words = mapOf("hello" to 500L))
        val session = InputSession(
            predictor = EnglishPredictor(englishLexicon),
            chinese = PendingChineseEngine(),
        )
        val info = textEditorInfo(InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        var caps: KeyboardCapabilities = ZhQwertyPack.capabilities
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { caps },
            connectionProvider = {
                fakeConnection(if (caps.usesComposingEngine) "今天" else "hel") {}
            },
            chinesePredictorProvider = { ChinesePredictor(chineseLexicon) },
        )

        coordinator.onEditorInfoChanged(info)
        coordinator.refresh()
        assertTrue(target.barVisible)
        assertEquals(listOf("天气"), target.chinesePredictions)

        caps = EnQwertyPack.capabilities
        coordinator.onEditorInfoChanged(info)
        coordinator.refresh()
        assertTrue(target.barVisible)
        assertTrue(target.englishSuggestions.contains("hello"))
    }

    @Test
    fun composingStateCallbackFiresOnlyForComposingPacksAndClearsOnIneligibleFields() {
        val target = FakeTarget()
        val synced = mutableListOf<ComposingState?>()
        val session = InputSession(chinese = PendingChineseEngine())
        val textInfo = textEditorInfo(InputType.TYPE_CLASS_TEXT)
        val numericInfo = textEditorInfo(InputType.TYPE_CLASS_NUMBER)
        var currentContext = EditorContext.from(textInfo)
        var caps = ZhQwertyPack.capabilities

        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { currentContext },
            capabilitiesProvider = { caps },
            connectionProvider = { null },
            onComposingStateSynced = { synced += it },
        )

        // Composing pack refreshes sync state (null when idle, non-null when composing).
        coordinator.refresh()
        assertEquals(1, synced.size)
        assertEquals(null, synced[0])

        // Numeric field clears composing surface state.
        currentContext = EditorContext.from(numericInfo)
        coordinator.refresh()
        assertEquals(2, synced.size)
        assertEquals(null, synced[1])

        // English pack never triggers composing state sync.
        synced.clear()
        caps = EnQwertyPack.capabilities
        currentContext = EditorContext.from(textInfo)
        coordinator.refresh()
        assertTrue(synced.isEmpty())
    }

    @Test
    fun nullBeforeCursorClearsStaleAutoCapsInsteadOfLeavingShiftStuck() {
        val target = FakeTarget()
        val session = InputSession(chinese = PendingChineseEngine())
        val info = textEditorInfo(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        session.updateEditorPolicy(info)
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { EditorContext.from(info) },
            capabilitiesProvider = { EnQwertyPack.capabilities },
            connectionProvider = { null },
        )

        coordinator.refresh(refreshAutoCaps = true)
        assertEquals(false, target.autoCaps)
    }

    @Test
    fun selectionUpdateRefreshSkipsRedundantPredictionWhenBeforeTextUnchangedButUpdatesOnCursorMove() {
        val target = FakeTarget()
        val lexicon = AssetLexicon.fromData(words = mapOf("hello" to 500L, "world" to 400L))
        val session = InputSession(
            predictor = EnglishPredictor(lexicon),
            chinese = PendingChineseEngine(),
        )
        val info = textEditorInfo()
        val ctx = EditorContext.from(info)
        session.updateEditorPolicy(ctx.profile)
        var liveBefore = "hel"
        var fullRefreshCallbacks = 0
        val coordinator = SuggestionCoordinator.forTarget(
            targetProvider = { target },
            sessionProvider = { session },
            editorContextProvider = { ctx },
            capabilitiesProvider = { EnQwertyPack.capabilities },
            connectionProvider = { fakeConnection(liveBefore) {} },
            onFullRefreshCompleted = { fullRefreshCallbacks++ },
        )

        coordinator.refresh(refreshAutoCaps = true)
        assertEquals(1, target.setSuggestionsCalls)
        assertEquals(1, fullRefreshCallbacks)
        assertTrue(target.englishSuggestions.contains("hello"))

        // Selection echo with identical beforeText skips redundant prediction & setSuggestions().
        coordinator.refresh(fromSelectionUpdate = true)
        assertEquals(1, target.setSuggestionsCalls)
        assertEquals(1, fullRefreshCallbacks)

        // External cursor move or InputFilter changing live text refreshes immediately.
        liveBefore = "wor"
        coordinator.refresh(fromSelectionUpdate = true)
        assertEquals(2, target.setSuggestionsCalls)
        assertTrue(target.englishSuggestions.contains("world"))
    }
}
