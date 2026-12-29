package com.example.sdr.sources.kiwi

import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.receiver.FrequencyAxis
import com.example.sdr.sources.websdr.AudioStream
import com.example.sdr.sources.websdr.WaterfallStream
import com.example.sdr.sources.websdr.WaterfallSink
import com.example.sdr.sources.websdr.WebSdrWaterfallWindow
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

internal abstract class KiwiSocket(protected val access: KiwiAccess, private val failure: (KiwiFailure) -> Unit) : WebSocketListener() {
    private val closed = AtomicBoolean()
    private lateinit var socket: WebSocket
    protected lateinit var endpoint: HttpUrl
        private set
    @Volatile private var authenticated = false
    // Tuning is re-sent on audio_rate, and wf_setup reads the latest viewport.
    private var nextKeepAlive = 0L
    protected val setup = KiwiSetup()

    protected fun start(client: OkHttpClient, request: Request) {
        socket = client.newWebSocket(request, this)
    }
    override fun onOpen(webSocket: WebSocket, response: Response) {
        if (closed.get()) return webSocket.cancel()
        endpoint = response.request.url
        val auth = access.auth(endpoint)
        if (auth == null) {
            fail(KiwiFailure.CREDENTIAL_REDIRECT)
            webSocket.cancel()
            return
        }
        webSocket.send(auth)
    }
    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        if (closed.get() || bytes.size < 4) return
        // Audio and waterfall packets dominate traffic. Dispatch them without decoding control text.
        if (bytes[0] != MSG[0]) return packet(bytes)
        if (!bytes.startsWith(MSG)) return
        if (bytes.startsWith(MARKERS)) {
            if (bytes.size <= 2_000_000) markers(bytes.substring(MARKERS.size).utf8())
            return
        }
        // Ignore large configuration messages unrelated to playback.
        if (bytes.size > 8192) return
        val msg = bytes.substring(4).utf8()
        // Read the whole MSG before using the setup fields, regardless of token order.
        var ready: String? = null
        var readyValue = ""
        for (pair in msg.split(' ')) {
            if (closed.get()) return
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            when (key) {
                "bandwidth", "center_freq", "zoom_max", "wf_fft_size" -> setup.accept(key, value)
                "audio_rate", "wf_setup" -> { ready = key; readyValue = value }
                "badp" -> when (value) {
                    "0" -> authenticated = true
                    "1" -> fail(KiwiFailure.PASSWORD)
                    else -> fail(KiwiFailure.REJECTED)
                }
                "too_busy", "monitor" -> fail(KiwiFailure.BUSY)
                "down", "inactivity_timeout", "ip_limit" -> fail(KiwiFailure.REJECTED)
                "redirect" -> {
                    val url = runCatching { kiwiAddress(URLDecoder.decode(value, "UTF-8")) }.getOrNull()
                    if (url == null) fail(KiwiFailure.REJECTED) else redirect(url)
                }
                else -> control(webSocket, key, value)
            }
        }
        if (!closed.get() && ready != null) control(webSocket, ready, readyValue)
    }
    protected open fun markers(json: String) {}
    protected abstract fun control(ws: WebSocket, key: String, value: String)
    protected abstract fun packet(bytes: ByteString)
    protected open fun redirect(url: HttpUrl) = fail(KiwiFailure.BUSY)
    protected fun heartbeat() {
        val now = System.nanoTime()
        if (authenticated && !closed.get() && now >= nextKeepAlive) {
            socket.send("SET keepalive")
            nextKeepAlive = now + 5_000_000_000L
        }
    }
    protected fun sendCommand(value: String) = !closed.get() && (!authenticated || socket.send(value))
    protected fun stop() {
        closed.set(true)
        socket.cancel()
    }
    protected fun fail(message: KiwiFailure) {
        if (closed.compareAndSet(false, true)) failure(message)
    }
    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(code, null)
        fail(KiwiFailure.CLOSED)
    }
    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = fail(KiwiFailure.NETWORK)

    protected companion object {
        val MARKERS = "MSG mkr=".encodeUtf8()
        val MSG = "MSG".encodeUtf8()
        val SND = "SND".encodeUtf8()
        val WF = "W/F".encodeUtf8()
    }
}

