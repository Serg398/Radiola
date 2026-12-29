package com.example.sdr

import com.example.sdr.sources.kiwi.KiwiAccess
import com.example.sdr.sources.kiwi.KiwiProtocol
import com.example.sdr.sources.kiwi.KiwiSetup
import com.example.sdr.sources.kiwi.kiwiAddress
import com.example.sdr.sources.websdr.WebSdrWaterfallWindow
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test

class KiwiProtocolTest {
    @Test fun checksExternalAccessBeforeOpeningStreams() {
        val status = "rx_chans=4\n"
        assertEquals(KiwiProtocol.band(status), KiwiProtocol.band(status + "ext_api=2"))
        assertEquals(KiwiProtocol.band(status), KiwiProtocol.band(status + "ext_api=0", hasPassword = true))
        assertThrows(KiwiProtocol.ExternalAccessDisabled::class.java) {
            KiwiProtocol.band(status + "ext_api=0")
        }
    }

    @Test fun normalizesServerRootsAndRejectsCredentials() {
        assertEquals("http://radio.local:8073/", kiwiAddress(" radio.local:8073 ")?.toString())
        assertEquals("http://[::1]:8073/", kiwiAddress("ws://[::1]:8073")?.toString())
        assertEquals("https://example.org/rx/", kiwiAddress("wss://example.org/rx?f=100#anchor")?.toString())
        listOf("", "ftp://example.org", "user:pwd@radio.local", "bad host", "host:65536")
            .forEach { assertNull(it, kiwiAddress(it)) }
    }

    @Test fun credentialsAreEncodedAndScopedToTheConfiguredReceiver() {
        val url = kiwiAddress("https://example.org/rx/")!!
        val access = KiwiAccess(url.toString(), "R1 A/B", "x +&%")
        for (channel in listOf("SND", "W/F")) {
            val endpoint = url.resolve("ws/kiwi/12345/$channel")!!
            assertEquals("SET auth t=prot p=x%20%2B%26%25", access.auth(endpoint))
            assertEquals("SET ident_user=R1%20A%2FB", access.identity(endpoint))
            assertEquals("SET auth t=kiwi p=", KiwiAccess(url.toString(), "", "").auth(endpoint))
        }
        for (root in listOf("https://other.org/rx/", "https://example.org/other/", "http://example.org/rx/")) {
            val endpoint = kiwiAddress(root)!!.resolve("ws/kiwi/12345/SND")!!
            assertNull(access.auth(endpoint))
            assertEquals("SET ident_user=Radiola", access.identity(endpoint))
        }
    }

    @Test fun tuningUsesHzForFiltersAndKHzForDial() {
        assertEquals("SET mod=lsb low_cut=-2850 high_cut=-150 freq=7100.010",
            KiwiProtocol.tune(DemodulationMode.LSB, 7100010, 2700))
        assertEquals("SET mod=cw low_cut=500 high_cut=1000 freq=6824.219",
            KiwiProtocol.tune(DemodulationMode.CW, 6824969, 500))
    }

    @Test fun readsSignalAndPcmWithoutPlayingCompressedOrPartialPackets() {
        val bytes = byteArrayOf(83,78,68,5,1,0,0,0,1,74,0x12,0x34,-1,-2)
        assertEquals(-94f, KiwiProtocol.signal(bytes.toByteString()), .01f)
        assertArrayEquals(shortArrayOf(0x1234, -2), KiwiProtocol.pcm(bytes.toByteString()))
        assertNull(KiwiProtocol.pcm(bytes.copyOf(13).toByteString()))
        bytes[3] = 0x80.toByte()
        assertArrayEquals(shortArrayOf(0x3412, -257), KiwiProtocol.pcm(bytes.toByteString()))
        bytes[3] = 16
        assertNull(KiwiProtocol.pcm(bytes.toByteString()))
    }

