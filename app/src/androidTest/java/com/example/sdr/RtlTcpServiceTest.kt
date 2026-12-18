package com.example.sdr

import com.example.sdr.decoders.DecoderSelection

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.decoders.ftx.FtxMode
import com.example.sdr.receiver.ReceiverRetryPolicy
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.ui.receiver.ReceiverViewModel
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import com.example.sdr.sources.usb.ReceiverFailure
import com.example.sdr.sources.usb.ReceiverState
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS

class RtlTcpServiceTest {
    @Test fun stopCancelsStalledHandshakeWithoutWaitingOnMainThread() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        val context = instrumentation.targetContext
        val session = com.example.sdr.sources.usb.ReceiverSession(
            context.getSystemService(android.hardware.usb.UsbManager::class.java), {})
        java.net.ServerSocket(0).use { server ->
            val accepted = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            val producer = kotlin.concurrent.thread(name = "StalledRtlHandshake") {
                runCatching { server.accept().use { accepted.countDown(); release.await(5, java.util.concurrent.TimeUnit.SECONDS) } }
            }
            try {
                session.prepareTcpStart(RtlTcpEndpoint("127.0.0.1", server.localPort),
                    100_000_000, DemodulationMode.WFM, com.example.sdr.receiver.ReceiverGain())
                session.activateStart()
                assertTrue(accepted.await(3, java.util.concurrent.TimeUnit.SECONDS))
                instrumentation.runOnMainSync {
                    val started = android.os.SystemClock.elapsedRealtime()
                    session.stop()
                    assertTrue("STOP blocked the main thread", android.os.SystemClock.elapsedRealtime() - started < 500)
                }
                val deadline = System.nanoTime() + 3_000_000_000L
                while (session.snapshot().state == ReceiverState.Stopping && System.nanoTime() < deadline) Thread.sleep(10)
                assertEquals(ReceiverState.Idle, session.snapshot().state)
            } finally {
                session.stop(); session.close(); release.countDown(); server.close(); producer.join(3000)
                activity.close()
            }
        }
    }

    @Test fun reconnectsInTheSameServiceAndManualStopCancelsRetry() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val runtime = (instrumentation.targetContext.applicationContext as RadiolaApplication).receiver
        val updates = LinkedBlockingQueue<com.example.sdr.sources.usb.ReceiverSnapshot>()
        val observer: (com.example.sdr.sources.usb.ReceiverSnapshot) -> Unit = { updates.offer(it) }
        fun await(state: ReceiverState): com.example.sdr.sources.usb.ReceiverSnapshot {
            val deadline = System.nanoTime() + SECONDS.toNanos(10)
            while (System.nanoTime() < deadline) {
                val value = updates.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                if (value.state == state) return value
            }
            error("Expected $state, current receiver snapshot: ${runtime.session.snapshot()}")
        }

        fun assertCollectingFt8() {
            val decoders = runtime.session.decoders
            decoders.offer(ShortArray(12000), 12000, 12000, 1)
            val deadline = System.nanoTime() + SECONDS.toNanos(2)
            while (decoders.ftxInformation().collectedSeconds == 0 && System.nanoTime() < deadline) Thread.sleep(10)
            assertTrue("FT8 stopped collecting PCM", decoders.ftxInformation().collectedSeconds > 0)
        }

        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val online = (instrumentation.targetContext.applicationContext as RadiolaApplication).webSdr
            val oldSource = online.source
            val oldPage = online.page
            val oldMode = runtime.mode
            val oldBandwidth = runtime.bandwidths[DemodulationMode.USB]
            lateinit var model: ReceiverViewModel
            scenario.onActivity { activity ->
                model = ViewModelProvider(activity)[ReceiverViewModel::class.java]
                online.selectSource(ReceiverSource.RTL_TCP)
                model.presentation.selectDecoder(DecoderSelection.Ft8)
            }
            ServerSocket(0).use { server ->
                server.soTimeout = 8000
                val oldHost = runtime.tcpHost
                val oldPort = runtime.tcpPort
                instrumentation.runOnMainSync {
                    runtime.observe(observer)
                    runtime.requestTcpStart(RtlTcpEndpoint("127.0.0.1", server.localPort))
                }
                try {
                    val header = ByteBuffer.allocate(12).put(byteArrayOf(82, 84, 76, 48)).putInt(6).putInt(29).array()
                    val first = server.accept().use { client ->
                        client.getOutputStream().write(header)
                        await(ReceiverState.Running).also {
                            assertCollectingFt8()
                            scenario.moveToState(Lifecycle.State.CREATED)
                        }
                    }
                    val service = runtime.serviceOwner
                    assertNotNull(service)
                    await(ReceiverState.Error)
                    assertEquals(0, runtime.session.decoders.ftxInformation().collectedSeconds)
                    // The next connection closes mid-handshake. It must still be retryable.
                    server.accept().use { client -> client.getOutputStream().write(header, 0, 4) }
                    val incomplete = await(ReceiverState.Error)
                    assertEquals(ReceiverFailure.START, incomplete.failure)
                    assertEquals("Receiver failed: RTL-TCP server disconnected before sending the full header",
                        incomplete.error)
                    val second = server.accept().use { client ->
                        client.getOutputStream().write(header)
                        await(ReceiverState.Running).also {
                            assertCollectingFt8()
                            // Resuming a locked phone can outlast the five-second IQ timeout.
                            val sender = Executors.newSingleThreadScheduledExecutor()
                            try {
                                val iq = ByteArray(32768) { 127 }
                                sender.scheduleAtFixedRate({ client.getOutputStream().write(iq) }, 1, 1, SECONDS)
                                scenario.moveToState(Lifecycle.State.RESUMED)
                                assertEquals(ReceiverState.Running, runtime.session.snapshot().state)
                                assertEquals(FtxMode.FT8, model.presentation.ftxMode)
                            } finally { sender.shutdownNow() }
                        }
                    }
                    assertTrue(second.sessionId > first.sessionId)
                    assertEquals(first.requestedHz, second.appliedHz)
                    assertSame(service, runtime.serviceOwner)
                    await(ReceiverState.Error)
                    instrumentation.runOnMainSync {
                        assertTrue(runtime.tcpReconnecting)
                        runtime.stop()
                    }
                    assertNull(await(ReceiverState.Idle).error)
                    // Neither short handshake reset the backoff, so cover the third retry.
                    server.soTimeout = ReceiverRetryPolicy.delayMs(2).toInt() + 500
                    assertThrows(SocketTimeoutException::class.java) { server.accept().close() }
                    instrumentation.runOnMainSync { assertFalse(runtime.tcpReconnecting) }
                } finally {
                    instrumentation.runOnMainSync {
                        runtime.stop()
                        runtime.removeObserver(observer)
                        model.presentation.changeMode(oldMode)
                        runtime.setBandwidth(DemodulationMode.USB, oldBandwidth)
                        online.selectSource(oldSource)
                        online.selectPage(oldPage)
                        if (oldHost.isNotBlank()) runtime.saveTcpEndpoint(RtlTcpEndpoint(oldHost, oldPort))
                        else instrumentation.targetContext.getSharedPreferences("rtl_tcp", android.content.Context.MODE_PRIVATE)
                            .edit().putString("host", oldHost).putInt("port", oldPort).apply()
                    }
                }
            }
        }
    }

    @Test fun foregroundServiceOwnsNetworkAudioWithoutVisibleActivity() {
        val host = InstrumentationRegistry.getArguments().getString("rtlTcpHost")
        assumeNotNull(host)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val runtime = (instrumentation.targetContext.applicationContext as RadiolaApplication).receiver
        val state = java.util.concurrent.atomic.AtomicReference(ReceiverState.Idle)
        val observer: (com.example.sdr.sources.usb.ReceiverSnapshot) -> Unit = { state.set(it.state) }
        val oldHost = runtime.tcpHost; val oldPort = runtime.tcpPort; val oldMode = runtime.mode
        instrumentation.runOnMainSync {
            NativeSdr.setSquelch(true, 100f) // Exercise the real track without playing test audio aloud.
            runtime.observe(observer)
            runtime.mode = DemodulationMode.WFM
            runtime.requestTcpStart(RtlTcpEndpoint(host!!))
        }
        try {
            val deadline = System.nanoTime() + 20_000_000_000
            while (state.get() != ReceiverState.Running && state.get() != ReceiverState.Error && System.nanoTime() < deadline) Thread.sleep(20)
            assertEquals(runtime.snapshot.error, ReceiverState.Running, state.get())
            val before = NativeSdr.streamStats()[4]
            instrumentation.runOnMainSync { runtime.session.releaseIdleAudio() }
            Thread.sleep(800)
            assertEquals(ReceiverState.Running, state.get())
            assertTrue(NativeSdr.streamStats()[4] > before)
            assertTrue("AudioTrack must still consume PCM when no Activity is visible", NativeSdr.streamStats()[11] < 4000)
            assertNotNull(runtime.serviceOwner)
        } finally {
            instrumentation.runOnMainSync { runtime.stop() }
            val deadline = System.nanoTime() + 3_000_000_000
            while (state.get() != ReceiverState.Idle && state.get() != ReceiverState.Error && System.nanoTime() < deadline) Thread.sleep(10)
            instrumentation.runOnMainSync {
                runtime.removeObserver(observer); runtime.mode = oldMode
                if (oldHost.isNotBlank()) runtime.saveTcpEndpoint(RtlTcpEndpoint(oldHost, oldPort))
                else instrumentation.targetContext.getSharedPreferences("rtl_tcp", android.content.Context.MODE_PRIVATE).edit().putString("host", oldHost).putInt("port", oldPort).commit()
                NativeSdr.setSquelch(runtime.squelch.enabled, runtime.squelch.thresholdDbfs)
            }
        }
    }
}
