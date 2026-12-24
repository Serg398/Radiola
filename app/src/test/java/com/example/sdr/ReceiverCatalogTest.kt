package com.example.sdr

import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.websdr.connectionFrequency
import com.example.sdr.ui.map.serverSites
import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiverCatalogTest {
    @Test fun groupedMarkersPreservePriorityAndExcludeUnknownCoordinates() {
        val first = InternetServer("http://one/", "A", "", 4f, 50f, null, emptyList())
        val kiwi = first.copy(source = ReceiverSource.KIWI_SDR)
        val other = first.copy(url = "http://two/", lat = 50.01f)
        val missing = first.copy(lon = Float.NaN)
        assertEquals(listOf(listOf(kiwi, first), listOf(other)),
            serverSites(listOf(kiwi, other, first, missing)))
    }

    @Test fun connectionCentersOnlyOnFreshStartOrWhenFrequencyIsUnavailable() {
        val band = ReceiverBand(0, "Test", 15000000L, 30000000, 7100000L)
        assertEquals(15000000L, band.connectionFrequency(7100000L, false))
        assertEquals(7100000L, band.connectionFrequency(7100000L, true))
        assertEquals(15000000L, band.connectionFrequency(32000000L, true))
    }
}
