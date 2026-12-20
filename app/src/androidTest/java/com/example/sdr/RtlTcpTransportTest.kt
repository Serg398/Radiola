package com.example.sdr

import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.sources.rtltcp.RtlTcpConnection
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.concurrent.*
import kotlin.concurrent.thread

class RtlTcpTransportTest {
    private fun usbToneServer(server: ServerSocket, amplitude: Int, dropAtGain: Int? = null) = thread {
        runCatching {
            server.accept().use { socket ->
                val out = socket.getOutputStream()
                out.write(ByteBuffer.allocate(12).putInt(0x52544c30).putInt(6).putInt(29).array())
                val input = java.io.DataInputStream(socket.getInputStream())
                fun tone(amplitude: Int) = ByteArray(2 * 16320) { index ->
                    val phase = -2 * Math.PI * (index / 2) / 320
                    val wave = if (index % 2 == 0) kotlin.math.cos(phase) else kotlin.math.sin(phase)
                    (128 + amplitude * wave).toInt().toByte()
                }
                // -9 kHz relative to the LO gives 1 kHz USB at -10 kHz.
                val strong = tone(amplitude)
                val weak = tone(1)
                var block = strong
                repeat(400) {
                    while (input.available() >= 5) {
                        val command = input.readUnsignedByte()
                        val value = input.readInt()
                        if (command == 4 && value == dropAtGain) block = weak
                    }
                    out.write(block)
                    Thread.sleep(6)
                }
            }
        }
    }

    @Test fun manualGainDropRecoversWithoutRetuning() {
        ServerSocket(0).use { server ->
            val producer = usbToneServer(server, amplitude = 40, dropAtGain = 77)
            val connection = RtlTcpConnection()
            try {
                NativeSdr.setDemodulation(DemodulationMode.USB.nativeId)
                NativeSdr.setGainControls(false, 402, true, false)
                NativeSdr.setSquelch(false, -90f)
                assertEquals(0, connection.open(RtlTcpEndpoint("127.0.0.1", server.localPort), 14_100_000))
                val stereo = ShortArray(1920)
                val mono = ShortArray(960)
                var frames = 0
                var weakFrames = 0
                var reduced = false
                val deadline = System.nanoTime() + 5_000_000_000
                while (System.nanoTime() < deadline) {
                    val n = NativeSdr.readAudio(stereo, mono) / 2
                    if (n == 0) { Thread.sleep(2); continue }
                    var raw = 0
                    var peak = 0
                    for (i in 0 until n) {
                        raw = maxOf(raw, kotlin.math.abs(mono[i].toInt()))
                        peak = maxOf(peak, kotlin.math.abs(stereo[2*i].toInt()))
                    }
                    frames += n
                    if (!reduced && frames >= 24_000) {
                        assertTrue(raw > 9000)
                        assertEquals(0, NativeSdr.setGainControls(false, 77, true, false))
                        reduced = true
                    } else if (reduced && raw in 100..500) {
                        weakFrames += n
                        if (peak >= 5800) {
                            assertTrue("Recovery took $weakFrames frames", weakFrames <= 14400)
                            assertEquals(1L, NativeSdr.streamStats()[8])
                            android.util.Log.i("GainRecovery", "weakFrames=$weakFrames peak=$peak")
                            return
                        }
                    }
                }
                fail("No recovery after $weakFrames weak frames")
            } finally {
                NativeSdr.cancelTcpStream()
                NativeSdr.stopStream()
                connection.close()
                producer.join(3000)
            }
        }
    }

