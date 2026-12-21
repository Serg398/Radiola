package com.example.sdr.ui.receiver

import com.example.sdr.SpectrumFrame
import kotlin.math.roundToLong
import kotlin.math.abs
import kotlin.math.exp

internal data class DisplayDbRange(val low: Float, val high: Float)
internal data class DisplayLevels(val spectrum: DisplayDbRange, val waterfall: DisplayDbRange) {
    companion object {
        val defaultWaterfall = DisplayDbRange(-94f, -25f)
        private val local = DisplayLevels(DisplayDbRange(-120f, 0f), defaultWaterfall)
        private val remote = DisplayLevels(defaultWaterfall, defaultWaterfall)
        fun defaults(relative: Boolean) = if (relative) remote else local
    }
}

/** Bounded percentile sampling: no FFT mutation, sorting of full frames, or influence from one peak. */
internal class AutomaticDisplayLevels {
    private val samples = FloatArray(1024)
    var levels: DisplayLevels? = null
        private set
    private var noiseFloor = 0f
    private var spectrumHigh = 0f
    private var waterfallHigh = 0f
    private var lastAt = 0L
    private var lastCenter = Double.NaN
    private var fastUntil = 0L
    private var session = Long.MIN_VALUE

    fun reset() {
        levels = null
        lastAt = 0L
        lastCenter = Double.NaN
        fastUntil = 0L
    }

    fun update(
        frame: SpectrumFrame, center: Double, span: Int, nowMs: Long,
        interval: LongRange? = null, automatic: Boolean = true,
    ): DisplayLevels? {
        // Manual Kiwi levels follow the receiver session, even when the viewport changes.
        if (session != frame.sessionId) {
            reset()
            session = frame.sessionId
        }
        if (!automatic && levels != null) return levels
        if (frame.bins.isEmpty() || frame.spanHz <= 0 || span <= 0) return levels
        if (center + span * .5 < frame.centerFrequencyHz - frame.spanHz * .5 ||
            center - span * .5 > frame.centerFrequencyHz + frame.spanHz * .5) return levels
        // A local jump outside the captured band has no common noise floor.
        if (abs(center - lastCenter) >= frame.spanHz) reset()
        if (levels != null && nowMs - lastAt < 33) return levels
        var first = ((.5 + (center - span * .5 - frame.centerFrequencyHz) / frame.spanHz) * frame.bins.size)
            .toInt().coerceIn(0, frame.bins.size)
        var end = ((.5 + (center + span * .5 - frame.centerFrequencyHz) / frame.spanHz) * frame.bins.size)
            .toInt().coerceIn(first, frame.bins.size)
        if (end - first < 8) {
            val middle = (first + end) / 2
            first = (middle - 8).coerceIn(0, maxOf(0, frame.bins.size - 16))
            end = minOf(frame.bins.size, first + 16)
        }
        val count = minOf(1024, end - first)
        var valid = 0
        for (i in 0 until count) {
            val index = first + i * (end - first) / count
            if (interval != null) {
                val hz = frame.centerFrequencyHz + ((index.toDouble() / frame.bins.size - .5) * frame.spanHz).roundToLong()
                if (hz !in interval) continue
            }
            val value = frame.bins[index]
            if (value.isFinite()) samples[valid++] = value.coerceIn(-240f, 80f)
        }
        if (valid < 8) return levels
        java.util.Arrays.sort(samples, 0, valid)
        val floor = samples[((valid - 1) * .2f).toInt()]
        val upper = samples[((valid - 1) * .98f).toInt()]
        if (abs(center - lastCenter) > 1) fastUntil = nowMs + 600
        lastCenter = center
        val previous = levels
        val dt = (nowMs - lastAt).coerceIn(0, 500).toDouble()
        lastAt = nowMs
        val alpha = if (previous == null) 1f else
            (1 - exp(-dt / if (nowMs < fastUntil) 450.0 else 2000.0)).toFloat()
        noiseFloor += (floor - noiseFloor) * alpha
        spectrumHigh += (maxOf(floor + 48f, upper + 12f) - spectrumHigh) * alpha
        waterfallHigh += (maxOf(floor + 32f, upper + 8f) - waterfallHigh) * alpha

        // Integrate continuously. The 0.1 dB publication threshold is smaller than one palette step.
        if (previous == null || abs(noiseFloor - 12f - previous.spectrum.low) >= .1f ||
            abs(spectrumHigh - previous.spectrum.high) >= .1f ||
            abs(waterfallHigh - previous.waterfall.high) >= .1f) {
            levels = DisplayLevels(DisplayDbRange(noiseFloor - 12f, spectrumHigh),
                DisplayDbRange(noiseFloor - 3f, waterfallHigh))
        }
        return levels
    }
}
