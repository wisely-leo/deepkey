package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo
import com.copydeep.deepkey.core.model.ShiftState
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.keyboard.KeyboardPage
import com.copydeep.deepkey.keyboard.KeyboardUiState

/**
 * Pure-JVM-testable coordinator owning Android IME focus, rotation, selection,
 * and teardown lifecycle transitions for [DeepKeyService].
 *
 * Absorbs rotation [KeyboardUiState] snapshotting across settle windows (one
 * rotation can trigger multiple `onStartInputView` calls), the pre-reset
 * restarting fallback, two-stage Shift/Kaomoji restoration after candidate
 * refresh, and external composing cancellation via [ComposingSpanTracker].
 */
internal class ImeLifecycleCoordinator(
    private val host: Host,
    private val scheduler: MainScheduler,
    private val settleMs: Long,
    val composingSpan: ComposingSpanTracker = ComposingSpanTracker(),
) {
    interface Host {
        val hasAttachedView: Boolean
        val isDriverComposing: Boolean

        fun onSelectionChanged(selStart: Int, selEnd: Int)
        /** Selection update carrying the editor's composing span; falls back to [onSelectionChanged]. */
        fun onSelectionUpdated(selStart: Int, selEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
            onSelectionChanged(selStart, selEnd)
        }
        /** Lets the Chinese controller track or rescue its composing span; true when rescued. */
        fun onChineseEditorSelection(selStart: Int, candidatesStart: Int, candidatesEnd: Int): Boolean = false
        fun onSelectionChanged(
            selStart: Int,
            selEnd: Int,
            candidatesStart: Int,
            candidatesEnd: Int,
        ) = onSelectionChanged(selStart, selEnd)
        fun resetSelection()
        fun resetChineseLearning()
        fun confirmAuxiliaryTransient()
        fun resetAuxiliaryTransient()
        fun syncModeAndSuggestionsForEditor(context: EditorContext)
        fun onChineseInputStartView(fieldKey: EditorFieldKey, restarting: Boolean)
        fun prepareViewForEditor(fieldConfig: KeyboardFieldConfig)
        fun ensureInputResources()
        fun syncClipboardEntriesToView()
        fun snapshotUiState(): KeyboardUiState?
        fun restoreUiState(state: KeyboardUiState)
        fun ensureEmojiDataLoaded()
        fun refreshSuggestions()
        fun refreshSuggestionsFromSelectionUpdate() = refreshSuggestions()
        fun consumeExpectedSelectionEcho(
            selStart: Int,
            selEnd: Int,
            candidatesStart: Int,
            candidatesEnd: Int,
        ): Boolean = false
        fun restoreShift(state: ShiftState, manual: Boolean)
        fun restoreKaomojiStripIfEligible()
        fun syncClipboardFromSystem()
        fun cancelExternalComposing()
        fun onChineseInputFinishView()
        fun teardownTransientViewUi()
        fun onChineseInputConfigurationChanged()
        fun refreshThemeLayout()
        fun onFinishInputCleanup()
    }

    var editorContext: EditorContext? = null
        private set

    val editorInfo: EditorInfo?
        get() = editorContext?.info

    val editorProfile: EditorFieldProfile?
        get() = editorContext?.profile

    var keyboardShown: Boolean = false
        private set

    private var lastViewFieldKey: EditorFieldKey? = null
    private var pendingUiState: KeyboardUiState? = null
    private var pendingFieldKey: EditorFieldKey? = null

    private val clearPendingUiState = Runnable {
        clearRotationSnapshot()
    }

    fun onStartInput(attribute: EditorInfo?) {
        editorContext = attribute?.let(EditorContext::from)
        if (attribute != null) {
            host.onSelectionChanged(attribute.initialSelStart, attribute.initialSelEnd)
        } else {
            host.resetSelection()
        }
    }

    fun onStartInputView(
        info: EditorInfo,
        restarting: Boolean,
        invokeSuper: () -> Unit = {},
    ) {
        // Capture old view state before super/onEditorField resets or rebuilds it.
        val previousFieldKey = lastViewFieldKey
        val context = EditorContext.from(info)
        val fieldKey = context.fieldKey
        val preResetState = host.snapshotUiState()
        val restorePreReset = restarting && previousFieldKey == fieldKey

        invokeSuper()

        editorContext = context
        lastViewFieldKey = fieldKey
        host.onSelectionChanged(info.initialSelStart, info.initialSelEnd)
        host.resetChineseLearning()
        composingSpan.reset()
        keyboardShown = true
        if (restarting && previousFieldKey == fieldKey) {
            host.confirmAuxiliaryTransient()
        } else {
            host.resetAuxiliaryTransient()
        }

        // Resolve settings, temporary ASCII-safe fallback, and editor learning
        // policy BEFORE ChineseInputController restores any pending composition
        // so rotation/restart sees the final pack, schema, and learning flags.
        host.syncModeAndSuggestionsForEditor(context)
        host.onChineseInputStartView(fieldKey, restarting)
        if (!host.hasAttachedView) return

        host.prepareViewForEditor(context.fieldConfig)
        host.ensureInputResources()
        // Reload clipboard entries before restoring a clipboard full page.
        host.syncClipboardEntriesToView()

        var restored = restoreRotationSnapshot(fieldKey)
        if (restored == null && restorePreReset && preResetState != null) {
            // The framework can emit onStartInputView before onConfigurationChanged
            // (or rebuild the view during super); fall back to the pre-reset snapshot.
            host.restoreUiState(preResetState)
            restored = preResetState
        }
        if (restored?.page == KeyboardPage.EMOJI) {
            host.ensureEmojiDataLoaded()
        }

        host.refreshSuggestions()
        if (restored != null && restored.page == null) {
            // Shift and the kaomoji strip depend on candidates installed by
            // refreshSuggestions(), so restore them in a second stage. Only
            // restore explicit user Shift/Caps so an automatic restartInput()
            // after clearing a field (e.g. sending a chat message) does not
            // clobber freshly computed AutoCaps.
            if (restored.shiftManual || restored.shiftState == ShiftState.CAPS) {
                host.restoreShift(restored.shiftState, restored.shiftManual)
            }
            if (restored.kaomojiActive) {
                host.restoreKaomojiStripIfEligible()
            }
        }
        host.syncClipboardFromSystem()
    }

    fun onUpdateSelection(
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        host.onSelectionUpdated(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // True when the pinyin text was still intact and the keyboard re-marked
        // it: the -1/-1 report is then a dropped marking, not a commit.
        val composingRescued = host.onChineseEditorSelection(newSelStart, candidatesStart, candidatesEnd)
        val cancelledComposing = composingSpan.onSelectionUpdate(
            host.isDriverComposing,
            candidatesStart,
            candidatesEnd,
        ) && !composingRescued
        if (cancelledComposing) {
            host.cancelExternalComposing()
        }
        val skipEcho = !cancelledComposing &&
            !host.isDriverComposing &&
            host.consumeExpectedSelectionEcho(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (keyboardShown && !skipEcho) {
            if (cancelledComposing) {
                host.refreshSuggestions()
            } else {
                host.refreshSuggestionsFromSelectionUpdate()
            }
        }
    }

    fun onFinishInputView() {
        keyboardShown = false
        composingSpan.reset()
        host.confirmAuxiliaryTransient()
        host.onChineseInputFinishView()
        host.teardownTransientViewUi()
    }

    fun onBeforeConfigurationChanged() {
        host.confirmAuxiliaryTransient()
        captureRotationSnapshot()
        host.onChineseInputConfigurationChanged()
    }

    fun onAfterConfigurationChanged() {
        host.refreshThemeLayout()
    }

    fun onFinishInput() {
        editorContext = null
        lastViewFieldKey = null
        host.resetSelection()
        composingSpan.reset()
        host.onFinishInputCleanup()
    }

    fun onDestroy() {
        clearRotationSnapshot()
    }

    private fun captureRotationSnapshot() {
        val state = host.snapshotUiState()
        val fieldKey = editorContext?.fieldKey
        if (state == null || fieldKey == null) {
            clearRotationSnapshot()
            return
        }
        pendingUiState = state
        pendingFieldKey = fieldKey
        scheduleClearRotationSnapshot()
    }

    private fun restoreRotationSnapshot(fieldKey: EditorFieldKey): KeyboardUiState? {
        val state = pendingUiState ?: return null
        if (pendingFieldKey != fieldKey) {
            clearRotationSnapshot()
            return null
        }
        host.restoreUiState(state)
        // Extend the settle window because one rotation may emit multiple start pairs.
        scheduleClearRotationSnapshot()
        return state
    }

    private fun clearRotationSnapshot() {
        scheduler.removeCallbacks(clearPendingUiState)
        pendingUiState = null
        pendingFieldKey = null
    }

    private fun scheduleClearRotationSnapshot() {
        scheduler.removeCallbacks(clearPendingUiState)
        scheduler.postDelayed(clearPendingUiState, settleMs)
    }
}
