package com.copydeep.deepkey.keyboard.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeySoundSynthTest {

    @Test
    fun everyVoiceHasDesignedFrameCountAndPeak() {
        val frames = mapOf(
            KeySound.STANDARD to 197,
            KeySound.DELETE to 407,
            KeySound.MODIFIER to 856,
        )
        for ((sound, expectedFrames) in frames) {
            val pcm = KeySoundSynth.render(sound)
            assertEquals(expectedFrames, pcm.size)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertEquals(KeySoundSynth.voice(sound).peak.toDouble(), peak.toDouble(), 1.0)
        }
    }

    @Test
    fun everyVoiceStartsAndEndsSilent() {
        for (sound in KeySound.entries) {
            val pcm = KeySoundSynth.render(sound)
            assertEquals(0, pcm.first().toInt())
            assertEquals(0, pcm.last().toInt())
        }
    }

    @Test
    fun voicesAreAudibleWithHeadroom() {
        for (sound in KeySound.entries) {
            val pcm = KeySoundSynth.render(sound)
            val rms = sqrt(pcm.sumOf { it.toDouble() * it.toDouble() } / pcm.size)
            assertTrue("$sound too quiet (rms=$rms)", rms > 500.0)
            assertTrue("$sound clips", pcm.maxOf { it.toInt() } < Short.MAX_VALUE)
            assertTrue("$sound has no headroom", pcm.maxOf { it.toInt() } < 30000)
        }
    }

    @Test
    fun renderingIsDeterministic() {
        for (sound in KeySound.entries) {
            assertArrayEquals(KeySoundSynth.render(sound), KeySoundSynth.render(sound))
        }
    }

    @Test
    fun dominantPartialMatchesVoiceDesign() {
        assertTrue(magnitudeAt(KeySound.STANDARD, 1800.0) > magnitudeAt(KeySound.STANDARD, 500.0))
        assertTrue(magnitudeAt(KeySound.DELETE, 740.0) > magnitudeAt(KeySound.DELETE, 2500.0))
        assertTrue(magnitudeAt(KeySound.MODIFIER, 1380.0) > magnitudeAt(KeySound.MODIFIER, 500.0))
    }

    private fun magnitudeAt(sound: KeySound, frequency: Double): Double {
        val pcm = KeySoundSynth.render(sound)
        var real = 0.0
        var imag = 0.0
        for (i in pcm.indices) {
            val angle = 2.0 * PI * frequency * i / KeySoundSynth.SAMPLE_RATE
            real += pcm[i] * cos(angle)
            imag += pcm[i] * sin(angle)
        }
        return sqrt(real * real + imag * imag)
    }
}
