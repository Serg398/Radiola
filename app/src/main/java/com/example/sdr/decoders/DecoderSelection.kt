package com.example.sdr.decoders

import com.example.sdr.DemodulationMode
import com.example.sdr.decoders.ftx.FtxMode
import com.example.sdr.receiver.ReceiverSource

internal enum class DecoderInput { AUDIO, IQ }

/** CW stays a modulation with its own optional decoder. */
internal enum class DecoderSelection(
    val label: String,
    val input: DecoderInput,
    val transports: List<DemodulationMode>,
    val ftx: FtxMode? = null,
) {
    None("", DecoderInput.AUDIO, emptyList()),
    Ft8("FT8", DecoderInput.AUDIO, listOf(DemodulationMode.USB), FtxMode.FT8),
    Ft4("FT4", DecoderInput.AUDIO, listOf(DemodulationMode.USB), FtxMode.FT4),
    Fax("FAX", DecoderInput.AUDIO, listOf(DemodulationMode.USB)),
    Sstv("SSTV", DecoderInput.AUDIO, listOf(DemodulationMode.USB, DemodulationMode.LSB, DemodulationMode.NFM)),
    Dmr("DMR", DecoderInput.IQ, listOf(DemodulationMode.NFM));

    fun transport(current: DemodulationMode, available: Set<DemodulationMode>?): DemodulationMode? {
        fun supported(mode: DemodulationMode) = available == null || mode in available
        return current.takeIf { it in transports && supported(it) } ?: transports.firstOrNull(::supported)
    }

    // DMR owns its fixed NFM filter. Preserve the user's normal NFM setting.
    fun bandwidth(mode: DemodulationMode): Int? = when {
        input == DecoderInput.IQ -> null
        mode == DemodulationMode.NFM -> 12000
        else -> 3000
    }

    companion object {
        private val all = entries.filterNot { it == None }
        private val audio = all.filter { it.input == DecoderInput.AUDIO }

        fun forSource(source: ReceiverSource) = when (source) {
            ReceiverSource.WEB_SDR, ReceiverSource.OPEN_WEB_RX -> audio
            ReceiverSource.USB, ReceiverSource.RTL_TCP -> all
        }

        fun fromFtx(mode: FtxMode) = audio.first { it.ftx == mode }

        fun legacyAudio(id: String) = audio.firstOrNull {
            it.label.equals(id, ignoreCase = true) || it == Fax && id.equals("wefax", ignoreCase = true)
        }
    }
}
