package com.example.sdr

import com.example.sdr.R
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.*
import androidx.core.content.ContextCompat
import com.example.sdr.platform.AppLanguages
import com.example.sdr.platform.PlaybackNotification
import com.example.sdr.receiver.ReceiverConnectionState
import java.util.Locale

/** Online playback remains alive while the screen is hidden; STOP cancels retries too. */
class WebSdrService : Service() {
    private val runtime get() = (application as RadiolaApplication).webSdr
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var playback: PlaybackNotification
    private var lastText = ""
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { runtime.disconnect() }
    }
    private val monitor = object : Runnable {
        override fun run() {
            if (!runtime.pending && !runtime.session.active) {
                stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return
            }
            val text = description()
            if (text != lastText) { getSystemService(NotificationManager::class.java).notify(2, notification()); lastText = text }
            handler.postDelayed(this, 1000)
        }
    }
    override fun onCreate() {
        super.onCreate(); runtime.serviceOwner = this
        playback = PlaybackNotification(this, "WebSDR receiver", audioRoute = { runtime.session.audioMetrics.route }) {
            runtime.disconnect()
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("websdr", AppLanguages.wrap(this).getString(R.string.ui_channel_online), NotificationManager.IMPORTANCE_LOW))
        ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 29) startForeground(2, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(2, notification())
        if (intent?.action == START) runtime.startFromService()
        if (intent?.action == STOP) runtime.disconnect()
        handler.removeCallbacks(monitor); monitor.run()
        return START_NOT_STICKY
    }
    private fun description() = String.format(Locale.US, "%.3f MHz  %s  %s", runtime.session.frequencyHz / 1e6,
        runtime.session.modeLabel, if (runtime.session.state == ReceiverConnectionState.Connected) AppLanguages.wrap(this).getString(R.string.ui_live) else AppLanguages.wrap(this).getString(R.string.ui_connecting))
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 3, Intent(this, WebSdrService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = String.format(Locale.US, "%.3f %s · %s", runtime.session.frequencyHz / 1e6, AppLanguages.wrap(this).getString(R.string.ui_mhz), runtime.session.modeLabel)
        val subtitle = runtime.selectedName.substringBefore(" - ").ifBlank { AppLanguages.wrap(this).getString(R.string.app_name) }
        val builder = Notification.Builder(this, "websdr").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title).setContentText(subtitle)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
        return playback.decorate(builder, title, subtitle, open, stop, runtime.session.state == ReceiverConnectionState.Connected)
    }
    override fun onDestroy() {
        playback.release()
        handler.removeCallbacksAndMessages(null); unregisterReceiver(noisy)
        if (runtime.serviceOwner === this) {
            runtime.serviceOwner = null
            // A failed session has already released its streams. Keep its error visible until the next action.
            if (!runtime.pending && runtime.session.active) runtime.disconnect()
        }
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        const val START = "com.example.sdr.WEBSDR_START"
        const val REFRESH = "com.example.sdr.WEBSDR_REFRESH"
        const val STOP = "com.example.sdr.WEBSDR_STOP"
    }
}
