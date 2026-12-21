package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.spi.GlobalImeEvent
import com.copydeep.deepkey.core.spi.PackInputDriver
import com.copydeep.deepkey.core.spi.PackKeyEvent
import com.copydeep.deepkey.keyboard.KeyboardView

/**
 * Pure-JVM-testable event router implementing the two-channel
 * [KeyboardView.Listener] contract: routes [PackKeyEvent] directly to the
 * active [PackInputDriver] and handles pack-independent [GlobalImeEvent]s
 * and transient composing confirmation.
 */
internal class ImeEventRouter(
    private val host: Host,
) : KeyboardView.Listener {
    enum class ChineseCommit { NONE, TYPED_LETTERS, PENDING_CANDIDATE }
    interface Host {
        val isDestroyed: Boolean
        val isKeyboardShown: Boolean
        fun activeDriver(): PackInputDriver
        fun switchNextKeyboard()
        fun hideCapsule()
        fun syncCapsuleVisibility(animate: Boolean)
        fun showFullPage(pageId: FullPageId)
        fun ensureEmojiDataLoaded()
        fun syncClipboardEntriesToView()
        fun requestHideSelf()
        fun onEmojiSelected(text: String)
        fun onClipboardEntrySelected(text: String)
        fun onClipboardClear(tab: ClipboardTab)
        fun onClipboardDelete(tab: ClipboardTab, text: String)
        fun onClipboardFavorite(text: String)
        fun onClipboardMoveFavorite(text: String, delta: Int)
        fun consumePendingCapsule()
        fun commitDirect(text: String)
        fun invalidateKaomojiRequest()
        fun exitKaomojiTransient()
        fun resetLearning()
        fun refreshSuggestions()
        fun onClearText()
        fun onUndoDelete()
        fun onTrackpadPending()
        fun onTrackpadStarted()
        fun onTrackpadDrag(x: Float, y: Float)
        fun onTrackpadStopped()
        fun onClipboardPeekSelected()
        /** The user started or edited input; transient offers are dropped. */
        fun onTypingActivity() {}
    }

    override fun onPackEvent(event: PackKeyEvent): Boolean {
        when (event) {
            PackKeyEvent.DeleteRepeatEnded,
            PackKeyEvent.TrackpadEnded,
            -> if (host.isDestroyed || !host.isKeyboardShown) return false
            PackKeyEvent.KaomojiClosed,
            is PackKeyEvent.PageChanged,
            -> host.invalidateKaomojiRequest()
            else -> Unit
        }
        if (isTypingEvent(event)) host.onTypingActivity()
        return host.activeDriver().onEvent(event)
    }

    /** Events that start or edit input (excluding cursor moves and pickers). */
    private fun isTypingEvent(event: PackKeyEvent): Boolean = when (event) {
        is PackKeyEvent.CharTap,
        is PackKeyEvent.AccentSelected,
        is PackKeyEvent.Delete,
        PackKeyEvent.Space,
        PackKeyEvent.Return,
        is PackKeyEvent.SuggestionSelected,
        is PackKeyEvent.CandidateSelected,
        is PackKeyEvent.PredictionSelected,
        is PackKeyEvent.Custom,
        -> true
        else -> false
    }

    override fun onGlobalEvent(event: GlobalImeEvent) {
        when (event) {
            GlobalImeEvent.SwitchNextKeyboard -> host.switchNextKeyboard()
            is GlobalImeEvent.OpenFullPage -> {
                finishComposingForOverlay()
                host.hideCapsule()
                when (event.pageId) {
                    FullPageId.EMOJI -> {
                        host.showFullPage(FullPageId.EMOJI)
                        host.ensureEmojiDataLoaded()
                    }
                    FullPageId.CLIPBOARD -> {
                        host.syncClipboardEntriesToView()
                        host.showFullPage(FullPageId.CLIPBOARD)
                    }
                }
            }
            is GlobalImeEvent.CloseFullPage -> {
                host.refreshSuggestions()
                host.syncCapsuleVisibility(animate = true)
            }
            GlobalImeEvent.HideKeyboard -> {
                finishComposingForOverlay()
                host.hideCapsule()
                host.requestHideSelf()
            }
            is GlobalImeEvent.EmojiSelected -> host.onEmojiSelected(event.text)
            is GlobalImeEvent.ClipboardEntrySelected -> host.onClipboardEntrySelected(event.text)
            is GlobalImeEvent.ClipboardClear -> host.onClipboardClear(event.tab)
            is GlobalImeEvent.ClipboardDelete -> host.onClipboardDelete(event.tab, event.text)
            is GlobalImeEvent.ClipboardFavorite -> host.onClipboardFavorite(event.text)
            is GlobalImeEvent.ClipboardMoveFavorite ->
                host.onClipboardMoveFavorite(event.text, event.delta)
            GlobalImeEvent.ClearText -> host.onClearText()
            GlobalImeEvent.UndoDelete -> host.onUndoDelete()
            GlobalImeEvent.TrackpadPending -> host.onTrackpadPending()
            GlobalImeEvent.TrackpadStarted -> host.onTrackpadStarted()
            is GlobalImeEvent.TrackpadDrag -> host.onTrackpadDrag(event.x, event.y)
            GlobalImeEvent.TrackpadStopped -> host.onTrackpadStopped()
            GlobalImeEvent.ClipboardPeekSelected -> host.onClipboardPeekSelected()
        }
    }

    fun finishTransientInput(
        exitKaomoji: Boolean = true,
        confirmAuxiliary: Boolean = true,
        chineseCommit: ChineseCommit = ChineseCommit.NONE,
        resetLearning: Boolean = false,
    ): Boolean {
        val driver = host.activeDriver()
        val wasComposing = driver.isComposing
        if (exitKaomoji) {
            host.exitKaomojiTransient()
        }
        if (chineseCommit != ChineseCommit.NONE) {
            driver.onCommitTransient(
                commitTypedLetters = chineseCommit == ChineseCommit.TYPED_LETTERS,
            )
        }
        if (confirmAuxiliary) {
            driver.onConfirmAuxiliaryTransient()
        }
        if (resetLearning) {
            host.resetLearning()
        }
        return wasComposing && !driver.isComposing
    }

    fun onClipboardCapsulePaste(text: String) {
        host.consumePendingCapsule()
        host.hideCapsule()
        finishTransientInput(
            chineseCommit = ChineseCommit.PENDING_CANDIDATE,
            resetLearning = true,
        )
        host.commitDirect(text)
        host.refreshSuggestions()
    }

    fun onClipboardCapsuleDismiss() {
        host.consumePendingCapsule()
        host.hideCapsule()
    }

    private fun finishComposingForOverlay() {
        finishTransientInput(chineseCommit = ChineseCommit.TYPED_LETTERS)
        host.refreshSuggestions()
    }
}
