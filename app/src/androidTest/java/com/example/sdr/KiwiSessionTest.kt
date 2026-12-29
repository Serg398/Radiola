package com.example.sdr

import android.content.ContextWrapper
import android.os.Build
import android.provider.MediaStore
import com.example.sdr.audio.RadioRecording
import java.util.UUID
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.sources.kiwi.KiwiSdrSession
import com.example.sdr.sources.kiwi.KiwiServers
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.FavoriteBands
import com.example.sdr.sources.websdr.ServerFavorites
import com.example.sdr.sources.websdr.intervalId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test

class KiwiSessionTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrument.runOnMainSync(action)
    private fun await(label: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 9000
        while (SystemClock.elapsedRealtime() < end) {
            var done = false
            main { done = condition() }
            if (done) return
            Thread.sleep(30)
        }
        fail(label)
    }

    @Test fun restrictedReceiverCanRequestPasswordAuthentication() {
        val context = instrument.targetContext
        val servers = KiwiServers(context.getSharedPreferences("kiwi_auth_test", 0))
        MockWebServer().use { server ->
            val url = server.url("/").toString()
            val auth = AtomicReference<String>()
            val status = "rx_chans=4\nbands=0-30000000\next_api=0"
            server.enqueue(MockResponse().setBody(status))
            server.enqueue(MockResponse().setBody(status))
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.startsWith("SET auth")) {
                        auth.set(text)
                        webSocket.send("MSG badp=1".encodeUtf8())
                    }
                }
            }))
            lateinit var session: KiwiSdrSession
            main { session = KiwiSdrSession(context, servers) }
            try {
                main { session.connect(url) }
                await("anonymous access disabled") { session.state == ReceiverConnectionState.Error }
                assertEquals(1, server.requestCount)
                main {
                    servers.setAccess(url, "", "test")
                    session.connect(url)
                }
                await("server rejected password") { session.passwordRequired }
                assertEquals("SET auth t=prot p=test", auth.get())
            } finally {
                main { session.disconnect() }
            }
        }
    }

    @Test fun waitsForMasksAndRestoresTuningAfterSocketLoss() {
        val target = instrument.targetContext
        val prefs = target.getSharedPreferences("kiwi_session_test", 0)
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                if (name == "kiwisdr") prefs else super.getSharedPreferences(name, mode)
        }
        val sound = AtomicReference<WebSocket>()
        val water = AtomicReference<WebSocket>()
        val timer = Executors.newSingleThreadScheduledExecutor()
        val server = MockWebServer()
        val mode = "TEST" + UUID.randomUUID().toString().replace("-", "")
        val testRecording = Build.VERSION.SDK_INT >= 29
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                // Reverse the mismatch on reconnect to detect stale FFT coordinates.
                val first = water.get() == null
                val advertised = if (first) 30_000_000 else 32_000_000
                val span = if (first) 32_000_000 else 30_000_000
                if (path == "/status") return MockResponse().setBody("rx_chans=4\nbands=0-$advertised")
                val audio = path.endsWith("/SND")
                return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (!text.startsWith("SET auth")) return
                        if (audio) {
                            webSocket.send("MSG badp=0 audio_rate=12000 bandwidth=$span center_freq=${span / 2}".encodeUtf8())
                            sound.set(webSocket)
                        } else {
                            webSocket.send("MSG badp=0 wf_setup wf_fft_size=1024 zoom_max=14".encodeUtf8())
                            water.set(webSocket)
                        }
                    }
                })
            }
        }
        val pcm = ByteArray(970).apply { "SND".toByteArray().copyInto(this) }.toByteString()
        val row = ByteArray(1040).apply { "W/F".toByteArray().copyInto(this) }.toByteString()
        val masks = """MSG mkr=[{"t":4},{"fl":65264,"f":1000,"lo":-100,"hi":100}]""".encodeUtf8()
        lateinit var session: KiwiSdrSession
        server.start()
        val url = server.url("/").toString()
        val stars = ServerFavorites(context, ReceiverSource.KIWI_SDR)
        val memory = FavoriteBands(context, ReceiverSource.KIWI_SDR)
        try {
            timer.scheduleAtFixedRate({
                sound.get()?.send(pcm)
                water.get()?.send(row)
            }, 0, 40, TimeUnit.MILLISECONDS)
            main {
                session = KiwiSdrSession(context, KiwiServers(prefs))
                session.connect(url)
            }
            await("audio and waterfall") { session.state == ReceiverConnectionState.Connected && session.frame != null }
            main {
                assertEquals(32_000_000, session.frame!!.spanHz)
                assertEquals(16_000_000L, session.frame!!.centerFrequencyHz)
                assertEquals(30_000_000L, session.bands.single().highHz)
                assertFalse(session.accepts(31_000_000))
                assertTrue(session.tuningReady)
                assertFalse(session.favoriteReady)
            }
            var revision = 0L
            main {
                session.setDisplayVisible(false)
                revision = session.waterfallHistory.revision
            }
            Thread.sleep(300)
            main {
                assertEquals(revision, session.waterfallHistory.revision)
                session.setDisplayVisible(true)
            }
            await("waterfall resumed") { session.waterfallHistory.revision > revision }
            val previous = water.get()
            previous.send(masks)
            await("mask applied") { session.favoriteReady && !session.accepts(1000000) }
            main {
                session.tune(7100000)
                if (testRecording) RadioRecording.start(target, 7100000, mode)
            }
            assertTrue(sound.getAndSet(null).close(1001, "restarting"))
            await("new waterfall") { water.get() !== previous }
            water.get().send(masks)
            await("session resumed") {
                session.favoriteReady && session.state == ReceiverConnectionState.Connected &&
                    session.frame?.spanHz == 30_000_000
            }
            main {
                assertEquals(15_000_000L, session.frame!!.centerFrequencyHz)
                assertEquals(30_000_000L, session.bands.last().highHz)
                assertEquals(7100000L, session.frequencyHz)
                assertFalse(session.accepts(1000000))
                if (testRecording) assertTrue(RadioRecording.active)
            }
            main {
                if (testRecording) RadioRecording.stop()
                stars.toggle(url)
                session.selectBand(0)
            }
            await("Kiwi segment saved") { memory.begin(url) == session.bands[0].intervalId() }
            val last = water.get()
            main {
                session.disconnect()
                session = KiwiSdrSession(context, KiwiServers(prefs))
                session.connect(url)
            }
            await("New session started") { water.get() !== last }
            water.get().send(masks)
            await("Segment restored after masks") {
                session.favoriteReady && session.currentBand == 0 && session.frequencyHz == session.bands[0].centerHz
            }
            val beforeReconnect = water.get()
            main {
                session.tune(7_101_123)
                session.disconnect()
                session.connect(url)
            }
            await("Kiwi reconnected") { water.get() !== beforeReconnect }
            water.get().send(masks)
            await("Exact frequency restored after masks") {
                session.favoriteReady && session.frequencyHz == 7_101_123L
            }
            water.get().send("""MSG mkr=[{"t":4},{"fl":65264,"f":15000,"lo":-15000000,"hi":15000000}]""".encodeUtf8())
            await("fully masked receiver rejected") { session.state == ReceiverConnectionState.Error }
            main { assertEquals("Kiwi no available frequencies", session.error) }
        } finally {
            timer.shutdownNow()
            main {
                session.disconnect()
                if (stars.contains(url)) stars.toggle(url)
            }
            if (testRecording) {
                await("recording finalized") { !RadioRecording.active && !RadioRecording.saving }
                target.contentResolver.delete(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    MediaStore.Audio.Media.DISPLAY_NAME + " LIKE ?", arrayOf("%$mode.m4a"))
            }
            server.shutdown()
            prefs.edit().clear().commit()
        }
    }
}
