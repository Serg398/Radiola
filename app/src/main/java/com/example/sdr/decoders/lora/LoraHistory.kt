package com.example.sdr.decoders.lora

import com.example.sdr.decoders.DecoderSelection
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class Reception(val packet: LoraPacket, val message: Message, val time: String,
    val wan: LoraWan? = null)
internal data class Station(val id: String, val name: String?, val time: String)
internal data class History(
    val count: Int = 0,
    val messages: List<Reception> = emptyList(),
    val packets: List<Reception> = emptyList(),
    val stations: Map<String, Station> = emptyMap(),
)

/** Per tuning session. Only public, readable traffic enters the view. */
internal class LoraHistory(private val mode: DecoderSelection) {
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    private val packets = ArrayDeque<Reception>()
    private val messages = ArrayDeque<Reception>()
    private val stations = linkedMapOf<String, Station>()
    private val seen = linkedSetOf<String>()
    var cursor = 0
        private set
    var count = 0
        private set
    private var last = History()
    private var messagesChanged = false
    private var stationsChanged = false

    fun accept(packet: LoraPacket) {
        cursor = packet.count
        val msg = LoraMessages.parse(mode, packet.payload) ?: return
        count++
        val time = clock.format(Instant.ofEpochMilli(packet.timeMs))
        val wan = if (mode == DecoderSelection.LoRa) LoraWan.parse(packet.sync, packet.payload) else null
        val row = Reception(packet, msg, time, wan)
        packets.addFirst(row)
        if (packets.size > 100) packets.removeLast()
        msg.sender?.let { id ->
            stationsChanged = true
            val prior = stations.remove(id)
            stations[id] = Station(id, msg.nodeName ?: prior?.name, time)
            if (stations.size > 100) stations.remove(stations.keys.first())
        }
        if (msg.text == null) return
        // LoRa and RAW_CUSTOM have no message ID. Collapse identical consecutive beacons only.
        if (msg.identity == null) {
            if (messages.firstOrNull()?.packet?.payload?.contentEquals(packet.payload) == true) return
        } else {
            if (!seen.add(msg.identity)) return
            if (seen.size > 256) seen.remove(seen.first())
        }
        messagesChanged = true
        messages.addFirst(row)
        if (messages.size > 100) messages.removeLast()
    }

    fun snapshot(): History {
        if (last.count != count) {
            last = History(count,
                if (messagesChanged) messages.toList() else last.messages,
                packets.toList(),
                if (stationsChanged) stations.toMap() else last.stations)
            messagesChanged = false
            stationsChanged = false
        }
        return last
    }
}
