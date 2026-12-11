package com.example.sdr.decoders.sstv

import android.graphics.Bitmap
import com.example.sdr.receiver.SstvImage
import com.example.sdr.thirdparty.robot36.RadiolaSstvEngine
import java.util.concurrent.ArrayBlockingQueue

internal enum class SstvStatus { READY, WAITING, RECEIVING, COMPLETE, PAUSED, STOPPED, AUDIO_GAP, UNSUPPORTED_RATE, FAILED }
internal data class SstvInformation(val image: SstvImage? = null, val status: SstvStatus = SstvStatus.READY)

/** Bounded, optional PCM consumer. DSP and bitmap creation never run on audio or UI threads. */
internal class SstvDecodeWorker : AutoCloseable {
    private data class Message(val epoch: Long, val samples: ShortArray? = null, val rate: Int = 0,
        val channels: Int = 1, val durationUs: Long = 0, val action: (() -> Unit)? = null)
    private val queue = ArrayBlockingQueue<Message>(64)
    @Volatile private var available = false
    @Volatile private var closed = false
    @Volatile private var epoch = 0L
    @Volatile var decoding = false; private set
    @Volatile var selectedMode = AUTO; private set
    @Volatile private var info = SstvInformation()
    private var frequency = 0L
    private var queuedUs = 0L
    private var engine: RadiolaSstvEngine? = null
    private var rate = 0
    private var lastFrame = -1L
    private var lastLine = -1
    private var revision = 0L
    private val thread = Thread({
        try {
            while (!closed) {
                val message = queue.take()
                synchronized(this) { if (message.epoch == epoch) queuedUs = (queuedUs - message.durationUs).coerceAtLeast(0) }
                if (message.epoch != epoch) continue
                try {
                    if (message.action != null) message.action.invoke()
                    else if (acceptsAudio() && message.samples != null) {
                        if (message.rate !in 6000..96000) {
                            fail(message.epoch, SstvStatus.UNSUPPORTED_RATE); continue
                        }
                        if (rate != message.rate || engine == null) {
                            reset(); rate = message.rate
                            engine = RadiolaSstvEngine(rate, selectedMode)
                            synchronized(this) {
                                if (message.epoch == epoch) info = info.copy(status = SstvStatus.WAITING)
                            }
                        }
                        val current = engine!!
                        current.process(message.samples, 0, message.samples.size, message.channels)
                        if (message.epoch != epoch) continue
                        if (current.lines >= 0 && (current.frameSequence != lastFrame || current.lines != lastLine)) {
                            val pixels = current.copyPixels()
                            val bitmap = Bitmap.createBitmap(pixels, current.width, current.height, Bitmap.Config.ARGB_8888)
                            val image = SstvImage(bitmap, current.mode, "", current.lines, ++revision)
                            synchronized(this) {
                                if (message.epoch == epoch) {
                                    info = SstvInformation(image, if (current.lines == current.height) SstvStatus.COMPLETE else SstvStatus.RECEIVING)
                                    lastFrame = current.frameSequence; lastLine = current.lines
                                }
                            }
                        }
                    }
                } catch (_: Exception) { fail(message.epoch, SstvStatus.FAILED) }
            }
        } catch (_: InterruptedException) { /* closed */ }
        finally { reset() }
    }, "SstvDecoder").apply { isDaemon = true; start() }

    private fun reset() { engine = null; rate = 0; lastFrame = -1; lastLine = -1 }
    @Synchronized private fun fail(token: Long, status: SstvStatus) {
        if (token != epoch || closed) return
        decoding = false; epoch++; queue.clear(); queuedUs = 0
        queue.offer(Message(epoch, action = { reset() }))
        info = info.copy(status = status)
    }
    @Synchronized private fun restart(clear: Boolean, status: SstvStatus) {
        epoch++; queue.clear(); queuedUs = 0
        info = if (clear) SstvInformation(status = status) else info.copy(status = status)
        queue.offer(Message(epoch, action = { reset() }))
    }
    @Synchronized fun configure(active: Boolean, hz: Long) {
        if (closed || active == available && frequency == hz) return
        val changed = frequency != hz
        available = active; frequency = hz
        restart(changed, if (!active) SstvStatus.STOPPED else if (decoding) SstvStatus.WAITING else SstvStatus.READY)
    }
    fun acceptsAudio() = available && decoding && !closed
    fun snapshot() = info
    @Synchronized fun offer(samples: ShortArray, count: Int, rate: Int, channels: Int, offset: Int = 0) {
        if (!acceptsAudio() || count == 0) return
        require(rate > 0 && channels in 1..2 && offset >= 0 && count > 0 && count <= samples.size - offset &&
            count % channels == 0 && offset % channels == 0)
        val duration = count * 1_000_000L / channels / rate
        if (duration > 1_000_000 || queuedUs + duration > 2_000_000 || queue.remainingCapacity() == 0) {
            fail(epoch, SstvStatus.AUDIO_GAP); return
        }
        queue.add(Message(epoch, samples.copyOfRange(offset, offset + count), rate, channels, duration))
        queuedUs += duration
    }
    @Synchronized fun enable(value: Boolean) {
        if (closed) return
        decoding = value
        restart(false, if (!value) SstvStatus.PAUSED else if (available) SstvStatus.WAITING else SstvStatus.STOPPED)
    }
    @Synchronized fun clear() {
        if (!closed) restart(true, if (acceptsAudio()) SstvStatus.WAITING else SstvStatus.READY)
    }
    @Synchronized fun selectMode(value: String) {
        require(value in MODES)
        if (closed || selectedMode == value) return
        selectedMode = value
        restart(true, if (acceptsAudio()) SstvStatus.WAITING else SstvStatus.READY)
    }
    @Synchronized override fun close() {
        closed = true; available = false; decoding = false; epoch++; queue.clear(); queuedUs = 0; thread.interrupt()
    }
    companion object {
        const val AUTO = "Auto"
        val MODES = listOf(AUTO, "Robot 36 Color", "Robot 72 Color", "Martin 1", "Martin 2",
            "Scottie 1", "Scottie 2", "Scottie DX", "Wraase SC2–180", "PD 50", "PD 90", "PD 120", "PD 160", "PD 180", "PD 240", "PD 290")
    }
}
