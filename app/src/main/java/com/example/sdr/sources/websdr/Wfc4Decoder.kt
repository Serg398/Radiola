package com.example.sdr.sources.websdr

/** WFC4 predicts each bin from the same index in the preceding row or the preceding bin. */
internal class Wfc4Decoder(private val width: Int) : WaterfallRowDecoder {
    private val row = IntArray(width) { -100 }
    private var waitingForIntra = false

    // Unlike palette rows, WFC4 restarts prediction on position metadata too.
    override fun onPositionChanged() = reset()

    override fun reset() {
        row.fill(-100)
        waitingForIntra = false
    }

    override fun writeDb(levels: IntArray, dest: FloatArray, offset: Int) {
        for (i in levels.indices) dest[offset + i] = levels[i].toFloat()
    }

    override fun decode(data: ByteArray): IntArray? {
        val bits = WebSdrBits(data)
        val intra = bits.read(1) != 0
        if (waitingForIntra && !intra) return null
        return try {
            decodeRow(bits, intra)
            waitingForIntra = false
            row
        } catch (_: IllegalArgumentException) {
            // A partial predictor cannot decode deltas. Keep the socket until an
            // independent row or a position reset arrives. The session guards stalls.
            waitingForIntra = true
            null
        }
    }

    private fun decodeRow(bits: WebSdrBits, intra: Boolean) {
        val k = bits.read(4)
        var i = 0
        while (i < width) {
            val predicted = when {
                !intra -> row[i]
                i == 0 -> -100
                else -> row[i - 1]
            }
            if (bits.read(1) == 0) {
                val end = i + bits.runLength(width - i)
                // Inter runs already contain the previous levels.
                if (intra) row.fill(predicted, i, end)
                i = end
            } else {
                val code = bits.rice(k)
                val delta = (code ushr 1) xor -(code and 1)
                val value = predicted + delta
                require(value in -200..100) { "Invalid WFC4 level" }
                row[i++] = value
            }
        }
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
