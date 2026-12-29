package com.example.sdr

import com.example.sdr.sources.OnlinePage
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.*
import okhttp3.mockwebserver.*
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WebSdrLifecycleTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun await(label: String, predicate: () -> Boolean) {
        val end = System.currentTimeMillis() + 12_000
        while (System.currentTimeMillis() < end) {
            var done = false; main { done = predicate() }
            if (done) return
            Thread.sleep(50)
        }
        fail(label)
    }

    @Test fun streamsSurviveViewportChangesWaterFailureAndActivityRecreation() =
        checkStreams()

    @Test fun retriesWithoutVersionOnlyForRejectedRequestsAndDoesNotRememberIt() =
        checkStreams(rejection = 422)

    @Test fun temporaryServerFailureKeepsVersionOnRetry() =
        checkStreams(rejection = 503)

    @Test fun unknownWfc4FallsBackWithoutRestartingAudio() =
        checkStreams(unknownWfc4 = true)

    private fun checkStreams(rejection: Int? = null, unknownWfc4: Boolean = false) {
        val formats = java.util.concurrent.CopyOnWriteArrayList<String>()
        val audioPaths = java.util.concurrent.CopyOnWriteArrayList<String>()
        val versioned = "/~~stream?v=11"
        val plain = "/~~stream"
        val server = MockWebServer()
        val timer = Executors.newSingleThreadScheduledExecutor()
        val waterSockets = ConcurrentHashMap<WebSocket, Pair<Int, Int>>()
        val soundSockets = ConcurrentHashMap.newKeySet<WebSocket>()
        val waterConnections = AtomicInteger()
        val audioPackets = AtomicInteger()
        val audioConnections = AtomicInteger()
        fun audioListener() = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { soundSockets.add(webSocket); audioConnections.incrementAndGet() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { soundSockets.remove(webSocket) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { soundSockets.remove(webSocket) }
        }
        fun waterListener(format: String) = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { waterConnections.incrementAndGet() }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val zoom = Regex("zoom=(\\d+)").find(text)!!.groupValues[1].toInt()
                val start = Regex("start=(\\d+)").find(text)!!.groupValues[1].toInt()
                if (format == "12") {
                    webSocket.send(byteArrayOf(-2, 0x7f, -1).toByteString())
                    return
                }
                waterSockets[webSocket] = zoom to start
                webSocket.send(byteArrayOf(255.toByte(), 1, zoom.toByte(), start.toByte(), (start ushr 8).toByte(),
                    (start ushr 16).toByte(), (start ushr 24).toByte(), 0).toByteString())
                webSocket.send(byteArrayOf(255.toByte(), 2, 0, 4).toByteString())
                webSocket.send(ByteArray(128).toByteString())
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { waterSockets.remove(webSocket) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { waterSockets.remove(webSocket) }
        }
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path!!.endsWith("bandinfo.js") -> MockResponse().setBody(
                    "var bandinfo=[{centerfreq:50000,samplerate:100000,vfo:7100,maxzoom:5,maxlinbw:12,wf:${if (unknownWfc4) 12 else 9},name:'Test'}];")
                request.path!!.startsWith("/~~stream") -> {
                    val path = requireNotNull(request.path)
                    audioPaths.add(path)
                    when {
                        rejection == 422 && path == versioned -> MockResponse().setResponseCode(422)
                        rejection == 503 && audioPaths.size == 1 -> MockResponse().setResponseCode(503)
                        else -> MockResponse().withWebSocketUpgrade(audioListener())
                    }
                }
                else -> {
                    val format = requireNotNull(request.requestUrl?.queryParameter("format"))
                    formats.add(format)
                    MockResponse().withWebSocketUpgrade(waterListener(format))
                }
            }
        }
        server.start()
        val serverUrl = server.url("/").toString()
        timer.scheduleAtFixedRate({
            soundSockets.forEach { socket ->
                if (socket.send((byteArrayOf(0x81.toByte(), 0x1f, 0x40) + ByteArray(6) { 0x84.toByte() }).toByteString())) audioPackets.incrementAndGet()
            }
            waterSockets.keys.forEach { it.send(ByteArray(128).toByteString()) }
        }, 100, 100, TimeUnit.MILLISECONDS)
        val runtime = (context.applicationContext as RadiolaApplication).webSdr
        var oldUrl: String? = null; var oldName = ""; var oldSource = ReceiverSource.USB; var oldMode = DemodulationMode.AM
        var oldFrequency = 0L; var oldPage = OnlinePage.RADIO
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            try {
                main {
                    oldUrl = runtime.receiverUrl; oldName = runtime.receiverName; oldSource = runtime.source
                    oldPage = runtime.page
                    runtime.disconnect()
                    runtime.selectSource(ReceiverSource.WEB_SDR)
                    oldMode = runtime.session.mode; oldFrequency = runtime.session.frequencyHz
                    runtime.select(InternetServer(serverUrl, "Test receiver", "", 0f, 0f, null, emptyList()))
                    runtime.connect()
                }
                await("Audio did not start") { runtime.session.state == ReceiverConnectionState.Connected && runtime.session.frame != null }
                if (unknownWfc4) {
                    assertEquals("12", formats.first())
                    assertEquals("9", formats.last())
                    assertEquals(1, audioConnections.get())
                }
                val owned = runtime.session
                main { assertEquals(50_000_000L, owned.frequencyHz) }
                await("Initial viewport must cover the whole band") {
                    waterSockets.values.any { (zoom, start) -> zoom == 1 && start == 0 }
                }
                val waterCount = waterConnections.get()
                Thread.sleep(3100)
                assertEquals("Healthy waterfall was restarted by watchdog", waterCount, waterConnections.get())
                repeat(10) { i -> main { owned.setWaterfallViewport(7_000_000L + i * 20000, 1_000_000) }; Thread.sleep(80) }
                Thread.sleep(400)
                assertEquals("Viewport reopened sockets", waterCount, waterConnections.get())
                scenario.recreate()
                await("Session did not survive Activity recreation") { runtime.session === owned && owned.state == ReceiverConnectionState.Connected }
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                val hiddenPackets = audioPackets.get()
                val history = owned.waterfallHistory
                val revision = history.revision
                val lastRow = history.timestampAt(history.newestRow)
                await("Audio stopped in background") { audioPackets.get() >= hiddenPackets + 4 }
                main {
                    assertEquals(ReceiverConnectionState.Connected, owned.state)
                    assertEquals(revision, history.revision)
                }
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                await("No new rows on resume") { history.revision > revision }
                main {
                    assertSame(history, owned.waterfallHistory)
                    assertTrue((0 until history.size).any { history.timestampAt(history.rowAtAge(it)) == lastRow })
                }
                val packets = audioPackets.get()
                val beforeRetry = formats.size
                waterSockets.keys.toList().forEach { it.close(1011, "test water failure") }
                await("Waterfall did not reconnect") { waterConnections.get() > waterCount && owned.waterfallWarning == null }
                main { assertEquals(ReceiverConnectionState.Connected, owned.state) }
                assertTrue("Audio stopped during waterfall recovery", audioPackets.get() > packets)
                if (unknownWfc4) assertEquals("12", formats[beforeRetry])
                assertEquals("9", formats.last())
                val audioCount = audioConnections.get()
                soundSockets.toList().forEach { it.close(1011, "test audio failure") }
                await("Audio did not reconnect") { audioConnections.get() > audioCount && owned.state == ReceiverConnectionState.Connected }
                val expected = when (rejection) {
                    422 -> listOf(versioned, plain, versioned, plain)
                    503 -> listOf(versioned, versioned, versioned)
                    else -> listOf(versioned, versioned)
                }
                assertEquals(expected, audioPaths.toList())
                main { owned.tune(oldFrequency); owned.requestMode(oldMode) }
                soundSockets.toList().forEach { it.close(1011, "test cancel retry") }
                await("Audio retry was not scheduled") { owned.state == ReceiverConnectionState.Connecting }
                main { assertTrue("Reconnect status was not exposed", owned.reconnecting) }
                val stoppedHistory = owned.waterfallHistory
                main { context.startService(Intent(context, WebSdrService::class.java).setAction(WebSdrService.STOP)) }
                await("STOP failed to cancel receiver") { !owned.active && runtime.serviceOwner == null }
                main {
                    assertSame("Disconnect must preserve the waterfall surface key", stoppedHistory, owned.waterfallHistory)
                    assertEquals(0, stoppedHistory.size)
                }
                val count = server.requestCount
                Thread.sleep(1500)
                assertEquals("Receiver reconnected after STOP", count, server.requestCount)
            } finally {
                main {
                    runtime.disconnect()
                    runtime.selectServer(oldUrl, oldName)
                    runtime.selectSource(oldSource); runtime.selectPage(oldPage)
                }
                timer.shutdownNow(); server.shutdown()
            }
        }
    }
}