    @Test fun decoderPcmStaysAlignedAcrossQueueWrapAndPlaybackGainChanges() {
        ServerSocket(0).use { server ->
            val producer = usbToneServer(server, amplitude = 4)
            val connection = RtlTcpConnection()
            try {
                NativeSdr.setDemodulation(DemodulationMode.USB.nativeId)
                NativeSdr.setGainControls(false, 157, false, false)
                NativeSdr.setSquelch(false, -90f)
                assertEquals(0, connection.open(RtlTcpEndpoint("127.0.0.1", server.localPort), 14_100_000))
                val stereo = ShortArray(1920)
                val mono = ShortArray(487)
                val deadline = System.nanoTime() + 5_000_000_000
                var frames = 0
                var gainEnabled = false
                var rawPeak = 0
                var playbackPeak = 0
                while (frames < 60_000 && System.nanoTime() < deadline) {
                    val samples = NativeSdr.readAudio(stereo, mono)
                    if (samples == 0) { Thread.sleep(2); continue }
                    assertTrue(samples % 2 == 0 && samples <= mono.size * 2)
                    for (i in 0 until samples / 2) {
                        assertEquals(stereo[i * 2], stereo[i * 2 + 1])
                        if (frames > 2000 && !gainEnabled) assertEquals(mono[i], stereo[2 * i])
                        if (frames > 50_000) {
                            rawPeak = maxOf(rawPeak, kotlin.math.abs(mono[i].toInt()))
                            playbackPeak = maxOf(playbackPeak, kotlin.math.abs(stereo[2 * i].toInt()))
                        }
                    }
                    frames += samples / 2
                    if (!gainEnabled && frames >= 24_000) {
                        assertEquals(0, NativeSdr.setGainControls(false, 157, true, false))
                        gainEnabled = true
                    }
                }
                assertTrue("frames=$frames", frames >= 60_000)
                assertTrue("decoder=$rawPeak playback=$playbackPeak", rawPeak in 700..1500 && playbackPeak > 4 * rawPeak)
            } finally {
                NativeSdr.cancelTcpStream()
                NativeSdr.stopStream()
                connection.close()
                producer.join(3000)
            }
        }
    }

    @Test fun burstyIqSchedulesFftBySampleTimeWithoutAddingAQueue() {
        ServerSocket(0).use { server ->
            val done = CountDownLatch(1)
            val producer = thread {
                runCatching {
                    server.accept().use { socket ->
                        val output = socket.getOutputStream()
                        output.write(ByteBuffer.allocate(12).put(byteArrayOf(82,84,76,48)).putInt(6).putInt(29).array())
                        val block = ByteArray(32768) { 128.toByte() }
                        repeat(48) { output.write(block) }
                        output.flush()
                        done.await(3, TimeUnit.SECONDS)
                    }
                }
            }
            val connection = RtlTcpConnection()
            try {
                assertEquals(0, connection.open(RtlTcpEndpoint("127.0.0.1", server.localPort), 100_500_000))
                val deadline = System.nanoTime() + 3_000_000_000
                while (NativeSdr.streamStats()[1] < 48 && System.nanoTime() < deadline) Thread.sleep(5)
                // The block count increments before DSP; wait for the last callback.
                val expected = 48L * 16384 * 30 / NativeSdr.receiverRates()[0]
                while (NativeSdr.visualStats()[9] < expected && System.nanoTime() < deadline) Thread.sleep(5)
                assertEquals(48L, NativeSdr.streamStats()[1])
                assertEquals(expected, NativeSdr.visualStats()[9])
            } finally { NativeSdr.stopStream(); connection.close(); done.countDown(); producer.join(3000) }
        }
    }
    @Test fun stopCancelsAnUnresponsiveDnsLookup() {
        val resolving = CountDownLatch(1)
        val connection = RtlTcpConnection { resolving.countDown(); Thread.sleep(20_000); java.net.InetAddress.getLoopbackAddress() }
        val executor = Executors.newSingleThreadExecutor()
        val pending = executor.submit<Int> { connection.open(RtlTcpEndpoint("test.invalid"), 100_000_000) }
        try {
            assertTrue(resolving.await(2, TimeUnit.SECONDS))
            connection.close()
            assertThrows(ExecutionException::class.java) { pending.get(1, TimeUnit.SECONDS) }
        } finally { connection.close(); executor.shutdownNow() }
    }
    @Test fun serverDisconnectEndsNativeStream() = failedStream(false)
    @Test fun incompleteDripFeedCannotKeepADeadStreamAlive() = failedStream(true)

