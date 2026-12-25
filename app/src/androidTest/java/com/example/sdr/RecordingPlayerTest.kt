package com.example.sdr

import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.audio.RecordingPlayer
import com.example.sdr.audio.encodeM4a
import java.io.File
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class RecordingPlayerTest {
    @Test fun playbackSurvivesChangingReceiverFocusAndRapidSelection() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val context = instrument.targetContext
        val files = List(2) { File.createTempFile("silent", ".m4a", context.cacheDir) }
        val scope = MainScope()
        try {
            val silence = ShortArray(12000)
            for (file in files) file.outputStream().use { stream ->
                encodeM4a(stream.fd, 12000, 1) { append -> repeat(4) { append(silence, silence.size) } }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var player: RecordingPlayer
                val selected = Uri.fromFile(files.last())
                scenario.onActivity {
                    player = RecordingPlayer(context, scope)
                    player.receiverFocusChanged(true)
                    player.toggle(Uri.fromFile(files.first()))
                    player.toggle(Uri.fromFile(File(context.cacheDir, "missing.m4a")))
                    player.toggle(selected)
                }
                try {
                    runBlocking { withTimeout(5000) { while (!player.playing) delay(20) } }
                    scenario.onActivity {
                        player.receiverFocusChanged(false)
                        assertTrue(player.playing)
                        player.receiverFocusChanged(true)
                        assertEquals(selected, player.selected)
                        assertTrue(player.playing)
                        player.pause()
                        player.seek(2000)
                        assertEquals(2000, player.position)
                        player.toggle(selected)
                        assertTrue(player.playing)
                    }
                } finally {
                    instrument.runOnMainSync { player.close() }
                }
            }
        } finally {
            scope.cancel()
            files.forEach { it.delete() }
        }
    }
}
