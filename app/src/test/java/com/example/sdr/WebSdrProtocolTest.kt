package com.example.sdr

import com.example.sdr.receiver.WaterfallFormat
import com.example.sdr.sources.websdr.WebSdrAudioDecoder
import com.example.sdr.sources.websdr.WebSdrBandParser
import com.example.sdr.sources.websdr.WebSdrWaterfallDecoder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class WebSdrProtocolTest {
    @Test fun signalUsesServerScaleAndPersistsAcrossAudioPackets() {
        val decoder = WebSdrAudioDecoder()
        assertNull(decoder.signalDbm)
        decoder.decode(byteArrayOf(0xf2.toByte(), 0x1c)) { _, _ -> }
        assertEquals(-73f, decoder.signalDbm!!, 0.001f)
        decoder.decode(byteArrayOf(0x84.toByte())) { _, _ -> }
        assertEquals(-73f, decoder.signalDbm!!, 0.001f)
        decoder.decode(byteArrayOf(0xf0.toByte(), 0)) { _, _ -> }
        assertEquals(-127f, decoder.signalDbm!!, 0.001f)
        decoder.decode(byteArrayOf(0xf3.toByte(), 0x48)) { _, _ -> }
        assertEquals(-43f, decoder.signalDbm!!, 0.001f)
    }
    private fun fixture(name: String) = javaClass.getResourceAsStream("/websdr/$name")!!.use { it.readBytes() }

    @Test fun capturedAudioMatchesReferenceAcrossMessageBoundaries() {
        val decoder = WebSdrAudioDecoder()
        repeat(12) { index ->
            val prefix = "audio-%02d".format(index)
            val actual = ByteArrayOutputStream()
            decoder.decode(fixture("$prefix.bin")) { rate, samples ->
                assertEquals(7119, rate)
                val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                samples.forEach { bytes.putShort(it) }
                actual.write(bytes.array())
            }
            assertArrayEquals(prefix, fixture("$prefix.pcm"), actual.toByteArray())
        }
    }

    @Test fun capturedWaterfallMatchesReferenceAcrossRows() {
        for (format in listOf(9, 10)) {
            val decoder = WebSdrWaterfallDecoder(format = WaterfallFormat.entries.first { it.code == format })
            repeat(12) { index ->
                val prefix = "water$format-%02d".format(index)
                val row = decoder.decode(fixture("$prefix.bin"))
                if (index == 0) assertNull(row)
                else assertArrayEquals(prefix, fixture("$prefix.levels"), row!!.map { it.toByte() }.toByteArray())
            }
        }
    }

    @Test fun waterfallFormatIsSelectedPerBandAndDefaultsToNine() {
        val bands = WebSdrBandParser.parse("""var bandinfo=[
            {centerfreq:1000,samplerate:100,wf:12},
            {centerfreq:2000,samplerate:100,wf:9},
            {centerfreq:3000,samplerate:100},
            {centerfreq:4000,samplerate:100,wf:123}];""")
        assertEquals(listOf(12, 9, 9, 9), bands.map { it.waterfallFormat.code })
    }

    @Test fun capturedWfc4MatchesClientBeforeAndAfterZoom() {
        // UA6EH, band 0. LE packet length, original packet, then 1024 signed
        // LE shorts from rx-waterfall.js for each data packet (none for metadata).
        val capture = ByteBuffer.wrap(fixture("water12.bin")).order(ByteOrder.LITTLE_ENDIAN)
        val decoder = WebSdrWaterfallDecoder(format = WaterfallFormat.WFC4)
        repeat(20) { index ->
            val packet = ByteArray(capture.short.toInt())
            capture.get(packet)
            val row = decoder.decode(packet)
            if (index % 10 < 2) assertNull(row)
            else {
                assertTrue(decoder.positionKnown)
                assertEquals(index / 10, decoder.zoom)
                assertArrayEquals("packet $index", IntArray(1024) { capture.short.toInt() }, row)
            }
        }
        assertFalse(capture.hasRemaining())
    }

    @Test fun wfc4FallbackOnFirstUnsupportedIndependentRowOnly() {
        val decoder = WebSdrWaterfallDecoder(width = 4, format = WaterfallFormat.WFC4)
        // k=15 and a first residual outside the level range in both layouts.
        assertNull(decoder.decode(byteArrayOf(0x7e, 0x7f, -1))) // dependent
        repeat(5) {
            assertNull(decoder.decode(byteArrayOf(0x80.toByte()))) // truncated
            assertNull(decoder.decode(byteArrayOf(-1, 2, 4, 0))) // metadata
            assertFalse(decoder.unsupportedWfc4)
        }
        assertNull(decoder.decode(byteArrayOf(-2, 0x7f, -1)))
        assertTrue(decoder.unsupportedWfc4)
    }

    @Test fun validWfc4RowRulesOutFallbackEvenAfterPositionReset() {
        val decoder = WebSdrWaterfallDecoder(width = 4, format = WaterfallFormat.WFC4)
        val malformed = byteArrayOf(-2, 0x7f, -1)
        assertNotNull(decoder.decode(byteArrayOf(0x8a.toByte(), 8)))
        decoder.decode(byteArrayOf(-1, 1, 2, 0, 0, 0, 0, 0))
        repeat(5) { assertNull(decoder.decode(malformed)) }
        assertFalse(decoder.unsupportedWfc4)
    }

    @Test fun ambiguousWfc4HeaderKeepsBothPredictorsUntilNextRow() {
        val decoder = WebSdrWaterfallDecoder(width = 4, format = WaterfallFormat.WFC4)
        // Classic reads one run of four. Flagged reads residuals 0, +1, -1, 0.
        assertArrayEquals(IntArray(4) { -100 }, decoder.decode(byteArrayOf(-120, -120)))
        // Only flagged can repeat the complete row with this packet.
        assertArrayEquals(intArrayOf(-100, -99, -100, -100), decoder.decode(byteArrayOf(4, 0x40)))
    }

    @Test fun dependentRowCannotLockHeaderOrSuppressFallback() {
        val decoder = WebSdrWaterfallDecoder(width = 4, format = WaterfallFormat.WFC4)
        val flaggedRepeat = byteArrayOf(4, 0x40)
        assertNotNull(decoder.decode(flaggedRepeat))
        assertNull(decoder.decode(byteArrayOf(-2, 0x7f, -1)))
        assertTrue(decoder.unsupportedWfc4)
    }

    @Test fun independentClassicRowCanReplaceTentativeFlaggedPredictor() {
        val decoder = WebSdrWaterfallDecoder(width = 4, format = WaterfallFormat.WFC4)
        assertNotNull(decoder.decode(byteArrayOf(4, 0x40)))
        // Classic intra, k=15, run of four. The flagged layout needs more bits.
        assertArrayEquals(IntArray(4) { -100 }, decoder.decode(byteArrayOf(-8, 0x80.toByte())))
    }

    @Test fun wfc4RunFlagCanChangeBetweenRows() {
        val decoder = WebSdrWaterfallDecoder(width = 4, format = WaterfallFormat.WFC4)
        val expected = intArrayOf(-99, -99, -100, -100)
        // Intra, k=1, no runs, residuals +1, 0, -1, 0.
        val intra = byteArrayOf(0x8a.toByte(), 8)
        val repeatRow = byteArrayOf(4, 0x40) // Inter, k=0, one run of four.
        assertArrayEquals(expected, decoder.decode(intra))
        assertArrayEquals(expected, decoder.decode(repeatRow))
        assertNull(decoder.decode(intra + 0.toByte()))
        assertNull(decoder.decode(repeatRow))
        assertArrayEquals(expected, decoder.decode(intra))
        decoder.decode(byteArrayOf(-1, 1, 2, 0, 0, 0, 0, 0))
        assertArrayEquals(IntArray(4) { -100 }, decoder.decode(repeatRow))
    }

    @Test fun wfc4RejectsInvalidRunsAndTruncationAndResetsPrediction() {
        val decoder = WebSdrWaterfallDecoder(width = 1, format = WaterfallFormat.WFC4)
        // Inter, k=0, residual +1. A zero run then repeats the previous level.
        assertArrayEquals(intArrayOf(-99), decoder.decode(byteArrayOf(7, 0)))
        assertArrayEquals(intArrayOf(-99), decoder.decode(byteArrayOf(2)))
        assertNull(decoder.decode(byteArrayOf(1, 0))) // run crosses the row boundary
        assertNull(decoder.decode(byteArrayOf(2))) // ignore dependent row
        assertArrayEquals(intArrayOf(-99), decoder.decode(byteArrayOf(0x87.toByte(), 0)))
        assertNull(decoder.decode(byteArrayOf(7))) // truncated code
        assertNull(decoder.decode(byteArrayOf(7, 0)))
        decoder.decode(byteArrayOf(-1, 1, 2, 0, 0, 0, 0, 0))
        assertArrayEquals(intArrayOf(-100), decoder.decode(byteArrayOf(2)))
    }

    @Test fun rawAudioAndSilenceDoNotRetainPredictorState() {
        val decoder = WebSdrAudioDecoder()
        val raw = byteArrayOf(0x80.toByte()) + ByteArray(128) { 0xd5.toByte() } + byteArrayOf(0x84.toByte())
        val blocks = mutableListOf<ShortArray>()
        decoder.decode(raw) { _, samples -> blocks += samples }
        assertArrayEquals(ShortArray(128) { 8 }, blocks[0])
        assertArrayEquals(ShortArray(128), blocks[1])
    }

    @Test fun bandSwitchSilenceAllowsOnlyOneTrailingZeroAndResumesAudio() {
        val decoder = WebSdrAudioDecoder()
        val silence = ByteArray(3) { 0x84.toByte() }
        val blocks = mutableListOf<ShortArray>()
        decoder.decode(silence + byteArrayOf(0)) { _, samples -> blocks += samples }
        assertEquals(3, blocks.size)
        blocks.forEach { assertArrayEquals(ShortArray(128), it) }
        decoder.decode(byteArrayOf(0x80.toByte()) + ByteArray(128) { 0xd5.toByte() }) { _, samples -> blocks += samples }
        assertArrayEquals(ShortArray(128) { 8 }, blocks.last())
        for (tail in listOf(byteArrayOf(1), byteArrayOf(0, 0))) {
            assertThrows(IllegalArgumentException::class.java) { decoder.decode(silence + tail) { _, _ -> } }
        }
    }

    @Test fun malformedPacketsFailWithoutReadingPastTheBuffer() {
        assertThrows(IllegalArgumentException::class.java) { WebSdrAudioDecoder().decode(byteArrayOf(0x81.toByte())) { _, _ -> } }
        assertThrows(IllegalArgumentException::class.java) { WebSdrWaterfallDecoder().decode(byteArrayOf(0xff.toByte())) }
        assertThrows(IllegalArgumentException::class.java) { WebSdrWaterfallDecoder().decode(byteArrayOf(0)) }
    }

    @Test fun bandNamesRespectEscapedDelimitersAndBackslashes() {
        val names = WebSdrBandParser.parse("""
            var bandinfo = [
                {centerfreq:7100, samplerate:192, name:'Bob\'s 40 m'},
                {centerfreq:7100, samplerate:192, name:"A \"B\" \\ C"},
                {centerfreq:7100, samplerate:192, name:'unterminated}
            ];
        """).map { it.name }
        assertEquals(listOf("Bob's 40 m", "A \"B\" \\ C", "Band 3"), names)
    }

    @Test fun tunerBandsAreReadAsDataWithoutExecutingJavascript() {
        val source = """
            var nbands=2;
            var bandinfo=[
              { centerfreq: 7100.0, samplerate: 192.0, vfo: 7150.0, maxzoom: 5, name: '40m', scaleimgs: [['image.png']] },
              { centerfreq: 14200.0, samplerate: 384.0, vfo: 14250.0, maxzoom: 6, name: '20m' }
            ];
            alert('must never execute');
        """.trimIndent()
        val bands = WebSdrBandParser.parse(source)
        assertEquals(2, bands.size)
        assertEquals(7_004_000L, bands[0].lowHz)
        assertEquals(7_196_000L, bands[0].highHz)
        assertEquals(7_150_000L, bands[0].defaultHz)
        assertTrue(bands[1].contains(14_250_000L))
        assertFalse(bands[1].contains(7_100_000L))
    }
}
