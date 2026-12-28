package com.copydeep.deepkey.core.spi

import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.model.ShiftState

/**
 * Platform-independent delayed timer scheduler shared across IME and keyboard
 * gesture controllers so delayed tasks remain deterministically testable on the JVM.
 */
interface TimerScheduler {
    fun postDelayed(runnable: Runnable, delayMs: Long)
    fun removeCallbacks(runnable: Runnable)
}

/**
 * Platform-independent main-thread scheduler so IME controllers can run in
 * pure JVM unit tests without depending on `android.os.Handler`.
 */
interface MainScheduler : TimerScheduler {
    fun post(runnable: Runnable)
}

/**
 * View-facing editor policy snapshot derived once from `EditorFieldProfile`
 * so the keyboard host never depends on `ime` or `EditorInfo` bitmask rules.
 */
data class KeyboardFieldConfig(
    val allowsChinese: Boolean = true,
    val initialPlane: Plane = Plane.LETTERS,
    val allowsAutoCaps: Boolean = true,
    val showsEnglishSuggestions: Boolean = true,
    val allowsPersonalizedLearning: Boolean = true,
    val isPassword: Boolean = false,
    val allowsClipboardCapsule: Boolean = !isPassword,
) {
    companion object {
        val Default = KeyboardFieldConfig()
    }
}

/**
 * Narrow view-facing gateway used by clipboard business logic in `:engine` so
 * it never depends on `KeyboardView` or `:keyboard-host`.
 */
interface ClipboardViewGateway {
    val isClipboardPageActive: Boolean
    val chromeLanguageTag: String
    fun setClipboardEntries(recent: List<String>, favorites: List<String> = emptyList())
    fun showToast(message: String)
}

/**
 * Narrow gateway encapsulating reads and writes against Android's
 * `InputConnection` so IME controllers and pack drivers remain JVM-testable.
 */
interface EditorGateway {
    fun textBeforeCursor(maxChars: Int): CharSequence?
    fun commit(text: String)
    fun batchEdit(block: () -> Unit)
    fun setComposingText(text: String)
    fun replaceWithComposing(text: String, existingText: String = text)

    /**
     * Re-enters composition for [text] by replacing [existingText], returning
     * `false` if the editor text no longer matches or could not be replaced so
     * callers can reset stale composing state instead of appending duplicates.
     *
     * Default implementation preserves source compatibility for existing
     * [EditorGateway] implementations that only override [replaceWithComposing].
     */
    fun tryReplaceWithComposing(text: String, existingText: String = text): Boolean {
        replaceWithComposing(text, existingText)
        return true
    }

    fun clearComposing()
    fun finishComposing()
    fun space()

    /**
     * Puts the editor caret [offset] characters into the marked text. Optional
     * capability: editors that cannot host a caret inside marked text return
     * false and the caller falls back to the finish-composition path.
     */
    fun selectInComposing(offset: Int, composingLength: Int): Boolean = false

    /**
     * Re-marks `[start, end)` as composing text without changing characters.
     * Optional capability, false when the editor does not support it.
     */
    fun markComposingRange(start: Int, end: Int, text: String, caret: Int = -1): Boolean = false

    /** Text of `[start, end)` rebuilt from the current caret, or null when unavailable. */
    fun textAround(start: Int, end: Int): String? = null
}

/** Standard page transition triggers inside a keyboard pack. */
sealed interface PageSwitchRequest {
    data object ToNumbers : PageSwitchRequest
    data object ToSymbols : PageSwitchRequest
    data object ToLetters : PageSwitchRequest
    data object ToggleMore : PageSwitchRequest
    data class Explicit(val target: KeyPageId) : PageSwitchRequest
}

/** Marker interface for pack-private input events routed via [PackKeyEvent.Custom]. */
interface PackCustomEvent

/** Marker interface for pack-private visual state updates routed to a pack surface extension. */
interface PackSurfaceState

/**
 * Global host-level events handled by the IME runtime independent of which
 * keyboard pack is active.
 */
