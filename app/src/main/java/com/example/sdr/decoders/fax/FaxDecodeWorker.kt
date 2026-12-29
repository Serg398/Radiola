package com.example.sdr.decoders.fax

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.decoders.FaxControls
import com.example.sdr.decoders.FaxFormat
import com.example.sdr.decoders.DecoderThread
import java.util.concurrent.ArrayBlockingQueue

internal data class FaxInformation(
    val pages: List<Bitmap> = emptyList(), val width: Int = 1809, val lines: Int = 0,
    val status: String = "Ready", val lpm: Int = 120, val ioc: Int = 576,
    val revision: Long = 0,
)

/** Bounded audio queue, independent DSP thread, immutable 64-row image tiles for Compose. */
internal class FaxDecodeWorker : FaxControls, AutoCloseable {
    private data class Message(val epoch: Long, val samples: ShortArray? = null, val rate: Int = 0,
        val channels: Int = 1, val action: (() -> Unit)? = null)
    private val queue = ArrayBlockingQueue<Message>(64)
    @Volatile private var available = false
    @Volatile override var decoding = false; private set
    @Volatile private var closed = false
    @Volatile private var epoch = 0L
    private var workingEpoch = 0L
    @Volatile private var info = FaxInformation()
    private var frequency = 0L
    override var selectedFormat by mutableStateOf(FaxFormat()); private set
    private var revision = 0L
    private var lines = 0
    private val complete = ArrayList<Bitmap>()
    private var pixels = IntArray(0)
    private var decoder: FaxDecoder = createDecoder()
    private val thread = DecoderThread("FaxDecoder") {
        try {
            while (!closed && (acceptsAudio() || queue.isNotEmpty())) {
                val message = queue.take()
                if (message.epoch == epoch) {
                    workingEpoch = message.epoch
                    try {
                        if (message.action != null) message.action.invoke()
                        else if (acceptsAudio() && message.samples != null) {
                            decoder.process(message.samples, message.rate, message.channels)
                            if (info.status != decoder.status && lines < MAX_LINES) publish()
                        }
                    } catch (e: Exception) { decoding = false; publish(e.message ?: "FAX decoding failed") }
                }
            }
        } catch (_: InterruptedException) { /* closed */ }
    }

    private fun createDecoder(format: FaxFormat = selectedFormat): FaxDecoder = FaxDecoder(format.lpm, format.ioc, onStart = { clearImage(); publish() }) { row ->
        if (workingEpoch == epoch && lines < MAX_LINES) {
            renderRow(row, lines); lines++
            if (lines == MAX_LINES) { decoder.stop(); decoding = false; publish("Image limit reached") }
            else publish()
        }
    }
    // A rapid tune or enable can supersede a pending format command in the queue.
    private fun restart(idleStatus: String, clear: Boolean = false) {
        epoch++
        queue.clear()
        command {
            val format = selectedFormat
            val changed = decoder.lpm != format.lpm || decoder.ioc != format.ioc
            decoder = createDecoder(format)
            if (available && decoding) {
                decoder.manualStart() // onStart clears and publishes exactly once.
            } else {
                if (clear || changed) clearImage()
                publish(idleStatus)
            }
        }
    }

    private fun clearImage() {
        lines = 0
        complete.clear()
    }

    private fun tile(height: Int) = Bitmap.createBitmap(pixels, decoder.width, height, Bitmap.Config.ARGB_8888)

    private fun publish(status: String = decoder.status) {
        if (workingEpoch != epoch) return
        val height = lines % TILE_ROWS
        val pages = buildList(complete.size + 1) {
            addAll(complete)
            if (height != 0) add(tile(height))
        }
        info = FaxInformation(pages, decoder.width, lines, status, decoder.lpm, decoder.ioc, ++revision)
    }

    private fun renderRow(row: ByteArray, index: Int) {
        val width = decoder.width
        if (pixels.size < width * TILE_ROWS) pixels = IntArray(width * TILE_ROWS)
        val y = index % TILE_ROWS
        val offset = y * width
        for (x in 0 until width) {
            val gray = row[x].toInt() and 255
            pixels[offset + x] = 0xff000000.toInt() or (gray * 0x010101)
        }
        if (y == TILE_ROWS - 1) complete.add(tile(TILE_ROWS))
    }

    private fun command(action: () -> Unit) {
        if (closed) return
        if (!queue.offer(Message(epoch, action = action))) {
            epoch++; queue.clear(); queue.offer(Message(epoch, action = action))
        }
        thread.start()
    }
    @Synchronized fun configure(active: Boolean, hz: Long) {
        if (closed || available == active && frequency == hz) return
        val changed = frequency != hz
        available = active
        frequency = hz
        restart(if (active) "Ready" else "Stopped", clear = changed)
    }
    fun acceptsAudio() = available && decoding && !closed
    override fun snapshot() = info
    @Synchronized fun offer(samples: ShortArray, count: Int, rate: Int, channels: Int, offset: Int = 0) {
        if (!acceptsAudio() || count == 0) return
        require(offset >= 0 && count > 0 && count <= samples.size - offset && rate > 0 &&
            channels in 1..2 && count % channels == 0 && offset % channels == 0)
        if (!queue.offer(Message(epoch, samples.copyOfRange(offset, offset + count), rate, channels))) {
            epoch++; queue.clear(); decoding = false
            command { decoder.stop(); publish("Audio gap — restart Decode") }
        }
    }
    @Synchronized override fun enable(value: Boolean) {
        decoding = value
        restart("Paused")
    }
    @Synchronized override fun clear() = restart("Ready", clear = true)

    @Synchronized override fun format(lpm: Int, ioc: Int) {
        val format = FaxFormat(lpm, ioc)
        require(format.valid)
        selectedFormat = format
        restart("Ready", clear = true)
    }
    @Synchronized override fun close() { closed = true; available = false; queue.clear(); thread.interrupt() }

    companion object { const val MAX_LINES = 2500; private const val TILE_ROWS = 64 }
}
