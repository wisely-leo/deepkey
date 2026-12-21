package com.copydeep.deepkey.ime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardCapsuleStateTest {

    @Test
    fun liveListenerClipTriggersAndExpiresAfterFreshnessWindow() {
        var elapsed = 1_000L
        val state = ClipboardCapsuleState(
            freshnessMs = 180_000L,
            nowElapsedMs = { elapsed },
            nowWallMs = { 10_000_000L },
        )

        assertTrue(state.onClipCaptured("482910", clipTimestampMs = 0L, fromListener = true, enabled = true))
        assertEquals("482910", state.pendingText(enabled = true))

        elapsed += 180_000L
        assertEquals("482910", state.pendingText(enabled = true))

        elapsed += 1L
        assertNull(state.pendingText(enabled = true))
    }

    @Test
    fun startupSyncOnlyAcceptsFreshWallClockTimestamp() {
        val wallNow = 10_000_000L
        val state = ClipboardCapsuleState(
            freshnessMs = 180_000L,
            nowElapsedMs = { 5_000L },
            nowWallMs = { wallNow },
        )

        assertFalse(state.onClipCaptured("old-no-ts", clipTimestampMs = 0L, fromListener = false, enabled = true))
        assertFalse(
            state.onClipCaptured(
                "old-yesterday",
                clipTimestampMs = wallNow - 180_001L,
                fromListener = false,
                enabled = true,
            ),
        )
        assertNull(state.pendingText(enabled = true))

        assertTrue(
            state.onClipCaptured(
                "recent-otp",
                clipTimestampMs = wallNow - 5_000L,
                fromListener = false,
                enabled = true,
            ),
        )
        assertEquals("recent-otp", state.pendingText(enabled = true))
    }

    @Test
    fun startupSyncSubtractsClipAgeAndToleratesSmallClockSkew() {
        var elapsed = 100_000L
        val wallNow = 10_000_000L
        val state = ClipboardCapsuleState(
            freshnessMs = 180_000L,
            nowElapsedMs = { elapsed },
            nowWallMs = { wallNow },
        )

        // Copied 175s before cold start -> only 5s of freshness remain (not another 180s).
        assertTrue(
            state.onClipCaptured(
                "almost-expired",
                clipTimestampMs = wallNow - 175_000L,
                fromListener = false,
                enabled = true,
            ),
        )
        elapsed += 5_000L
        assertEquals("almost-expired", state.pendingText(enabled = true))
        elapsed += 1L
        assertNull(state.pendingText(enabled = true))

        // Minor negative wall-clock skew (e.g. NTP adjustment) does not drop a fresh clip.
        assertTrue(
            state.onClipCaptured(
                "ntp-skew",
                clipTimestampMs = wallNow + 500L,
                fromListener = false,
                enabled = true,
            ),
        )
        assertEquals("ntp-skew", state.pendingText(enabled = true))
    }

    @Test
    fun consumeAndMatchingConsumeClearPendingCapsule() {
        val state = ClipboardCapsuleState(
            nowElapsedMs = { 1_000L },
            nowWallMs = { 10_000_000L },
        )
        state.onClipCaptured("alpha", clipTimestampMs = 0L, fromListener = true, enabled = true)

        assertFalse(state.consumeIfMatches("beta"))
        assertEquals("alpha", state.pendingText(enabled = true))

        assertTrue(state.consumeIfMatches("alpha"))
        assertNull(state.pendingText(enabled = true))

        state.onClipCaptured("gamma", clipTimestampMs = 0L, fromListener = true, enabled = true)
        state.consume()
        assertNull(state.pendingText(enabled = true))
    }

    @Test
    fun disabledSettingIgnoresNewClipsAndInvalidatesExisting() {
        val state = ClipboardCapsuleState(
            nowElapsedMs = { 1_000L },
            nowWallMs = { 10_000_000L },
        )

        // Copies made while disabled must not appear when re-enabled later.
        assertFalse(state.onClipCaptured("copied-while-off", clipTimestampMs = 0L, fromListener = true, enabled = false))
        assertNull(state.pendingText(enabled = true))

        assertTrue(state.onClipCaptured("copied-while-on", clipTimestampMs = 0L, fromListener = true, enabled = true))
        assertNull(state.pendingText(enabled = false))
        assertTrue(state.invalidate())
        assertFalse(state.invalidate())
        assertNull(state.pendingText(enabled = true))
    }

    @Test
    fun newerClipFailingFreshnessClearsStalePendingCapsule() {
        val wallNow = 10_000_000L
        val state = ClipboardCapsuleState(
            freshnessMs = 180_000L,
            nowElapsedMs = { 5_000L },
            nowWallMs = { wallNow },
        )

        assertTrue(state.onClipCaptured("old-fresh", clipTimestampMs = wallNow - 1_000L, fromListener = true, enabled = true))
        assertEquals("old-fresh", state.pendingText(enabled = true))

        // Replacing clip with missing/zero timestamp must drop the superseded pending capsule.
        assertFalse(state.onClipCaptured("newer-no-ts", clipTimestampMs = 0L, fromListener = false, enabled = true))
        assertNull(state.pendingText(enabled = true))

        assertTrue(state.onClipCaptured("second-fresh", clipTimestampMs = wallNow - 1_000L, fromListener = true, enabled = true))
        // Replacing clip outside freshness window must also drop the superseded pending capsule.
        assertFalse(
            state.onClipCaptured(
                "newer-stale",
                clipTimestampMs = wallNow - 300_000L,
                fromListener = false,
                enabled = true,
            ),
        )
        assertNull(state.pendingText(enabled = true))
    }
}
