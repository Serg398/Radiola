package com.example.sdr.sources.websdr

import com.example.sdr.receiver.ReceiverBand

internal interface AudioStream {
    fun send(command: String): Boolean
    fun cancel()
    fun keepAlive() {}
}

internal interface WaterfallStream {
    fun update(window: WebSdrWaterfallWindow): Boolean
    fun takeDiagnostics(): String = ""
    fun close()
    fun keepAlive() {}
}

internal typealias SessionPost = (() -> Unit) -> Unit
internal typealias AudioSink = (Int, ShortArray, Float?) -> Unit
// A null row confirms the RF window and stream health without allocating display data.
internal typealias WaterfallSink = (FloatArray?, Long, Int, Long, WebSdrWaterfallWindow) -> Unit

internal fun ReceiverBand.connectionFrequency(previous: Long, recovering: Boolean) =
    if (recovering && contains(previous)) previous else centerHz

// Band numbering can change after a server restart. Match the actual RF interval.
internal fun ReceiverBand.intervalId() = "$centerHz:$spanHz"

internal fun List<ReceiverBand>.indexOfInterval(id: String?) =
    if (id == null) -1 else indexOfFirst { it.intervalId() == id }

internal fun List<ReceiverBand>.connectionBand(saved: String?, previous: Long): Int {
    val index = indexOfInterval(saved)
    return if (index >= 0) index else indexOfFirst { it.contains(previous) }.coerceAtLeast(0)
}
