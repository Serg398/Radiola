package com.example.sdr.audio

import java.util.ArrayDeque

/** Bounded by audio duration at any sample rate. Producers never wait for the consumer. */
internal class WebSdrPcmQueue(private val maximumMs: Int = 200) {
    init { require(maximumMs > 0) }
    data class Block(val rate: Int, val samples: ShortArray, val signalDbm: Float? = null) {
        init { require(rate > 0) }
        val durationUs = samples.size * 1_000_000L / rate
    }
    private val blocks = ArrayDeque<Block>()
    private var durationUs = 0L
    @Volatile var droppedUs = 0L
        private set
    @Synchronized fun offer(block: Block) {
        if (block.samples.isEmpty()) return
        val maximumSamples = (block.rate.toLong() * maximumMs / 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val accepted = if (block.samples.size > maximumSamples) {
            val kept = block.samples.copyOfRange(block.samples.size - maximumSamples, block.samples.size)
            val trimmed = block.copy(samples = kept)
            droppedUs += block.durationUs - trimmed.durationUs
            trimmed
        } else block
        if (accepted.samples.isEmpty()) return
        blocks.addLast(accepted); durationUs += accepted.durationUs
        while (durationUs > maximumMs * 1000L || blocks.size > 128) {
            val old = blocks.removeFirst()
            durationUs -= old.durationUs
            val excess = durationUs + old.durationUs - maximumMs * 1000L
            if (blocks.size < 128 && excess > 0 && excess < old.durationUs) {
                // Trim only the excess; discarding an entire codec packet turns a
                // short network burst into a much larger audible gap.
                val removed = ((excess * old.rate + 999_999) / 1_000_000).toInt().coerceAtMost(old.samples.size)
                val remaining = old.copy(samples = old.samples.copyOfRange(removed, old.samples.size))
                droppedUs += old.durationUs - remaining.durationUs
                if (remaining.samples.isNotEmpty()) {
                    blocks.addFirst(remaining); durationUs += remaining.durationUs
                }
            } else droppedUs += old.durationUs
        }
    }
    @Synchronized fun poll(): Block? = blocks.pollFirst()?.also { durationUs -= it.durationUs }
    @Synchronized fun milliseconds(): Int = (durationUs / 1000).toInt()
    @Synchronized fun clear() { blocks.clear(); durationUs = 0 }
}
