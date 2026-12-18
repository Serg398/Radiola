package com.example.sdr

import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.SessionDecoders
import com.example.sdr.sources.rtltcp.RtlTcpConnection
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

class LoraAndroidTest {
    /** Run against scripts/lora_server.py via adb reverse, with -e loraPort <port>. */
    @Test fun receiveSimulatorPackets() {
        val port = InstrumentationRegistry.getArguments().getString("loraPort")?.toInt()
        assumeNotNull(port)
        val open = InstrumentationRegistry.getArguments().getString("loraOpen") == "true"
        val profiles = listOf(
            Triple(DecoderSelection.LoRa, 868100000L, if (open) "Radiola IQ" else null),
            Triple(DecoderSelection.MeshCore, 869618000L, if (open) "Open MeshCore" else null),
            Triple(DecoderSelection.Meshtastic, 869525000L, if (open) "Open Meshtastic" else null),
        )
        val link = RtlTcpConnection()
        try {
            SessionDecoders(onIqChanged = { _, p ->
                NativeSdr.selectLora(p?.sf ?: -1, p?.bandwidth ?: 0, p?.sync ?: 0)
            }).use { controls ->
                NativeSdr.setDemodulation(DemodulationMode.NFM.nativeId)
                assertEquals(0, link.open(RtlTcpEndpoint("127.0.0.1", port!!), profiles.first().second))
                for ((mode, hz, expected) in profiles) {
                    controls.select(mode)
                    controls.tune(DemodulationMode.NFM, hz)
                    assertEquals(0, NativeSdr.setFrequency(hz))
                    val startNs = NativeSdr.visualStats()[0]
                    val startBytes = NativeSdr.streamStats()[0]
                    val deadline = System.nanoTime() + 34000000000L
                    val target = if (expected != null) 2 else if (mode == DecoderSelection.LoRa) 6 else 13
                    while ((controls.loraHistory?.count ?: 0) < target && System.nanoTime() < deadline) {
                        Thread.sleep(40)
                    }
                    val result = requireNotNull(controls.loraHistory)
                    val count = result.count
                    assertTrue("$mode received $count of $target packets", count >= target)
                    if (expected != null) assertEquals(expected, result.messages.single().message.text)
                    else if (mode == DecoderSelection.LoRa) {
                        assertEquals((7..12).toSet(), result.packets.map { it.packet.sf }.toSet())
                        assertEquals(setOf(62500, 125000, 250000, 500000), result.packets.map { it.packet.bandwidth }.toSet())
                        assertEquals(setOf(1, 2, 3, 4), result.packets.map { it.packet.cr }.toSet())
                        assertEquals(2, result.packets.count { it.wan != null })
                    } else {
                        assertEquals("$mode messages", 7, result.messages.size)
                        assertEquals("$mode stations", 5, result.stations.size)
                        assertTrue(result.count > result.messages.size)
                        if (mode == DecoderSelection.Meshtastic) {
                            assertTrue(result.stations.values.all { it.name != null })
                            assertEquals(2, result.messages.map { it.message.channel }.distinct().size)
                        }
                    }
                    val ns = NativeSdr.visualStats()[0] - startNs
                    val bytes = NativeSdr.streamStats()[0] - startBytes
                    android.util.Log.i("LoRaTest", "$mode: $count packets, ${ns * 5.76 / bytes} ms per second of IQ")
                    if (mode == DecoderSelection.LoRa) {
                        NativeSdr.setMeterOnly(true)
                        try {
                            Thread.sleep(300)
                            val generation = NativeSdr.spectrumGeneration()
                            val prior = NativeSdr.streamStats()[0]
                            Thread.sleep(500)
                            assertTrue(NativeSdr.streamStats()[0] > prior)
                            assertTrue(NativeSdr.channelSignal() > -180f)
                            assertEquals(generation, NativeSdr.spectrumGeneration())
                        } finally {
                            NativeSdr.setMeterOnly(false)
                        }
                        val generation = NativeSdr.spectrumGeneration()
                        Thread.sleep(500)
                        assertTrue(NativeSdr.spectrumGeneration() > generation)
                    }
                    assertEquals(0, NativeSdr.setFrequency(hz + 500000))
                    controls.tune(DemodulationMode.NFM, hz + 500000)
                    assertEquals(0, controls.loraHistory?.count)
                    assertNull(NativeSdr.loraPacket(hz + 500000, 0))
                }
            }
        } finally {
            link.close()
            NativeSdr.stopStream()
        }
    }
}
