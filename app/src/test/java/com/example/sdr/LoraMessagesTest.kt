package com.example.sdr

import com.example.sdr.decoders.DecoderSelection.*
import com.example.sdr.decoders.lora.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.junit.Assert.*
import org.junit.Test

class LoraMessagesTest {
    private fun String.bytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val core = "1500116d96242ba02b00877744c9082df2bd5eaa06aab212568659ab335ef9b341ea7260aeed013664fb167912bb491597bc56ecad".bytes()
    private val mesh = "ffffffff785634124030201063080000c0c99ee0fbd590af93ae5476822a5a000fd392d7c4dd1b26fce2a8".bytes()
    private val node = "ffffffff78563412413020106308000093e84272642d453f742810c56ab233b9068a7828e57eebd9f4".bytes()
    private fun packet(index: Int, data: ByteArray) = LoraPacket(ByteBuffer.allocate(16 + data.size)
        .order(LITTLE_ENDIAN).putInt(index).put(1).putLong(index * 1000L).put(7).put(2).put(18).put(data).array())

    @Test fun openPacketsUseNoKey() {
        val raw = byteArrayOf(0x3e, 0) + "Open MeshCore".encodeToByteArray()
        val open = "ffffffff7856341240302010633400000801120f4f70656e204d657368746173746963".bytes()
        assertEquals("Open MeshCore", LoraMessages.parse(MeshCore, raw)?.text)
        assertEquals("Open Meshtastic", LoraMessages.parse(Meshtastic, open)?.text)
        assertEquals("Radiola IQ", LoraMessages.parse(LoRa, "Radiola IQ".encodeToByteArray())?.text)
        raw[0] = 0x15
        assertNull(LoraMessages.parse(MeshCore, raw))
        assertNull(LoraMessages.parse(Meshtastic, open + 0.toByte()))
        for (n in open.indices) assertNull(LoraMessages.parse(Meshtastic, open.copyOf(n)))
        open[17] = 3
        assertNull(LoraMessages.parse(Meshtastic, open))
    }

    @Test fun publicChannelsAndNames() {
        val group = requireNotNull(LoraMessages.parse(MeshCore, core))
        assertEquals(Channel.PUBLIC, group.channel)
        assertEquals("Анна", group.sender)
        assertEquals("Кто на связи?", group.text)
        val decoded = requireNotNull(LoraMessages.parse(Meshtastic, mesh))
        assertEquals(Channel.LONG_FAST, decoded.channel)
        assertEquals("Кто на связи?", decoded.text)
        assertEquals("!12345678", decoded.sender)
        assertEquals("Анна", LoraMessages.parse(Meshtastic, node)?.nodeName)
    }

    @Test fun noPrivateMessagesUnknownKeysOrMalformedPackets() {
        val direct = mesh.copyOf()
        direct[0] = 0x12
        assertNull(LoraMessages.parse(Meshtastic, direct))
        assertNull(LoraMessages.parse(MeshCore, "1500bef717d619f3d02545d6d4921565275a61fd4fd2568a7788909a658bd21b45d5bf7af1".bytes()))
        assertNull(LoraMessages.parse(Meshtastic, "ffffffff7856341240302010635c0000ff64b5e9ae40a7efe444bf".bytes()))
        core[3]++
        mesh[13]++
        for (n in 0..core.size) assertNull(LoraMessages.parse(MeshCore, core.copyOf(n)))
        for (n in 0..mesh.size) assertNull(LoraMessages.parse(Meshtastic, mesh.copyOf(n)))
        core[1] = -1
        assertNull(LoraMessages.parse(MeshCore, core))
    }

    @Test fun relayChangesRouteButDoesNotDuplicateChat() {
        val a = LoraHistory(MeshCore)
        a.accept(packet(1, core))
        a.accept(packet(2, byteArrayOf(0x15, 1, 0x71) + core.copyOfRange(2, core.size)))
        assertEquals(2, a.snapshot().packets.size)
        assertEquals(1, a.snapshot().messages.size)
        val b = LoraHistory(Meshtastic)
        b.accept(packet(1, mesh))
        mesh[12]--
        b.accept(packet(2, mesh))
        b.accept(packet(3, node))
        val log = b.snapshot()
        assertEquals(3, log.count)
        assertEquals(1, log.messages.size)
        assertEquals("Анна", log.stations["!12345678"]?.name)
    }

    @Test fun boundedHistory() {
        val history = LoraHistory(LoRa)
        repeat(120) { history.accept(packet(it + 1, "message $it".encodeToByteArray())) }
        val log = history.snapshot()
        assertEquals(120, log.count)
        assertEquals(100, log.messages.size)
        assertEquals(100, log.packets.size)
        assertEquals("message 119", log.messages.first().message.text)
    }

    @Test fun workerKeepsReadingWithoutUiAcrossMultipleNativeBatches() {
        val consumed = java.util.concurrent.CountDownLatch(1)
        LoraDecodeWorker(LoRa, 868100000L) { _, cursor ->
            if (cursor >= 300) {
                consumed.countDown()
                null
            } else {
                ByteBuffer.allocate(17).order(LITTLE_ENDIAN).putInt(cursor + 1)
                    .put(1).putLong(0).put(7).put(2).put(18).put(65).array()
            }
        }.use { worker ->
            assertTrue(consumed.await(5, java.util.concurrent.TimeUnit.SECONDS))
            // The last completed batch is already visible before the next publish.
            assertTrue(worker.history.count >= 256)
            assertEquals(100, worker.history.packets.size)
            assertEquals(1, worker.history.messages.size)
        }
    }
}
