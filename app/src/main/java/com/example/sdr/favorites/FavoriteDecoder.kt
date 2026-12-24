package com.example.sdr.favorites

import com.example.sdr.decoders.DecoderControls
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.FaxFormat
import com.example.sdr.decoders.LoraProfile
import com.example.sdr.decoders.SstvControls
import org.json.JSONObject

/** Keep the identifier even if this build cannot run the saved decoder. */
internal data class FavoriteDecoder(
    val id: String,
    val fax: FaxFormat? = null,
    val sstvMode: String? = null,
    val lora: LoraProfile? = null,
    private val unknownPayload: String? = null,
) {
    val selection = DecoderSelection.entries.firstOrNull { it.name == id }

    fun configure(controls: DecoderControls) {
        fax?.let { if (controls.fax.selectedFormat != it) controls.fax.format(it.lpm, it.ioc) }
        sstvMode?.let { controls.sstv.selectMode(it) }
        lora?.let(controls::configureLora)
    }

    fun toJson() = unknownPayload?.let { JSONObject(it) } ?: JSONObject().apply {
        put("id", id)
        fax?.let { put("lpm", it.lpm).put("ioc", it.ioc) }
        put("sstvMode", sstvMode)
        lora?.let { put("sf", it.sf).put("bandwidth", it.bandwidth).put("sync", it.sync) }
    }

    companion object {
        fun capture(decoder: DecoderSelection, controls: DecoderControls): FavoriteDecoder? = when (decoder) {
            DecoderSelection.None -> null
            DecoderSelection.Fax -> FavoriteDecoder(decoder.name, fax = controls.fax.selectedFormat)
            DecoderSelection.Sstv -> FavoriteDecoder(decoder.name, sstvMode = controls.sstv.selectedMode)
            DecoderSelection.LoRa -> FavoriteDecoder(decoder.name, lora = controls.loraProfile)
            else -> FavoriteDecoder(decoder.name)
        }

        fun read(station: JSONObject): FavoriteDecoder? {
            val data = station.optJSONObject("decoder")
            val id = data?.optString("id")?.takeIf { it.isNotBlank() }
                ?: DecoderSelection.legacyAudio(station.optString("ftx"))?.name
                ?: DecoderSelection.legacyAudio(station.optString("serverMode"))?.name
                ?: return null
            return when (id) {
                DecoderSelection.Fax.name -> {
                    val format = FaxFormat(data?.optInt("lpm") ?: 0, data?.optInt("ioc") ?: 0)
                    FavoriteDecoder(id, fax = if (format.valid) format else FaxFormat())
                }
                DecoderSelection.Sstv.name -> FavoriteDecoder(id, sstvMode =
                    data?.optString("sstvMode")?.takeIf { it in SstvControls.MODES } ?: SstvControls.AUTO)
                DecoderSelection.LoRa.name -> {
                    val sf = data?.optInt("sf") ?: 0
                    val width = data?.optInt("bandwidth") ?: 0
                    val sync = data?.optInt("sync", -1) ?: -1
                    FavoriteDecoder(id, lora = LoraProfile(
                        if (sf in LoraProfile.factors) sf else 0,
                        if (width in LoraProfile.widths) width else 0,
                        if (sync in 0..255) sync else -1))
                }
                else -> if (DecoderSelection.entries.any { it.name == id }) FavoriteDecoder(id)
                    else FavoriteDecoder(id, unknownPayload = data?.toString())
            }
        }
    }
}
