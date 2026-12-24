package com.example.sdr.decoders

import com.example.sdr.DemodulationMode
import com.example.sdr.decoders.ftx.FtxMode
import com.example.sdr.receiver.ReceiverSource

internal data class LoraProfile(val sf: Int = 0, val bandwidth: Int = 0, val sync: Int = -1) {
    val captureWidth get() = if (bandwidth == 0) 500000 else bandwidth

    companion object {
        val factors = listOf(0, 7, 8, 9, 10, 11, 12)
        val widths = listOf(0, 62500, 125000, 250000, 500000)
    }
}

internal enum class DecoderInput { AUDIO, IQ }

/** CW stays a modulation with its own optional decoder. */
internal enum class DecoderSelection(
    val label: String,
    val input: DecoderInput,
    val transports: List<DemodulationMode>,
    val ftx: FtxMode? = null,
    val lora: LoraProfile? = null,
) {
    None("", DecoderInput.AUDIO, emptyList()),
    Ft8("FT8", DecoderInput.AUDIO, listOf(DemodulationMode.USB), FtxMode.FT8),
    Ft4("FT4", DecoderInput.AUDIO, listOf(DemodulationMode.USB), FtxMode.FT4),
    Fax("FAX", DecoderInput.AUDIO, listOf(DemodulationMode.USB)),
    Sstv("SSTV", DecoderInput.AUDIO, listOf(DemodulationMode.USB, DemodulationMode.LSB, DemodulationMode.NFM)),
    Dmr("DMR", DecoderInput.IQ, listOf(DemodulationMode.NFM)),
    LoRa("LoRa", DecoderInput.IQ, listOf(DemodulationMode.NFM), lora = LoraProfile()),
    MeshCore("MeshCore", DecoderInput.IQ, listOf(DemodulationMode.NFM), lora = LoraProfile(8, 62500, 0x12)),
    Meshtastic("Meshtastic", DecoderInput.IQ, listOf(DemodulationMode.NFM), lora = LoraProfile(11, 250000, 0x2b));

    fun transport(current: DemodulationMode, available: Set<DemodulationMode>?): DemodulationMode? {
        fun supported(mode: DemodulationMode) = available == null || mode in available
        return current.takeIf { it in transports && supported(it) } ?: transports.firstOrNull(::supported)
    }

    // DMR owns its fixed NFM filter. Preserve the user's normal NFM setting.
    fun displayBandwidth(mode: DemodulationMode, normalHz: Int, profile: LoraProfile): Int {
        if (mode !in transports) return normalHz
        return when (this) {
            LoRa -> profile.captureWidth
            Dmr -> DemodulationMode.NFM.bandwidthHz
            else -> lora?.captureWidth ?: normalHz
        }
    }

    fun bandwidth(mode: DemodulationMode): Int? = when {
        input == DecoderInput.IQ -> null
        mode == DemodulationMode.NFM -> 12000
        else -> 3000
    }

    companion object {
        // Keep the DSP available for diagnostics while DMR reception is under investigation.
        const val DMR_ENABLED = false
        private val all = entries.filterNot { it == None || (it == Dmr && !DMR_ENABLED) }
        private val audio = all.filter { it.input == DecoderInput.AUDIO }

        fun forSource(source: ReceiverSource) = when (source) {
            ReceiverSource.KIWI_SDR, ReceiverSource.WEB_SDR, ReceiverSource.OPEN_WEB_RX -> audio
            ReceiverSource.USB, ReceiverSource.RTL_TCP -> all
        }

        fun fromFtx(mode: FtxMode) = audio.first { it.ftx == mode }

        fun legacyAudio(id: String) = audio.firstOrNull {
            it.label.equals(id, ignoreCase = true) || it == Fax && id.equals("wefax", ignoreCase = true)
        }
    }
}
