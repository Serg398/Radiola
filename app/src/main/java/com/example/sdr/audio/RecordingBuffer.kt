package com.example.sdr.audio

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore

/**
 * One encoder consumes complete blocks. Only producers (receiver/plugin) and finish
 * share a monitor. The encoder never holds it, even when storage is slow.
 */
internal class RecordingBuffer {
    private val blocks = Array(32) { ShortArray(4096) }
    private val ready = Semaphore(0)
    private val formatReady = CountDownLatch(1)
    @Volatile private var written = 0L
    @Volatile private var consumed = 0L
    private var tail = 0
    private var finished = false
    var interrupted = false
        private set
    var rate = 0
        private set
    var channels = 0
        private set

    @Synchronized
    fun offer(samples: ShortArray, offset: Int, count: Int, rate: Int, channels: Int) {
        if (finished || count == 0) return
        if (this.rate == 0) {
            this.rate = rate
            this.channels = channels
            formatReady.countDown()
        } else if (rate != this.rate || channels != this.channels) {
            interrupted = true
            finish()
            return
        }
        var position = offset
        while (position < offset + count) {
            if (written - consumed == blocks.size.toLong()) {
                interrupted = true
                finish()
                return
            }
            val block = blocks[(written % blocks.size).toInt()]
            val size = minOf(block.size - tail, offset + count - position)
            samples.copyInto(block, tail, position, position + size)
            position += size
            tail += size
            if (tail == block.size) {
                written++
                tail = 0
                ready.release()
            }
        }
    }

    @Synchronized
    fun finish() {
        if (finished) return
        finished = true
        formatReady.countDown()
        ready.release()
    }

    fun awaitFormat() {
        formatReady.await()
        check(rate > 0) { "No receiver audio" }
    }

    /** A permit represents either a full block or the final partial block. */
    fun drain(write: (ShortArray, Int) -> Unit) {
        while (true) {
            ready.acquire()
            val block = blocks[(consumed % blocks.size).toInt()]
            if (consumed == written) {
                if (tail > 0) write(block, tail)
                return
            }
            write(block, block.size)
            consumed++
        }
    }
}
