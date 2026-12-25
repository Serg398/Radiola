package com.example.sdr.receiver

// 'online' selects server-side demodulation/UI. RTL-TCP is network IQ with the local USB DSP/UI.
internal enum class ReceiverSource(val storedValue: String, val online: Boolean) {
    USB("USB", false), RTL_TCP("RTL-TCP", false), WEB_SDR("WebSDR", true), OPEN_WEB_RX("OpenWebRX", true), KIWI_SDR("KiwiSDR", true);

    companion object {
        fun fromStored(value: String?) = entries.firstOrNull { it.storedValue == value } ?: USB
    }
}

internal enum class ReceiverConnectionState { Idle, Connecting, Connected, Error }

internal data class ReceiverModeOption(val id: String, val label: String)

internal enum class WaterfallFormat(val code: Int) {
    PALETTE(9), REFINED(10), WFC4(12);

    companion object {
        fun fromBandInfo(value: Double) = if (value == WFC4.code.toDouble()) WFC4 else PALETTE
    }
}

internal data class ReceiverBand(
    val index: Int, val name: String, val centerHz: Long, val spanHz: Int, val defaultHz: Long,
    val maxZoom: Int = 0, val maxLinearHz: Int = 12_000,
    val waterfallFormat: WaterfallFormat = WaterfallFormat.PALETTE,
    val frequencyOffsetHz: Long = 0,
) {
    val lowHz get() = centerHz - spanHz / 2
    val highHz get() = lowHz + spanHz
    fun contains(hz: Long) = hz in lowHz..highHz
}

internal data class ReceiverAudioMetrics(val queuedMs: Int = 0, val droppedMs: Long = 0,
    val underruns: Int = 0, val recoveries: Int = 0, val targetMs: Int = 40, val route: Int = 0,
    val maxPacketGapMs: Long = 0, val rebufferings: Int = 0)
