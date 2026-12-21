package com.example.sdr

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.SessionDecoders
import com.example.sdr.decoders.dmr.DmrController
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.rtltcp.RtlTcpConnection
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import com.example.sdr.ui.receiver.ReceiverViewModel
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class DmrAndroidTest {
    @Test fun selectionFollowsIqSourceAndPreservesAnalogBandwidth() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[ReceiverViewModel::class.java]
                val p = model.presentation
                val source = model.online.source
                val page = model.online.page
                val mode = model.demodulationMode
                val bandwidth = (activity.application as RadiolaApplication).receiver.bandwidths[DemodulationMode.NFM]
                try {
                    model.online.selectSource(ReceiverSource.USB)
                    p.changeMode(DemodulationMode.NFM)
                    p.changeBandwidth(15000)
                    if (!DecoderSelection.DMR_ENABLED) {
                        for (input in listOf(ReceiverSource.USB, ReceiverSource.RTL_TCP)) {
                            model.online.selectSource(input)
                            val before = p.state
                            assertFalse(p.selectDecoder(DecoderSelection.Dmr))
                            assertFalse(p.dmrSelected)
                            assertEquals(before.mode, p.state.mode)
                            assertEquals(before.bandwidthHz, p.state.bandwidthHz)
                        }
                        return@onActivity
                    }
                    p.selectDecoder(DecoderSelection.Dmr)
                    assertTrue(p.dmrSelected)
                    assertEquals(12500, p.state.bandwidthHz)
                    p.changeMode(DemodulationMode.NFM)
                    assertFalse(p.dmrSelected)
                    assertEquals(15000, p.state.bandwidthHz)
                    model.online.selectSource(ReceiverSource.RTL_TCP)
                    p.selectDecoder(DecoderSelection.Dmr)
                    assertTrue(p.dmrSelected)
                    p.clearSelection()
                    model.online.selectSource(ReceiverSource.WEB_SDR)
                    p.selectDecoder(DecoderSelection.Dmr)
                    assertFalse(p.dmrSelected)
                } finally {
                    model.online.selectSource(ReceiverSource.USB)
                    p.changeMode(DemodulationMode.NFM)
                    p.changeBandwidth(bandwidth)
                    p.changeMode(mode)
                    model.online.selectSource(source)
                    model.online.selectPage(page)
                }
            }
        }
    }

    // Synthetic downlink, CC 10, idle, two alternating CACH slot numbers.
    // 2.88 MS/s and 4800 symbols/s. Deliberately offset the carrier by 700 Hz.
    private fun iq(): ByteArray {
        val bits = IntArray(288)
        fun field(index: Int, value: Long, size: Int) {
            repeat(size) { bits[index+it] = (value shr (size-it-1)).toInt() and 1 }
        }
        field(24+98, 0x2a4, 10)
        field(24+108, 0xdff57d75df5dL, 48)
        field(24+156, 0x03a, 10)
        val result = ByteArray(2*144*600*2)
        var pos = 0
        var phase = 0.0
        repeat(2) { slot ->
            for (i in intArrayOf(4,14,18,22)) bits[i] = slot
            for (i in bits.indices step 2) {
                val deviation = (1-2*bits[i]) * (1+2*bits[i+1]) * 648
                val delta = (700 + deviation) * 2 * Math.PI / 2_880_000
                repeat(600) {
                    phase += delta
                    result[pos++] = (127.5+40*cos(phase)).toInt().toByte()
                    result[pos++] = (127.5+40*sin(phase)).toInt().toByte()
                }
            }
        }
        return result
    }

    @Test fun rtlTcpIqDecodesBothSlotsAndResetsAfterTuning() {
        val dmr = DmrController()
        val hz = 461_674_000L
        val pair = iq()
        ServerSocket(0).use { server ->
            val stop = CountDownLatch(1)
            val producer = thread(name = "DmrTestSignal") {
                runCatching {
                    server.accept().use { socket ->
                        val output = socket.getOutputStream()
                        output.write(ByteBuffer.allocate(12).putInt(0x52544c30).putInt(6).putInt(29).array())
                        repeat(12) { output.write(pair) }
                        stop.await(4,TimeUnit.SECONDS)
                    }
                }
            }
            val link = RtlTcpConnection()
            try {
                SessionDecoders(onIqChanged = { mode, _ -> dmr.enable(mode == DecoderSelection.Dmr) }).use { decoders ->
                    NativeSdr.setDemodulation(DemodulationMode.NFM.nativeId)
                    decoders.select(DecoderSelection.Dmr)
                    decoders.tune(DemodulationMode.NFM, hz)
                    assertEquals(0, link.open(RtlTcpEndpoint("127.0.0.1", server.localPort),hz))
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                    while (dmr.snapshot(hz).frames < 18 && System.nanoTime() < deadline) Thread.sleep(20)
                    val info = dmr.snapshot(hz)
                    assertTrue("Missing DMR sync: $info", info.frames >= 18)
                    assertEquals(listOf(1,2), info.active.map { it.slot })
                    assertTrue(info.active.all { it.colorCode == 10 && it.type == 9 })
                    assertEquals(2, info.history.size)
                    assertEquals(-1, info.playing)
                    assertEquals(0, NativeSdr.setFrequency(hz+25000))
                    assertTrue(dmr.snapshot(hz+25000).history.isEmpty())
                    decoders.stop()
                    assertTrue(dmr.snapshot(hz).history.isEmpty())
                }
            } finally {
                stop.countDown()
                link.close()
                NativeSdr.stopStream()
                server.close()
                producer.join(3000)
            }
        }
    }
}
