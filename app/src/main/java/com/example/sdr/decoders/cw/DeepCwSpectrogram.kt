package com.example.sdr.decoders.cw

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Magnitudes before window-wide normalization. Only complete, unchanged frames are cached. */
internal class DeepCwSpectrogram(
    private val fft: Int, private val hop: Int, private val bins: Int,
    firstBin: Int, maximumSamples: Int,
) {
    init { require(fft > 0 && hop > 0 && bins > 0 && maximumSamples >= fft) }
    private val window = DoubleArray(fft) { .5 - .5 * cos(2 * PI * it / fft) }
    private val cosines = Array(bins) { b -> DoubleArray(fft) { cos(2 * PI * (firstBin + b) * it / fft) } }
    private val sines = Array(bins) { b -> DoubleArray(fft) { sin(2 * PI * (firstBin + b) * it / fft) } }
    private val frame = DoubleArray(fft)
    private val keys = LongArray(maximumSamples / hop + 1) { Long.MIN_VALUE }
    private val magnitudes = FloatArray(keys.size * bins)
    var computedFrames = 0L; private set

    fun calculate(audio: FloatArray, count: Int, baseSample: Long): FloatArray {
        require(count in fft..audio.size && baseSample >= 0 && baseSample % hop == 0L)
        val frames = 1 + count / hop
        val features = FloatArray(frames * bins)
        for (t in 0 until frames) {
            val start = t * hop - fft / 2
            val complete = start >= 0 && start + fft <= count
            val key = baseSample / hop + t
            val slot = (key % keys.size).toInt()
            val destination = t * bins
            if (complete && keys[slot] == key) {
                magnitudes.copyInto(features, destination, slot * bins, (slot + 1) * bins)
                continue
            }
            for (j in 0 until fft) {
                val index = start + j
                val reflected = when {
                    index < 0 -> -index
                    index >= count -> 2 * count - 2 - index
                    else -> index
                }
                frame[j] = audio[reflected] * window[j]
            }
            for (b in 0 until bins) {
                var real = 0.0; var imaginary = 0.0
                for (j in 0 until fft) {
                    real += frame[j] * cosines[b][j]
                    imaginary -= frame[j] * sines[b][j]
                }
                features[destination + b] = hypot(real, imaginary).toFloat()
            }
            computedFrames++
            // Reflected borders depend on the current window and must be recalculated.
            if (complete) {
                features.copyInto(magnitudes, slot * bins, destination, destination + bins)
                keys[slot] = key
            }
        }
        return features
    }

    fun reset() { keys.fill(Long.MIN_VALUE); computedFrames = 0 }
}
