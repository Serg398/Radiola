package com.example.sdr

import com.example.sdr.receiver.TuningStep
import com.example.sdr.ui.WheelSteps
import org.junit.Assert.assertEquals
import org.junit.Test

class WheelStepsTest {
    @Test fun amplifiedWheelEventsTuneOneSelectedStepEach() {
        val wheel = WheelSteps()
        for (step in TuningStep.entries.mapNotNull { it.fixedHz }) {
            assertEquals(step, wheel.delta(8f, step))
            assertEquals(step, wheel.delta(1f, step))
            assertEquals(-step, wheel.delta(-8f, step))
            assertEquals(-step, wheel.delta(-1f, step))
        }
    }

    @Test fun fractionalTicksStayWithTheirDigitAndDirection() {
        val wheel = WheelSteps()
        assertEquals(0L, wheel.delta(.75f, 1000L))
        assertEquals(1000L, wheel.delta(.5f, 1000L))
        assertEquals(0L, wheel.delta(.75f, 100L))
        assertEquals(-100L, wheel.delta(-1f, 100L))
        assertEquals(0L, wheel.delta(1f, null))
        assertEquals(100L, wheel.delta(3f, 100L))
    }
}
