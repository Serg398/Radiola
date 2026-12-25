package com.example.sdr.ui.receiver

/** One uninterrupted playback interval. Seeking or resuming creates a new clock. */
internal class PlaybackClock(private var sampleMs: Int) {
    private var anchorMs = sampleMs.toFloat()
    private var sampledAt = 0L
    private var speed = 0f
    private var started = false

    fun needsSample(now: Long): Boolean =
        now - sampledAt >= if (speed == 0f) 50L else 250L

    fun positionAt(now: Long): Float = anchorMs + (now - sampledAt) * speed

    fun sync(now: Long, positionMs: Int) {
        val predicted = positionAt(now)
        when {
            positionMs <= sampleMs -> {
                anchorMs = predicted
                speed = 0f
            }
            !started -> {
                anchorMs = positionMs.toFloat()
                speed = 1f
                started = true
            }
            else -> {
                // Spread drift over two polling intervals without stepping the thumb.
                anchorMs = predicted
                speed = 1f + ((positionMs - predicted) / 500f).coerceIn(-0.05f, 0.05f)
            }
        }
        sampleMs = positionMs
        sampledAt = now
    }
}