    @Test fun singleTileCoversViewportAndRetainsFrequencyOffset() {
        val band = KiwiProtocol.band("sdr_hw=KiwiSDR 2\nbands=0-30000000\nfreq_offset=100.000")
        assertEquals(100000L, band.lowHz)
        val view = WebSdrWaterfallWindow.forViewport(band, 7100000, 100000, singleTile = true)
        assertEquals(1024, view.width)
        assertEquals(8, view.zoom)
        val packet = ByteArray(1040)
        repeat(4) { packet[4 + it] = (view.start ushr (8 * it)).toByte() }
        packet[8] = 8
        packet[16] = 155.toByte()
        val row = packet.toByteString()
        assertEquals(view.start, KiwiProtocol.start(row))
        assertEquals(view.zoom, KiwiProtocol.zoom(row))
        assertEquals(-113f, KiwiProtocol.bins(row, -13)[0], 0f)
    }

    @Test fun dorohoiUses32MHzGridAndKeeps30MHzTuningLimit() {
        val status = KiwiProtocol.band("rx_chans=4\nbands=0-30000000")
        val scale = KiwiSetup().apply {
            accept("center_freq", "16000000")
            accept("bandwidth", "32000000")
        }.resolve(status)!!
        assertEquals(status, scale.available)
        val view = WebSdrWaterfallWindow.forViewport(scale.capture, 1_494_000, 30_000, singleTile = true)
        assertEquals(10, view.zoom)
        assertEquals(31_250, scale.capture.spanHz shr view.zoom)
        assertTrue(kotlin.math.abs(scale.centerHz(view) - 1_494_000) < 32)
        val full = WebSdrWaterfallWindow(1024, 0, 0)
        assertEquals(16_000_000L, scale.centerHz(full))
    }

    @Test fun ea2rcfClipsTheAdvertised32MHzToThe30MHzStream() {
        val status = KiwiProtocol.band("rx_chans=4\nbands=0-32000000")
        val sound = KiwiSetup().apply { accept("bandwidth", "30000000") }
        val scale = KiwiSetup().resolve(status, sound)!!
        assertEquals(30_000_000L, scale.available.highHz)
        assertEquals(15_000_000L, scale.capture.centerHz)
        val edge = WebSdrWaterfallWindow.forViewport(scale.capture, 30_000_000, 30_000, singleTile = true)
        val span = scale.capture.spanHz shr edge.zoom
        assertTrue(scale.centerHz(edge) - span / 2 + span in 29_999_999L..30_000_000L)
    }

    @Test fun waterfallSetupOverridesSoundAndUsesItsOwnFftSizeAndZoom() {
        val status = KiwiProtocol.band("rx_chans=4\nbands=50000-32000000")
        val sound = KiwiSetup().apply { accept("bandwidth", "30000000") }
        val scale = KiwiSetup().apply {
            accept("bandwidth", "32000000")
            accept("zoom_max", "8")
            accept("wf_fft_size", "2048")
        }.resolve(status, sound)!!
        assertEquals(50_000L, scale.available.lowHz)
        assertEquals(0L, scale.capture.lowHz)
        val view = WebSdrWaterfallWindow.forViewport(scale.capture, 8_000_000, 1000,
            singleTile = true, tileSize = scale.fftSize)
        assertEquals(WebSdrWaterfallWindow(2048, 8, 130048), view)
        assertEquals(8_000_000L, scale.centerHz(view))
        assertEquals(2048, KiwiProtocol.bins(ByteArray(2064).toByteString(), 0).size)
    }

    @Test fun transverterAndMissingStreamMetadataKeepTheDialOriginSeparate() {
        val status = KiwiProtocol.band("rx_chans=4\nbands=50000000-52000000\nfreq_offset=45066.565")
        val scale = KiwiSetup().apply { accept("bandwidth", "30000000") }.resolve(status)!!
        assertEquals(45_066_565L, scale.capture.lowHz)
        assertEquals(50_000_000L, scale.available.lowHz)
        assertEquals(52_000_000L, scale.available.highHz)
        val ordinary = KiwiProtocol.band("rx_chans=4")
        val fallback = KiwiSetup().apply {
            accept("bandwidth", "0")
            accept("zoom_max", "-1")
            accept("wf_fft_size", "65535")
        }.resolve(ordinary)!!
        assertEquals(ordinary, fallback.capture)
        assertEquals(1024, fallback.fftSize)
    }
}
