package com.copydeep.deepkey.keyboard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewCursorSettleTest {
    @Test
    fun settleDurationScalesFromShortestGlideToTheLongest() {
        val density = 3f
        val shortest = PreviewCursorSettle.durationMs(0f, density)
        val mid = PreviewCursorSettle.durationMs(90f * density, density)
        val longest = PreviewCursorSettle.durationMs(180f * density, density)

        assertEquals(PreviewCursorSettle.MIN_DURATION_MS, shortest)
        assertEquals(PreviewCursorSettle.MIN_DURATION_MS + 55L, mid)
        assertEquals(
            PreviewCursorSettle.MIN_DURATION_MS + PreviewCursorSettle.EXTRA_DURATION_MS.toLong(),
            longest,
        )
        assertTrue("mid glide stays between the two ends", mid in (shortest + 1) until longest)
    }

    @Test
    fun settleDurationClampsAtTheFullDistanceAndSanitisesBadInputs() {
        val density = 2f
        assertEquals(
            PreviewCursorSettle.durationMs(1000f * density, density),
            PreviewCursorSettle.durationMs(5000f * density, density),
        )
        assertEquals(PreviewCursorSettle.MIN_DURATION_MS, PreviewCursorSettle.durationMs(Float.NaN, density))
        assertEquals(PreviewCursorSettle.MIN_DURATION_MS, PreviewCursorSettle.durationMs(-120f, density))
        // A broken density must not turn into an infinite glide.
        val withZeroDensity = PreviewCursorSettle.durationMs(300f, 0f)
        assertTrue(withZeroDensity in PreviewCursorSettle.MIN_DURATION_MS..(PreviewCursorSettle.MIN_DURATION_MS + 110L))
    }

    @Test
    fun settleAlphaHoldsOpaqueThenFadesOutAcrossTheLastStretch() {
        assertEquals(255, PreviewCursorSettle.alpha(0f))
        assertEquals(255, PreviewCursorSettle.alpha(0.5f))
        assertEquals(255, PreviewCursorSettle.alpha(PreviewCursorSettle.FADE_START))
        assertEquals(0, PreviewCursorSettle.alpha(1f))

        val quarterFade = PreviewCursorSettle.alpha(
            PreviewCursorSettle.FADE_START + (1f - PreviewCursorSettle.FADE_START) / 2f,
        )
        assertTrue("half way through the fade alpha sits mid-range: $quarterFade", quarterFade in 120..136)

        var previous = PreviewCursorSettle.alpha(PreviewCursorSettle.FADE_START)
        var progress = PreviewCursorSettle.FADE_START
        while (progress < 1f) {
            progress = (progress + 0.05f).coerceAtMost(1f)
            val current = PreviewCursorSettle.alpha(progress)
            assertTrue("alpha must never rise while fading ($previous -> $current)", current <= previous)
            previous = current
        }
    }

    @Test
    fun mixInterpolatesEndpointsAndMidpoint() {
        assertEquals(10f, PreviewCursorSettle.mix(10f, 40f, 0f), 0.0001f)
        assertEquals(40f, PreviewCursorSettle.mix(10f, 40f, 1f), 0.0001f)
        assertEquals(25f, PreviewCursorSettle.mix(10f, 40f, 0.5f), 0.0001f)
        assertEquals(-2f, PreviewCursorSettle.mix(4f, -8f, 0.5f), 0.0001f)
    }
}