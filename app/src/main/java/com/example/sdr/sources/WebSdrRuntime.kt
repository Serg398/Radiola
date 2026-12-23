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
import com.example.sdr.sources.websdr.WebSdrReceiver
import com.example.sdr.sources.websdr.WebSdrSession

/** Process-wide online receiver owner. Activity recreation never closes the stream. */
internal class WebSdrRuntime(private val context: Context) {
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
    var page by mutableStateOf(if (source == ReceiverSource.OPEN_WEB_RX || receiverUrl == null) "MAP" else "Radio")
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
        page = "MAP"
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
    fun selectPage(value: String) { page = value }
    fun selectOpenWebRx(receiver: WebSdrReceiver) {
        if (source == ReceiverSource.OPEN_WEB_RX && openWebRxReceiver.url != receiver.url) disconnect()
        openWebRxReceiver = receiver
    }
    fun select(receiver: WebSdrReceiver) {
        if (source == ReceiverSource.OPEN_WEB_RX) return selectOpenWebRx(receiver)
        selectServer(receiver.url, android.text.Html.fromHtml(receiver.name, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim())
    }
    fun selectServer(url: String?, name: String) {
        if (receiverUrl != url) disconnect()
        receiverUrl = url; receiverName = name
        preferences.edit { putString("server_url", receiverUrl).putString("server_name", receiverName) }
    }
    private val selectedUrl get() = if (source == ReceiverSource.OPEN_WEB_RX) openWebRxReceiver.url else receiverUrl
    val selectedName get() = if (source == ReceiverSource.OPEN_WEB_RX) openWebRxReceiver.name else receiverName
    fun connect() {
        if (selectedUrl == null || pending || session.active) return
        pending = true; startError = null; page = "Radio"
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
