package com.example.sdr.receiver

import com.example.sdr.DemodulationMode
import com.example.sdr.SpectrumFrame
import com.example.sdr.decoders.DecoderControls

/** Controls shared by native clients of independent online protocols. */
internal interface OnlineReceiverSession {
    val passwordRequired: Boolean get() = false
    val frequencyAxis: FrequencyAxis? get() = null
    fun accepts(hz: Long): Boolean = true

    val bandIds: List<String> get() = bands.map { it.name }
    val tuningReady: Boolean get() = state == ReceiverConnectionState.Connected
    val favoriteReady: Boolean get() = tuningReady
    val serverModes: List<ReceiverModeOption>? get() = null
    val serverModeId: String? get() = null
    val modeLabel: String get() = mode.label
    val passbandOffsetHz: Int get() = mode.offsetForBandwidth(bandwidthHz)
    val audioModes: Set<DemodulationMode>? get() = null
    val bandwidthAdjustable: Boolean get() = true
    val bandwidthOptions: BandwidthOptions
    fun requestServerMode(id: String) = Unit
    val state: ReceiverConnectionState
    val reconnecting: Boolean get() = false
    val error: String?
    val waterfallWarning: String?
    val frequencyHz: Long
    val mode: DemodulationMode
    val bandwidthHz: Int
    val bandwidthDefault: Boolean
    val bands: List<ReceiverBand>
    val currentBand: Int
    val audioSampleRate: Int
    val squelchOpen: Boolean
    val signalDbm: Float?
    val frame: SpectrumFrame?
    val waterfallHistory: WaterfallHistory
    val active: Boolean
    val audioMetrics: ReceiverAudioMetrics
    val bandwidthLimit: Int
    val decoders: DecoderControls
    var squelchSetting: ReceiverSquelch
    fun setDisplayVisible(visible: Boolean)
    fun connect(url: String)
    fun disconnect()
    fun tune(hz: Long)
    fun selectBand(index: Int)
    fun requestMode(value: DemodulationMode)
    fun setBandwidth(hz: Int?)
    fun setWaterfallViewport(centerHz: Long, spanHz: Int)
}
