package com.example.sdr.sources.websdr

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
