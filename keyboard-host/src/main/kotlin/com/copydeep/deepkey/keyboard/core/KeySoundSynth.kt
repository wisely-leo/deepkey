package com.copydeep.deepkey.keyboard.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Parametric synthesiser for the keyboard's three click voices.
 *
 * A voice is six damped partials (a sin/cos coefficient pair per frequency)
 * shaped by one shared attack/decay envelope. Everything is plain numbers, so
 * the app ships no audio assets; each voice is rendered to PCM once and then
 * cached by the player, meaning key presses never touch trigonometry.
 */
internal object KeySoundSynth {

    const val SAMPLE_RATE = 44100

    /**
     * One synthesised click.
     *
     * @param frequencies partial frequencies in Hz.
     * @param coefficients `[sin, cos]` amplitude pairs, one pair per frequency.
     * @param attackSamples exponential attack length in samples.
     * @param decaySamples exponential decay constant in samples.
     * @param frameCount number of PCM frames produced.
     * @param phaseOffsetSamples timeline offset used for partial phase, so a
     *   voice can drop its leading silence without shifting phase relations.
     * @param peak target peak amplitude, leaving headroom below full scale.
     */
    class Voice(
        val frequencies: DoubleArray,
        val coefficients: DoubleArray,
        val attackSamples: Double,
        val decaySamples: Double,
        val frameCount: Int,
        val phaseOffsetSamples: Int,
        val peak: Int,
    )

    /** Voice description for [sound]; values are shared by every device. */
    fun voice(sound: KeySound): Voice = when (sound) {
        KeySound.STANDARD -> Voice(
            frequencies = doubleArrayOf(1800.0, 1120.0, 2560.0, 1550.0, 800.0, 2880.0),
            coefficients = doubleArrayOf(
                13479.3, 2031.1,
                -1983.6, -555.1,
                -1957.4, 960.6,
                -1480.6, -248.6,
                -1506.6, -198.8,
                -1745.6, 410.3,
            ),
            attackSamples = 10.0,
            decaySamples = 70.0,
            frameCount = 197,
            phaseOffsetSamples = 0,
            peak = 11083,
        )

        KeySound.DELETE -> Voice(
            frequencies = doubleArrayOf(740.0, 1160.0, 490.0, 940.0, 1610.0, 610.0),
            coefficients = doubleArrayOf(
                -22884.3, -4339.3,
                -4382.4, -2630.4,
                -2160.3, -715.9,
                7666.5, -1008.6,
                -2121.8, -394.6,
                -8721.6, 182.5,
            ),
            attackSamples = 64.0,
            decaySamples = 80.0,
            // The source voice has ~5.8 ms of near-silent lead-in before the hit;
            // we start at the hit and keep its phase timeline via phaseOffset.
            frameCount = 407,
            phaseOffsetSamples = 255,
            peak = 10780,
        )

        KeySound.MODIFIER -> Voice(
            frequencies = doubleArrayOf(1380.0, 1130.0, 760.0, 1620.0, 570.0, 2370.0),
            coefficients = doubleArrayOf(
                33295.2, -5236.6,
                -12571.3, -5635.5,
                -6271.4, -7172.7,
                -3800.3, 2251.2,
                -7303.5, -2850.0,
                2384.1, 215.8,
            ),
            attackSamples = 32.0,
            decaySamples = 50.0,
            frameCount = 856,
            phaseOffsetSamples = 0,
            peak = 11083,
        )
    }

    /** Renders the PCM voice for [sound] at [SAMPLE_RATE]. */
    fun render(sound: KeySound): ShortArray = render(voice(sound))

    /**
     * Renders [voice] into 16-bit mono PCM scaled to its target peak, with a
     * two-sample fade-out so playback always ends on a zero sample.
     */
    fun render(voice: Voice): ShortArray {
        val count = voice.frameCount
        val samples = DoubleArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val index = i.toDouble()
            val envelope = (1.0 - exp(-index / voice.attackSamples)) *
                exp(-index / voice.decaySamples)
            val seconds = (i + voice.phaseOffsetSamples) / SAMPLE_RATE.toDouble()
            var value = 0.0
            for (partial in voice.frequencies.indices) {
                val angle = twoPi * voice.frequencies[partial] * seconds
                value += voice.coefficients[2 * partial] * sin(angle) +
                    voice.coefficients[2 * partial + 1] * cos(angle)
            }
            samples[i] = value * envelope
        }
        var maxAbs = 0.0
        for (sample in samples) {
            if (abs(sample) > maxAbs) maxAbs = abs(sample)
        }
        val scale = if (maxAbs > 0.0) voice.peak / maxAbs else 0.0
        return ShortArray(count) { i ->
            val scaled = samples[i] * scale
            val faded = when (i) {
                count - 2 -> scaled * 0.5
                count - 1 -> 0.0
                else -> scaled
            }
            faded.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
