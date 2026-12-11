package com.example.sdr.audio

import kotlin.math.abs
import kotlin.math.ceil

/** Bounded jitter headroom; recovery never waits indefinitely for a silent server. */
internal class NetworkAudioBuffer {
    @Volatile var targetMs = 40; private set
    @Volatile var maximumGapMs = 0L; private set
    private var lastPacketAt = -1L
    private var lastPacketMs = 0.0
    private var rate = 0
    private var jitterMs = 0.0
    private var lastRebufferAt = Long.MIN_VALUE

    @Synchronized fun offer(nowMs: Long, sampleRate: Int, samples: Int) {
        require(sampleRate > 0)
        if (samples <= 0) return
        if (sampleRate != rate) {
            rate = sampleRate; lastPacketAt = -1; jitterMs = 0.0; targetMs = 40
            maximumGapMs = 0
            lastRebufferAt = Long.MIN_VALUE
        }
        if (lastPacketAt >= 0) {
            maximumGapMs = maxOf(maximumGapMs, nowMs - lastPacketAt)
            val variation = abs(nowMs - lastPacketAt - lastPacketMs)
            jitterMs += (variation - jitterMs) / 16.0
            targetMs = maxOf(targetMs, ceil(40 + 4 * jitterMs).toInt().coerceAtMost(160))
        }
        lastPacketAt = nowMs
        lastPacketMs = samples * 1000.0 / sampleRate
    }

    @Synchronized fun underrun(nowMs: Long, queuedMs: Int): Boolean {
        targetMs = (targetMs + 20).coerceAtMost(160)
        if (queuedMs >= targetMs || lastRebufferAt != Long.MIN_VALUE && nowMs - lastRebufferAt < 2000) return false
        lastRebufferAt = nowMs
        return true
    }
}
