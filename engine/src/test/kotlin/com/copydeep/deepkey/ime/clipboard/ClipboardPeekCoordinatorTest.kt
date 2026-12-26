package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.core.spi.MainScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Timing rules of the one-shot "fresh copy" chip: shown once, expires after
 * the TTL, dropped by typing, and never restored by a focus change.
 */
class ClipboardPeekCoordinatorTest {

    private class FakeScheduler : MainScheduler {
        val delayed = ArrayList<Pair<Runnable, Long>>()
        override fun post(runnable: Runnable) = Unit
        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            delayed.add(runnable to delayMs)
        }
        override fun removeCallbacks(runnable: Runnable) {
            delayed.removeAll { it.first === runnable }
        }
        /** Runs the delayed task registered at [index], in registration order. */
        fun runAt(index: Int) = delayed[index].first.run()
    }

    private class RecordingTarget : ClipboardPeekCoordinator.Target {
        /** Every call in order, null included (a null clears the chip). */
        val shows = ArrayList<String?>()
        /** Only the texts actually shown (never restored once cleared). */
        val shownTexts: List<String> get() = shows.filterNotNull()
        var accept = true
        override fun setClipboardPeek(text: String?): Boolean {
            if (text == null) {
                shows.add(null)
                return true
            }
            if (!accept) return false
            shows.add(text)
            return true
        }
    }

    private var now = 1_000L
    private var keyboardShown = true
    private var eligible = true
    private var destroyed = false
    private val scheduler = FakeScheduler()
    private val target = RecordingTarget()
    private val coordinator = ClipboardPeekCoordinator(
        scheduler = scheduler,
        target = target,
        isKeyboardShown = { keyboardShown },
        isEligible = { eligible },
        isDestroyed = { destroyed },
        ttlMs = TTL_MS,
        nowMs = { now },
    )

    @Test
    fun freshCopyShowsImmediatelyWhileKeyboardIsShown() {
        coordinator.onCopied("hello")
        assertEquals(listOf<String?>("hello"), target.shows)
    }

    @Test
    fun pendingCopyAppearsWhenKeyboardShowsUpLater() {
        keyboardShown = false
        coordinator.onCopied("hello")
        assertTrue(target.shows.isEmpty())

        keyboardShown = true
        coordinator.onViewShown()
        assertEquals(listOf<String?>("hello"), target.shows)
    }

    @Test
    fun alreadyShownCopyIsNotRestoredOnFocusChange() {
        coordinator.onCopied("hello")
        coordinator.onViewShown()
        assertEquals(listOf<String?>("hello"), target.shows)
    }

    @Test
    fun typingDropsChipAndBlocksRestore() {
        coordinator.onCopied("hello")
        coordinator.onTyping()
        assertNull(target.shows.last())

        coordinator.onViewShown()
        assertEquals(listOf("hello"), target.shownTexts)
    }

    @Test
    fun typingWithoutAChipRecordsNothing() {
        coordinator.onTyping()
        assertTrue(target.shows.isEmpty())
    }

    @Test
    fun expiryRunClearsChipAfterTtl() {
        coordinator.onCopied("hello")
        assertEquals(TTL_MS, scheduler.delayed.single().second)

        now += TTL_MS
        scheduler.runAt(0)
        assertEquals(listOf("hello", null), target.shows)
    }

    @Test
    fun staleCopyIsExpiredInsteadOfShown() {
        keyboardShown = false
        coordinator.onCopied("hello")
        now += TTL_MS + 1

        coordinator.onViewShown()
        assertEquals(listOf<String?>(null), target.shows)
    }

    @Test
    fun newerCopySupersedesPendingOneAndOldExpiryIsIgnored() {
        keyboardShown = false
        coordinator.onCopied("first")
        coordinator.onCopied("second")
        keyboardShown = true
        coordinator.onViewShown()
        assertEquals(listOf<String?>("second"), target.shows)

        scheduler.runAt(0) // the stale "first" expiry must not clear "second"
        assertEquals(listOf<String?>("second"), target.shows)
    }

    @Test
    fun takeSelectionReturnsTextAndDismisses() {
        coordinator.onCopied("hello")
        assertEquals("hello", coordinator.takeSelection())
        assertEquals(listOf("hello", null), target.shows)
        assertNull(coordinator.takeSelection())
    }

    @Test
    fun recordInsertDismissesChipForGood() {
        coordinator.onCopied("hello")
        coordinator.dismiss()
        assertNull(target.shows.last())

        coordinator.onViewShown()
        assertEquals(listOf("hello"), target.shownTexts)
    }

    @Test
    fun ineligibleCopyWaitsUntilEligible() {
        eligible = false
        coordinator.onCopied("hello")
        assertTrue(target.shows.isEmpty())

        eligible = true
        coordinator.onViewShown()
        assertEquals(listOf<String?>("hello"), target.shows)
    }

    @Test
    fun copyNotAcceptedByTargetStaysPending() {
        target.accept = false
        coordinator.onCopied("hello")
        assertTrue(target.shows.isEmpty())

        target.accept = true
        coordinator.onViewShown()
        assertEquals(listOf<String?>("hello"), target.shows)
    }

    @Test
    fun blankCopyIsIgnored() {
        coordinator.onCopied("   ")
        assertTrue(target.shows.isEmpty())
    }

    @Test
    fun destroyedCoordinatorIgnoresCopies() {
        destroyed = true
        coordinator.onCopied("hello")
        assertTrue(target.shows.isEmpty())
    }

    private companion object {
        const val TTL_MS = 1_000L
    }
}
