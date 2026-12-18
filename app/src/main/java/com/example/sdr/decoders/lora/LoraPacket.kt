package com.example.sdr.decoders.lora

import com.example.sdr.decoders.DecoderSelection
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal class LoraPacket(raw: ByteArray) {
    val count: Int
    val cr: Int
    val sf: Int
    val bandwidth: Int
    val sync: Int
    val timeMs: Long
    val payload: ByteArray
    init {
        val data = ByteBuffer.wrap(raw).order(LITTLE_ENDIAN)
        count = data.int
        cr = data.get().toInt()
        timeMs = data.long
        sf = data.get().toInt()
        bandwidth = data.get().toInt() * 62500
        sync = data.get().toInt() and 255
        payload = raw.copyOfRange(data.position(), raw.size)
    }
}

internal enum class Channel { PUBLIC, LONG_FAST, OPEN, RAW, LORA }

internal data class Message(
    val channel: Channel,
    val text: String? = null,
    val sender: String? = null,
    val nodeName: String? = null,
    val identity: String? = null,
    val packetId: String? = null,
    val hops: Int? = null,
)

internal object LoraMessages {
    private fun key(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    // Published MeshCore Public (FAQ 5.6) and Meshtastic default PSK index 1 (Channels.h).
    private val publicKey = key("8b3387e9c5cdea6ac9e5edbaa115cd72")
    private val longFastKey = key("d4f1bb3a20290759f0bcffabcf4e6901")
    private val coreChannel = MessageDigest.getInstance("SHA-256").digest(publicKey)[0]
    private val longFastChannel = ("LongFast".encodeToByteArray() + longFastKey)
        .fold(0) { a, b -> a xor b.toInt() }.toByte()

    private fun ByteArray.text(): String? = decodeToString().takeIf { s ->
        s.isNotBlank() && s.none { it == '\uFFFD' || it.isISOControl() && it !in "\r\n\t" }
    }

    fun parse(mode: DecoderSelection, data: ByteArray): Message? = when (mode) {
        DecoderSelection.MeshCore -> core(data)
        DecoderSelection.Meshtastic -> mesh(data)
        DecoderSelection.LoRa -> Message(Channel.LORA, data.text())
        else -> null
    }

    private fun core(data: ByteArray): Message? {
        if (data.size < 3) return null
        if (data[0].toInt() == 0x3e && data[1].toInt() == 0) {
            return data.copyOfRange(2, data.size).text()?.let { Message(Channel.RAW, it) }
        }
        // Only version 0 flood group text. Relays change the path, not the ciphertext.
        if (data[0].toInt() != 0x15) return null
        val path = data[1].toInt() and 255
        val hops = path and 63
        val start = 2 + hops * (1 + (path shr 6))
        val length = data.size - start - 3
        if (path >= 192 || length <= 0 || length % 16 != 0 || data[start] != coreChannel) return null
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(publicKey, "HmacSHA256"))
        mac.update(data, start + 3, length)
        val tag = mac.doFinal()
        if (tag[0] != data[start + 1] || tag[1] != data[start + 2]) return null
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(publicKey, "AES"))
        val plain = cipher.doFinal(data, start + 3, length)
        if ((plain[4].toInt() and 3) != 0) return null
        val end = plain.indexOfLast { it.toInt() != 0 } + 1
        if (end <= 5) return null
        val content = plain.copyOfRange(5, end).text() ?: return null
        val split = content.indexOf(": ")
        val sender = if (split in 1..32) content.take(split) else null
        val body = if (sender == null) content else content.substring(split + 2)
        if (body.isBlank()) return null
        val timestamp = ByteBuffer.wrap(plain).order(LITTLE_ENDIAN).int
        return Message(Channel.PUBLIC, body, sender, identity = "$timestamp/$content", hops = hops)
    }

    private fun mesh(data: ByteArray): Message? {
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
        val fields = Proto(data, offset)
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
                val user = Proto(body, 0)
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

    // Small bounded reader for Data and User. Skip optional metadata without copying it.
    private class Proto(val data: ByteArray, var pos: Int) {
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

    fun hex(data: ByteArray) = data.joinToString(" ") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}
