package com.example.sdr.decoders.lora

import com.example.sdr.decoders.DecoderSelection
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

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

internal fun channelKey(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

internal fun ByteArray.text(): String? = decodeToString().takeIf { s ->
    s.isNotBlank() && s.none { it == '\uFFFD' || it.isISOControl() && it !in "\r\n\t" }
}

internal object LoraMessages {
    fun parse(mode: DecoderSelection, data: ByteArray): Message? = when (mode) {
        DecoderSelection.MeshCore -> MeshCoreParser.parse(data)
        DecoderSelection.Meshtastic -> MeshtasticParser.parse(data)
        DecoderSelection.LoRa -> Message(Channel.LORA, data.text())
        else -> null
    }

    fun hex(data: ByteArray) = data.joinToString(" ") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}
