package com.example.sdr.sources.rtltcp

import com.example.sdr.receiver.ReceiverRetryPolicy

/** A successful handshake alone says nothing about IQ delivery. Owned by the main thread. */
internal class RtlTcpBackoff {
    private var attempt = 0
    private var previousBlocks = 0L
    private var flowingSince: Long? = null

    fun nextDelayMs(): Long {
        previousBlocks = 0
        flowingSince = null
        return ReceiverRetryPolicy.delayMs(attempt++)
    }

    fun observe(nowMs: Long, blocks: Long) {
        if (attempt == 0) return
        if (blocks <= previousBlocks) flowingSince = null
        else {
            val since = flowingSince ?: nowMs
            flowingSince = since
            if (nowMs - since >= 5_000) return reset()
        }
        previousBlocks = blocks
    }

    fun reset() {
        attempt = 0
        previousBlocks = 0
        flowingSince = null
    }
}

/** Limit rapid listener failures. A later independent fault gets a fresh retry budget. */
internal class ListenerBackoff {
    private var attempts = 0
    private var startedAt: Long? = null

    fun listening(nowMs: Long) { startedAt = nowMs }

    fun nextDelayMs(nowMs: Long): Long? {
        startedAt?.let { if (nowMs - it >= 30_000) attempts = 0 }
        startedAt = null
        return if (attempts < 3) ReceiverRetryPolicy.delayMs(attempts++) else null
    }
}
