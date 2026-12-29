package com.example.sdr

import com.example.sdr.sources.openwebrx.OpenWebRxAdpcm
import com.example.sdr.sources.openwebrx.OpenWebRxCodec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class OpenWebRxCodecTest {
    // WebSocket message kind has already been consumed.
    private fun payload(data: ByteArray) =
        ByteBuffer.wrap(byteArrayOf(1) + data).asReadOnlyBuffer().apply { get() }

    @Test fun syncedAudioIsIndependentOfWebSocketMessageBoundaries() {
        fun block(predictor: Short) = "SYNC".toByteArray() +
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(0).putShort(predictor).array() +
            ByteArray(1001) { ((it * 19) and 255).toByte() }
        val wire = byteArrayOf(1, 2, 3) + block(100) + block(-500)
        val expected = OpenWebRxAdpcm().decodeAudio(payload(wire))
        assertEquals(4004, expected.size)
        for (chunk in listOf(1, 3, 7, 512, 1000)) {
            val decoder = OpenWebRxAdpcm()
            val actual = wire.toList().chunked(chunk).flatMap { decoder.decodeAudio(payload(it.toByteArray())).toList() }.toShortArray()
            assertArrayEquals("chunk size $chunk", expected, actual)
        }
    }
    @Test fun rawPcmAndFftUseLittleEndianAndRejectBadPayloads() {
        assertArrayEquals(shortArrayOf(1, -32768), OpenWebRxCodec.pcm(payload(byteArrayOf(1, 0, 0, -128))))
        val wire = ByteBuffer.allocate(16 * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(16) { putFloat(-100f + it) }
        }.array()
        assertArrayEquals(FloatArray(16) { -100f + it }, OpenWebRxCodec.spectrum(payload(wire), "none", 16), 0f)
        assertThrows(IllegalArgumentException::class.java) { OpenWebRxCodec.spectrum(payload(wire.copyOf(10)), "none", 16) }
        assertThrows(IllegalArgumentException::class.java) { OpenWebRxCodec.spectrum(payload(ByteArray(2)), "adpcm", 16) }
    }
    @Test fun oddFftUsesLowNibbleFirstAndStartsFreshForEveryPacket() {
        val packet = ByteArray(14) { (it * 71).toByte() }
        val samples = intArrayOf(-6, 101, 28, -38, -2, -167, -190, -40, -333, 298, 1474, 32, -2102, -1818, 506, 3941, 739)
        val expected = FloatArray(samples.size) { samples[it] / 100f }
        repeat(2) {
            assertArrayEquals(expected, OpenWebRxCodec.spectrum(payload(packet), "adpcm", 17), 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OpenWebRxCodec.spectrum(payload(packet.copyOf(13)), "adpcm", 17)
        }
    }

    @Test fun compressedFftDropsItsTenWarmupSamples() {
        val result = OpenWebRxCodec.spectrum(payload(ByteArray(13)), "adpcm", 16)
        assertEquals(16, result.size)
        assertTrue(result.all { it == 0f })
    }
}
