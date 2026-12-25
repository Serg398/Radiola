package com.example.sdr.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Owned by the recordings page. All commands and player callbacks run on the main thread. */
internal class RecordingPlayer(private val context: Context, private val scope: CoroutineScope) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { if (it < 0 && holdsFocus) pause() }
        .build()
    private var holdsFocus = false
    private var receiverHasFocus = false
    private var loading: Job? = null
    private var player: MediaPlayer? = null
    private var seeking = false
    var selected by mutableStateOf<Uri?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var duration by mutableIntStateOf(0)
        private set
    var position by mutableIntStateOf(0)
        private set

    fun toggle(uri: Uri) {
        if (selected == uri) {
            if (playing) pause() else if (duration > 0) play()
            return
        }
        close()
        selected = uri
        loading = scope.launch {
            var pending: MediaPlayer? = null
            try {
                withContext(Dispatchers.IO) {
                    val media = MediaPlayer()
                    pending = media
                    media.setAudioAttributes(attributes)
                    media.setDataSource(context, uri)
                }
                val next = checkNotNull(pending)
                player = next
                pending = null
                next.setOnErrorListener { failed, _, _ ->
                    if (player === failed) fail()
                    true
                }
                next.setOnSeekCompleteListener { if (player === it) seeking = false }
                next.setOnCompletionListener { if (player === it) close() }
                next.setOnPreparedListener {
                    if (player === it) {
                        duration = it.duration
                        if (duration > 0) play() else fail()
                    }
                }
                next.prepareAsync()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                coroutineContext.ensureActive()
                fail()
            } finally {
                pending?.release()
            }
        }
    }

    fun receiverFocusChanged(held: Boolean) {
        receiverHasFocus = held
        if (held) abandonFocus()
        else if (playing && !acquireFocus()) pause()
    }

    private fun acquireFocus(): Boolean {
        if (receiverHasFocus || holdsFocus) return true
        holdsFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return holdsFocus
    }

    private fun abandonFocus() {
        if (!holdsFocus) return
        holdsFocus = false
        audio.abandonAudioFocusRequest(focus)
    }

    private fun play() {
        val current = player ?: return
        if (!acquireFocus()) return fail()
        try {
            ReceiverVolume.acquireOutput(this)
            updateVolume(ReceiverVolume.percent)
            current.start()
            playing = true
        } catch (_: IllegalStateException) { fail() }
    }

    fun updateVolume(percent: Int) {
        val level = percent / 100f
        if (duration > 0) player?.setVolume(level, level)
    }

    fun updatePosition() {
        if (playing && !seeking) position = maxOf(position, player?.currentPosition ?: 0)
    }

    fun seek(ms: Int) {
        if (duration <= 0) return
        position = ms.coerceIn(0, duration)
        seeking = true
        player?.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun pause() {
        if (selected != null && duration == 0) return close()
        if (playing) {
            player?.pause()
            updatePosition()
        }
        releaseOutput()
    }

    private fun releaseOutput() {
        playing = false
        ReceiverVolume.releaseOutput(this)
        abandonFocus()
    }

    private fun fail() {
        close()
        Toast.makeText(context, R.string.record_play_error, Toast.LENGTH_SHORT).show()
    }

    fun close() {
        loading?.cancel()
        loading = null
        player?.release()
        player = null
        seeking = false
        releaseOutput()
        selected = null
        position = 0
        duration = 0
    }
}
