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
internal typealias WaterfallSink = (FloatArray, Long, Int, Long, WebSdrWaterfallWindow) -> Unit

internal fun ReceiverBand.connectionFrequency(previous: Long, recovering: Boolean) =
    if (recovering && contains(previous)) previous else centerHz
