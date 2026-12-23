package com.example.sdr.sources

import androidx.core.content.edit
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.*
import com.example.sdr.RadiolaApplication
import com.example.sdr.WebSdrService
import com.example.sdr.receiver.OnlineReceiverSession
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.openwebrx.OpenWebRxDirectory
import com.example.sdr.sources.openwebrx.OpenWebRxSession
import com.example.sdr.sources.websdr.WebSdrSession

internal enum class OnlinePage { RADIO, SERVERS }

/** Process-wide online receiver owner. Activity recreation never closes the stream. */
internal class WebSdrRuntime(private val context: Context) {
    val catalog by lazy { ServerCatalog(context.applicationContext) }
    private val preferences = context.getSharedPreferences("websdr", Context.MODE_PRIVATE)
    private val webSdrSession = WebSdrSession(context.applicationContext)
    private val openWebRxSession = OpenWebRxSession(context.applicationContext)
    val session: OnlineReceiverSession get() = if (source == ReceiverSource.OPEN_WEB_RX) openWebRxSession else webSdrSession
    var source by mutableStateOf(ReceiverSource.fromStored(preferences.getString("source", "USB")))
        private set
    var receiverUrl by mutableStateOf(preferences.getString("server_url", null))
        private set
    var receiverName by mutableStateOf(preferences.getString("server_name", "") ?: "")
        private set
    var page by mutableStateOf(if (source == ReceiverSource.OPEN_WEB_RX || receiverUrl == null) OnlinePage.SERVERS else OnlinePage.RADIO)
        private set
    var pending by mutableStateOf(false)
        private set
    var startError by mutableStateOf<String?>(null)
        private set
    var openWebRxReceiver by mutableStateOf(OpenWebRxDirectory.defaultReceiver)
        private set
    internal var serviceOwner: Any? = null
    val lastOnlineSource get() = ReceiverSource.fromStored(preferences.getString("last_online", null))
        .takeIf { it.online } ?: if (receiverUrl != null) ReceiverSource.WEB_SDR else ReceiverSource.OPEN_WEB_RX

    fun selectSource(value: ReceiverSource) {
        if (value != source) {
            disconnect()
            if (value == ReceiverSource.OPEN_WEB_RX) openWebRxReceiver = OpenWebRxDirectory.defaultReceiver
        }
        page = OnlinePage.SERVERS
        val last = when {
            value.online -> value
            source.online -> source
            else -> null
        }
        source = value
        preferences.edit {
            putString("source", value.storedValue)
            if (last != null) putString("last_online", last.storedValue)
        }
        (context.applicationContext as? RadiolaApplication)?.receiver?.updateAudioWarmup()
    }
    fun selectPage(value: OnlinePage) { page = value }
    fun selectOpenWebRx(receiver: InternetServer) {
        if (source == ReceiverSource.OPEN_WEB_RX && openWebRxReceiver.url != receiver.url) disconnect()
        openWebRxReceiver = receiver
    }
    fun select(receiver: InternetServer) {
        if (source == ReceiverSource.OPEN_WEB_RX) return selectOpenWebRx(receiver)
        selectServer(receiver.url, receiver.name)
    }
    fun selectServer(url: String?, name: String) {
        if (source == ReceiverSource.WEB_SDR && receiverUrl != url) disconnect()
        receiverUrl = url; receiverName = name
        preferences.edit { putString("server_url", receiverUrl).putString("server_name", receiverName) }
    }
    fun forgetServer(server: InternetServer) {
        if (server.source == ReceiverSource.WEB_SDR) {
            if (receiverUrl?.let { serverKey(server.source, it) } == server.key) selectServer(null, "")
        } else if (openWebRxReceiver.key == server.key) {
            if (source == ReceiverSource.OPEN_WEB_RX) disconnect()
            openWebRxReceiver = OpenWebRxDirectory.defaultReceiver
        }
    }
    private val selectedUrl get() = if (source == ReceiverSource.OPEN_WEB_RX) openWebRxReceiver.url else receiverUrl
    val selectedName get() = if (source == ReceiverSource.OPEN_WEB_RX) openWebRxReceiver.name else receiverName
    fun connect() {
        if (selectedUrl == null || pending || session.active) return
        pending = true; startError = null; page = OnlinePage.RADIO
        try { context.startForegroundService(Intent(context, WebSdrService::class.java).setAction(WebSdrService.START)) }
        catch (error: Exception) { pending = false; startError = "Cannot start playback: ${error.message}" }
    }
    fun startFromService() {
        if (!pending) return
        pending = false
        selectedUrl?.let { session.connect(it) }
    }
    fun disconnect() { pending = false; session.disconnect() }
}
