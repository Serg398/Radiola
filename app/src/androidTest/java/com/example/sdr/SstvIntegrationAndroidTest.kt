package com.example.sdr

import com.example.sdr.sources.OnlinePage
import com.example.sdr.decoders.DecoderSelection

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.decoders.sstv.SstvStatus
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import com.example.sdr.ui.receiver.ReceiverViewModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SstvIntegrationAndroidTest {
    @Test fun audioOnlyServerProducesALocalPictureAndTransportSwitchKeepsSstvSelected() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val app = instrument.targetContext.applicationContext as RadiolaApplication
        val savedReceiver = app.webSdr.openWebRxReceiver
        val savedSource = app.webSdr.source
        val savedPage = app.webSdr.page
        val socket = AtomicReference<WebSocket?>()
        val signal = AtomicReference<ShortArray?>()
        val offset = AtomicInteger()
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = if (request.path == "/ws/")
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text.startsWith("SERVER DE CLIENT")) {
                            webSocket.send("CLIENT DE SERVER server=openwebrx")
                            webSocket.send("""{"type":"config","value":{"sdr_id":"test","profile_id":"hf","audio_compression":"none","fft_compression":"none","fft_size":1024,"center_freq":7100000,"samp_rate":100000,"start_freq":7100000,"start_mod":"usb"}}""")
                            socket.set(webSocket)
                        }
                    }
                }) else MockResponse().setBody("OpenWebRX")
        }
        fun main(action: () -> Unit) = instrument.runOnMainSync(action)
        fun await(condition: () -> Boolean) {
            val until = System.nanoTime() + 15_000_000_000L
            while (System.nanoTime() < until) {
                var okay = false
                main { okay = condition() }
                if (okay) return
                Thread.sleep(20)
            }
            fail("Local SSTV audio integration timed out")
        }
        server.start()
        val serverUrl = server.url("/").toString()
        val activity = ActivityScenario.launch(MainActivity::class.java)
        try {
            // Each packet is 600 ms. The playback queue keeps just 400 ms, so the
            // picture can only decode from the untrimmed transport stream.
            val packetSamples = 7200
            scheduler.scheduleAtFixedRate({
                val pcm = signal.get()
                val first = if (pcm != null) offset.getAndAdd(packetSamples) else 0
                val bytes = ByteBuffer.allocate(1 + 2 * packetSamples).order(ByteOrder.LITTLE_ENDIAN).put(2)
                repeat(packetSamples) { i -> bytes.putShort(if (pcm != null && first + i < pcm.size) (pcm[first + i] / 32).toShort() else 0) }
                socket.get()?.send(bytes.array().toByteString())
            }, 0, 600, TimeUnit.MILLISECONDS)
            var model: ReceiverViewModel? = null
            activity.onActivity { model = ViewModelProvider(it)[ReceiverViewModel::class.java] }
            main {
                app.webSdr.selectSource(ReceiverSource.OPEN_WEB_RX)
                app.webSdr.select(InternetServer(serverUrl, "SSTV test", "", 0f, 0f, null, emptyList()))
                app.webSdr.selectPage(OnlinePage.RADIO); app.webSdr.connect()
            }
            await { app.webSdr.session.state == ReceiverConnectionState.Connected }
            main { model!!.presentation.selectDecoder(DecoderSelection.Sstv) }
            await { model!!.presentation.decoders.sstv.snapshot().status == SstvStatus.WAITING }
            signal.set(SstvTestSignal.martin(lines = 10, m2 = true))
            await { (model!!.presentation.decoders.sstv.snapshot().image?.lines ?: 0) >= 6 }
            main {
                val image = model!!.presentation.decoders.sstv.snapshot().image!!
                assertEquals("Martin 2", image.mode)
                assertTrue(android.graphics.Color.red(image.bitmap.getPixel(20, 3)) > 200)
                assertTrue(model!!.presentation.sstvSelected)
            }
            instrument.waitForIdleSync()
            instrument.uiAutomation.takeScreenshot()?.let { screenshot ->
                java.io.File(instrument.targetContext.cacheDir, "sstv-local.png").outputStream().use {
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                screenshot.recycle()
            }
            main { model!!.presentation.sstvTransport(DemodulationMode.NFM) }
            await { app.webSdr.session.mode == DemodulationMode.NFM }
            main { assertTrue(model!!.presentation.sstvSelected); model!!.presentation.changeMode(DemodulationMode.AM) }
            await { app.webSdr.session.decoders.sstv.snapshot().status == SstvStatus.STOPPED }
        } finally {
            main {
                app.webSdr.disconnect()
                app.webSdr.selectOpenWebRx(savedReceiver)
                app.webSdr.selectSource(savedSource)
                app.webSdr.selectPage(savedPage)
            }
            scheduler.shutdownNow(); activity.close(); server.shutdown()
        }
    }
}
