package com.example.sdr.sources.websdr

import android.text.Html
import com.example.sdr.receiver.WaterfallFormat
import com.example.sdr.receiver.ReceiverBand

internal object WebSdrBandParser {
    private val nameField = Regex("""\bname\s*:\s*['"]""")

    private fun readName(chunk: String): String {
        val start = nameField.find(chunk)?.range?.last ?: return ""
        val quote = chunk[start]
        val text = StringBuilder()
        var i = start + 1
        while (i < chunk.length) {
            val ch = chunk[i++]
            if (ch == quote) return text.toString()
            if (ch == '\\' && i < chunk.length && (chunk[i] == quote || chunk[i] == '\\')) {
                text.append(chunk[i++])
            } else text.append(ch)
        }
        return ""
    }

    private fun bandName(chunk: String, index: Int): String {
        val raw = readName(chunk)
        val text = if ('<' in raw || '&' in raw) {
            Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT).toString()
        } else raw
        return text.trim().ifEmpty { "Band ${index + 1}" }
    }

    /** Read numeric band descriptors, without executing any server-supplied JavaScript. */
    fun parse(script: String): List<ReceiverBand> {
        val table = script.substringAfter("var bandinfo", "").substringBefore("var freqbands")
        val chunks = Regex("\\{\\s*centerfreq\\s*:").split(table).drop(1)
        val result = chunks.mapIndexed { index, chunk ->
            fun number(key: String, fallback: Double = Double.NaN) =
                Regex("\\b$key\\s*:\\s*([-+0-9.eE]+)").find(chunk)?.groupValues?.get(1)?.toDoubleOrNull() ?: fallback
            val center = chunk.substringBefore(',').trim().toDouble() * 1000
            val span = number("samplerate") * 1000
            val vfo = number("vfo", center / 1000) * 1000
            require(center.isFinite() && center >= 0 && span.isFinite() && span in 100.0..2_000_000_000.0)
            ReceiverBand(index, bandName(chunk, index),
                center.toLong(), span.toInt(), vfo.toLong(), number("maxzoom", 0.0).toInt().coerceIn(0, 20),
                (number("maxlinbw", 12.0) * 1000).takeIf { it.isFinite() }?.toInt()?.coerceIn(1000, 100_000) ?: 12_000,
                waterfallFormat = WaterfallFormat.fromBandInfo(number("wf")))
        }
        require(result.isNotEmpty()) { "No WebSDR tuner bands found" }
        return result
    }
}
