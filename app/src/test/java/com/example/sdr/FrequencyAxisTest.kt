package com.example.sdr

import com.example.sdr.receiver.FrequencyAxis
import com.example.sdr.ui.components.kiwiBandRange
import com.example.sdr.sources.kiwi.KiwiProtocol
import com.example.sdr.receiver.ReceiverBand
import org.junit.Assert.*
import org.junit.Test

class FrequencyAxisTest {
    private val band = ReceiverBand(0, "test", 5000, 10000, 5000)
    private val axis = FrequencyAxis.create(band, listOf(7000L..7499L, 2000L..3999L, 3000L..4999L))!!

    @Test fun noCutsPreserveLinearBehavior() {
        assertNull(FrequencyAxis.create(band, emptyList()))
        assertNull(FrequencyAxis.create(band, listOf(12000L..15000L)))
    }

    @Test fun fullyMaskedOrTooNarrowIsNotAnUnrestrictedBand() {
        for (mask in listOf(0L..10000L, 50L..9900L)) {
            val blocked = requireNotNull(FrequencyAxis.create(band, listOf(mask)))
            assertTrue(blocked.bands.isEmpty())
            assertFalse(blocked.contains(5000))
        }
    }

    @Test fun mergedMasksKeepReceiverNameAndExactEdges() {
        assertTrue(axis.bands.all { it.name == "Kiwi SDR" })
        assertEquals(listOf(0L..1999L, 5000L..6999L, 7500L..10000L), axis.bands.map { it.lowHz..it.highHz })
        assertEquals(0, axis.nearestIndex(2000))
        assertEquals(1, axis.nearestIndex(4999))
        assertEquals(2, axis.nearestIndex(7500))
        assertEquals("Kiwi SDR", FrequencyAxis.create(band, listOf(0L..4999L))!!.bands.single().name)
    }

    @Test fun kiwiRangeUsesKHzWithAndWithoutMasks() {
        val full = ReceiverBand(0, "Kiwi SDR", 15000000, 30000000, 7100000)
        assertNull(FrequencyAxis.create(full, emptyList()))
        assertEquals("0-30000", kiwiBandRange(full))
        val cut = FrequencyAxis.create(full, listOf(0L..3930000L, 4000000L..30000000L))!!
        assertEquals("0-30000 (3930-4000)", kiwiBandRange(cut.bands.single(), cut.fullBand))
        assertEquals("0-10 (5-7)", kiwiBandRange(axis.bands[1], axis.fullBand))
        assertEquals("0-10 (7.5-10)", kiwiBandRange(axis.bands[2], axis.fullBand))
    }

    @Test fun wideAndNarrowIntervalsOpenAtTheirMidpoints() {
        val full = ReceiverBand(0, "Kiwi SDR", 15000000, 30000000, 7100000)
        val cuts = FrequencyAxis.create(full, listOf(2060000L..7050000L, 7052000L..30000000L))!!
        assertEquals(2059999, cuts.bands.first().spanHz)
        for (band in cuts.bands) {
            assertEquals(band.centerHz, band.defaultHz)
            for (mode in listOf(DemodulationMode.LSB, DemodulationMode.USB, DemodulationMode.AM)) {
                val width = minOf(9000, KiwiProtocol.bandwidthLimit(mode, band))
                val actual = KiwiProtocol.centeredWidth(band, mode, width)
                assertTrue(actual in 100..width)
                if (band == cuts.bands.first()) assertEquals(width, actual)
            }
        }
    }

    @Test fun f4joyAllowsBothCarrierEdgesButRejectsAdjacentMaskedFrequencies() {
        val full = ReceiverBand(0, "Kiwi SDR", 15000000, 30000000, 7100000)
        val cuts = FrequencyAxis.create(full, listOf(3418500L..3498500L, 3749000L..3751999L))!!
        val middle = cuts.bands[1]
        assertEquals(3498501L, middle.lowHz)
        assertEquals(3748999L, middle.highHz)
        for (hz in listOf(middle.lowHz, middle.highHz)) {
            assertTrue(middle.contains(hz))
            assertTrue(cuts.contains(hz))
        }
        assertFalse(cuts.contains(middle.lowHz - 1))
        assertFalse(cuts.contains(middle.highHz + 1))
    }

    @Test fun masksOnlyAffectScalingAndKeepNativeBinPositions() {
        val bins = FloatArray(1000) { if (axis.contains(it * 10L)) -90f else -213f }
        val original = bins.copyOf()
        val frame = SpectrumFrame(bins, 5000, 1, spanHz = 10000)
        val levels = requireNotNull(com.example.sdr.ui.receiver.AutomaticDisplayLevels()
            .update(frame, 5000.0, 10000, 0, axis.segments[1]))
        assertEquals(-102f, levels.spectrum.low, 0f)
        assertArrayEquals(original, frame.bins, 0f)
        assertEquals(5000L, frame.centerFrequencyHz)
        assertEquals(10000, frame.spanHz)
    }
}
