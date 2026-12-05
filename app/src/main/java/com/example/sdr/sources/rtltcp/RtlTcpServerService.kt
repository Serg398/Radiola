package com.example.sdr.sources.rtltcp

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import com.example.sdr.MainActivity
import com.example.sdr.R
import com.example.sdr.RadiolaApplication
import com.example.sdr.platform.AppLanguages

class RtlTcpServerService : Service() {
    private val runtime get() = (application as RadiolaApplication).tcpServer
    private var wakeLock: PowerManager.WakeLock? = null
    override fun onCreate() {
        super.onCreate()
        runtime.serviceOwner = this
        val text = AppLanguages.wrap(this).getString(R.string.ui_usb_server)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("rtl_tcp_server", text, NotificationManager.IMPORTANCE_LOW))
        runtime.onStopped = { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val strings = AppLanguages.wrap(this)
        val open = PendingIntent.getActivity(this, 20, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 21, Intent(this, RtlTcpServerService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(this, "rtl_tcp_server")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(strings.getString(R.string.ui_usb_server))
            .setContentText(strings.getString(R.string.ui_usb_server_notification, runtime.port))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, strings.getString(R.string.ui_stop), stop).build()).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(3, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(3, notification)
        if (intent?.action == STOP) runtime.stop()
        else { acquireWakeLock(); runtime.startFromService() }
        return START_NOT_STICKY
    }
    @android.annotation.SuppressLint("WakelockTimeout") // Foreground USB server owns and releases it in onDestroy.
    private fun acquireWakeLock() {
        if (wakeLock == null) wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Radiola:USB-server").apply { setReferenceCounted(false); acquire() }
    }
    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
        if (runtime.serviceOwner === this) {
            runtime.serviceOwner = null; runtime.onStopped = null
            if (runtime.active) runtime.stop()
        }
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object { const val STOP = "com.example.sdr.STOP_USB_SERVER" }
}
