package com.example.sdr

import com.example.sdr.receiver.BandTuning
import com.example.sdr.receiver.LocalBand
import com.example.sdr.ui.receiver.ReceiverPlotGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalBandTest {
    @Test fun waterfallClipsBandsToTheVisibleSpan() {
        fun visible(center: Double, span: Int) = buildList {
            ReceiverPlotGeometry.forEachVisibleBand(center, span) { band, left, right ->
                add(Triple(band, left, right))
            }
        }
        assertEquals(listOf(Triple(LocalBand.CM70, .1f, .6f), Triple(LocalBand.PMR, .9f, .91f)),
            visible(438_000_000.0, 20_000_000))
        assertEquals(listOf(Triple(LocalBand.M2, 0f, 1f)), visible(145_000_000.0, 500_000))
        assertEquals(listOf(Triple(LocalBand.M2, .5f, 1f)), visible(144_000_000.0, 1_000_000))
        assertEquals(listOf(Triple(LocalBand.M2, 0f, .5f)), visible(146_000_000.0, 1_000_000))
        assertEquals(emptyList<Any>(), visible(147_000_000.0, 2_000_000))
    }

    @Test fun manualTuningUsesInclusiveEdgesAndAllowsGaps() {
        assertEquals(12, LocalBand.entries.size)
        for (band in LocalBand.entries) {
            assertEquals(band, LocalBand.at(band.range.first))
            assertEquals(band, LocalBand.at(band.range.last))
            assertNull(LocalBand.at(band.range.first - 1))
            assertNull(LocalBand.at(band.range.last + 1))
        }
        assertEquals(LocalBand.CM70, LocalBand.at(433_920_000))
        assertNull(LocalBand.at(461_624_000))
    }

    @Test fun firstVisitUsesBandCenterAndDefaultMode() {
        val expected = listOf(
            3_650_000L to DemodulationMode.LSB, 7_100_000L to DemodulationMode.LSB,
            14_175_000L to DemodulationMode.USB, 27_185_000L to DemodulationMode.AM,
            28_850_000L to DemodulationMode.USB, 97_750_000L to DemodulationMode.WFM,
            127_500_000L to DemodulationMode.AM, 145_000_000L to DemodulationMode.NFM,
            159_000_000L to DemodulationMode.NFM, 435_000_000L to DemodulationMode.NFM,
            446_100_000L to DemodulationMode.NFM, 869_000_000L to DemodulationMode.NFM,
        )
        assertEquals(expected.map { (hz, mode) -> BandTuning(hz, mode) },
            LocalBand.entries.map { it.restore(0, null) })
    }

    @Test fun onlyValidSavedPairsReplaceDefaults() {
        val band = LocalBand.M40
        val fallback = band.restore(0, null)
        assertEquals(BandTuning(7_040_123, DemodulationMode.CW), band.restore(7_040_123, "CW"))
        assertEquals(fallback, band.restore(7_040_123, "invalid"))
        assertEquals(fallback, band.restore(145_000_000, "NFM"))
    }
}
