package com.example.sdr.sources.websdr

/** RX-WebSDR format 12. Published rows are immutable and double as the next predictor. */
internal class Wfc4Decoder(private val width: Int) {
    private var previous: IntArray? = null

    fun reset() { previous = null }

    fun decode(data: ByteArray): IntArray {
        val bits = WebSdrBits(data)
        val intra = bits.read(1) != 0
        val k = bits.read(4)
        val reference = previous
        // Discard the predictor if decoding fails partway through the packet.
        previous = null
        val row = IntArray(width)
        var i = 0
        while (i < width) {
            val predicted = if (intra) {
                if (i == 0) -100 else row[i - 1]
            } else reference?.get(i) ?: -100
            if (bits.read(1) == 0) {
                val end = i + bits.runLength(width - i)
                if (intra || reference == null) row.fill(predicted, i, end)
                else reference.copyInto(row, i, i, end)
                i = end
            } else {
                val code = bits.rice(k)
                val delta = (code ushr 1) xor -(code and 1)
                val value = predicted + delta
                require(value in -200..100) { "Invalid WFC4 level" }
                row[i++] = value
            }
        }
        previous = row
        return row
    }

    private fun WebSdrBits.runLength(remaining: Int): Int {
        var leadingZeros = 0
        while (read(1) == 0) {
            leadingZeros++
            require(leadingZeros <= 10) { "Invalid WFC4 run" }
        }
        val length = (1 shl leadingZeros) or read(leadingZeros)
        require(length <= remaining) { "WFC4 run exceeds row" }
        return length
    }

    private fun WebSdrBits.rice(k: Int): Int {
        var quotient = 0
        while (read(1) != 0) {
            if (++quotient == 24) {
                require(read(1) == 0) { "Invalid WFC4 escape" }
                return (read(16) shl 16) or read(16)
            }
        }
        return (quotient shl k) or read(k)
    }
}
