package com.example.sdr.decoders.lora

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object MeshtasticParser {
    // Meshtastic default PSK index 1 (Channels.h).
    private val longFastKey = channelKey("d4f1bb3a20290759f0bcffabcf4e6901")
    private val longFastChannel = ("LongFast".encodeToByteArray() + longFastKey)
        .fold(0) { a, b -> a xor b.toInt() }.toByte()

    fun parse(data: ByteArray): Message? {
        if (data.size <= 16) return null
        val header = ByteBuffer.wrap(data).order(LITTLE_ENDIAN)
        if (header.int != -1) return null // Exclude directed messages.
        val sender = header.int
        val id = header.int
        val packet = id.toUInt().toString(16).padStart(8, '0')
        val from = "!" + sender.toUInt().toString(16).padStart(8, '0')
        // An open channel has no encryption flag. Require a well-formed Data envelope.
        val clear = decodeData(data, 16, Channel.OPEN)
        val message = if (clear != null) clear else {
            if (data[13] != longFastChannel) return null
            val nonce = ByteBuffer.allocate(16).order(LITTLE_ENDIAN).putInt(id).putInt(0).putInt(sender).array()
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(longFastKey, "AES"), IvParameterSpec(nonce))
            decodeData(cipher.doFinal(data, 16, data.size - 16), 0, Channel.LONG_FAST) ?: return null
        }
        return message.copy(sender = from, identity = from + packet, packetId = packet)
    }

    private fun decodeData(data: ByteArray, offset: Int, channel: Channel): Message? {
        val fields = ProtoReader(data, offset)
        var port = 0
        var payload: ByteArray? = null
        while (fields.more) {
            when (val tag = fields.uint()) {
                8 -> port = fields.uint()
                18 -> payload = fields.bytes() ?: return null
                else -> if (!fields.skip(tag)) return null
            }
        }
        val body = payload ?: return null
        return when (port) {
            1 -> Message(channel, text = body.text() ?: return null)
            4 -> {
                val user = ProtoReader(body, 0)
                var name: String? = null
                while (user.more) {
                    when (val tag = user.uint()) {
                        18 -> name = user.bytes()?.text() ?: return null
                        else -> if (!user.skip(tag)) return null
                    }
                }
                Message(channel, nodeName = name?.takeIf { it.length <= 40 } ?: return null)
            }
            else -> null
        }
    }
}
