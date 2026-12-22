package com.example.sdr.ui.receiver

import kotlin.math.roundToInt

/** Main thread only. A draw of several pending rows counts once, a redraw counts zero. */
internal class WaterfallDrawCounter {
    private var lastRevision = -1L
    private var frames = 0
    private var startMs = 0L

    fun record(revision: Long) {
        if (lastRevision == revision) return
        lastRevision = revision
        frames++
    }

    fun reset(nowMs: Long) {
        startMs = nowMs
        frames = 0
    }

    fun sample(nowMs: Long): Int {
        val fps = (frames * 1000.0 / (nowMs - startMs).coerceAtLeast(1L)).roundToInt()
        reset(nowMs)
        return fps
    }
}
