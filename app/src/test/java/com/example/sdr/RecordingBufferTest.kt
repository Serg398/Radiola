package com.example.sdr

import com.example.sdr.audio.RecordingBuffer
import com.example.sdr.audio.RecordingResampler
import org.junit.Assert.*
import org.junit.Test

class RecordingBufferTest {
    @Test(timeout = 3000) fun chunksAndFinalTailKeepSampleOrder() {
        val ring = RecordingBuffer()
        val input = ShortArray(8207) { it.toShort() }
        for (i in input.indices step 71) {
            ring.offer(input, i, minOf(71, input.size - i), 12000, 1)
        }
        ring.finish()
        ring.finish()
        ring.awaitFormat()
        val result = ShortArray(input.size)
        var offset = 0
        ring.drain { samples, count ->
            samples.copyInto(result, offset, 0, count)
            offset += count
        }
        assertEquals(input.size, offset)
        assertArrayEquals(input, result)
        assertFalse(ring.interrupted)
    }

    @Test(timeout = 3000) fun overflowPreservesPrefixWithoutWaitingForEncoder() {
        val ring = RecordingBuffer()
        val input = ShortArray(200000) { it.toShort() }
        ring.offer(input, 0, input.size, 48000, 2)
        assertTrue(ring.interrupted)
        var offset = 0
        ring.drain { samples, count ->
            for (i in 0 until count) assertEquals(input[offset++], samples[i])
        }
        assertEquals(131072, offset)
    }

    @Test(timeout = 3000) fun formatChangeDoesNotMixDifferentRates() {
        val ring = RecordingBuffer()
        ring.offer(shortArrayOf(1, 2), 0, 2, 12000, 1)
        ring.offer(shortArrayOf(3, 4), 0, 2, 8000, 1)
        assertTrue(ring.interrupted)
        val sizes = mutableListOf<Int>()
        ring.drain { _, count -> sizes.add(count) }
        assertEquals(listOf(2), sizes)
    }

    @Test(timeout = 3000, expected = IllegalStateException::class)
    fun stoppingBeforeFirstSampleReleasesWriter() {
        RecordingBuffer().apply { finish(); awaitFormat() }
    }

    @Test fun resamplingIsIndependentOfPacketSize() {
        val data = ShortArray(7812) { (it * 7).toShort() }
        fun convert(size: Int): ShortArray {
            val converter = RecordingResampler(7812, 48000, 1)
            val result = ShortArray(48000)
            var offset = 0
            for (i in data.indices step size) {
                val packet = data.copyOfRange(i, minOf(i + size, data.size))
                converter.convert(packet, packet.size) { pcm, count ->
                    pcm.copyInto(result, offset, 0, count)
                    offset += count
                }
            }
            assertEquals(result.size, offset)
            return result
        }
        assertArrayEquals(convert(data.size), convert(97))
    }
}
