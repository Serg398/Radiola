package com.example.sdr.sources.kiwi

import com.example.sdr.DemodulationMode
import com.example.sdr.receiver.ReceiverBand
import okio.ByteString
import java.util.Locale
import kotlin.math.roundToLong

internal object KiwiProtocol {
    class ExternalAccessDisabled : IllegalArgumentException()

    fun band(status: String, hasPassword: Boolean = false): ReceiverBand {
        val fields = status.lineSequence().associate { it.substringBefore('=') to it.substringAfter('=', "") }
        if (!hasPassword && fields["ext_api"]?.trim()?.toIntOrNull() == 0) throw ExternalAccessDisabled()
        require(fields["sdr_hw"]?.contains("KiwiSDR", ignoreCase = true) == true || fields.containsKey("rx_chans"))
        val offset = ((fields["freq_offset"]?.toDoubleOrNull() ?: 0.0) * 1000).roundToLong()
        val limits = fields["bands"].orEmpty()
        val low = limits.substringBefore('-').toLongOrNull() ?: 0L
        val high = limits.substringAfter('-').toLongOrNull() ?: 30_000_000L
        // With a transverter the advertised endpoints may already include its offset.
        val base = if (high > 32_000_000) 0L else offset
        val first = maxOf(offset, low + base)
        val last = high + base
        require(offset in 0..100_000_000_000L && last - first in 250..32_000_000)
        return ReceiverBand(0, "Kiwi SDR", first + (last - first) / 2, (last - first).toInt(),
            (offset + 7_100_000).coerceIn(first, last), 14, 6000, frequencyOffsetHz = offset)
    }

    fun bandwidthLimit(mode: DemodulationMode, band: ReceiverBand): Int =
        band.spanHz - if (mode == DemodulationMode.USB || mode == DemodulationMode.LSB) 150 else 0

    // A one-sided filter may fit the interval but extend past its edge at the midpoint.
    fun centeredWidth(band: ReceiverBand, mode: DemodulationMode, width: Int): Int {
        val available = when (mode) {
            DemodulationMode.USB -> band.highHz - band.centerHz - 150
            DemodulationMode.LSB -> band.centerHz - band.lowHz - 150
            else -> return width
        }
        return minOf(width, available.toInt().coerceAtLeast(100))
    }

    private fun filterLow(mode: DemodulationMode, width: Int): Int = when (mode) {
            DemodulationMode.USB -> 150
            DemodulationMode.LSB -> -150 - width
            DemodulationMode.CW -> 750 - width / 2
            else -> -width / 2
        }

    fun tune(mode: DemodulationMode, hz: Long, width: Int): String {
        val low = filterLow(mode, width)
        val dial = if (mode == DemodulationMode.CW) (hz - 750).coerceAtLeast(0) else hz
        return String.format(Locale.US, "SET mod=%s low_cut=%d high_cut=%d freq=%.3f",
            mode.name.lowercase(Locale.ROOT), low, low + width, dial / 1000.0)
    }

    private fun ByteString.u8(i: Int) = get(i).toInt() and 255
    fun signal(packet: ByteString) = (packet.u8(8) * 256 + packet.u8(9)) * .1f - 127f

    fun pcm(packet: ByteString): ShortArray? {
        // SND header includes flags, sequence number and a big-endian S-meter.
        if (packet.size !in 12..16394 || packet.size % 2 != 0 || packet.u8(3) and 0x18 != 0) return null
        val littleEndian = packet.u8(3) and 0x80 != 0
        val high = if (littleEndian) 11 else 10
        val low = if (littleEndian) 10 else 11
        return ShortArray((packet.size - 10) / 2) { i ->
            ((packet.u8(high + i * 2) shl 8) or packet.u8(low + i * 2)).toShort()
        }
    }

    fun start(packet: ByteString) = packet.u8(4) or (packet.u8(5) shl 8) or (packet.u8(6) shl 16) or (packet.u8(7) shl 24)
    fun zoom(packet: ByteString) = packet.u8(8) or (packet.u8(9) shl 8)
    fun bins(packet: ByteString, calibration: Int) = FloatArray(packet.size - 16) { packet.u8(16 + it) - 255f + calibration }
}
