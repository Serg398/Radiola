package com.example.sdr

import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import com.example.sdr.sources.usb.ReceiverState
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

class RtlTcpServiceTest {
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
