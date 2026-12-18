package com.example.sdr.decoders.lora

/** Structural hints only. A public sync word and PHY CRC do not authenticate a LoRaWAN MIC. */
internal data class LoraWan(val type: String, val address: String, val fields: String) {
    companion object {
        fun parse(sync: Int, bytes: ByteArray): LoraWan? {
            if (sync != 0x34 || bytes.size !in 12..255) return null
            fun octet(i: Int) = bytes[i].toInt() and 255
            fun le16(i: Int) = octet(i) or (octet(i + 1) shl 8)
            fun reversed(i: Int, size: Int) = (i + size - 1 downTo i).joinToString("") {
                octet(it).toString(16).padStart(2, '0')
            }
            val mhdr = octet(0)
            if (mhdr == 0 && bytes.size == 23) {
                return LoraWan("Join-request", "DevEUI ${reversed(9, 8)}",
                    "JoinEUI ${reversed(1, 8)} · DevNonce ${le16(17)}")
            }
            val type = when (mhdr) {
                0x40 -> "Unconfirmed ↑"
                0x80 -> "Confirmed ↑"
                0x60 -> "Unconfirmed ↓"
                0xa0 -> "Confirmed ↓"
                else -> return null
            }
            val options = octet(5) and 15
            val portIndex = 8 + options
            val remaining = bytes.size - 4 - portIndex
            if (remaining < 0 || remaining == 1) return null
            val port = if (remaining > 1) octet(portIndex) else null
            if (port == 0 && options != 0) return null
            val fields = "FCnt16 ${le16(6)}" + (port?.let { " · FPort $it" } ?: "")
            return LoraWan(type, "DevAddr ${reversed(1, 4)}", fields)
        }
    }
}
