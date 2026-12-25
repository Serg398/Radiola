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
import kotlin.concurrent.thread

/** Only the audio worker copies PCM. The writer owns the codec and storage. */
internal object RadioRecording {
    @Volatile private var session: RecordingBuffer? = null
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
        val job = RecordingBuffer()
        session = job
        active = true
        thread(name = "RadioRecording") {
            val message = try {
                job.awaitFormat()
                saveRecording(app, name) { fd ->
                    encodeM4a(fd, job.rate, job.channels, job::drain)
                }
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

    fun stop() {
        val job = session ?: return
        active = false
        saving = true
        job.finish()
    }

    fun offer(samples: ShortArray, offset: Int, count: Int, rate: Int, channels: Int) {
        session?.offer(samples, offset, count, rate, channels)
    }
}
