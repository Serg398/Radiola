package com.example.sdr.sources.rtltcp

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class RtlTcpHeader(val tunerType: Int, val gainCount: Int) {
    companion object {
        fun parse(bytes: ByteArray): RtlTcpHeader {
            require(bytes.size == 12 && bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(82, 84, 76, 48))) { "Invalid RTL-TCP server header" }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            val type = buffer.getInt(4); val count = buffer.getInt(8)
            require(type in 0..255 && count in 0..256) { "Invalid RTL-TCP tuner information" }
            return RtlTcpHeader(type, count)
        }
    }
}
