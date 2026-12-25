package com.example.sdr

import android.media.MediaExtractor
import android.os.Build
import androidx.test.filters.SdkSuppress
import com.example.sdr.audio.deleteRecording
import com.example.sdr.audio.recordings
import com.example.sdr.audio.saveRecording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.audio.encodeM4a
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class RadioRecordingTest {
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun libraryUpdatesWhenRecordingPublishedAndRemoved() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val mode = "TEST" + UUID.randomUUID().toString().replace("-", "")
        val name = "2026-12-25_11-15-58_7.100MHz_$mode.m4a"
        val earlier = name.replace("11-15-58", "11-15-57")
        var created = false
        var removedNewest = false
        try {
            withTimeout(10000) {
                resolver.recordings().first { entries ->
                    val entry = entries.find { it.mode == mode }
                    when {
                        !created -> {
                            created = true
                            withContext(Dispatchers.IO) {
                                for (file in listOf(earlier, name)) {
                                    saveRecording(context, file) { fd ->
                                        encodeM4a(fd, 12000, 1) { append -> append(ShortArray(12000), 12000) }
                                    }
                                }
                            }
                        }
                        !removedNewest && entry != null && entries.count { it.mode == mode } == 2 -> {
                            assertEquals(entry, entries.first())
                            assertEquals("7.100", entry.title)
                            assertEquals("25.12.2026", entry.date)
                            assertEquals("11:15:58", entry.time)
                            assertTrue(resolver.deleteRecording(entry))
                            removedNewest = true
                        }
                        removedNewest && entry != null && entries.count { it.mode == mode } == 1 -> {
                            assertEquals("11:15:57", entry.time)
                            assertTrue(resolver.deleteRecording(entry))
                            return@first true
                        }
                    }
                    false
                }
                assertTrue(resolver.recordings().first().none { it.mode == mode })
            }
        } finally {
            resolver.delete(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                android.provider.MediaStore.Audio.Media.DISPLAY_NAME + " IN (?, ?)", arrayOf(earlier, name))
        }
        Unit
    }

    @Test fun recordsStereoAndNetworkAudioAtOriginalSpeed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for ((rate, channels) in listOf(48000 to 2, 12000 to 1, 8000 to 1, 7812 to 1)) {
            val file = File.createTempFile("receiver", ".m4a", context.cacheDir)
            val extractor = MediaExtractor()
            try {
                file.outputStream().use { stream ->
                    encodeM4a(stream.fd, rate, channels) { append ->
                        val samples = ShortArray(512 * channels)
                        var frame = 0
                        while (frame < rate) {
                            val count = minOf(512, rate - frame) * channels
                            for (i in 0 until count) {
                                samples[i] = (10000 * sin(2 * PI * 440 * (frame + i / channels) / rate)).toInt().toShort()
                            }
                            append(samples, count)
                            frame += count / channels
                        }
                    }
                }
                extractor.setDataSource(file.path)
                assertEquals(1, extractor.trackCount)
                val format = extractor.getTrackFormat(0)
                assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, format.getString(MediaFormat.KEY_MIME))
                assertEquals(channels, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                assertEquals(if (rate == 7812) 48000 else rate, format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                assertTrue(format.toString(), format.getLong(MediaFormat.KEY_DURATION) in 950000L..1300000L)
            } finally {
                extractor.release()
                file.delete()
            }
        }
    }
}
