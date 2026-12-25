package com.example.sdr.sources.kiwi

import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.sources.websdr.WebSdrWaterfallWindow

/** /status describes usable RF frequencies. The stream describes the FFT coordinate system. */
internal data class KiwiSpectrum(
    val capture: ReceiverBand,
    val available: ReceiverBand,
    val fftSize: Int,
) {
    fun centerHz(window: WebSdrWaterfallWindow): Long {
        val extent = fftSize.toLong() shl capture.maxZoom
        return capture.lowHz + window.start.toLong() * capture.spanHz / extent +
            (capture.spanHz shr window.zoom) / 2
    }
}

/** Collected once per socket, before audio_rate or wf_setup. */
internal data class KiwiSetup(
    private var bandwidth: Int? = null,
    private var center: Int? = null,
    private var maxZoom: Int? = null,
    private var fftSize: Int? = null,
) {
    fun accept(key: String, value: String) {
        when (key) {
            "bandwidth" -> bandwidth = value.toIntOrNull()?.takeIf { it in 1_000_000..32_000_000 }
            "center_freq" -> center = value.toIntOrNull()?.takeIf { it in 0..32_000_000 }
            "zoom_max" -> maxZoom = value.toIntOrNull()?.takeIf { it in 0..20 }
            "wf_fft_size" -> fftSize = value.toIntOrNull()?.takeIf { it in 256..8192 && it.countOneBits() == 1 }
        }
    }

    fun resolve(status: ReceiverBand, sound: KiwiSetup? = null): KiwiSpectrum? {
        val offset = status.frequencyOffsetHz
        val span = bandwidth ?: sound?.bandwidth ?: (status.highHz - offset).toInt()
        val mid = center ?: sound?.center?.takeIf { sound.bandwidth == span } ?: span / 2
        val size = fftSize ?: 1024
        // Window start is a non-negative Int in units of the finest FFT bin.
        val zoom = (maxZoom ?: status.maxZoom).coerceAtMost(30 - size.countTrailingZeroBits())
        val capture = status.copy(centerHz = offset + mid, spanHz = span, maxZoom = zoom)
        val low = maxOf(status.lowHz, capture.lowHz)
        val high = minOf(status.highHz, capture.highHz)
        if (high - low < 250) return null
        val available = status.copy(centerHz = low + (high - low) / 2, spanHz = (high - low).toInt(),
            defaultHz = status.defaultHz.coerceIn(low, high), maxZoom = zoom)
        return KiwiSpectrum(capture, available, size)
    }
}
