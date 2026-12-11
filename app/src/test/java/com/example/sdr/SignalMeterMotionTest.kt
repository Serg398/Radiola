package com.example.sdr

import com.example.sdr.platform.SignalMeterInertia
import com.example.sdr.ui.receiver.SignalMeterMotion
import org.junit.Assert.*
import org.junit.Test

class SignalMeterMotionTest {
    @Test fun meterConvergesAndStopsInsteadOfPublishingAnEndlessAnimation() {
        val meter = SignalMeterMotion(-90f)
        var moving = true
        repeat(300) { moving = meter.advance(-20f, .033f, SignalMeterInertia.MEDIUM) }
        assertFalse(moving)
        assertEquals(-20f, meter.position, 0f)
        assertTrue(meter.advance(-70f, .033f, SignalMeterInertia.MEDIUM))
        assertTrue(meter.position in -70f..-20f)
    }

    @Test fun digitalReadoutIgnoresSubpixelNoiseWhileAnalogKeepsItsPrecision() {
        val meter = SignalMeterMotion(-20.11f)
        assertEquals(-20f, meter.readout(false), 0f)
        assertEquals(-20.11f, meter.readout(true), 0f)
        repeat(100) { meter.advance(-20.19f, .033f, SignalMeterInertia.LOW) }
        assertEquals(-20f, meter.readout(false), 0f)
    }
}
