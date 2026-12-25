package com.example.sdr.audio

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** UI writes on the main thread. Playback threads only read the published gain. */
internal object ReceiverVolume {
    private lateinit var preferences: SharedPreferences
    var showVolume by mutableStateOf(false)
        private set
    var percent by mutableIntStateOf(100)
        private set
    private var previous = 100
    @Volatile private var gain = 1f

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences("receiver_volume", Context.MODE_PRIVATE)
        showVolume = preferences.getBoolean("show", false)
        previous = preferences.getInt("previous", 100).coerceIn(1, 100)
        adjust(preferences.getInt("percent", 100))
    }

    fun togglePanel() {
        showVolume = !showVolume
        preferences.edit { putBoolean("show", showVolume) }
    }

    fun adjust(value: Int) {
        percent = value.coerceIn(0, 100)
        if (percent > 0) previous = percent
        gain = percent / 100f
    }

    fun toggleMute() {
        adjust(if (percent == 0) previous else 0)
        save()
    }

    fun save() {
        preferences.edit { putInt("percent", percent).putInt("previous", previous) }
    }

    // Only the player that took over the output may release it.
    @Volatile private var playbackOwner: Any? = null

    fun acquireOutput(owner: Any) { playbackOwner = owner }
    fun releaseOutput(owner: Any) {
        if (playbackOwner === owner) playbackOwner = null
    }

    fun outputGain(replaced: Boolean) = if (replaced || playbackOwner != null) 0f else gain
}
