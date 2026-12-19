package com.example.sdr

import com.example.sdr.platform.SpectrumSmoothing
import com.example.sdr.ui.receiver.SpectrumTraceSmoother
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumTraceSmootherTest {
    private fun frame(center: Long, generation: Long, bins: FloatArray) =
        SpectrumFrame(bins, center, generation, generation * 33_333_333, 1, 800)

    @Test fun missingOrUnknownPreferenceKeepsOriginalSmoothing() {
        assertEquals(SpectrumSmoothing.MEDIUM, SpectrumSmoothing.fromStored(null))
        assertEquals(SpectrumSmoothing.MEDIUM, SpectrumSmoothing.fromStored("unknown"))
        for (option in SpectrumSmoothing.entries) {
            assertEquals(option, SpectrumSmoothing.fromStored(option.name))
        }
    }

    @Test fun zoomOutOnSameFrameRevealsRawEdgesAndDoesNotSmoothTwice() {
        val smoother = SpectrumTraceSmoother()
        smoother.update(frame(10000, 1, FloatArray(32) { -100f }), 12, 20)
        val next = frame(10000, 2, FloatArray(32) { -50f })
        val center = smoother.update(next, 12, 20)[16]
        assertTrue(center in -99f..-51f)
        val expanded = smoother.update(next, 0, 32)
        assertEquals(center, expanded[16], 0f)
        assertEquals(-50f, expanded.first(), 0f)
        assertEquals(-50f, expanded.last(), 0f)
        assertTrue(next.bins.all { it == -50f })
    }

    @Test fun panningToDisjointWindowsNeverShowsStaleBins() {
        val smoother = SpectrumTraceSmoother()
        val first = frame(10000, 1, FloatArray(64) { -100f })
        val next = frame(10000, 2, FloatArray(64) { -70f + it })
        smoother.update(first, 0, 8)
        assertEquals(-7f, smoother.update(next, 56, 64)[63], 0f)
        assertEquals(-70f, smoother.update(next, 0, 8)[0], 0f)
        assertEquals(-25f, smoother.update(next, 40, 48)[45], 0f)
    }

    @Test fun zoomedRetuningMatchesFullTraceForSharedBins() {
        val zoomed = SpectrumTraceSmoother()
        val full = SpectrumTraceSmoother()
        repeat(12) { i ->
            val next = frame(10000L + i * 25, i + 1L, FloatArray(32) { if (it == 16 - i) -20f else -100f + i })
            val expected = full.update(next)
            // The capture moves by one bin. Follow the same absolute RF window.
            val start = 12 - i
            val actual = zoomed.update(next, start, start + 8)
            for (bin in start until start + 8) assertEquals(expected[bin], actual[bin], .001f)
        }
    }

    @Test fun fastRetuningUsesFreshValuesBeyondTheProcessedWindow() {
        val smoother = SpectrumTraceSmoother()
        smoother.update(frame(10000, 1, FloatArray(32) { -20f }), 12, 20)
        val next = frame(10100, 2, FloatArray(32) { -100f })
        val visible = smoother.update(next, 12, 20)
        // The capture shifted four bins. The last two bins were outside the old margin.
        assertTrue(visible[17] > -100f)
        assertEquals(-100f, visible[18], 0f)
        assertEquals(-100f, visible[19], 0f)
    }

    @Test fun disabledReturnsTheRawBinsWithoutCopying() {
        val smoother = SpectrumTraceSmoother(SpectrumSmoothing.DISABLED)
        smoother.update(frame(10000, 1, floatArrayOf(-90f, -10f)))
        val next = frame(10200, 2, floatArrayOf(-10f, -90f))
        assertSame(next.bins, smoother.update(next))
    }

    @Test fun strongerSmoothingSlowsBothRiseAndFallWithoutChangingTheInput() {
        val first = frame(10000, 1, floatArrayOf(-90f, -10f))
        val next = frame(10000, 2, floatArrayOf(-10f, -90f))
        val results = SpectrumSmoothing.entries.map { option ->
            val smoother = SpectrumTraceSmoother(option)
            smoother.update(first)
            smoother.update(next)
        }
        for ((faster, slower) in results.zipWithNext()) {
            assertTrue(faster[0] > slower[0])
            assertTrue(faster[1] < slower[1])
        }
        assertEquals(-90f, first.bins[0], 0f)
        assertEquals(-10f, next.bins[0], 0f)
    }

    @Test fun mediumKeepsOriginalResponseAcrossDifferentFrameRates() {
        fun response(steps: Int): FloatArray {
            val smoother = SpectrumTraceSmoother()
            smoother.update(frame(10000, 1, floatArrayOf(-90f, -10f)).copy(timestampNanos = 0L))
            var result = floatArrayOf()
            for (i in 1..steps) {
                val next = frame(10000, i + 1L, floatArrayOf(-10f, -90f))
                result = smoother.update(next.copy(timestampNanos = 120_000_000L * i / steps))
            }
            return result
        }
        for (steps in listOf(1, 4, 12)) {
            val result = response(steps)
            assertEquals(-20.8268f, result[0], .001f)
            assertEquals(-60.5696f, result[1], .001f)
        }
    }

    @Test fun retuningKeepsThePeakAtItsAbsoluteFrequency() {
        val smoother = SpectrumTraceSmoother()
        smoother.update(frame(10000, 1, FloatArray(8) { if (it == 4) -20f else -90f }))
        val result = smoother.update(frame(10200, 2, FloatArray(8) { if (it == 2) -20f else -90f }))
        assertEquals(-20f, result[2], .001f)
        assertEquals(-90f, result[4], .001f)
    }

    @Test fun newlyCapturedEdgeDoesNotInheritUnrelatedOldBins() {
        val smoother = SpectrumTraceSmoother()
        smoother.update(frame(10000, 1, FloatArray(8) { -20f }))
        val result = smoother.update(frame(10200, 2, FloatArray(8) { -90f }))
        assertEquals(-90f, result[6], .001f)
        assertEquals(-90f, result[7], .001f)
    }

    @Test fun fractionalRetuningInterpolatesTheMatchingFrequency() {
        val smoother = SpectrumTraceSmoother()
        smoother.update(frame(10000, 1, FloatArray(8) { -90f + it * 10f }))
        val result = smoother.update(frame(10050, 2, FloatArray(8) { -85f + it * 10f }))
        assertEquals(-55f, result[3], .001f)
    }
}
