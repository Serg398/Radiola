package com.example.sdr

import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.audio.RadioRecording
import com.example.sdr.audio.recordings
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingLoadTest {
    @Test @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun smallStereoWritesPreserveBurstAndFinalPartialBlock() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val resolver = app.contentResolver
        val mode = "TEST" + UUID.randomUUID().toString().replace("-", "")
        val samples = ShortArray(96)
        try {
            instrumentation.runOnMainSync { RadioRecording.start(app, 7100000L, mode) }
            val start = System.nanoTime()
            repeat(1000) { RadioRecording.offer(samples, 0, samples.size, 48000, 2) }
            val elapsed = System.nanoTime() - start
            instrumentation.runOnMainSync { RadioRecording.stop() }
            val entry = withTimeout(10000) {
                while (RadioRecording.active || RadioRecording.saving) delay(20)
                resolver.recordings().first { rows -> rows.any { it.mode == mode } }.first { it.mode == mode }
            }
            Log.i("RecordingLoad", "1000 writes: $elapsed ns, stored ${entry.durationMs} ms")
            assertTrue("Stored ${entry.durationMs} ms", entry.durationMs in 990L..1100L)
        } finally {
            resolver.delete(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.DISPLAY_NAME + " LIKE ?", arrayOf("%$mode.m4a"))
        }
    }
}
