package com.example.sdr

import android.content.ContextWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.FavoriteBands
import com.example.sdr.sources.websdr.ServerFavorites
import com.example.sdr.sources.websdr.WebSdrSession
import com.example.sdr.sources.websdr.intervalId
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class FavoriteBandTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val context = object : ContextWrapper(instrument.targetContext) {
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences("band_test_$name", mode)
    }
    private fun main(action: () -> Unit) = instrument.runOnMainSync(action)

    @Test fun onlyConfirmedFavoriteIsRememberedAndRemovingHeartClearsIt() {
        val url = "https://example.org/"
        val stars = ServerFavorites(context, ReceiverSource.OPEN_WEB_RX)
        val bands = FavoriteBands(context, ReceiverSource.OPEN_WEB_RX)
        try {
            main {
                if (stars.contains(url)) stars.toggle(url)
                assertNull(bands.begin(url))
                bands.expect("rx|40m")
                bands.onAudio()
            }
            main {
                bands.end()
                stars.toggle(url)
                assertNull(bands.begin(url))
                bands.expect("rx|20m")
                bands.onAudio()
            }
            main {
                bands.expect("rx|failed")
                bands.end()
                assertEquals("rx|20m", bands.begin(url.trimEnd('/')))
                bands.end()
                assertNull(bands.begin("https://other.example.org/"))
                assertNull(FavoriteBands(context, ReceiverSource.WEB_SDR).begin(url))
                stars.toggle(url)
                stars.toggle(url)
                assertNull(bands.begin(url))
            }
        } finally {
            main { bands.end(); if (stars.contains(url)) stars.toggle(url) }
        }
    }

    @Test fun webSdrRestoresFavoriteAfterRestartAndReordering() {
        val server = MockWebServer()
        val sound = AtomicReference<WebSocket>()
        val timer = Executors.newSingleThreadScheduledExecutor()
        val first = "{centerfreq:7100,samplerate:200,name:'40m'}"
        val second = "{centerfreq:14200,samplerate:300,name:'20m'}"
        val table = AtomicReference("$first,$second")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.path!!.endsWith("bandinfo.js") ->
                    MockResponse().setBody("var bandinfo=[" + table.get() + "];")
                request.path!!.contains("/~~stream") ->
                    MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) { sound.set(webSocket) }
                    })
                else -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {})
            }
        }
        server.start()
        val url = server.url("/").toString()
        val stars = ServerFavorites(context, ReceiverSource.WEB_SDR)
        val pcm = (byteArrayOf(0x81.toByte(), 0x1f, 0x40) + ByteArray(6) { 0x84.toByte() }).toByteString()
        timer.scheduleAtFixedRate({ sound.get()?.send(pcm) }, 0, 80, TimeUnit.MILLISECONDS)
        var session: WebSdrSession? = null
        fun await(block: () -> Boolean) {
            repeat(160) {
                var done = false
                main { done = block() }
                if (done) return
                Thread.sleep(50)
            }
            fail("Timeout waiting for WebSDR")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                main {
                    if (!stars.contains(url)) stars.toggle(url)
                    session = WebSdrSession(context)
                    session!!.connect(url)
                }
                await { session!!.state == ReceiverConnectionState.Connected }
                main { session!!.selectBand(1); session!!.tune(14_215_000) }
                val saved = FavoriteBands(context, ReceiverSource.WEB_SDR)
                await { saved.begin(url) == session!!.bands[1].intervalId() }
                main {
                    session!!.disconnect()
                    context.getSharedPreferences("websdr", 0).edit().putLong("frequency", 7_100_000).apply()
                    table.set("$second,$first")
                    session = WebSdrSession(context)
                    session!!.connect(url)
                }
                await { session!!.state == ReceiverConnectionState.Connected }
                main {
                    assertEquals(0, session!!.currentBand)
                    assertEquals(14_200_000L, session!!.frequencyHz)
                    session!!.tune(14_215_123)
                    session!!.disconnect()
                    table.set("$first,$second")
                    session!!.connect(url)
                }
                await { session!!.state == ReceiverConnectionState.Connected }
                main {
                    assertEquals(1, session!!.currentBand)
                    assertEquals(14_215_123L, session!!.frequencyHz)
                    session!!.disconnect()
                    table.set(first)
                    session!!.connect(url)
                }
                await { session!!.state == ReceiverConnectionState.Connected }
                main {
                    assertEquals(7_100_000L, session!!.frequencyHz)
                    session!!.tune(7_107_654)
                    session!!.disconnect()
                    session!!.connect(server.url("/other/").toString())
                }
                await { session!!.state == ReceiverConnectionState.Connected }
                main { assertEquals("Different server must start at its center", 7_100_000L, session!!.frequencyHz) }
            } finally {
                main { session?.disconnect(); if (stars.contains(url)) stars.toggle(url) }
                timer.shutdownNow()
                server.shutdown()
                context.getSharedPreferences("websdr", 0).edit().clear().apply()
            }
        }
    }
}
