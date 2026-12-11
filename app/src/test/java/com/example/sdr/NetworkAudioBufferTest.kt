package com.example.sdr

import com.example.sdr.audio.NetworkAudioBuffer
import org.junit.Assert.*
import org.junit.Test

class NetworkAudioBufferTest {
    @Test fun steadyPacketsNeedNoExtraLatency() {
        val buffer = NetworkAudioBuffer()
        repeat(200) { buffer.offer(it * 20L, 12000, 240) }
        assertEquals(40, buffer.targetMs)
        assertEquals(20L, buffer.maximumGapMs)
    }

    @Test fun lateAndBurstyPacketsGrowABoundedReserveAndRateChangeResetsIt() {
        val buffer = NetworkAudioBuffer()
        buffer.offer(0, 12000, 240)
        buffer.offer(140, 12000, 240)
        assertTrue(buffer.targetMs > 40)
        repeat(100) { buffer.offer(2000L * (it + 1), 12000, 240) }
        assertEquals(160, buffer.targetMs)
        buffer.offer(300000, 8000, 160)
        assertEquals(40, buffer.targetMs)
        assertEquals(0L, buffer.maximumGapMs)
    }

    @Test fun underrunsDoNotContinuouslyPausePlaybackOrRebufferWhenAlreadyFull() {
        val buffer = NetworkAudioBuffer()
        assertTrue(buffer.underrun(0, 0))
        assertEquals(60, buffer.targetMs)
        assertFalse(buffer.underrun(100, 0))
        assertTrue(buffer.underrun(2100, 0))
        assertFalse(buffer.underrun(5000, 200))
        repeat(100) { buffer.underrun(6000L + it, 0) }
        assertEquals(160, buffer.targetMs)
    }
}
