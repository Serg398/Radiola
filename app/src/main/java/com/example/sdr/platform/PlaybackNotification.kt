package com.example.sdr.platform

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioDeviceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import com.example.sdr.R

/** A live receiver has no seek position; pausing stops reception. */
internal class PlaybackNotification(
    private val context: Context,
    tag: String,
    audioRoute: () -> Int,
    stopReception: () -> Unit,
) {
    private val settings = DisplaySettings(context)
    private val artwork = BitmapFactory.decodeResource(context.resources, R.drawable.radiola_icon_art,
        BitmapFactory.Options().apply { inSampleSize = 4 })
    private val session = MediaSession(context, tag).apply {
        setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                if (settings.ignoreHeadsetPause() && mediaButtonIntent.action == Intent.ACTION_MEDIA_BUTTON) {
                    val key = IntentCompat.getParcelableExtra(mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    if (key != null && isHeadsetPause(audioRoute(), key.keyCode)) return true
                }
                return super.onMediaButtonEvent(mediaButtonIntent)
            }

            override fun onPause() {
                // Some Bluetooth controllers send a transport command instead of a key event.
                if (settings.ignoreHeadsetPause() && Build.VERSION.SDK_INT >= 28 &&
                    isHeadsetPause(audioRoute(), controller = currentControllerInfo.packageName)) return
                stopReception()
            }

            override fun onStop() = stopReception()
        })
        isActive = true
    }

    fun decorate(builder: Notification.Builder, title: String, text: String,
                 open: PendingIntent, stop: PendingIntent, playing: Boolean): Notification {
        session.setSessionActivity(open)
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, text)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, text)
            .putBitmap(MediaMetadata.METADATA_KEY_ART, artwork)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork)
            // Live reception has no duration or seek timeline.
            .build())
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_BUFFERING,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build())
        return builder.setCategory(Notification.CATEGORY_TRANSPORT)
            .setLargeIcon(artwork)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause,
                AppLanguages.wrap(context).getString(R.string.ui_stop), stop).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0))
            .build()
    }

    fun release() { session.isActive = false; session.release() }
}

/** Wear sensors and headset buttons can issue identical media keys. STOP always passes through. */
internal fun isHeadsetPause(route: Int, keyCode: Int? = null, controller: String? = null): Boolean {
    if (route != AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && route != AudioDeviceInfo.TYPE_BLE_HEADSET &&
        route != AudioDeviceInfo.TYPE_BLUETOOTH_SCO && route != AudioDeviceInfo.TYPE_HEARING_AID) return false
    return when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> true
        null -> controller == "com.android.bluetooth"
        else -> false
    }
}
