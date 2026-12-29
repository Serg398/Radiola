package com.example.sdr.sources.websdr

import com.example.sdr.receiver.ReceiverBand
import okhttp3.*
import okio.ByteString

/** Persistent stateful decoders. Every packet is decoded, only confirmed matching RF windows join. */
internal class WebSdrWaterfallStream(
    private val client: OkHttpClient,
    private val request: (String) -> Request,
    private val band: ReceiverBand,
    initialWindow: WebSdrWaterfallWindow,
    private val onRow: WaterfallSink,
    private val onFailure: (String) -> Unit,
    private val displayVisible: () -> Boolean = { true },
    private val onUnsupportedWfc4: () -> Unit = { onFailure("Unsupported WFC4 header") },
) : WaterfallStream {
    private val lock = Any()
    private var target = initialWindow
    private var confirmedWindow: WebSdrWaterfallWindow? = null
    private val sockets = mutableListOf<WebSocket>()
    private val tileCount = initialWindow.width / 1024
    private var pending: FloatArray? = null
    private val fresh = BooleanArray(tileCount)
    private val rowWindows = arrayOfNulls<WebSdrWaterfallWindow>(tileCount)
    private var closed = false
    private val received = IntArray(tileCount)
    private val matching = IntArray(tileCount)
    private val overwritten = IntArray(tileCount)
    private var joined = 0
    private var waitingSince = 0L
    private var maximumWaitNs = 0L
    override fun takeDiagnostics(): String = synchronized(lock) {
        val value = "tiles=${received.joinToString("/")} matched=${matching.joinToString("/")} " +
            "overwritten=${overwritten.joinToString("/")} joined=$joined joinMaxMs=${maximumWaitNs / 1_000_000}"
        received.fill(0); matching.fill(0); overwritten.fill(0); joined = 0; maximumWaitNs = 0
        value
    }
    @Volatile var confirmedAtNanos = 0L
        private set

    init {
        repeat(tileCount) { tile ->
            val decoder = WebSdrWaterfallDecoder(format = band.waterfallFormat)
            val initialStart = tileStart(initialWindow, tile)
            sockets += client.newWebSocket(request("/~~waterstream${band.index}?format=${band.waterfallFormat.code}&width=1024&zoom=${initialWindow.zoom}&start=$initialStart"),
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) = synchronized(lock) {
                        if (closed) webSocket.cancel() else webSocket.send(command(target, tile))
                        Unit
                    }
                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        try {
                            // Retain predictor state even while an old window is being discarded.
                            val levels = decoder.decode(bytes.toByteArray())
                            if (levels == null) {
                                if (decoder.unsupportedWfc4) failOnce(onUnsupportedWfc4)
                                return
                            }
                            synchronized(lock) {
                                received[tile]++
                                if (closed || !decoder.positionKnown) return
                                fun matches(window: WebSdrWaterfallWindow) = decoder.zoom == window.zoom &&
                                    decoder.start == tileStart(window, tile)
                                val coordinates = when {
                                    matches(target) -> target
                                    confirmedWindow?.let { matches(it) } == true -> confirmedWindow!!
                                    else -> return
                                }
                                matching[tile]++
                                val now = System.nanoTime()
                                // Never combine tiles collected without pixels with the first visible row.
                                val visible = displayVisible()
                                if (visible != (pending != null)) {
                                    fresh.fill(false)
                                    pending = if (visible) FloatArray(target.width) else null
                                }
                                if (fresh.none { it }) waitingSince = now
                                if (fresh[tile]) overwritten[tile]++
                                pending?.let { decoder.writeDb(levels, it, tile * 1024) }
                                fresh[tile] = true; rowWindows[tile] = coordinates
                                if (!fresh.all { it } || rowWindows.any { it != coordinates }) return
                                joined++
                                maximumWaitNs = maxOf(maximumWaitNs, now - waitingSince)
                                fresh.fill(false)
                                val window = coordinates
                                if (window == target) confirmedWindow = window
                                val span = (band.spanHz.toDouble() * window.width / 1024 / (1L shl window.zoom)).toInt().coerceAtLeast(1)
                                val center = (band.lowHz + window.start.toDouble() / (1024L shl band.maxZoom) * band.spanHz + span / 2).toLong()
                                val bins = pending
                                pending = null
                                confirmedAtNanos = System.nanoTime()
                                onRow(bins, center, span, confirmedAtNanos, window)
                            }
                        } catch (error: Exception) { failed("Invalid waterfall: ${error.message}") }
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = failed("Waterfall connection lost")
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = failed("Waterfall connection closed")
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
                })
        }
    }
    override fun update(window: WebSdrWaterfallWindow): Boolean = synchronized(lock) {
        if (closed || window.width != target.width) return false
        if (window == target) return true
        target = window; fresh.fill(false); rowWindows.fill(null); waitingSince = 0
        sockets.forEachIndexed { tile, socket -> socket.send(command(window, tile)) }
        true
    }
    override fun close() = synchronized(lock) {
        closed = true; sockets.forEach { it.cancel() }; sockets.clear()
    }
    private fun failed(message: String) = failOnce { onFailure(message) }

    private inline fun failOnce(report: () -> Unit) {
        synchronized(lock) { if (closed) return; closed = true; sockets.forEach { it.cancel() }; sockets.clear() }
        report()
    }
    private fun tileStart(window: WebSdrWaterfallWindow, tile: Int) =
        window.start + (tile * (1024L shl (band.maxZoom - window.zoom))).toInt()
    private fun command(window: WebSdrWaterfallWindow, tile: Int) =
        "GET /~~waterparam?band=${band.index}&zoom=${window.zoom}&start=${tileStart(window, tile)}&slow=1&scale=1"
}
