package com.example.sdr

import com.example.sdr.receiver.TuningStep
import com.example.sdr.ui.receiver.EncoderDynamics
import com.example.sdr.ui.receiver.FrequencyMotion
import org.junit.Assert.*
import org.junit.Test

class EncoderDynamicsTest {
    @Test fun roundButtonUsesNearestSelectedStepWithTiesUp() {
        for (step in TuningStep.entries) {
            val grid = step.fixedHz ?: 1_000L
            val base = 100 * grid
            assertEquals(base, step.nearestHz(base))
            assertEquals(base, step.nearestHz(base + grid / 2 - 1))
            assertEquals(base + grid, step.nearestHz(base + grid / 2))
        }
        assertEquals(999_000L, TuningStep.KHZ_9.nearestHz(1_000_000))
        assertEquals(145_512_500L, TuningStep.KHZ_12_5.nearestHz(145_511_321))
        assertEquals(7_101_000L, TuningStep.AUTO.nearestHz(7_100_650))
    }

    @Test fun encoderStartsAtNextGridPointInEitherDirection() {
        val step = TuningStep.KHZ_5
        assertEquals(7_105_000L, step.encoderTargetHz(7_104_999, 5_000))
        assertEquals(7_100_000L, step.encoderTargetHz(7_100_001, -5_000))
        assertEquals(7_110_000L, step.encoderTargetHz(7_102_000, 10_000))
        assertEquals(7_095_000L, step.encoderTargetHz(7_102_000, -10_000))
        assertEquals(7_095_000L, step.encoderTargetHz(7_100_000, -5_000))
        assertEquals(7_150_000L, TuningStep.AUTO.encoderTargetHz(7_100_500, 50_000))
    }

    @Test fun manualStepsKeepTheirValueAtAnySpeed() {
        val steps = listOf(
            TuningStep.KHZ_5 to 5_000L,
            TuningStep.KHZ_9 to 9_000L,
            TuningStep.KHZ_500 to 500_000L,
            TuningStep.MHZ_1 to 1_000_000L,
        )
        for ((step, hz) in steps) {
            assertEquals(step, TuningStep.fromStored(step.name))
            assertEquals(hz, step.hzForSpeed(0f))
            assertEquals(hz, step.hzForSpeed(5000f))
        }
    }

    @Test fun inertiaIsIndependentOfFrameRate() {
        fun integrate(fps: Int): Pair<Double, Float> {
            var v = 2500f
            var distance = 0.0
            repeat(fps * 2) {
                val dt = 1f / fps
                distance += EncoderDynamics.displacement(v, dt)
                v = EncoderDynamics.decayedVelocity(v, dt)
            }
            return distance to v
        }
        val reference = integrate(30)
        for (fps in listOf(60, 90, 120, 165)) {
            val result = integrate(fps)
            assertEquals(reference.first, result.first, 0.02)
            assertEquals(reference.second.toDouble(), result.second.toDouble(), 0.02)
        }
    }
    @Test fun springSettlesQuicklyWithoutOvershoot() {
        val motion = FrequencyMotion(100_000_000.0)
        var previous = motion.positionHz
        repeat(30) {
            val x = motion.advance(100_050_000.0, 0.001)
            assertTrue(x >= previous && x <= 100_050_000.0)
            previous = x
        }
        assertTrue(motion.positionHz > 100_047_500.0)
        motion.snapTo(100_050_000.0)
        repeat(10) { assertEquals(100_050_000.0, motion.advance(100_050_000.0, 1.0 / 120), 0.0) }
    }
    @Test fun reversingNeverContinuesInOldDirection() {
        val motion = FrequencyMotion(100_000_000.0)
        motion.advance(101_000_000.0, 0.008)
        var previous = motion.positionHz
        repeat(10) {
            val x = motion.advance(99_000_000.0, 0.008)
            assertTrue(x <= previous && x >= 99_000_000.0)
            previous = x
        }
    }
    @Test fun velocityDoesNotRestartAtEachTarget() {
        val motion = FrequencyMotion(100_000_000.0)
        var previous = motion.positionHz
        repeat(40) {
            val target = 100_000_000.0 + (it + 1) * 10_000
            val x = motion.advance(target, 1.0 / 120)
            assertTrue(x > previous && x <= target)
            assertTrue(target - x < 30_000)
            previous = x
        }
    }
    @Test fun autoSpeedRespondsWithoutLongRamp() {
        val speed = EncoderDynamics.filteredSpeed(0f, 2000f, 0.02f)
        assertTrue(speed > 1200f)
        assertEquals(10_000L, TuningStep.AUTO.hzForSpeed(speed))
        assertEquals(25_000L, TuningStep.AUTO.hzForSpeed(3200f))
        assertEquals(50_000L, TuningStep.AUTO.hzForSpeed(4200f))
        assertEquals(1_000L, TuningStep.AUTO.hzForSpeed(0f))
    }
}
