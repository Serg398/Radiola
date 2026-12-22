package com.example.sdr.sources.websdr

/** WFC4 predicts each bin from the same index in the preceding row or the preceding bin. */
internal class Wfc4Decoder(private val width: Int) : WaterfallRowDecoder {
    private var row = IntArray(width) { -100 }
    // Both headers use format 12. Keep independent predictors only until a
    // key row distinguishes them, then reuse the winner for the socket lifetime.
    private var alternate: IntArray? = IntArray(width) { -100 }
    private var hasRunFlag = false
    private var waitingForIntra = false
    private var decodedIntra = false
    // A dependent packet can rule out a predictor only for the current chain.
    private var classicReady = true
    private var flaggedReady = true
    var unsupportedHeader = false
        private set

    private enum class Result { VALID, TRUNCATED, INVALID }

    // Unlike palette rows, WFC4 restarts prediction on position metadata too.
    override fun onPositionChanged() = reset()

    override fun reset() {
        row.fill(-100)
        alternate?.fill(-100)
        waitingForIntra = false
        classicReady = true
        flaggedReady = true
        unsupportedHeader = false
    }

    override fun writeDb(levels: IntArray, dest: FloatArray, offset: Int) {
        for (i in levels.indices) dest[offset + i] = levels[i].toFloat()
    }

    override fun decode(data: ByteArray): IntArray? {
        val intra = data[0].toInt() < 0
        if (waitingForIntra && !intra) return null
        val candidate = alternate
        if (candidate == null) {
            waitingForIntra = tryDecode(data, intra, row, hasRunFlag) != Result.VALID
            return if (waitingForIntra) null else row
        }

        val classic = if (intra || classicReady) tryDecode(data, intra, row, false) else null
        val flagged = if (intra || flaggedReady) tryDecode(data, intra, candidate, true) else null
        classicReady = classic == Result.VALID
        flaggedReady = flagged == Result.VALID
        waitingForIntra = !classicReady && !flaggedReady
        if (intra) {
            // Truncation is not evidence of an unsupported format.
            unsupportedHeader = !decodedIntra && classic == Result.INVALID && flagged == Result.INVALID
            if (!waitingForIntra) decodedIntra = true
            if (classicReady != flaggedReady) {
                hasRunFlag = flaggedReady
                if (flaggedReady) row = candidate
                alternate = null
            }
        }
        return when {
            classicReady -> row
            flaggedReady -> candidate
            else -> null
        }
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
