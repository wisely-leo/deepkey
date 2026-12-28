package com.copydeep.deepkey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputControllerTest {

    @Test
    fun dispatchReturnRoutesEachBehaviorExclusively() {
        val performed = mutableListOf<Int>()
        var newlines = 0
        var enterKeys = 0

        InputController.dispatchReturn(
            behavior = ReturnKey.Behavior.PerformAction(EditorInfo.IME_ACTION_SEARCH),
            performAction = { performed += it },
            commitNewline = { newlines++ },
            sendEnterKey = { enterKeys++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), performed)
        assertEquals(0, newlines)
        assertEquals(0, enterKeys)

        InputController.dispatchReturn(
            behavior = ReturnKey.Behavior.CommitNewline,
            performAction = { performed += it },
            commitNewline = { newlines++ },
            sendEnterKey = { enterKeys++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), performed)
        assertEquals(1, newlines)
        assertEquals(0, enterKeys)

        InputController.dispatchReturn(
            behavior = ReturnKey.Behavior.SendEnterKey,
            performAction = { performed += it },
            commitNewline = { newlines++ },
            sendEnterKey = { enterKeys++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), performed)
        assertEquals(1, newlines)
        assertEquals(1, enterKeys)
    }

    @Test
    fun commitChunkingPreservesExactTextAndNeverSplitsEmojiOrSurrogates() {
        val emoji = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" // 👨‍👩‍👧 ZWJ family
        val text = buildString {
            append("a".repeat(4095))
            append("😀")
            append("b".repeat(4094))
            append(emoji)
            append("c".repeat(5000))
        }

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val end = InputController.nextCommitChunkEnd(text, start, maxChunkSize = 4096)
            assertTrue("chunk must advance past start", end > start)
            assertTrue("chunk must stay within maxChunkSize", end - start <= 4096)
            val chunk = text.substring(start, end)
            assertFalse("chunk must not end on a high surrogate", Character.isHighSurrogate(chunk.last()))
            assertFalse("chunk must not start on a low surrogate", Character.isLowSurrogate(chunk.first()))
            chunks += chunk
            start = end
        }

        assertEquals(text, chunks.joinToString(""))
        assertTrue("expected multiple chunks", chunks.size >= 3)
        assertTrue("ZWJ family emoji stayed intact inside one chunk", chunks.any { it.contains(emoji) })
    }

    @Test
    fun resolveCursorMoveClampsEmptyFieldInBothDirections() {
        assertEquals(
            InputController.CursorMoveAction.ClampAtBoundary,
            InputController.resolveCursorMove(
                direction = -1,
                isRawKeyInput = false,
                before = "",
                selected = "",
                after = "",
                absStart = 0,
                absEnd = 0,
                selectionTrusted = true,
            ),
        )
        assertEquals(
            InputController.CursorMoveAction.ClampAtBoundary,
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "",
                selected = "",
                after = "",
                absStart = 0,
                absEnd = 0,
                selectionTrusted = true,
            ),
        )
    }

    @Test
    fun resolveCursorMoveClampsAtStartAndEndBoundaries() {
        // Cursor at start: moving left clamps, moving right advances via setSelection.
        assertEquals(
            InputController.CursorMoveAction.ClampAtBoundary,
            InputController.resolveCursorMove(
                direction = -1,
                isRawKeyInput = false,
                before = "",
                selected = "",
                after = "hello",
                absStart = 0,
                absEnd = 0,
                selectionTrusted = true,
            ),
        )
        assertEquals(
            InputController.CursorMoveAction.SetSelection(1),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "",
                selected = "",
                after = "hello",
                absStart = 0,
                absEnd = 0,
                selectionTrusted = true,
            ),
        )

        // Cursor after last character: moving right clamps, moving left steps back via setSelection.
        assertEquals(
            InputController.CursorMoveAction.ClampAtBoundary,
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "hello",
                selected = "",
                after = "",
                absStart = 5,
                absEnd = 5,
                selectionTrusted = true,
            ),
        )
        assertEquals(
            InputController.CursorMoveAction.SetSelection(4),
            InputController.resolveCursorMove(
                direction = -1,
                isRawKeyInput = false,
                before = "hello",
                selected = "",
                after = "",
                absStart = 5,
                absEnd = 5,
                selectionTrusted = true,
            ),
        )
    }

    @Test
    fun resolveCursorMoveStepsAcrossFullEmojiGraphemeClusters() {
        val family = "👨‍👩‍👧‍👦" // 11 UTF-16 code units
        assertEquals(
            InputController.CursorMoveAction.SetSelection(2 + family.length),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "ab",
                selected = "",
                after = "${family}c",
                absStart = 2,
                absEnd = 2,
                selectionTrusted = true,
            ),
        )
        assertEquals(
            InputController.CursorMoveAction.SetSelection(2),
            InputController.resolveCursorMove(
                direction = -1,
                isRawKeyInput = false,
                before = "ab$family",
                selected = "",
                after = "c",
                absStart = 2 + family.length,
                absEnd = 2 + family.length,
                selectionTrusted = true,
            ),
        )
    }

    @Test
    fun resolveCursorMoveCollapsesActiveSelectionIncludingReversedSpan() {
        // Forward selection [2, 6]
        assertEquals(
            InputController.CursorMoveAction.SetSelection(2),
            InputController.resolveCursorMove(
                direction = -1,
                isRawKeyInput = false,
                before = "ab",
                selected = "cdef",
                after = "gh",
                absStart = 2,
                absEnd = 6,
                selectionTrusted = true,
            ),
        )
        assertEquals(
            InputController.CursorMoveAction.SetSelection(6),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "ab",
                selected = "cdef",
                after = "gh",
                absStart = 2,
                absEnd = 6,
                selectionTrusted = true,
            ),
        )
        // Reversed selection (start=6, end=2)
        assertEquals(
            InputController.CursorMoveAction.SetSelection(2),
            InputController.resolveCursorMove(
                direction = -1,
                isRawKeyInput = false,
                before = "ab",
                selected = "cdef",
                after = "",
                absStart = 6,
                absEnd = 2,
                selectionTrusted = true,
            ),
        )
        assertEquals(
            InputController.CursorMoveAction.SetSelection(6),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "",
                selected = "cdef",
                after = "",
                absStart = 6,
                absEnd = 2,
                selectionTrusted = true,
            ),
        )
    }

    @Test
    fun resolveCursorMoveUsesDpadOnlyWhenRawOrOffsetUnavailable() {
        // Raw terminal/TYPE_NULL editor falls back to DPAD.
        assertEquals(
            InputController.CursorMoveAction.SendDpad(1),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = true,
                before = "",
                selected = "",
                after = "",
                absStart = -1,
                absEnd = -1,
                selectionTrusted = false,
            ),
        )

        // Unknown offset but confirmed non-empty adjacent text falls back to guarded DPAD.
        assertEquals(
            InputController.CursorMoveAction.SendDpad(-1),
            InputController.resolveCursorMove(
                direction = -1,
                isRawKeyInput = false,
                before = "hello",
                selected = "",
                after = null,
                absStart = -1,
                absEnd = -1,
                selectionTrusted = false,
            ),
        )

        // Stale cached selection (absStart < before.length) refuses unsafe setSelection jump.
        assertEquals(
            InputController.CursorMoveAction.SendDpad(1),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "hello",
                selected = "",
                after = "world",
                absStart = 2,
                absEnd = 2,
                selectionTrusted = false,
            ),
        )

        // Even with unknown offset, empty adjacent text still clamps without sending DPAD.
        assertEquals(
            InputController.CursorMoveAction.ClampAtBoundary,
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = null,
                selected = null,
                after = "",
                absStart = -1,
                absEnd = -1,
                selectionTrusted = false,
            ),
        )
    }

    @Test
    fun isRawKeyInputTypeMatchesTypeNullAndClasslessCompatHacks() {
        assertTrue(InputController.isRawKeyInputType(InputType.TYPE_NULL))
        // Termux enforce-char-based-input omits TYPE_CLASS_* (0x00080090).
        val termuxCharBased =
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        assertTrue(InputController.isRawKeyInputType(termuxCharBased))

        // Malformed classless text fields with text-exclusive flags (e.g. Douyin 0x20000)
        // are treated as standard text editors rather than raw-key terminals.
        assertFalse(InputController.isRawKeyInputType(InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertFalse(InputController.isRawKeyInputType(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))

        assertFalse(InputController.isRawKeyInputType(InputType.TYPE_CLASS_TEXT))
        assertFalse(
            InputController.isRawKeyInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            ),
        )
        assertFalse(InputController.isRawKeyInputType(InputType.TYPE_CLASS_NUMBER))
        assertFalse(InputController.isRawKeyInputType(InputType.TYPE_CLASS_PHONE))
        assertFalse(InputController.isRawKeyInputType(InputType.TYPE_CLASS_DATETIME))
    }

    @Test
    fun resolveDeleteActionAlwaysDispatchesKeyEventForRawKeyEditors() {
        // Termux uses BaseInputConnection(view, true) and clears its Editable on
        // commitText(), so getTextBeforeCursor() returns "" (non-null) with [0, 0].
        assertEquals(
            InputController.DeleteAction.SendDeleteKey,
            InputController.resolveDeleteAction(
                isRawKeyInput = true,
                selected = "",
                before = "",
                trackedSelStart = 0,
                trackedSelEnd = 0,
                isRepeat = false,
            ),
        )
        assertEquals(
            InputController.DeleteAction.SendDeleteKey,
            InputController.resolveDeleteAction(
                isRawKeyInput = true,
                selected = null,
                before = "",
                trackedSelStart = 0,
                trackedSelEnd = 0,
                isRepeat = true,
            ),
        )
    }

    @Test
    fun resolveDeleteActionHandlesSelectionClusterAndFallbacks() {
        // Active selection clears via commitText("", 1) even if starting at 0.
        assertEquals(
            InputController.DeleteAction.ClearSelection,
            InputController.resolveDeleteAction(
                isRawKeyInput = false,
                selected = "hello",
                before = "",
                trackedSelStart = 0,
                trackedSelEnd = 5,
                isRepeat = false,
            ),
        )

        // Null context before cursor falls back to virtual KEYCODE_DEL.
        assertEquals(
            InputController.DeleteAction.SendDeleteKey,
            InputController.resolveDeleteAction(
                isRawKeyInput = false,
                selected = null,
                before = null,
                trackedSelStart = 0,
                trackedSelEnd = 0,
                isRepeat = false,
            ),
        )

        // Multi-codepoint emoji cluster deletes its full UTF-16 length and code point count.
        val family = "👨‍👩‍👧‍👦"
        assertEquals(
            InputController.DeleteAction.DeleteCluster(
                utf16Length = family.length,
                codePoints = family.codePointCount(0, family.length),
            ),
            InputController.resolveDeleteAction(
                isRawKeyInput = false,
                selected = "",
                before = "hi$family",
                trackedSelStart = 2 + family.length,
                trackedSelEnd = 2 + family.length,
                isRepeat = false,
            ),
        )
    }

    @Test
    fun resolveDeleteActionDistinguishesConfirmedStartFromUnknownEmptyContext() {
        // Confirmed start of a standard text field: safe deleteSurroundingText(1, 0)
        // on initial tap, and immediate stop during repeat.
        assertEquals(
            InputController.DeleteAction.CompatDeleteOnce,
            InputController.resolveDeleteAction(
                isRawKeyInput = false,
                selected = "",
                before = "",
                trackedSelStart = 0,
                trackedSelEnd = 0,
                isRepeat = false,
            ),
        )
        assertEquals(
            InputController.DeleteAction.NoOp,
            InputController.resolveDeleteAction(
                isRawKeyInput = false,
                selected = "",
                before = "",
                trackedSelStart = 0,
                trackedSelEnd = 0,
                isRepeat = true,
            ),
        )

        // Unknown selection (-1, -1) or non-zero selection with empty before-text
        // (custom BaseInputConnection or rich-text block boundary): the first
        // press still probes with KEYCODE_DEL once.
        assertEquals(
            InputController.DeleteAction.SendDeleteKey,
            InputController.resolveDeleteAction(
                isRawKeyInput = false,
                selected = null,
                before = "",
                trackedSelStart = -1,
                trackedSelEnd = -1,
                isRepeat = false,
            ),
        )
        assertEquals(
            InputController.DeleteAction.SendDeleteKey,
            InputController.resolveDeleteAction(
                isRawKeyInput = false,
                selected = null,
                before = "",
                trackedSelStart = 12,
                trackedSelEnd = 12,
                isRepeat = false,
            ),
        )
    }

    @Test
    fun resolveDeleteActionStopsHeldRepeatWhenBeforeTextIsEmpty() {
        // Nothing sits before the caret: a held repeat must stop instead of
        // dispatching KEYCODE_DEL (and a haptic tick) on every tick, even when
        // the tracked selection never confirmed (0, 0).
        for ((start, end) in listOf(-1 to -1, 12 to 12, 0 to 0)) {
            assertEquals(
                InputController.DeleteAction.NoOp,
                InputController.resolveDeleteAction(
                    isRawKeyInput = false,
                    selected = null,
                    before = "",
                    trackedSelStart = start,
                    trackedSelEnd = end,
                    isRepeat = true,
                ),
            )
        }
        // Raw-key editors keep receiving KEYCODE_DEL for as long as the key is held.
        assertEquals(
            InputController.DeleteAction.SendDeleteKey,
            InputController.resolveDeleteAction(
                isRawKeyInput = true,
                selected = null,
                before = "",
                trackedSelStart = 0,
                trackedSelEnd = 0,
                isRepeat = true,
            ),
        )
    }

    @Test
    fun replaceWithComposingPreservesCommittedPrefixWhenComposingSpanIsStillActive() {
        val buffer = StringBuilder("你好nihao")
        var compStart = 2
        var compEnd = 7

        // Mirrors AOSP BaseInputConnection: deleteSurroundingText skips the active
        // composing span while getTextBeforeCursor includes it.
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "beginBatchEdit", "endBatchEdit" -> true
                "finishComposingText" -> {
                    compStart = -1
                    compEnd = -1
                    true
                }
                "getTextBeforeCursor" -> {
                    val n = args[0] as Int
                    buffer.substring((buffer.length - n).coerceAtLeast(0), buffer.length)
                }
                "deleteSurroundingText" -> {
                    val beforeLen = args[0] as Int
                    val anchor = if (compStart in 0..buffer.length) compStart else buffer.length
                    val deleteStart = (anchor - beforeLen).coerceAtLeast(0)
                    buffer.delete(deleteStart, anchor)
                    if (compStart >= 0) {
                        val removed = anchor - deleteStart
                        compStart -= removed
                        compEnd -= removed
                    }
                    true
                }
                "setComposingText" -> {
                    val text = (args[0] as CharSequence).toString()
                    if (compStart >= 0 && compEnd >= compStart) {
                        buffer.replace(compStart, compEnd, text)
                        compEnd = compStart + text.length
                    } else {
                        compStart = buffer.length
                        buffer.append(text)
                        compEnd = buffer.length
                    }
                    true
                }
                else -> false
            }
        } as InputConnection

        val controller = InputController(connectionProvider = { connection })
        controller.replaceWithComposing("nihao")

        assertEquals("你好nihao", buffer.toString())
        assertEquals(2, compStart)
        assertEquals(7, compEnd)
    }

    @Test
    fun nextCommitChunkEndPreservesFlagEmojiPairsAcrossWindowBoundary() {
        // 25 flags = 100 UTF-16 chars (4 chars per flag). With maxChunkSize = 70,
        // limit - 64 lands inside the flag run; parity must remain even (4-char aligned).
        val flag = "\uD83C\uDDE8\uD83C\uDDF3" // 🇨🇳
        val text = flag.repeat(25)
        var start = 0
        while (start < text.length) {
            val end = InputController.nextCommitChunkEnd(text, start, maxChunkSize = 70)
            assertTrue(end > start)
            assertEquals("chunk must align to full 4-char flag boundary", 0, (end - start) % 4)
            start = end
        }
    }

    @Test
    fun extractSurroundingForDeleteHandlesSelectionCursorAndInvalidBounds() {
        assertEquals(
            InputController.DeleteContext(selected = null, before = "hello"),
            InputController.extractSurroundingForDelete("hello", selectionStart = 5, selectionEnd = 5),
        )
        assertEquals(
            InputController.DeleteContext(selected = "llo", before = null),
            InputController.extractSurroundingForDelete("hello", selectionStart = 2, selectionEnd = 5),
        )
        // Reversed selection (end < start) still extracts the selected range.
        assertEquals(
            InputController.DeleteContext(selected = "llo", before = null),
            InputController.extractSurroundingForDelete("hello", selectionStart = 5, selectionEnd = 2),
        )
        assertEquals(
            InputController.DeleteContext(selected = null, before = ""),
            InputController.extractSurroundingForDelete("", selectionStart = 0, selectionEnd = 0),
        )
        // Unknown / negative bounds fall back to null so legacy IPC path runs.
        assertEquals(
            null,
            InputController.extractSurroundingForDelete("hello", selectionStart = -1, selectionEnd = 2),
        )
    }

    @Test
    fun resolveCursorMoveRightRefusesUntrustedSelectionWhenBeforeIsMissing() {
        assertEquals(
            InputController.CursorMoveAction.SendDpad(1),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = null,
                selected = "",
                after = "world",
                absStart = 5,
                absEnd = 5,
                selectionTrusted = false,
            ),
        )
        // With verified non-null before matching cached offset, setSelection is safe.
        assertEquals(
            InputController.CursorMoveAction.SetSelection(6),
            InputController.resolveCursorMove(
                direction = 1,
                isRawKeyInput = false,
                before = "hello",
                selected = "",
                after = "world",
                absStart = 5,
                absEnd = 5,
                selectionTrusted = false,
            ),
        )
    }

    @Test
    fun commitAndCommitSuggestionInvalidateStaleSelectionBeforeRightCursorMove() {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "commitText", "beginBatchEdit", "endBatchEdit",
                "deleteSurroundingTextInCodePoints", "deleteSurroundingText",
                -> true
                "getSurroundingText" -> null
                "getSelectedText" -> ""
                "getTextBeforeCursor" -> "hello"
                "getTextAfterCursor" -> "world"
                else -> false
            }
        } as InputConnection

        val controller = InputController(connectionProvider = { connection })

        // With fresh matching selection, right move uses exact setSelection(6).
        controller.onSelectionChanged(5, 5)
        assertEquals(
            InputController.CursorMoveAction.SetSelection(6),
            controller.resolveCursorMoveForConnection(connection, +1),
        )

        // Stale selection smaller than before-text refuses backward jump even without commit().
        controller.onSelectionChanged(1, 1)
        assertEquals(
            InputController.CursorMoveAction.SendDpad(1),
            controller.resolveCursorMoveForConnection(connection, +1),
        )

        // commit() invalidates trackedSelection immediately so right move before
        // onUpdateSelection falls back to DPAD instead of using pre-commit offsets.
        controller.onSelectionChanged(5, 5)
        controller.commit("abcd")
        assertEquals(
            InputController.CursorMoveAction.SendDpad(1),
            controller.resolveCursorMoveForConnection(connection, +1),
        )

        // commitSuggestion() likewise invalidates trackedSelection.
        controller.onSelectionChanged(5, 5)
        controller.commitSuggestion(
            com.copydeep.deepkey.ime.prediction.Suggestion(
                label = "hello",
                commitText = "hello",
                kind = com.copydeep.deepkey.ime.prediction.SuggestionKind.COMPLETION,
                replacePrefix = 2,
            ),
        )
        assertEquals(
            InputController.CursorMoveAction.SendDpad(1),
            controller.resolveCursorMoveForConnection(connection, +1),
        )
    }

    @Test
    fun replaceWithComposingDeletesDifferentExistingTextBeforeSettingNewComposing() {
        val buffer = StringBuilder("你好64426")
        var compStart = -1
        var compEnd = -1
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "beginBatchEdit", "endBatchEdit" -> true
                "finishComposingText" -> {
                    compStart = -1
                    compEnd = -1
                    true
                }
                "getTextBeforeCursor" -> {
                    val n = args[0] as Int
                    buffer.substring((buffer.length - n).coerceAtLeast(0), buffer.length)
                }
                "deleteSurroundingText" -> {
                    val beforeLen = args[0] as Int
                    val start = (buffer.length - beforeLen).coerceAtLeast(0)
                    buffer.delete(start, buffer.length)
                    true
                }
                "setComposingText" -> {
                    val text = (args[0] as CharSequence).toString()
                    compStart = buffer.length
                    buffer.append(text)
                    compEnd = buffer.length
                    true
                }
                else -> false
            }
        } as InputConnection

        val controller = InputController(connectionProvider = { connection })
        controller.replaceWithComposing(text = "ni hao", existingText = "64426")

        assertEquals("你好ni hao", buffer.toString())
        assertEquals(2, compStart)
        assertEquals(8, compEnd)
    }

    @Test
    fun replaceWithComposingSkipsWhenBeforeTextMismatchesAndChunkingHandlesSingleUnitSurrogate() {
        val buffer = StringBuilder("hello")
        var setComposingCalls = 0
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "beginBatchEdit", "endBatchEdit", "finishComposingText" -> true
                "getTextBeforeCursor" -> {
                    val n = args[0] as Int
                    buffer.substring((buffer.length - n).coerceAtLeast(0), buffer.length)
                }
                "setComposingText" -> {
                    setComposingCalls++
                    true
                }
                else -> false
            }
        } as InputConnection

        val controller = InputController(connectionProvider = { connection })
        assertFalse(controller.tryReplaceWithComposing(text = "ni hao", existingText = "64426"))
        assertEquals("hello", buffer.toString())
        assertEquals(0, setComposingCalls)

        // Single-char chunk limit must not split a surrogate pair ("😀" is 2 UTF-16 units).
        val emoji = "😀a"
        assertEquals(2, InputController.nextCommitChunkEnd(emoji, start = 0, maxChunkSize = 1))
        assertEquals(3, InputController.nextCommitChunkEnd(emoji, start = 2, maxChunkSize = 1))
    }



    @Test
    fun extractSurroundingForDeletePreservesAbsoluteOffsetBounds() {
        assertEquals(
            InputController.DeleteContext(selected = null, before = "", absStart = 0, absEnd = 0),
            InputController.extractSurroundingForDelete("", selectionStart = 0, selectionEnd = 0, offset = 0),
        )
        assertEquals(
            InputController.DeleteContext(selected = null, before = "", absStart = 12, absEnd = 12),
            InputController.extractSurroundingForDelete("abc", selectionStart = 0, selectionEnd = 0, offset = 12),
        )
        assertEquals(
            InputController.DeleteContext(selected = "ll", before = null, absStart = 12, absEnd = 14),
            InputController.extractSurroundingForDelete("hello", selectionStart = 4, selectionEnd = 2, offset = 10),
        )
    }

    @Test
    fun expectedSelectionEchoMatchesSingleRefreshedCommitAndRejectsMismatches() {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            method.name == "commitText"
        } as InputConnection
        val controller = InputController(connectionProvider = { connection })

        // Establish known cursor at [5, 5], commit "a", and arm after refresh completes.
        controller.onSelectionChanged(5, 5)
        controller.commit("a")
        // Not armed yet until post-commit refresh finishes.
        assertFalse(controller.consumeExpectedSelectionEcho(6, 6, -1, -1))

        controller.onSelectionChanged(6, 6)
        controller.commit("b")
        controller.armCommitSelectionEcho()
        // Exact non-composing echo matches once and immediately clears expectation.
        assertTrue(controller.consumeExpectedSelectionEcho(7, 7, -1, -1))
        assertFalse(controller.consumeExpectedSelectionEcho(7, 7, -1, -1))

        // Cursor tap elsewhere (or InputFilter length mismatch) does not match.
        controller.onSelectionChanged(7, 7)
        controller.commit("c")
        controller.armCommitSelectionEcho()
        assertFalse(controller.consumeExpectedSelectionEcho(3, 3, -1, -1))

        // Active composing span never matches non-composing commit echo.
        controller.onSelectionChanged(3, 3)
        controller.commit("d")
        controller.armCommitSelectionEcho()
        assertFalse(controller.consumeExpectedSelectionEcho(4, 4, 0, 4))
    }

    @Test
    fun expectedSelectionEchoUsesComposingStartForChineseCommitAndClearsOnDeleteOrMove() {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "commitText", "finishComposingText", "deleteSurroundingText", "setSelection" -> true
                "getTextBeforeCursor" -> "hello"
                "getTextAfterCursor" -> "world"
                "getSelectedText" -> null
                else -> false
            }
        } as InputConnection
        val controller = InputController(connectionProvider = { connection })

        // Chinese composing span [5, 10) with cursor at 10; committing "你好" (len 2) lands at 7, not 12.
        controller.onSelectionChanged(10, 10, candidatesStart = 5, candidatesEnd = 10)
        controller.commit("你好")
        controller.armCommitSelectionEcho()
        assertFalse(controller.consumeExpectedSelectionEcho(12, 12, -1, -1))

        controller.onSelectionChanged(10, 10, candidatesStart = 5, candidatesEnd = 10)
        controller.commit("你好")
        controller.armCommitSelectionEcho()
        assertTrue(controller.consumeExpectedSelectionEcho(7, 7, -1, -1))

        // finishComposing() clears tracked composing span so subsequent commit uses cursor offset.
        controller.onSelectionChanged(10, 10, candidatesStart = 5, candidatesEnd = 10)
        controller.finishComposing()
        controller.commit("!")
        controller.armCommitSelectionEcho()
        assertTrue(controller.consumeExpectedSelectionEcho(11, 11, -1, -1))

        // delete() clears any unarmed expectedCommitSel so subsequent arm cannot match stale commit offset.
        controller.onSelectionChanged(5, 5)
        controller.commit("a")
        controller.delete()
        controller.armCommitSelectionEcho()
        assertFalse(controller.consumeExpectedSelectionEcho(6, 6, -1, -1))

        // moveCursor() clears any unarmed expectedCommitSel as well.
        controller.onSelectionChanged(5, 5)
        controller.commit("b")
        controller.onSelectionChanged(5, 5)
        assertTrue(controller.moveCursor(-1))
        controller.armCommitSelectionEcho()
        assertFalse(controller.consumeExpectedSelectionEcho(6, 6, -1, -1))
    }
    @Test
    fun clearAllRecordsTheWipedTextSoUndoDeleteRestoresIt() {
        val buffer = StringBuilder("你好世界 hello")
        var selectionStart = buffer.length
        var selectionEnd = buffer.length
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "beginBatchEdit", "endBatchEdit" -> true
                "getTextBeforeCursor" -> {
                    val n = args[0] as Int
                    buffer.substring((selectionStart - n).coerceAtLeast(0), selectionStart)
                }
                "getTextAfterCursor" -> {
                    val n = args[0] as Int
                    buffer.substring(selectionEnd, (selectionEnd + n).coerceAtMost(buffer.length))
                }
                "setSelection" -> {
                    selectionStart = args[0] as Int
                    selectionEnd = args[1] as Int
                    true
                }
                "getSelectedText" -> buffer.substring(selectionStart, selectionEnd)
                "commitText" -> {
                    val text = (args[0] as CharSequence).toString()
                    buffer.replace(selectionStart, selectionEnd, text)
                    selectionStart += text.length
                    selectionEnd = selectionStart
                    true
                }
                else -> false
            }
        } as InputConnection
        val controller = InputController(connectionProvider = { connection })

        assertTrue(controller.clearAll())
        assertEquals("", buffer.toString())
        // The wipe is one deletion run, so the undo-delete gesture brings the
        // whole document back.
        assertTrue(controller.undoDelete())
        assertEquals("你好世界 hello", buffer.toString())
        assertFalse(controller.undoDelete())
    }

    @Test
    fun clearAllFinishesComposingBeforeWipingSoMarkedTextIsClearedToo() {
        // BaseInputConnection.commitText() replaces an active composing region
        // instead of the selection; without finishing the composing text first
        // an up-slide wipe would only drop the pinyin buffer.
        val editor = FakeInputEditor("hello你好")
        editor.markComposing(5, 7)
        val controller = InputController(connectionProvider = { editor.connection })

        assertTrue(controller.clearAll())
        assertEquals("", editor.buffer.toString())
        assertEquals(1, editor.finishComposingCalls)
        assertTrue(controller.undoDelete())
        assertEquals("hello你好", editor.buffer.toString())
    }

    @Test
    fun clearAllFallsBackToSelectAllWhenSetSelectionIsRejected() {
        val editor = FakeInputEditor("draft text", ignoreSetSelection = true)
        val controller = InputController(connectionProvider = { editor.connection })

        assertTrue(controller.clearAll())
        assertEquals("", editor.buffer.toString())
        assertTrue(controller.undoDelete())
        assertEquals("draft text", editor.buffer.toString())
    }

    @Test
    fun clearAllFallsBackToDeleteSurroundingWhenCommitTextSilentlyDoesNothing() {
        val editor = FakeInputEditor("keep me", commitDoesNothing = true)
        val controller = InputController(connectionProvider = { editor.connection })

        assertTrue(controller.clearAll())
        assertEquals("", editor.buffer.toString())
        assertTrue(controller.undoDelete())
        assertEquals("keep me", editor.buffer.toString())
    }

    @Test
    fun clearAllReportsFailureWhenEveryStrategyIsSilentlyIgnored() {
        val editor = FakeInputEditor(
            "stuck",
            commitDoesNothing = true,
            ignoreDeleteSurrounding = true,
        )
        val controller = InputController(connectionProvider = { editor.connection })

        assertFalse(controller.clearAll())
        assertEquals("stuck", editor.buffer.toString())
        assertFalse(controller.undoDelete())
    }

    @Test
    fun clearAllUsesSystemSelectAllWhenEditorHidesItsText() {
        val editor = FakeInputEditor(
            "secret",
            hideTextBefore = true,
            hideTextAfter = true,
        )
        val controller = InputController(connectionProvider = { editor.connection })

        assertTrue(controller.clearAll())
        assertEquals("", editor.buffer.toString())
        // The text was never readable, so undo restores what Select All gave.
        assertTrue(controller.undoDelete())
        assertEquals("secret", editor.buffer.toString())
    }

    @Test
    fun clearAllReportsFailureWhenTextIsHiddenAndSelectAllIsRejected() {
        val editor = FakeInputEditor(
            "secret",
            hideTextBefore = true,
            hideTextAfter = true,
            ignoreContextMenu = true,
            ignoreSetSelection = true,
            commitDoesNothing = true,
            ignoreDeleteSurrounding = true,
        )
        val controller = InputController(connectionProvider = { editor.connection })

        assertFalse(controller.clearAll())
        assertEquals("secret", editor.buffer.toString())
    }

    @Test
    fun clearAllWipesFromTheReadableSideWhenOnlyPartOfTheDocumentIsVisible() {
        val editor = FakeInputEditor(
            "abcdef",
            hideTextBefore = true,
            ignoreContextMenu = true,
        )
        editor.setSelection(0, 0)
        val controller = InputController(connectionProvider = { editor.connection })

        assertTrue(controller.clearAll())
        assertEquals("", editor.buffer.toString())
        // Only the after-cursor window was readable; Select All was rejected,
        // so no complete undo snapshot can be offered.
        assertFalse(controller.undoDelete())
    }

    @Test
    fun setCursorAtCollapsesSelectAllByClearingSelectingMetaStateFirst() {
        // Editor in Android's selection mode plus a select-all range: without
        // clearing META_SELECTING a collapsed setSelection only extends the
        // selection, so the preview cursor could never move the caret.
        val editor = FakeInputEditor("hello world", selectingMode = true)
        editor.setSelection(0, editor.buffer.length)
        val controller = InputController(connectionProvider = { editor.connection })
        controller.onSelectionChanged(0, editor.buffer.length)
        assertTrue(controller.hasSelection)

        assertTrue(controller.setCursorAt(3))

        assertEquals(listOf(InputController.META_SELECTING), editor.clearedMetaStates)
        assertEquals(3, editor.selectionStart)
        assertEquals(3, editor.selectionEnd)
        assertFalse(controller.hasSelection)
    }

    @Test
    fun setCursorAtSkipsMetaStateClearWhenSelectionIsAlreadyCollapsed() {
        val editor = FakeInputEditor("hello")
        editor.setSelection(2, 2)
        val controller = InputController(connectionProvider = { editor.connection })
        controller.onSelectionChanged(2, 2)
        assertFalse(controller.hasSelection)

        assertTrue(controller.setCursorAt(4))

        assertTrue(editor.clearedMetaStates.isEmpty())
        assertEquals(4, editor.selectionStart)
        assertEquals(4, editor.selectionEnd)
    }

    @Test
    fun hasSelectionCoversReversedRangesAndCursorDropCollapsesThem() {
        val editor = FakeInputEditor("hello")
        editor.selectionStart = 4
        editor.selectionEnd = 1
        val controller = InputController(connectionProvider = { editor.connection })
        controller.onSelectionChanged(4, 1)
        assertTrue(controller.hasSelection)

        assertTrue(controller.setCursorAt(0))

        assertEquals(listOf(InputController.META_SELECTING), editor.clearedMetaStates)
        assertEquals(0, editor.selectionStart)
        assertEquals(0, editor.selectionEnd)
        assertFalse(controller.hasSelection)
    }

    @Test
    fun hasSelectionStaysFalseBeforeTheEditorReportsOne() {
        val editor = FakeInputEditor("hello")
        val controller = InputController(connectionProvider = { editor.connection })
        assertFalse(controller.hasSelection)
        controller.onSelectionChanged(3, 3)
        assertFalse(controller.hasSelection)
        controller.resetSelection()
        assertFalse(controller.hasSelection)
    }

    /**
     * Minimal stand-in for BaseInputConnection: keeps a text buffer, selection
     * and composing span, and can be told to ignore or silently drop specific
     * edits to reproduce misbehaving editors.
     */
    private class FakeInputEditor(
        initial: String,
        private val ignoreSetSelection: Boolean = false,
        private val selectingMode: Boolean = false,
        private val commitDoesNothing: Boolean = false,
        private val commitTextReturns: Boolean = true,
        private val ignoreContextMenu: Boolean = false,
        private val ignoreDeleteSurrounding: Boolean = false,
        private val hideTextBefore: Boolean = false,
        private val hideTextAfter: Boolean = false,
    ) {
        val buffer = StringBuilder(initial)
        var selectionStart = buffer.length
        var selectionEnd = buffer.length
        /** Mirrors META_SELECTING: a collapsed setSelection only extends the selection. */
        var selectingMeta = selectingMode
        val clearedMetaStates = mutableListOf<Int>()
        private var composingStart = -1
        private var composingEnd = -1
        var finishComposingCalls = 0
            private set

        fun markComposing(start: Int, end: Int) {
            composingStart = start
            composingEnd = end
            selectionStart = end
            selectionEnd = end
        }

        fun setSelection(start: Int, end: Int): Boolean {
            if (start < 0 || end < start || end > buffer.length) return false
            if (selectingMeta && start == end) {
                // BaseInputConnection.setSelection while META_SELECTING is set:
                // Selection.extendSelection keeps the live selection instead
                // of replacing it with a caret.
                return true
            }
            selectionStart = start
            selectionEnd = end
            return true
        }

        val connection: InputConnection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "beginBatchEdit", "endBatchEdit" -> true
                "finishComposingText" -> {
                    finishComposingCalls++
                    composingStart = -1
                    composingEnd = -1
                    true
                }
                "getTextBeforeCursor" -> {
                    if (hideTextBefore) {
                        null
                    } else {
                        val n = args[0] as Int
                        val caret = selectionStart.coerceIn(0, buffer.length)
                        buffer.substring((caret - n).coerceAtLeast(0), caret)
                    }
                }
                "getTextAfterCursor" -> {
                    if (hideTextAfter) {
                        null
                    } else {
                        val n = args[0] as Int
                        val caret = selectionEnd.coerceIn(0, buffer.length)
                        buffer.substring(caret, (caret + n).coerceAtMost(buffer.length))
                    }
                }
                "setSelection" -> {
                    if (ignoreSetSelection) {
                        false
                    } else {
                        val start = args[0] as Int
                        val end = args[1] as Int
                        setSelection(start, end)
                    }
                }
                "getSelectedText" -> {
                    if (selectionEnd < selectionStart) {
                        ""
                    } else {
                        buffer.substring(selectionStart, selectionEnd)
                    }
                }
                "clearMetaKeyStates" -> {
                    val states = args[0] as Int
                    clearedMetaStates += states
                    if (states and InputController.META_SELECTING != 0) selectingMeta = false
                    true
                }
                "performContextMenuAction" -> {
                    if (args[0] != android.R.id.selectAll || ignoreContextMenu) {
                        false
                    } else {
                        setSelection(0, buffer.length)
                    }
                }
                "commitText" -> {
                    val text = (args[0] as CharSequence).toString()
                    if (!commitTextReturns) {
                        false
                    } else if (
                        (commitDoesNothing && text.isEmpty()) ||
                        selectionStart < 0 || selectionEnd < selectionStart
                    ) {
                        true
                    } else {
                        // Mirrors BaseInputConnection.replaceText(): a live
                        // composing region is replaced instead of the selection.
                        val start: Int
                        val end: Int
                        if (composingStart >= 0 && composingEnd >= composingStart) {
                            start = composingStart.coerceIn(0, buffer.length)
                            end = composingEnd.coerceIn(start, buffer.length)
                            composingStart = -1
                            composingEnd = -1
                        } else {
                            start = selectionStart.coerceIn(0, buffer.length)
                            end = selectionEnd.coerceIn(start, buffer.length)
                        }
                        buffer.replace(start, end, text)
                        selectionStart = start + text.length
                        selectionEnd = selectionStart
                        true
                    }
                }
                "deleteSurroundingText" -> {
                    if (ignoreDeleteSurrounding || selectionStart < 0 || selectionEnd < selectionStart) {
                        false
                    } else {
                        val before = args[0] as Int
                        val after = args[1] as Int
                        val start = (selectionStart - before).coerceAtLeast(0)
                        val end = (selectionEnd + after).coerceAtMost(buffer.length)
                        buffer.delete(start, end)
                        selectionStart = start
                        selectionEnd = start
                        true
                    }
                }
                "deleteSurroundingTextInCodePoints" -> false
                else -> false
            }
        } as InputConnection
    }
}
