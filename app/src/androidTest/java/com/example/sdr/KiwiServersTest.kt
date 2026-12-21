package com.example.sdr

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.sdr.sources.kiwi.KiwiServers
import com.example.sdr.sources.kiwi.KiwiMasks
import com.example.sdr.receiver.ReceiverBand
import org.junit.Assert.*
import org.junit.Test

class KiwiServersTest {
    @Test fun storedMarkersMatchTambovWaterfall() {
        val band = ReceiverBand(0, "test", 15000000, 30000000, 7100000)
        val json = """[
            {"t":4},
            {"f":2995.0,"lo":-935000,"hi":935000,"o":0,"fl":65264},
            {"f":4335.0,"lo":-2275000,"hi":2275000,"o":0,"fl":65024},
            {"f":5305.0,"lo":-1305000,"hi":1305000,"o":0,"fl":65264},
            {"f":6807.5,"lo":-192500,"hi":192500,"o":0,"fl":65264},
            {"f":7050.0,"lo":-1500,"hi":1500,"o":0,"fl":65267},
            {"f":7055.0,"lo":-1500,"hi":1500,"o":0,"fl":65267},
            {"f":8650.0,"lo":-1450000,"hi":1450000,"o":0,"fl":65264},
            {"f":10297.5,"lo":-147500,"hi":147500,"o":0,"fl":65264},
            {"f":12240.0,"lo":-1760000,"hi":1760000,"o":0,"fl":65264},
            {"f":22850.0,"lo":-8500000,"hi":8500000,"o":0,"fl":65264}
        ]"""
        val axis = requireNotNull(KiwiMasks.parse(band, json))
        assertEquals(9, axis.segments.size)
        assertFalse(axis.contains(7047000))
        assertFalse(axis.contains(7055000))
        assertTrue(axis.contains(7051000))
        assertTrue(axis.contains(7100000))
        assertTrue(axis.contains(6612500))
        val raw = FloatArray(1024) { -90f }
        // Runs of byte 55 in the three captured zoom-zero rows.
        for (range in listOf(71..134,137..238,246..344,347..356,358..477,490..1023)) {
            for (i in range) raw[i] = -200f
        }
        raw.forEachIndexed { i, value ->
            val hz = (i.toLong() * band.spanHz + 512) / 1024
            assertEquals("bin $i", value != -200f, axis.contains(hz))
        }
    }

    @Test fun selectionAndDeletionSurviveReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("kiwi_test", Context.MODE_PRIVATE)
        val first = "http://one.local:8073/"
        val second = "https://two.example.org/"
        try {
            val servers = KiwiServers(prefs)
            servers.add(first)
            servers.add(first)
            servers.add(second)
            servers.select(first)
            servers.setAccess(first, "R1ABC", "test password")
            assertEquals("test password", servers.access(first).password)
            assertEquals("", servers.access(second).password)
            assertEquals("", KiwiServers(prefs).access(first).password)
            assertEquals("R1ABC", KiwiServers(prefs).access(first).callsign)
            assertFalse(prefs.all.values.any { "test password" in it.toString() })
            assertEquals(listOf(first, second), KiwiServers(prefs).entries)
            servers.remove(second)
            assertEquals(first, KiwiServers(prefs).selected)
            servers.remove(first)
            assertEquals("", servers.access(first).password)
            assertEquals("", KiwiServers(prefs).access(first).callsign)
            assertNull(KiwiServers(prefs).selected)
            assertTrue(KiwiServers(prefs).entries.isEmpty())
        } finally {
            context.deleteSharedPreferences("kiwi_test")
        }
    }
}
