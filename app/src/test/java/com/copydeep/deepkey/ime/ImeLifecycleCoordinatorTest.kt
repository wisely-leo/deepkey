package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.keyboard.KeyboardPage
import com.copydeep.deepkey.keyboard.KeyboardUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeLifecycleCoordinatorTest {

    private class FakeScheduler : MainScheduler {
        private val pending = LinkedHashMap<Runnable, Long>()

        override fun post(runnable: Runnable) = runnable.run()

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            pending[runnable] = delayMs
        }

        override fun removeCallbacks(runnable: Runnable) {
            pending.remove(runnable)
        }

        fun runDelayed() {
            val tasks = pending.keys.toList()
            pending.clear()
            tasks.forEach { it.run() }
        }
    }

    private class FakeHost : ImeLifecycleCoordinator.Host {
        override var hasAttachedView: Boolean = true
        override var isDriverComposing: Boolean = false

        var currentSnapshot: KeyboardUiState? = null
        val restoredStates = mutableListOf<KeyboardUiState>()
        val events = mutableListOf<String>()
        var emojiLoadedCount = 0
        var kaomojiRestoreCount = 0
        var externalComposingCancels = 0
        var suggestionRefreshes = 0
        var selectionUpdateRefreshes = 0
        var expectedEchoToConsume: Pair<Int, Int>? = null
        var finishViewTeardowns = 0
        var finishInputCleanups = 0
        var restoredShift: Pair<ShiftState, Boolean>? = null

        override fun onSelectionChanged(selStart: Int, selEnd: Int) {
            events += "sel:$selStart,$selEnd"
        }

        override fun resetSelection() {
            events += "sel:reset"
        }

        override fun resetChineseLearning() {
            events += "resetLearning"
        }

        override fun confirmAuxiliaryTransient() {
            events += "confirmAuxiliary"
        }

        override fun resetAuxiliaryTransient() {
            events += "resetAuxiliary"
        }

        override fun syncModeAndSuggestionsForEditor(context: EditorContext) {
            events += "syncMode"
        }

        override fun onChineseInputStartView(fieldKey: EditorFieldKey, restarting: Boolean) {
            events += "zhStart:$restarting"
        }

        override fun prepareViewForEditor(fieldConfig: KeyboardFieldConfig) {
            events += "prepareView"
        }

        override fun ensureInputResources() {
            events += "ensureResources"
        }

        override fun syncClipboardEntriesToView() {
            events += "syncClipEntries"
        }

        override fun snapshotUiState(): KeyboardUiState? = currentSnapshot

        override fun restoreUiState(state: KeyboardUiState) {
            restoredStates += state
            events += "restoreUi:${state.plane}:${state.pageId?.value}:${state.page}"
        }

        override fun ensureEmojiDataLoaded() {
            emojiLoadedCount++
            events += "ensureEmoji"
        }

        override fun refreshSuggestions() {
            suggestionRefreshes++
            events += "refreshSuggestions"
        }

        override fun refreshSuggestionsFromSelectionUpdate() {
            selectionUpdateRefreshes++
            suggestionRefreshes++
            events += "refreshSuggestionsFromSelection"
        }

        override fun consumeExpectedSelectionEcho(
            selStart: Int,
            selEnd: Int,
            candidatesStart: Int,
            candidatesEnd: Int,
        ): Boolean {
            val expected = expectedEchoToConsume
            expectedEchoToConsume = null
            return expected != null &&
                candidatesStart < 0 &&
                candidatesEnd < 0 &&
                selStart == expected.first &&
                selEnd == expected.second
        }

        override fun restoreShift(state: ShiftState, manual: Boolean) {
            restoredShift = state to manual
            events += "restoreShift:$state,$manual"
        }

        override fun restoreKaomojiStripIfEligible() {
            kaomojiRestoreCount++
            events += "restoreKaomoji"
        }

        override fun syncClipboardFromSystem() {
            events += "syncClipSystem"
        }

        override fun cancelExternalComposing() {
            externalComposingCancels++
            isDriverComposing = false
        }

        override fun onChineseInputFinishView() {
            events += "zhFinishView"
        }

        override fun teardownTransientViewUi() {
            finishViewTeardowns++
            events += "teardownView"
        }

        override fun onChineseInputConfigurationChanged() {
            events += "zhConfigChanged"
        }

        override fun refreshThemeLayout() {
            events += "refreshTheme"
        }

        override fun onFinishInputCleanup() {
            finishInputCleanups++
            events += "finishInputCleanup"
        }
    }

    private fun editor(id: Int, inputType: Int = InputType.TYPE_CLASS_TEXT): EditorInfo =
        EditorInfo().apply {
            packageName = "com.example.app"
            fieldId = id
            this.inputType = inputType
        }

    @Test
    fun rotationSnapshotRestoresAcrossMultipleStartsForSameFieldUntilSettleExpiry() {
        val host = FakeHost()
        val scheduler = FakeScheduler()
        val coordinator = ImeLifecycleCoordinator(host, scheduler, SETTLE_MS)
        val field1 = editor(1)
        val savedState = KeyboardUiState(
            plane = Plane.NUMBERS,
            pageId = KeyPageId.NUMBERS_MORE,
            shiftState = ShiftState.CAPS,
            shiftManual = true,
            kaomojiActive = true,
        )

        coordinator.onStartInputView(field1, restarting = false)
        host.currentSnapshot = savedState
        coordinator.onBeforeConfigurationChanged()
        coordinator.onAfterConfigurationChanged()

        // First rotation restart: restores state before refreshSuggestions, then Shift & Kaomoji after.
        host.events.clear()
        host.restoredStates.clear()
        host.currentSnapshot = KeyboardUiState(Plane.LETTERS)
        coordinator.onStartInputView(field1, restarting = false)
        assertEquals(listOf(savedState), host.restoredStates)
        assertEquals(ShiftState.CAPS to true, host.restoredShift)
        assertEquals(1, host.kaomojiRestoreCount)
        assertTrue(host.events.indexOf("restoreUi:NUMBERS:numbers_more:null") < host.events.indexOf("refreshSuggestions"))
        assertTrue(host.events.indexOf("refreshSuggestions") < host.events.indexOf("restoreShift:CAPS,true"))
        assertTrue(host.events.indexOf("restoreShift:CAPS,true") < host.events.indexOf("restoreKaomoji"))

        // Second startInputView within the settle window still sees the snapshot.
        host.restoredStates.clear()
        coordinator.onStartInputView(field1, restarting = false)
        assertEquals(listOf(savedState), host.restoredStates)

        // Once the settle window expires, subsequent starts stay on default letters.
        scheduler.runDelayed()
        host.restoredStates.clear()
        coordinator.onStartInputView(field1, restarting = false)
        assertTrue(host.restoredStates.isEmpty())
    }

    @Test
    fun differentFieldDiscardsRotationSnapshotAndRestartingFallbackRestoresPreResetState() {
        val host = FakeHost()
        val scheduler = FakeScheduler()
        val coordinator = ImeLifecycleCoordinator(host, scheduler, SETTLE_MS)
        val field1 = editor(1)
        val field2 = editor(2)
        val symbolsState = KeyboardUiState(Plane.SYMBOLS, pageId = KeyPageId.SYMBOLS)

        coordinator.onStartInputView(field1, restarting = false)
        host.currentSnapshot = symbolsState
        coordinator.onBeforeConfigurationChanged()

        // Switching to a different field discards field1's snapshot.
        host.restoredStates.clear()
        coordinator.onStartInputView(field2, restarting = false)
        assertTrue(host.restoredStates.isEmpty())

        // Same-field restarting without prior onConfigurationChanged uses pre-reset fallback.
        val emojiState = KeyboardUiState(Plane.LETTERS, page = KeyboardPage.EMOJI)
        host.currentSnapshot = emojiState
        host.restoredStates.clear()
        host.restoredShift = null
        coordinator.onStartInputView(field2, restarting = true)
        assertEquals(listOf(emojiState), host.restoredStates)
        assertEquals(1, host.emojiLoadedCount)
        assertNull("Full-page restore must not override Shift", host.restoredShift)
    }

    @Test
    fun externalSelectionClearingComposingCancelsLocalComposingAndRespectsKeyboardShown() {
        val host = FakeHost()
        val scheduler = FakeScheduler()
        val coordinator = ImeLifecycleCoordinator(host, scheduler, SETTLE_MS)
        val field1 = editor(1)

        coordinator.onStartInputView(field1, restarting = false)
        assertTrue(coordinator.keyboardShown)
        host.isDriverComposing = true
        host.suggestionRefreshes = 0

        // First observe active composing span [0, 2), then external editor clears it (-1, -1).
        coordinator.onUpdateSelection(2, 2, candidatesStart = 0, candidatesEnd = 2)
        assertEquals(0, host.externalComposingCancels)
        assertEquals(1, host.suggestionRefreshes)

        coordinator.onUpdateSelection(2, 2, candidatesStart = -1, candidatesEnd = -1)
        assertEquals(1, host.externalComposingCancels)
        assertFalse(host.isDriverComposing)
        assertEquals(2, host.suggestionRefreshes)

        // After finishInputView, selection updates do not refresh suggestions.
        coordinator.onFinishInputView()
        assertFalse(coordinator.keyboardShown)
        assertEquals(1, host.finishViewTeardowns)
        coordinator.onUpdateSelection(3, 3, candidatesStart = -1, candidatesEnd = -1)
        assertEquals(2, host.suggestionRefreshes)
    }

    @Test
    fun finishInputAndDestroyClearEditorStateAndPendingSnapshots() {
        val host = FakeHost()
        val scheduler = FakeScheduler()
        val coordinator = ImeLifecycleCoordinator(host, scheduler, SETTLE_MS)
        val field1 = editor(1)

        coordinator.onStartInput(field1)
        assertEquals(field1, coordinator.editorInfo)
        assertEquals(EditorFieldKey.from(field1), coordinator.editorContext?.fieldKey)
        assertTrue(coordinator.editorContext?.fieldConfig?.allowsChinese == true)
        host.currentSnapshot = KeyboardUiState(Plane.NUMBERS)
        coordinator.onBeforeConfigurationChanged()
        coordinator.onDestroy()

        host.restoredStates.clear()
        coordinator.onStartInputView(field1, restarting = false)
        assertTrue(host.restoredStates.isEmpty())

        coordinator.onFinishInput()
        assertNull(coordinator.editorContext)
        assertNull(coordinator.editorInfo)
        assertNull(coordinator.editorProfile)
        assertEquals(1, host.finishInputCleanups)
    }

    @Test
    fun directFocusSwitchResetsAuxiliaryTransientInsteadOfConfirmingIntoNewField() {
        val host = FakeHost()
        val scheduler = FakeScheduler()
        val coordinator = ImeLifecycleCoordinator(host, scheduler, SETTLE_MS)
        val field1 = editor(1)
        val field2 = editor(2, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

        // Fresh field entry resets auxiliary transient without touching InputConnection.
        coordinator.onStartInputView(field1, restarting = false)
        assertTrue("resetAuxiliary" in host.events)
        assertFalse("confirmAuxiliary" in host.events)

        // Same-field restart confirms auxiliary transient safely on the same editor.
        host.events.clear()
        coordinator.onStartInputView(field1, restarting = true)
        assertTrue("confirmAuxiliary" in host.events)
        assertFalse("resetAuxiliary" in host.events)

        // Direct focus jump to another field (no onFinishInputView) must reset, never confirm.
        host.events.clear()
        coordinator.onStartInputView(field2, restarting = false)
        assertTrue("resetAuxiliary" in host.events)
        assertFalse("confirmAuxiliary" in host.events)

        // Two distinct anonymous fields sharing the same EditorFieldKey on non-restarting jump also reset.
        host.events.clear()
        coordinator.onStartInputView(field2, restarting = false)
        assertTrue("resetAuxiliary" in host.events)
        assertFalse("confirmAuxiliary" in host.events)
    }

    @Test
    fun restartingInputDoesNotClobberAutoCapsWithNonManualShiftOff() {
        val host = FakeHost()
        val scheduler = FakeScheduler()
        val coordinator = ImeLifecycleCoordinator(host, scheduler, SETTLE_MS)
        val field1 = editor(1)

        coordinator.onStartInputView(field1, restarting = false)
        // Simulate sending a message: keyboard was lowercase (non-manual OFF), then app calls restartInput.
        host.currentSnapshot = KeyboardUiState(
            plane = Plane.LETTERS,
            shiftState = ShiftState.OFF,
            shiftManual = false,
        )
        host.restoredShift = null
        coordinator.onStartInputView(field1, restarting = true)
        assertNull("Non-manual Shift OFF must not clobber freshly computed AutoCaps", host.restoredShift)

        // Explicit manual Shift ON still restores across restartInput.
        host.currentSnapshot = KeyboardUiState(
            plane = Plane.LETTERS,
            shiftState = ShiftState.SHIFT,
            shiftManual = true,
        )
        host.restoredShift = null
        coordinator.onStartInputView(field1, restarting = true)
        assertEquals(ShiftState.SHIFT to true, host.restoredShift)
    }

    @Test
    fun onUpdateSelectionSkipsMatchedExpectedCommitEchoButRefreshesExternalCursorMove() {
        val host = FakeHost()
        val scheduler = FakeScheduler()
        val coordinator = ImeLifecycleCoordinator(host, scheduler, SETTLE_MS)
        val field1 = editor(1)

        coordinator.onStartInputView(field1, restarting = false)
        host.suggestionRefreshes = 0
        host.selectionUpdateRefreshes = 0

        // Exact echo of our just-refreshed commit skips redundant refreshSuggestions.
        host.expectedEchoToConsume = 6 to 6
        coordinator.onUpdateSelection(6, 6, candidatesStart = -1, candidatesEnd = -1)
        assertEquals(0, host.suggestionRefreshes)

        // External cursor move does not match and refreshes via selection-update path.
        host.expectedEchoToConsume = 7 to 7
        coordinator.onUpdateSelection(2, 2, candidatesStart = -1, candidatesEnd = -1)
        assertEquals(1, host.suggestionRefreshes)
        assertEquals(1, host.selectionUpdateRefreshes)
    }

    private companion object {
        const val SETTLE_MS = 1000L
    }
}
