package com.example.sdr.receiver

import kotlin.math.abs
import kotlin.math.roundToInt

/** Use whole display ticks near multiples of 30 Hz, including fractional panel rates. */
internal class UsbFrameClock {
    private var previous = Long.MIN_VALUE
    private var phase = 0.0
    var lastGeneration = 0L
        private set

    fun tick(vsyncNs: Long): Boolean {
        if (vsyncNs <= previous) return false
        val last = previous
        previous = vsyncNs
        if (last == Long.MIN_VALUE || vsyncNs - last >= 2 * PERIOD_NS) {
            phase = 0.0
            return true
        }
        val delta = vsyncNs - last
        val ticks = (PERIOD_NS / delta).roundToInt().coerceAtLeast(1)
        // On other panels (e.g. 75 Hz), distribute frames across adjacent tick counts.
        val step = if (abs(delta * ticks - PERIOD_NS) <= PERIOD_NS * 0.02)
            1.0 / ticks else delta / PERIOD_NS
        phase += step
        if (phase + step * 0.5 < 1.0) return false
        phase = (phase - 1.0).coerceAtMost(0.5)
        return true
    }

    fun accept(value: Long): Boolean {
        if (value <= lastGeneration) return false
        lastGeneration = value
        return true
    }

    fun clear() {
        previous = Long.MIN_VALUE
        phase = 0.0
        lastGeneration = 0L
    }

    private companion object {
        const val PERIOD_NS = 1_000_000_000.0 / 30
    }
}
