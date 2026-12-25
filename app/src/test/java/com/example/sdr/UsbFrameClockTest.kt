package com.example.sdr

import com.example.sdr.receiver.UsbFrameClock
import org.junit.Assert.*
import org.junit.Test

class UsbFrameClockTest {
    @Test fun staysOnWholeTicksWithoutPeriodicLongFrames() {
        for (hz in listOf(59.94, 60.0, 60.31638, 90.0, 120.0)) {
            val clock = UsbFrameClock()
            val divisor = (hz / 30 + 0.5).toInt()
            repeat(7200) { tick ->
                val now = (tick * 1e9 / hz).toLong()
                assertEquals("$hz Hz tick $tick", tick % divisor == 0, clock.tick(now))
            }
        }
    }

    @Test fun handlesNonIntegralDivisorsAndRefreshRateChanges() {
        val clock = UsbFrameClock()
        var now = 0L
        for (hz in listOf(60, 75, 90, 120, 144, 60)) {
            var count = 0
            repeat(hz * 10) {
                now += 1_000_000_000L / hz
                if (clock.tick(now)) count++
            }
            assertTrue("$hz Hz count $count", count in 299..301)
        }
    }

    @Test fun stalledUiDoesNotCauseCatchUpOrDuplicateRows() {
        val clock = UsbFrameClock()
        assertTrue(clock.tick(0))
        assertFalse(clock.accept(0))
        assertTrue(clock.accept(1))
        assertFalse(clock.accept(1))
        assertTrue(clock.tick(1_000_000_000))
        assertFalse(clock.tick(1_000_000_000))
        assertFalse(clock.tick(1_016_666_667))
        assertTrue(clock.tick(1_033_333_333))
        assertTrue(clock.accept(17))
        clock.clear()
        assertTrue(clock.tick(2_000_000_000))
        assertTrue(clock.accept(1))
    }
}
