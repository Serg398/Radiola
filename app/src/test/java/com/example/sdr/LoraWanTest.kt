package com.example.sdr

import com.example.sdr.decoders.lora.LoraWan
import org.junit.Assert.*
import org.junit.Test

class LoraWanTest {
    private fun String.bytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun readOnlyPublicHeader() {
        val frame = "400403020102341201020aff12345678".bytes()
        val info = requireNotNull(LoraWan.parse(0x34, frame))
        assertEquals("DevAddr 01020304", info.address)
        assertEquals("FCnt16 4660 · FPort 10", info.fields)
        assertNull(LoraWan.parse(0x12, frame))
        for (n in 0..13) assertNull(LoraWan.parse(0x34, frame.copyOf(n)))
        frame[5] = 15
        assertNull(LoraWan.parse(0x34, frame))
    }

    @Test fun joinRequestRequiresCorrectLengthAndVersion() {
        val join = ByteArray(23) { it.toByte() }
        assertEquals("DevEUI 100f0e0d0c0b0a09", LoraWan.parse(0x34, join)?.address)
        assertNull(LoraWan.parse(0x34, join.copyOf(22)))
        join[0] = 1
        assertNull(LoraWan.parse(0x34, join))
    }
}
