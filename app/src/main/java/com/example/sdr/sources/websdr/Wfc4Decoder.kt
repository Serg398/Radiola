package com.example.sdr.sources.websdr

/** WFC4 predicts each bin from the same index in the preceding row or the preceding bin. */
internal class Wfc4Decoder(private val width: Int) : WaterfallRowDecoder {
    private var row = IntArray(width) { -100 }
    // Both headers use format 12. Keep independent predictors only until a
    // packet distinguishes them, then reuse the winner for the socket lifetime.
    private var alternate: IntArray? = IntArray(width) { -100 }
    private var hasRunFlag = false
    private var waitingForIntra = false
    private var decodedRow = false
    var unsupportedHeader = false
        private set

    private enum class Result { VALID, TRUNCATED, INVALID }

    // Unlike palette rows, WFC4 restarts prediction on position metadata too.
    override fun onPositionChanged() = reset()

    override fun reset() {
        row.fill(-100)
        alternate?.fill(-100)
        waitingForIntra = false
    }

    override fun writeDb(levels: IntArray, dest: FloatArray, offset: Int) {
        for (i in levels.indices) dest[offset + i] = levels[i].toFloat()
    }

    override fun decode(data: ByteArray): IntArray? {
        val intra = data[0].toInt() < 0
        if (waitingForIntra && !intra) return null
        val result = tryDecode(data, intra, row, hasRunFlag)
        val valid = result == Result.VALID
        val candidate = alternate
        if (candidate != null) {
            val flagged = tryDecode(data, intra, candidate, true)
            val flaggedValid = flagged == Result.VALID
            // A short packet may still belong to either supported layout.
            unsupportedHeader = !decodedRow && intra && result == Result.INVALID && flagged == Result.INVALID
            if (valid != flaggedValid) {
                hasRunFlag = flaggedValid
                if (flaggedValid) row = candidate
                alternate = null
            }
            waitingForIntra = !valid && !flaggedValid
        } else {
            waitingForIntra = !valid
        }
        if (!waitingForIntra) decodedRow = true
        // Prefer classic rows while ambiguous. After corruption, only an
        // independent row or position reset can restore the predictor.
        return if (waitingForIntra) null else row
    }

    private fun tryDecode(data: ByteArray, intra: Boolean, row: IntArray, flagged: Boolean): Result = try {
        val bits = WebSdrBits(data, position = 1)
        val k = bits.read(4)
        val runs = !flagged || bits.read(1) != 0
        var i = 0
        while (i < width) {
            val predicted = when {
                !intra -> row[i]
                i == 0 -> -100
                else -> row[i - 1]
            }
            if (runs && bits.read(1) == 0) {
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
        // Padding in the final byte can be nonzero.
        if (data.size * 8 - bits.position < 8) Result.VALID else Result.INVALID
    } catch (_: WebSdrBits.Truncated) {
        Result.TRUNCATED
    } catch (_: IllegalArgumentException) {
        Result.INVALID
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