sealed interface GlobalImeEvent {
    data object SwitchNextKeyboard : GlobalImeEvent
    data class OpenFullPage(val pageId: FullPageId) : GlobalImeEvent
    data class CloseFullPage(val pageId: FullPageId) : GlobalImeEvent
    data object HideKeyboard : GlobalImeEvent
    data class EmojiSelected(val text: String) : GlobalImeEvent
    data class ClipboardEntrySelected(val text: String) : GlobalImeEvent
    data class ClipboardClear(val tab: ClipboardTab) : GlobalImeEvent
    data class ClipboardDelete(val tab: ClipboardTab, val text: String) : GlobalImeEvent
    data class ClipboardFavorite(val text: String) : GlobalImeEvent
    data class ClipboardMoveFavorite(val text: String, val delta: Int) : GlobalImeEvent
    /** Held-delete slid up: wipe the whole editor. */
    data object ClearText : GlobalImeEvent
    /** Held-delete slid down: put the last deleted run back. */
    data object UndoDelete : GlobalImeEvent
    /** Space was pressed and may still become the trackpad after a long press. */
    data object TrackpadPending : GlobalImeEvent
    /** The spacebar trackpad became active; the IME may show its preview cursor. */
    data object TrackpadStarted : GlobalImeEvent
    /** One spacebar-trackpad drag sample in view-local pixels. */
    data class TrackpadDrag(val x: Float, val y: Float) : GlobalImeEvent
    /** The spacebar trackpad deactivated (released or cancelled). */
    data object TrackpadStopped : GlobalImeEvent
    /** The parked clipboard chip was tapped: commit the offered text. */
    data object ClipboardPeekSelected : GlobalImeEvent
}

/**
 * Key and candidate events routed to the active pack's [PackInputDriver].
 * Pack-specific interactions travel inside [Custom] and stay completely
 * encapsulated inside the owning pack module.
 */
sealed interface PackKeyEvent {
    data class CharTap(val text: String, val tapHint: PinyinTapHint? = null) : PackKeyEvent
    data class AccentSelected(val text: String) : PackKeyEvent
    data class Delete(val isRepeat: Boolean) : PackKeyEvent
    data object DeleteRepeatEnded : PackKeyEvent
    data object Space : PackKeyEvent
    data object Return : PackKeyEvent
    data class MoveCursor(val direction: Int) : PackKeyEvent
    data object TrackpadEnded : PackKeyEvent
    data class SuggestionSelected(val index: Int) : PackKeyEvent
    data class CandidateSelected(val index: Int) : PackKeyEvent
    data class PredictionSelected(val text: String) : PackKeyEvent
    data object KaomojiOpen : PackKeyEvent
    data class KaomojiSelected(val text: String) : PackKeyEvent
    data object KaomojiClosed : PackKeyEvent
    data class ShiftChanged(val state: ShiftState) : PackKeyEvent
    /** Long-press on Shift: force or remove a syllable break in the pinyin. */
    data object SyllableBreak : PackKeyEvent
    data class PageChanged(val pageId: KeyPageId) : PackKeyEvent
    data class Custom(val payload: PackCustomEvent) : PackKeyEvent
}

/**
 * Per-pack input state machine consuming [PackKeyEvent]s and driving the editor
 * and candidate surface.
 */
interface PackInputDriver {
    val packId: KeyboardPackId
    val isComposing: Boolean
    fun onEvent(event: PackKeyEvent): Boolean
    fun onCommitTransient(commitTypedLetters: Boolean)
    /** Confirms pack-owned auxiliary transient state (e.g. T9 punctuation cycling) without ending primary composition. */
    fun onConfirmAuxiliaryTransient(): Boolean = false
    /** Resets pack-owned auxiliary transient state without touching the active editor InputConnection. */
    fun onResetAuxiliaryTransient() {}
    /** Synchronizes pack-owned auxiliary surface state whenever the host refreshes composing candidates. */
    fun onComposingStateChanged(state: ComposingState?) {}
    fun onReset()
}

/**
 * Top-level SPI implemented by every independent keyboard pack module
 * (`:packs:en-qwerty`, `:packs:zh-qwerty`, `:packs:zh-t9`, or third-party packs).
 */
interface KeyboardPack {
    val id: KeyboardPackId
    val group: String
    val capabilities: KeyboardCapabilities
    val defaultPageId: KeyPageId
    val pages: Set<KeyPageId>

    fun resolveInitialPage(fieldConfig: KeyboardFieldConfig): KeyPageId
    fun resolvePageSwitch(current: KeyPageId, request: PageSwitchRequest): KeyPageId?
}
