package com.example.sdr.decoders

/**
 * One consumer per decoder. A start racing with the consumer's exit must not
 * leave queued PCM stranded. Only control commands need this lock.
 */
internal class DecoderThread(private val name: String, private val consume: () -> Unit) {
    private var thread: Thread? = null
    private var requested = false

    @Synchronized fun start() {
        if (thread == null) {
            thread = Thread(::run, name).apply { isDaemon = true; start() }
        } else {
            requested = true
        }
    }

    private fun run() {
        while (true) {
            consume()
            synchronized(this) {
                if (!requested) {
                    thread = null
                    return
                }
                requested = false
            }
        }
    }

    @Synchronized fun interrupt() {
        requested = false
        thread?.interrupt()
    }
}
