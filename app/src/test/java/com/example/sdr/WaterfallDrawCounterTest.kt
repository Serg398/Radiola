package com.example.sdr

import com.example.sdr.ui.receiver.WaterfallDrawCounter
import org.junit.Assert.assertEquals
import org.junit.Test

class WaterfallDrawCounterTest {
    @Test fun usesElapsedTimeAndIgnoresRedrawsAcrossWindows() {
        val counter = WaterfallDrawCounter()
        counter.reset(1000)
        repeat(36) { counter.record(it.toLong()) }
        assertEquals(30, counter.sample(2200))
        counter.record(35)
        assertEquals(0, counter.sample(3200))
        counter.record(36)
        counter.reset(4200)
        counter.record(37)
        assertEquals(1, counter.sample(5200))
    }
}
