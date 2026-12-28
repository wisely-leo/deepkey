package com.copydeep.deepkey.keyboard.core

import com.copydeep.deepkey.core.spi.TimerScheduler
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceHintControllerTest {

    private class FakeScheduler : TimerScheduler {
        var pending: Runnable? = null
        var lastDelayMs: Long = -1L

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            pending = runnable
            lastDelayMs = delayMs
        }

        override fun removeCallbacks(runnable: Runnable) {
            if (pending === runnable) pending = null
        }

        fun fire() {
            val r = pending ?: return
            pending = null
            r.run()
        }
    }

    private data class FadeCall(
        val from: Float,
        val to: Float,
        val durationMs: Long,
    )

    private class Harness(
        holdMs: Long = 750L,
        fadeOutMs: Long = 200L,
        gapMs: Long = 50L,
        fadeInMs: Long = 200L,
    ) {
        val scheduler = FakeScheduler()
        val fadeCalls = mutableListOf<FadeCall>()
        var invalidations = 0
        var fadeCancelledCount = 0
        var onFadeUpdate: ((Float) -> Unit)? = null
        var onFadeEnd: (() -> Unit)? = null

        val controller = SpaceHintController(
            holdMs = holdMs,
            fadeOutMs = fadeOutMs,
            gapMs = gapMs,
            fadeInMs = fadeInMs,
            phaseTimer = DelayedTimer(scheduler),
            invalidate = { invalidations++ },
            runFade = { from, to, duration, onUpdate, onEnd ->
                fadeCalls += FadeCall(from, to, duration)
                onFadeUpdate = onUpdate
                onFadeEnd = onEnd
            },
            cancelFade = {
                fadeCancelledCount++
                onFadeUpdate = null
                onFadeEnd = null
            },
        )
    }

    @Test
    fun defaultTuningMatchesSequentialFadeOutGapFadeInTimeline() {
        val anim = KeyboardTuning.Default.animation
        assertEquals(750L, anim.spaceHintHoldMs)
        assertEquals(200L, anim.spaceHintFadeOutMs)
        assertEquals(50L, anim.spaceHintGapMs)
        assertEquals(200L, anim.spaceHintFadeInMs)
        assertEquals(15f / 16f, KeyboardTuning.Default.typography.spaceHintSizeRatio, 0.0001f)
    }

    @Test
    fun showExecutesHoldFadeOutBlankGapAndFadeInWithLockedMergeSplit() {
        val h = Harness()

        // 1. Hold (0..750ms): hint at 1f, normal at 0f (merged cap = 1f).
        h.controller.show("简体拼音", mergedSpanKeyId = "t9:select_pinyin")
        assertTrue(h.controller.isActive)
        assertEquals("简体拼音", h.controller.label)
        assertEquals("t9:select_pinyin", h.controller.spanKeyId)
        assertEquals(1f, h.controller.hintTextAlpha, 0f)
        assertEquals(0f, h.controller.normalLabelAlpha, 0f)
        assertEquals(750L, h.scheduler.lastDelayMs)
        assertTrue(h.fadeCalls.isEmpty())

        // 2. Fade-out (600..800ms): hint fades 1f -> 0f while normal stays 0f (merged cap stays 1f).
        h.scheduler.fire()
        assertEquals(listOf(FadeCall(1f, 0f, 200L)), h.fadeCalls)
        h.onFadeUpdate?.invoke(0.4f)
        assertTrue(h.controller.isActive)
        assertEquals(0.4f, h.controller.hintTextAlpha, 0f)
        assertEquals(0f, h.controller.normalLabelAlpha, 0f)

        // 3. Blank gap (800..850ms): both texts at 0f, still active so T9 remains merged & blank.
        h.onFadeEnd?.invoke()
        assertTrue(h.controller.isActive)
        assertEquals(0f, h.controller.hintTextAlpha, 0f)
        assertEquals(0f, h.controller.normalLabelAlpha, 0f)
        assertEquals(50L, h.scheduler.lastDelayMs)

        // 4. Fade-in + T9 split (850..1050ms): normal fades 0f -> 1f (merged cap 1f -> 0f).
        h.scheduler.fire()
        assertEquals(
            listOf(FadeCall(1f, 0f, 200L), FadeCall(0f, 1f, 200L)),
            h.fadeCalls,
        )
        h.onFadeUpdate?.invoke(0.6f)
        assertTrue(h.controller.isActive)
        assertEquals(0f, h.controller.hintTextAlpha, 0f)
        assertEquals(0.6f, h.controller.normalLabelAlpha, 0f)

        // 5. Idle: cleanly cleared with normal label restored to 1f.
        h.onFadeEnd?.invoke()
        assertFalse(h.controller.isActive)
        assertNull(h.controller.label)
        assertNull(h.controller.spanKeyId)
        assertEquals(0f, h.controller.hintTextAlpha, 0f)
        assertEquals(1f, h.controller.normalLabelAlpha, 0f)
    }

    @Test
    fun rapidReshowDuringBlankGapOrFadeInRestartsCleanly() {
        val h = Harness()

        h.controller.show("简体拼音", mergedSpanKeyId = "t9:select_pinyin")
        h.scheduler.fire()
        h.onFadeEnd?.invoke() // now in 50ms blank gap
        assertEquals(0f, h.controller.hintTextAlpha, 0f)
        assertEquals(0f, h.controller.normalLabelAlpha, 0f)

        h.controller.show("English (US)")
        assertTrue(h.controller.isActive)
        assertEquals("English (US)", h.controller.label)
        assertNull(h.controller.spanKeyId)
        assertEquals(1f, h.controller.hintTextAlpha, 0f)
        assertEquals(0f, h.controller.normalLabelAlpha, 0f)
        assertEquals(750L, h.scheduler.lastDelayMs)
    }

    @Test
    fun clearDuringGapOrFadeInRestoresNormalAlphaImmediately() {
        val h = Harness()
        assertFalse(h.controller.clear())
        assertEquals(0, h.invalidations)

        h.controller.show("English (US)")
        h.scheduler.fire()
        h.onFadeEnd?.invoke() // in 50ms blank gap
        val invBeforeClear = h.invalidations

        assertTrue(h.controller.clear())
        assertFalse(h.controller.isActive)
        assertNull(h.scheduler.pending)
        assertEquals(0f, h.controller.hintTextAlpha, 0f)
        assertEquals(1f, h.controller.normalLabelAlpha, 0f)
        assertEquals(invBeforeClear + 1, h.invalidations)

        assertFalse(h.controller.clear())
        assertEquals(invBeforeClear + 1, h.invalidations)
    }

    @Test
    fun showNullClearsActiveHintWithoutScheduling() {
        val h = Harness()
        h.controller.show("English (US)")
        val invBefore = h.invalidations

        h.controller.show(null)

        assertFalse(h.controller.isActive)
        assertNull(h.controller.label)
        assertNull(h.scheduler.pending)
        assertEquals(1f, h.controller.normalLabelAlpha, 0f)
        assertEquals(invBefore + 1, h.invalidations)
    }
}