    private fun failedStream(drip: Boolean) {
        ServerSocket(0).use { server ->
            val shutdown = CountDownLatch(1)
            val producer = thread {
                runCatching {
                    server.accept().use { socket ->
                        socket.getOutputStream().write(ByteBuffer.allocate(12).put(byteArrayOf(82,84,76,48)).putInt(6).putInt(29).array())
                        if (drip) repeat(70) { socket.getOutputStream().write(128); Thread.sleep(100) }
                        else shutdown.await(2, TimeUnit.SECONDS)
                    }
                }
            }
            val connection = RtlTcpConnection()
            try {
                assertEquals(0, connection.open(RtlTcpEndpoint("127.0.0.1", server.localPort), 100_500_000))
                shutdown.countDown()
                val timeout = System.nanoTime() + if (drip) 7_000_000_000 else 2_000_000_000
                while (NativeSdr.streamStats()[2] == 1L && System.nanoTime() < timeout) Thread.sleep(20)
                assertEquals(0L, NativeSdr.streamStats()[2])
                if (drip) assertEquals(-114L, NativeSdr.streamStats()[3])
                else assertTrue(NativeSdr.streamStats()[3] in listOf(-113L, -115L))
            } finally { NativeSdr.stopStream(); connection.close(); shutdown.countDown(); producer.join(3000) }
        }
    }
    @Test fun fragmentedIqUsesSharedDspAndControlProtocol() {
        ServerSocket(0).use { server ->
            val commands = CopyOnWriteArrayList<Pair<Int, Long>>()
            val done = CountDownLatch(1)
            val producer = thread(name = "FakeRtlTcp") {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 2000
                        val output = socket.getOutputStream()
                        val header = ByteBuffer.allocate(12).put(byteArrayOf(82,84,76,48)).putInt(6).putInt(29).array()
                        for (b in header) { output.write(byteArrayOf(b)); output.flush() }
                        thread(isDaemon = true) {
                            runCatching {
                                val input = java.io.DataInputStream(socket.getInputStream())
                                while (!socket.isClosed) commands += input.readUnsignedByte() to (input.readInt().toLong() and 0xffffffffL)
                            }
                        }
                        val iq = ByteArray(32768) { index ->
                            val phase = 2 * Math.PI * (index / 2) / 32
                            (128 + 45 * if (index % 2 == 0) kotlin.math.cos(phase) else kotlin.math.sin(phase)).toInt().toByte()
                        }
                        repeat(160) {
                            output.write(iq, 0, 521); output.write(iq, 521, iq.size - 521); output.flush()
                            Thread.sleep(6)
                        }
                        done.await(2, TimeUnit.SECONDS)
                    }
                } catch (_: Exception) { /* Native stop closes the socket. */ }
            }
            val connection = RtlTcpConnection()
            try {
                NativeSdr.setDemodulation(0)
                assertEquals(0, connection.open(RtlTcpEndpoint("127.0.0.1", server.localPort), 100_500_000))
                val timeout = System.nanoTime() + 3_000_000_000
                while (NativeSdr.spectrumGeneration() < 5 && System.nanoTime() < timeout) Thread.sleep(10)
                assertTrue(NativeSdr.spectrumGeneration() >= 5)
                val frame = NativeSdr.spectrum()
                assertEquals(NativeSdr.receiverRates()[0], frame.spanHz)
                assertEquals(4352, frame.bins.indices.maxBy { frame.bins[it] })
                val network = NativeSdr.tcpStats()
                assertEquals(10, network.size)
                assertTrue(network[0] >= 32768L)
                assertTrue(network[1] > 0)
                assertTrue(network[2] > 0)
                assertTrue(network[4] >= network[3])
                assertEquals(0, NativeSdr.setFrequency(101_100_000))
                NativeSdr.setGainControls(false, 157, false, false)
                // Mode changes must move the hardware LO, not the selected frequency.
                assertEquals(0, NativeSdr.setDemodulation(DemodulationMode.USB.nativeId))
                assertEquals(101_110_000L, NativeSdr.streamStats()[6])
                assertEquals(-10_000L, NativeSdr.streamStats()[7])
                assertEquals(0, NativeSdr.setDemodulation(DemodulationMode.CW.nativeId))
                assertEquals(0, NativeSdr.setFrequency(14_115_383))
                assertEquals(14_125_383L, NativeSdr.streamStats()[6])
                assertEquals(0, NativeSdr.setDemodulation(DemodulationMode.AM.nativeId))
                assertEquals(-20_000L, NativeSdr.streamStats()[7])
                assertEquals(0, NativeSdr.setDemodulation(DemodulationMode.WFM.nativeId))
                assertEquals(0L, NativeSdr.streamStats()[7])
                val commandTimeout = System.nanoTime() + 1_000_000_000
                while (commands.none { it == 1 to 14_115_383L } && System.nanoTime() < commandTimeout) Thread.sleep(5)
                assertTrue(commands.contains(2 to NativeSdr.receiverRates()[0].toLong()))
                assertEquals(listOf(100_500_000L, 101_100_000L, 101_110_000L, 14_125_383L, 14_135_383L, 14_115_383L),
                    commands.filter { it.first == 1 }.map { it.second })
                assertFalse(commands.any { it.first == 10 })
                val begin = System.nanoTime()
                NativeSdr.cancelTcpStream(); NativeSdr.stopStream()
                assertTrue("Stop must not wait for a socket timeout", System.nanoTime() - begin < 1_000_000_000)
            } finally {
                NativeSdr.stopStream(); connection.close(); done.countDown(); producer.join(3000)
            }
        }
    }

    @Test fun stopInterruptsAnIncompleteHeader() {
        ServerSocket(0).use { server ->
            val connected = CountDownLatch(1)
            val peer = thread {
                server.accept().use { socket ->
                    connected.countDown(); socket.getOutputStream().write(byteArrayOf(82,84,76,48))
                    runCatching { socket.getInputStream().read() }
                }
            }
            val connection = RtlTcpConnection()
            val executor = Executors.newSingleThreadExecutor()
            val pending = executor.submit<Int> { connection.open(RtlTcpEndpoint("127.0.0.1", server.localPort), 100_000_000) }
            try {
                assertTrue(connected.await(2, TimeUnit.SECONDS))
                connection.close()
                assertThrows(ExecutionException::class.java) { pending.get(1, TimeUnit.SECONDS) }
            } finally { connection.close(); executor.shutdownNow(); peer.join(2000) }
        }
    }

    /** Optional RF fingerprint benchmark. Detects real spectrum changes, not the
     * center-frequency metadata, which changes before the server finishes tuning. */
    @Test fun realServerRetuneLatency() {
        val args = InstrumentationRegistry.getArguments()
        val host = args.getString("rtlTcpLatencyHost")
        assumeNotNull(host)
        val connection = RtlTcpConnection()
        val audio = ShortArray(1920)
        fun fingerprint(): FloatArray {
            val bins = NativeSdr.spectrum().bins
            return FloatArray(128) { group ->
                var sum = 0f
                for (i in group * bins.size / 128 until (group + 1) * bins.size / 128) sum += bins[i]
                sum / (bins.size / 128)
            }
        }
        fun similarity(a: FloatArray, b: FloatArray): Double {
            val am = a.average(); val bm = b.average()
            var dot = 0.0; var aa = 0.0; var bb = 0.0
            for (i in a.indices) { val x = a[i]-am; val y = b[i]-bm; dot += x*y; aa += x*x; bb += y*y }
            return dot / kotlin.math.sqrt(aa * bb).coerceAtLeast(1e-12)
        }
        fun settle(ms: Long) {
            val until = android.os.SystemClock.elapsedRealtime() + ms
            while (android.os.SystemClock.elapsedRealtime() < until) { NativeSdr.readAudio(audio); Thread.sleep(4) }
            assertEquals("Stream failed: ${NativeSdr.streamStats().contentToString()}", 1L, NativeSdr.streamStats()[2])
            if (ms >= 1000) assertTrue("No IQ/FFT received", NativeSdr.streamStats()[0] > 0 && NativeSdr.spectrumGeneration() > 0)
        }
        val frequencies = longArrayOf(100_500_000, 105_900_000)
        try {
            NativeSdr.setDemodulation(0)
            assertEquals(0, connection.open(RtlTcpEndpoint(host!!), frequencies[0]))
            val templates = frequencies.map { frequency ->
                assertEquals(0, NativeSdr.setFrequency(frequency)); settle(1200)
                val result = FloatArray(128)
                repeat(12) { settle(45); val sample = fingerprint(); for (i in sample.indices) result[i] += sample[i] / 12 }
                InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                    putString("template", "frequency=$frequency range=${result.minOrNull()}..${result.maxOrNull()} stats=${NativeSdr.streamStats().contentToString()} fft=${NativeSdr.visualStats().contentToString()}")
                })
                result
            }
            val separation = similarity(templates[0], templates[1])
            assertTrue("RF templates cannot distinguish the two stations: $separation", separation < .85)
            val measurements = mutableListOf<Long>()
            repeat(10) { turn ->
                val target = turn % 2
                val previous = NativeSdr.spectrumGeneration()
                val began = System.nanoTime()
                assertEquals(0, NativeSdr.setFrequency(frequencies[target]))
                val commandNs = System.nanoTime()-began
                var generation = previous
                var first = 0L; var consecutive = 0
                val deadline = began + 3_000_000_000
                while (System.nanoTime() < deadline && consecutive < 3) {
                    NativeSdr.readAudio(audio)
                    val next = NativeSdr.spectrumGeneration()
                    if (next != generation) {
                        generation = next
                        val sample = fingerprint()
                        if (similarity(sample, templates[target]) > similarity(sample, templates[1-target]) + .15) {
                            if (consecutive == 0) first = System.nanoTime()
                            consecutive++
                        } else { consecutive = 0; first = 0 }
                    }
                    Thread.sleep(3)
                }
                val finalSample = fingerprint()
                assertEquals("No reliable RF transition: target=$target similarity=${similarity(finalSample, templates[target])} other=${similarity(finalSample, templates[1-target])} stats=${NativeSdr.streamStats().contentToString()}", 3, consecutive)
                val elapsed = (first-began)/1_000_000
                measurements += elapsed
                InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                    putString("retuneSample", "target=${frequencies[target]} command_us=${commandNs/1000} first_confirmed_fft_ms=$elapsed")
                })
                settle(300)
            }
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("retuneLatency", "rf_template_correlation=$separation samples_ms=$measurements")
            })
        } finally { NativeSdr.stopStream(); connection.close() }
    }

    @Test fun realServerStreamingAndRetuning() {
        val host = InstrumentationRegistry.getArguments().getString("rtlTcpHost")
        assumeNotNull(host)
        val connection = RtlTcpConnection()
        try {
            NativeSdr.setDemodulation(0)
            assertEquals(0, connection.open(RtlTcpEndpoint(host!!), 100_500_000))
            val audio = ShortArray(1920)
            var samples = 0L
            val start = android.os.SystemClock.elapsedRealtime()
            val cpuStart = android.os.Process.getElapsedCpuTime()
            var tuned = false; var controls = false
            while (android.os.SystemClock.elapsedRealtime() - start < 12_000) {
                samples += NativeSdr.readAudio(audio)
                if (!tuned && android.os.SystemClock.elapsedRealtime() - start > 4000) {
                    assertEquals(0, NativeSdr.setFrequency(101_100_000)); tuned = true
                }
                if (!controls && android.os.SystemClock.elapsedRealtime() - start > 8000) {
                    assertEquals(0, NativeSdr.setGainControls(false, 157, true, false)); controls = true
                }
                assertEquals(1L, NativeSdr.streamStats()[2]); Thread.sleep(8)
            }
            assertTrue(samples > 500_000); assertTrue(NativeSdr.spectrumGeneration() > 150)
            val elapsed = android.os.SystemClock.elapsedRealtime() - start
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("rtlTcpMetrics", "bytes=${NativeSdr.streamStats()[0]} fft=${NativeSdr.spectrumGeneration()} audio_samples=$samples elapsed_ms=$elapsed cpu_ms=${android.os.Process.getElapsedCpuTime()-cpuStart}")
            })
        } finally { NativeSdr.stopStream(); connection.close() }
    }
}
