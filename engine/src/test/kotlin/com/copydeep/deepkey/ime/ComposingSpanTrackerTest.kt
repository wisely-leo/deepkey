package com.copydeep.deepkey.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposingSpanTrackerTest {

    @Test
    fun transientClearedCallbackBeforeObservationDoesNotTearDownComposing() {
        val tracker = ComposingSpanTracker()
        assertFalse(tracker.observedInEditor)

        // Editor emits (-1, -1) before acknowledging the newly set composing span.
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = -1, candidatesEnd = -1))
        assertFalse(tracker.observedInEditor)
    }

    @Test
    fun explicitClearAfterObservationSignalsExternalComposingReset() {
        val tracker = ComposingSpanTracker()

        // Editor acknowledges composing span [0, 5).
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = 0, candidatesEnd = 5))
        assertTrue(tracker.observedInEditor)

        // User taps elsewhere -> editor sends (-1, -1) -> should tear down local composing once.
        assertTrue(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = -1, candidatesEnd = -1))
        assertFalse(tracker.observedInEditor)

        // Second (-1, -1) without re-observation must not trigger again.
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = -1, candidatesEnd = -1))
    }

    @Test
    fun resetAndNoLocalComposingClearObservedFlag() {
        val tracker = ComposingSpanTracker()
        tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = 2, candidatesEnd = 6)
        assertTrue(tracker.observedInEditor)

        // Prefix commit resets observation so a transient (-1, -1) cannot wipe remaining pinyin.
        tracker.reset()
        assertFalse(tracker.observedInEditor)
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = -1, candidatesEnd = -1))

        // When no local composing is active, observation resets cleanly.
        tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = 0, candidatesEnd = 2)
        assertTrue(tracker.observedInEditor)
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = false, candidatesStart = 0, candidatesEnd = 2))
        assertFalse(tracker.observedInEditor)
    }

    @Test
    fun collapsedEmptySpanClearsAfterObservationButNotBefore() {
        val tracker = ComposingSpanTracker()

        // Collapsed empty span (0, 0) before observation must not tear down fresh composing.
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = 0, candidatesEnd = 0))
        assertFalse(tracker.observedInEditor)

        // Once editor acknowledges span [2, 6), a WebView-style collapsed span (4, 4) signals clear.
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = 2, candidatesEnd = 6))
        assertTrue(tracker.observedInEditor)
        assertTrue(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = 4, candidatesEnd = 4))
        assertFalse(tracker.observedInEditor)

        // Repeated collapsed span without re-observation must not trigger a second reset.
        assertFalse(tracker.onSelectionUpdate(hasLocalComposing = true, candidatesStart = 4, candidatesEnd = 4))
    }
}
