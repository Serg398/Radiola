package com.example.sdr

import com.example.sdr.decoders.cw.DeepCwSpectrogram
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class DeepCwSpectrogramTest {
    private val fft = 256
    private val hop = 48
    private val bins = 65
    private val firstBin = 16

    // Previous full-window transform is the numerical reference, including reflected borders.
    private fun reference(audio: FloatArray): FloatArray = FloatArray((1 + audio.size / hop) * bins) { at ->
        val start = at / bins * hop - fft / 2
        val bin = firstBin + at % bins
        var real = 0.0; var imaginary = 0.0
        for (j in 0 until fft) {
            val index = start + j
            val reflected = when {
                index < 0 -> -index
                index >= audio.size -> 2 * audio.size - 2 - index
                else -> index
            }
            val value = audio[reflected] * (.5 - .5 * cos(2 * PI * j / fft))
            real += value * cos(2 * PI * bin * j / fft)
            imaginary -= value * sin(2 * PI * bin * j / fft)
        }
        hypot(real, imaginary).toFloat()
    }

    @Test fun growingAndSlidingWindowsMatchFullTransformAcrossCacheWraps() {
        val samples = FloatArray(9000) { sin(it * .31).toFloat() + .2f * cos(it * .79).toFloat() }
        val transform = DeepCwSpectrogram(fft, hop, bins, firstBin, 1800)
        for (base in listOf(0, 0, 240, 720, 1680, 3360, 6000)) {
            val count = if (base == 0 && transform.computedFrames == 0L) 960 else 1680
            val window = samples.copyOfRange(base, base + count)
            val actual = transform.calculate(window, count, base.toLong())
            assertArrayEquals("base=$base", reference(window), actual, 0.00001f)
            // Normalization of a returned tensor must not modify cached magnitudes.
            actual.fill(-123f)
        }
    }

    @Test fun repeatedWindowRecalculatesOnlyReflectedBordersAndResetDiscardsCache() {
        val samples = FloatArray(1680) { sin(it * .31).toFloat() }
        val transform = DeepCwSpectrogram(fft, hop, bins, firstBin, samples.size)
        val first = transform.calculate(samples, samples.size, 0)
        val firstWork = transform.computedFrames
        assertArrayEquals(first, transform.calculate(samples, samples.size, 0), 0f)
        assertTrue("Complete frames must be reused", transform.computedFrames - firstWork < firstWork / 3)
        transform.reset()
        samples.fill(0f)
        assertTrue(transform.calculate(samples, samples.size, 0).all { it == 0f })
        assertEquals(firstWork, transform.computedFrames)
    }
}
