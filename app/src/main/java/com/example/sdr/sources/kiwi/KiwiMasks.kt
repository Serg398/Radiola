package com.example.sdr.sources.kiwi

import com.example.sdr.receiver.FrequencyAxis
import com.example.sdr.receiver.ReceiverBand
import org.json.JSONArray
import java.util.Locale
import kotlin.math.roundToLong

/** Kiwi stored DX database. The marker carrier includes the display offset (o). */
internal object KiwiMasks {
    private const val TYPE = 0x1f0
    private const val MASKED = 0xf0
    // Kiwi rx/mode.h: offsets and fallback half widths indexed by DX mode.
    private val offset = intArrayOf(0, 0, 1500, -1500, 0, 0, 0, 0, 0, 1350, -1350, 0, 0, 0, 0, 0, 0, 0)
    private val half = intArrayOf(4900, 2500, 1200, 1200, 200, 30, 6000, 5000, 5000, 1050, 1050,
        4900, 4900, 4900, 4900, 4900, 3000, 6000)

    fun query(band: ReceiverBand) = String.format(Locale.US,
        "SET MARKER db=0 min=%.3f max=%.3f zoom=0 width=1024 eibi_types_mask=0xffffffff filter_tod=0 anti_clutter=0",
        band.lowHz / 1000.0, band.highHz / 1000.0)

    fun parse(band: ReceiverBand, json: String): FrequencyAxis? {
        val markers = JSONArray(json)
        if (markers.optJSONObject(0)?.optInt("t") != 4) return null
        val masks = mutableListOf<LongRange>()
        for (i in 1 until markers.length()) {
            val item = markers.getJSONObject(i)
            val flags = item.optInt("fl")
            if (flags and TYPE != MASKED) continue
            val mode = (flags and 15) or ((flags ushr 14) and 16)
            if (mode !in offset.indices) continue
            val carrier = (item.getDouble("f") * 1000).roundToLong() - item.optInt("o")
            if (!band.contains(carrier)) continue
            val center = carrier + offset[mode]
            val lo = item.optInt("lo").takeIf { it != 0 } ?: -half[mode]
            val hi = item.optInt("hi").takeIf { it != 0 } ?: half[mode]
            if (lo <= hi) masks.add((center + lo)..(center + hi))
        }
        return FrequencyAxis.create(band, masks)
    }
}
