package com.example.sdr.decoders.lora

// Small bounded reader for Data and User. Skip optional metadata without copying it.
internal class ProtoReader(private val data: ByteArray, private var pos: Int) {
    val more get() = pos < data.size
    fun uint(): Int {
        var value = 0
        for (shift in 0..28 step 7) {
            if (!more) return -1
            val b = data[pos++].toInt() and 255
            if (shift == 28 && b > 7) return -1
            value = value or ((b and 127) shl shift)
            if (b < 128) return value
        }
        return -1
    }
    fun bytes(): ByteArray? {
        val size = uint()
        if (size !in 0..data.size - pos) return null
        val start = pos
        pos += size
        return data.copyOfRange(start, pos)
    }
    fun skip(tag: Int): Boolean {
        if (tag < 8) return false
        val length = when (tag and 7) {
            0 -> return uint() >= 0
            1 -> 8
            2 -> uint()
            5 -> 4
            else -> return false
        }
        if (length !in 0..data.size - pos) return false
        pos += length
        return true
    }
}
