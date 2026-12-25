package com.example.sdr.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.R
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Only the audio worker copies PCM. The writer owns the codec and storage. */
internal object RadioRecording {
    @Volatile private var session: Session? = null
    var active by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set

    fun start(context: Context, hz: Long, mode: String) {
        if (active || saving) return
        val app = context.applicationContext
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.US))
        val mhz = String.format(Locale.US, if (hz % 1000L == 0L) "%.3f" else "%.6f", hz / 1_000_000.0)
        val name = "${time}_${mhz}MHz_$mode.m4a"
        val job = Session()
        session = job
        active = true
        thread(name = "RadioRecording") {
            val message = try {
                job.write(app, name)
                app.getString(if (job.interrupted) R.string.record_partial else R.string.record_saved, name)
            } catch (error: Exception) {
                Log.e("RadioRecording", "Recording failed", error)
                app.getString(R.string.record_error)
            }
            Handler(Looper.getMainLooper()).post {
                session = null
                active = false
                saving = false
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun endStream() { session?.finish() }

    fun stop() {
        val job = session ?: return
        active = false
        saving = true
        job.finish()
    }

    fun offer(samples: ShortArray, offset: Int, count: Int, rate: Int, channels: Int) {
        session?.offer(samples, offset, count, rate, channels)
    }

    private class Block {
        val samples = ShortArray(4096)
        var size = 0
        var rate = 0
        var channels = 0
    }

    private class Session {
        private val capacity = 64
        private val free = ArrayBlockingQueue<Block>(capacity).apply { repeat(capacity) { add(Block()) } }
        private val pending = ArrayBlockingQueue<Block>(capacity)
        @Volatile private var finished = false
        @Volatile var interrupted = false

        @Synchronized fun finish() { finished = true }

        @Synchronized fun offer(samples: ShortArray, offset: Int, count: Int, rate: Int, channels: Int) {
            if (finished) return
            var position = offset
            while (position < offset + count) {
                val block = free.poll()
                if (block == null) {
                    // Preserve the playable prefix rather than introducing gaps or stalling playback.
                    interrupted = true
                    finished = true
                    return
                }
                block.size = minOf(block.samples.size, offset + count - position)
                block.rate = rate
                block.channels = channels
                samples.copyInto(block.samples, 0, position, position + block.size)
                pending.add(block)
                position += block.size
            }
        }

        fun write(context: Context, name: String) {
            val first = pending.poll(2, TimeUnit.SECONDS) ?: error("No receiver audio")
            val rate = first.rate
            val channels = first.channels
            saveRecording(context, name) { fd ->
                encodeM4a(fd, rate, channels) { append ->
                    append(first.samples, first.size)
                    free.add(first)
                    while (!finished || pending.isNotEmpty()) {
                        val block = pending.poll(100, TimeUnit.MILLISECONDS) ?: continue
                        if (block.rate != rate || block.channels != channels) {
                            interrupted = true
                            break
                        }
                        append(block.samples, block.size)
                        free.add(block)
                    }
                }
            }
        }
    }
}
