package com.example.sdr

import com.example.sdr.audio.WebSdrAudioOutput
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class NetworkAudioAndroidTest {
    @Test fun ordinary256msServerPacketsAreNotTrimmedWhenPlaybackKeepsUp() {
        val errors = CopyOnWriteArrayList<String>()
        val output = WebSdrAudioOutput(onPlaying = {}, onError = { errors.add(it) })
        try {
            // ON0LLV sends 3072 decoded samples in a single ordinary ADPCM packet.
            // The input rate matches playback; packetization must not discard its beginning.
            repeat(12) {
                output.offer(12000, ShortArray(3072))
                Thread.sleep(256)
            }
            assertTrue("Audio worker failed: $errors", errors.isEmpty())
            assertEquals("Normal server packets were trimmed: ${output.metrics}", 0L, output.metrics.droppedMs)
            assertEquals(0, output.metrics.recoveries)
        } finally { output.close() }
    }

    @Test fun jitteryPcmAdaptsReserveWithoutRecreatingTheTrack() {
        val playing = CountDownLatch(1)
        val errors = CopyOnWriteArrayList<String>()
        val output = WebSdrAudioOutput(onPlaying = { playing.countDown() }, onError = { errors.add(it) })
        try {
            repeat(40) { index ->
                output.offer(12000, ShortArray(960))
                Thread.sleep(if (index in listOf(8, 19, 30)) 180 else 80)
            }
            assertTrue("Playback did not start", playing.await(1, TimeUnit.SECONDS))
            val metrics = output.metrics
            assertTrue("Audio worker failed: $errors", errors.isEmpty())
            assertEquals(0, metrics.recoveries)
            assertTrue(metrics.targetMs in 41..160)
            assertTrue(metrics.maxPacketGapMs >= 160)
            assertTrue("Live PCM backlog grew unbounded: $metrics", metrics.queuedMs < 800)
        } finally { output.close() }
    }
}
