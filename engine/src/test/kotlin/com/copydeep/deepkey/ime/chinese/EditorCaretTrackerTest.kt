package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Transitions of the editor-caret capability probe.
 *
 * The controller sends the selection moves and runs the timer; this pure state
 * machine decides whether the editor proved it can host a caret inside its
 * marked text, ignored the probe, or ended the composition on it.
 */
class EditorCaretTrackerTest {

    @Test
    fun theFirstMoveStartsAProbeAndWaitsForTheReport() {
        val tracker = EditorCaretTracker()

        assertEquals(EditorCaretTracker.Move.StartProbe, tracker.onMoveRequested())
        assertTrue(tracker.probing)
        assertFalse(tracker.caretMode)
        assertFalse(tracker.rejected)
        // Another move while the probe is in flight does not restart it.
        assertEquals(EditorCaretTracker.Move.UseEditor, tracker.onMoveRequested())
        assertTrue(tracker.probing)
    }

    @Test
    fun aSelectionInsideTheSpanConfirmsTheProbe() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()

        assertTrue(tracker.onSpanReported(selection = 12, start = 10, end = 16))
        assertFalse(tracker.probing)
        assertTrue(tracker.caretMode)
        assertFalse(tracker.rejected)
        assertEquals(EditorCaretTracker.Move.UseEditor, tracker.onMoveRequested())
    }

    @Test
    fun aOneLetterPinyinConfirmsAtTheSpanStart() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()

        // `n`: start = 10, end = 11. Only the start is inside.
        assertTrue(tracker.onSpanReported(selection = 10, start = 10, end = 11))
        assertTrue(tracker.caretMode)
    }

    @Test
    fun aSelectionAtTheSpanEndDoesNotConfirm() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()

        // setComposingText parks the caret at the end of the span: keep waiting
        // for a real inside position instead of rejecting the editor.
        assertFalse(tracker.onSpanReported(selection = 16, start = 10, end = 16))
        assertTrue(tracker.probing)
        assertFalse(tracker.caretMode)
        assertFalse(tracker.rejected)
    }

    @Test
    fun ignoringTheProbeIsRejectedAfterTheTimeout() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()

        tracker.onProbeTimeout()
        assertFalse(tracker.probing)
        assertTrue(tracker.rejected)
        assertFalse(tracker.caretMode)
        assertEquals(EditorCaretTracker.Move.Rejected, tracker.onMoveRequested())
        assertEquals(EditorCaretTracker.Move.Rejected, tracker.onMoveRequested())
    }

    @Test
    fun endingTheCompositionDuringTheProbeRejectsTheEditor() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()

        assertTrue(tracker.onSpanEnded())
        assertTrue(tracker.rejected)
        assertFalse(tracker.probing)
        assertFalse(tracker.onSpanEnded())
        assertEquals(EditorCaretTracker.Move.Rejected, tracker.onMoveRequested())
    }

    @Test
    fun cancellingAProbeLetsTheNextMoveProbeAgain() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()

        tracker.cancelProbe()
        assertFalse(tracker.probing)
        assertFalse(tracker.rejected)
        assertEquals(EditorCaretTracker.Move.StartProbe, tracker.onMoveRequested())
    }

    @Test
    fun furtherReportsDoNotDisturbAConfirmedEditor() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()
        tracker.onSpanReported(selection = 11, start = 10, end = 16)

        assertFalse(tracker.onSpanReported(selection = 12, start = 10, end = 16))
        assertTrue(tracker.caretMode)
        // An outside report does not drop the capability; only a new field does.
        assertFalse(tracker.onSpanReported(selection = 20, start = 10, end = 16))
        assertTrue(tracker.caretMode)
        assertFalse(tracker.onSpanEnded())
        assertTrue(tracker.caretMode)
    }

    @Test
    fun resetForgetsTheEditorCapability() {
        val tracker = EditorCaretTracker()
        tracker.onMoveRequested()
        tracker.onSpanReported(selection = 11, start = 10, end = 16)

        tracker.reset()
        assertFalse(tracker.caretMode)
        assertFalse(tracker.probing)
        assertFalse(tracker.rejected)
        assertEquals(EditorCaretTracker.Move.StartProbe, tracker.onMoveRequested())
    }
}