internal class KiwiAudioStream(client: OkHttpClient, request: Request,
    private val onReady: (Int, KiwiSetup) -> Unit,
    private val onAudio: (Int, ShortArray, Float?) -> Unit,
    private val onRedirect: (HttpUrl) -> Unit,
    access: KiwiAccess,
    onFailure: (KiwiFailure) -> Unit,
) : KiwiSocket(access, onFailure), AudioStream {
    private var rate = 0
    init { start(client, request) }

    override fun redirect(url: HttpUrl) = onRedirect(url)
    override fun control(ws: WebSocket, key: String, value: String) {
        if (key != "audio_rate" || rate != 0) return
        rate = value.toIntOrNull()?.takeIf { it in 8000..48000 } ?: return
        ws.send("SET AR OK in=$rate out=48000")
        ws.send(access.identity(endpoint))
        ws.send("SET compression=0")
        ws.send("SET agc=1 hang=0 thresh=-100 slope=6 decay=1000 manGain=50")
        onReady(rate, setup.copy())
    }
    override fun packet(bytes: ByteString) {
        if (rate == 0 || !bytes.startsWith(SND)) return
        val samples = KiwiProtocol.pcm(bytes) ?: return
        onAudio(rate, samples, KiwiProtocol.signal(bytes))
    }
    override fun send(command: String) = sendCommand(command)
    override fun cancel() = stop()
    override fun keepAlive() = heartbeat()
}

internal class KiwiWaterfallStream(client: OkHttpClient, request: Request,
    private val status: ReceiverBand,
    private val soundSetup: KiwiSetup,
    private val onSetup: (KiwiWaterfallStream, KiwiSpectrum) -> Unit,
    private val onAxis: (FrequencyAxis?) -> Unit,
    private val onRow: WaterfallSink,
    private val displayVisible: () -> Boolean,
    access: KiwiAccess,
    onFailure: (KiwiFailure) -> Unit,
) : KiwiSocket(access, onFailure), WaterfallStream {
    @Volatile private var target: WebSdrWaterfallWindow? = null
    private var calibration = 0
    private var spectrum: KiwiSpectrum? = null

    override fun markers(json: String) {
        val band = spectrum?.available ?: return
        // A malformed/unsupported response must not terminate either stream.
        val axis = runCatching { KiwiMasks.parse(band, json) }.getOrElse { return }
        onAxis(axis)
    }
    init { start(client, request) }

    override fun control(ws: WebSocket, key: String, value: String) {
        when (key) {
            "wf_cal" -> calibration = value.toIntOrNull() ?: 0
            "request_dx_update" -> spectrum?.let { ws.send(KiwiMasks.query(it.available)) }
            "wf_setup" -> {
                val resolved = setup.resolve(status, soundSetup) ?: return fail(KiwiFailure.NO_BANDS)
                spectrum = resolved
                onSetup(this, resolved)
            }
        }
    }

    fun begin(window: WebSdrWaterfallWindow, band: ReceiverBand) {
        sendCommand("SET wf_comp=0")
        update(window)
        sendCommand("SET maxdb=-10 mindb=-130")
        sendCommand("SET wf_speed=4")
        sendCommand(KiwiMasks.query(band))
    }

    override fun packet(bytes: ByteString) {
        val window = target ?: return
        val scale = spectrum ?: return
        if (bytes.size != 16 + scale.fftSize || !bytes.startsWith(WF) ||
            KiwiProtocol.zoom(bytes) != window.zoom || KiwiProtocol.start(bytes) != window.start) return
        val bins = if (displayVisible()) KiwiProtocol.bins(bytes, calibration) else null
        onRow(bins, scale.centerHz(window),
            scale.capture.spanHz shr window.zoom, System.nanoTime(), window)
    }
    override fun update(window: WebSdrWaterfallWindow): Boolean {
        target = window
        return sendCommand("SET zoom=${window.zoom} start=${window.start}")
    }
    override fun close() = stop()
    override fun keepAlive() = heartbeat()
}
