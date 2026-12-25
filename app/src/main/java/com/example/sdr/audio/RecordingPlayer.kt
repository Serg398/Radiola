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

/** Owned by the recordings page. All commands and player callbacks run on the main thread. */
internal class RecordingPlayer(private val context: Context, private val receiving: Boolean) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { if (it < 0 && holdsFocus) pause() }
        .build()
    private var holdsFocus = false
    private var player: MediaPlayer? = null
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
        try {
            val next = MediaPlayer()
            player = next
            next.setAudioAttributes(attributes)
            next.setOnErrorListener { failed, _, _ ->
                if (player === failed) fail()
                true
            }
            next.setOnCompletionListener { if (player === it) close() }
            next.setOnPreparedListener {
                if (player === it) {
                    duration = it.duration
                    play()
                }
            }
            next.setDataSource(context, uri)
            next.prepareAsync()
        } catch (_: Exception) { fail() }
    }

    private fun play() {
        val current = player ?: return
        // A live receiver already owns audio focus. A second request would disconnect it.
        if (!receiving) {
            holdsFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!holdsFocus) return fail()
        }
        try {
            ReceiverVolume.playingRecording = true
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
        if (playing) position = player?.currentPosition ?: 0
    }

    fun seek(ms: Int) {
        if (duration <= 0) return
        position = ms.coerceIn(0, duration)
        player?.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun pause() {
        if (selected != null && duration == 0) return close()
        if (playing) player?.pause()
        releaseOutput()
    }

    private fun releaseOutput() {
        playing = false
        ReceiverVolume.playingRecording = false
        if (holdsFocus) {
            holdsFocus = false
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private fun fail() {
        close()
        Toast.makeText(context, R.string.record_play_error, Toast.LENGTH_SHORT).show()
    }

    fun close() {
        player?.release()
        player = null
        releaseOutput()
        selected = null
        position = 0
        duration = 0
    }
}
