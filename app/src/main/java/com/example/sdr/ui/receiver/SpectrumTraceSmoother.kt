package com.example.sdr.ui.receiver

import com.example.sdr.SpectrumFrame
import com.example.sdr.platform.SpectrumSmoothing
import kotlin.math.exp
import kotlin.math.floor

/** Display-only smoothing; never blend bins belonging to different RF frequencies. */
internal class SpectrumTraceSmoother(private val smoothing: SpectrumSmoothing = SpectrumSmoothing.MEDIUM) {
    private var previous: SpectrumFrame? = null
    private var levels = FloatArray(0)
    private var scratch = FloatArray(0)

    private var validStart = 0
    private var validEnd = 0

    /** Only bins from start (inclusive) to end (exclusive) are valid for drawing. */
    fun update(frame: SpectrumFrame, start: Int = 0, end: Int = frame.bins.size): FloatArray {
        if (smoothing == SpectrumSmoothing.DISABLED) return frame.bins
        val old = previous
        if (old === frame && start >= validStart && end <= validEnd) return levels
        val margin = (end - start) / 4 // Pre-smooth adjacent bins for small pans.
        val firstBin = maxOf(0, start - margin)
        val endBin = minOf(frame.bins.size, end + margin)
        if (old == null || old.sessionId != frame.sessionId ||
            old.spanHz != frame.spanHz ||
            levels.size != frame.bins.size || (old !== frame && frame.generation <= old.generation)) {
            if (levels.size != frame.bins.size) levels = FloatArray(frame.bins.size)
            frame.bins.copyInto(levels, firstBin, firstBin, endBin)
        } else {
            if (old.centerFrequencyHz != frame.centerFrequencyHz) {
                if (scratch.size != levels.size) scratch = FloatArray(levels.size)
                val shift = (frame.centerFrequencyHz - old.centerFrequencyHz).toDouble() * levels.size / frame.spanHz
                for (i in firstBin until endBin) {
                    // Each new bin inherits only the level at the same absolute RF.
                    val source = i + shift
                    if (source < validStart || source > validEnd - 1) {
                        scratch[i] = frame.bins[i]
                    } else {
                        val first = floor(source).toInt()
                        val last = minOf(first + 1, validEnd - 1)
                        val fraction = (source - first).toFloat()
                        scratch[i] = levels[first] + (levels[last] - levels[first]) * fraction
                    }
                }
                val reusable = levels
                levels = scratch
                scratch = reusable
            } else {
                // A pan or zoom can expose previously unprocessed bins even on the same FFT.
                if (firstBin < validStart) frame.bins.copyInto(levels, firstBin, firstBin, minOf(endBin, validStart))
                if (endBin > validEnd) {
                    val from = maxOf(firstBin, validEnd)
                    frame.bins.copyInto(levels, from, from, endBin)
                }
            }
            if (old !== frame) smooth(frame, old, firstBin, endBin)
        }
        validStart = firstBin
        validEnd = endBin
        previous = frame
        return levels
    }

    private fun smooth(frame: SpectrumFrame, old: SpectrumFrame, firstBin: Int, endBin: Int) {
        val elapsed = if (frame.timestampNanos > old.timestampNanos)
            (frame.timestampNanos - old.timestampNanos) / 1_000_000_000.0 else 1.0 / 30.0
        val rise = (1.0 - exp(-elapsed / smoothing.riseSeconds)).toFloat()
        val fall = (1.0 - exp(-elapsed / smoothing.fallSeconds)).toFloat()
        for (i in firstBin until endBin) {
            val target = frame.bins[i]
            levels[i] += (target - levels[i]) * if (target > levels[i]) rise else fall
        }
    }
}
