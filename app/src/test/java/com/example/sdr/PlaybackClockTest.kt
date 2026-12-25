package com.example.sdr

import com.example.sdr.ui.receiver.PlaybackClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackClockTest {
    @Test fun waitsForAudioOnStartAndResume() {
        for (offset in listOf(0, 1200)) {
            val clock = PlaybackClock(offset)
            clock.sync(100, offset)
            assertEquals(offset.toFloat(), clock.positionAt(150), 0f)
            clock.sync(150, offset + 20)
            assertEquals(offset + 70f, clock.positionAt(200), 0f)
        }
    }

    @Test fun earlyAndLateSamplesKeepMotionContinuous() {
        val clock = PlaybackClock(0)
        clock.sync(100, 10)
        var now = 100L
        for (sample in listOf(212, 515, 780, 1010)) {
            now += 250
            val before = clock.positionAt(now)
            clock.sync(now, sample)
            assertEquals(before, clock.positionAt(now), 0f)
            assertTrue(clock.positionAt(now + 16) - before in 15f..17f)
        }
    }
}
