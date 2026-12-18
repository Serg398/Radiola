package com.example.sdr.decoders.lora

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object MeshCoreParser {
    // Published MeshCore Public key (FAQ 5.6).
    private val publicKey = channelKey("8b3387e9c5cdea6ac9e5edbaa115cd72")
    private val coreChannel = MessageDigest.getInstance("SHA-256").digest(publicKey)[0]

    fun parse(data: ByteArray): Message? {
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
}
