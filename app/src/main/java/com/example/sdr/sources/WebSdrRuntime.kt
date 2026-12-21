package com.example.sdr.sources

import androidx.core.content.edit
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.*
import com.example.sdr.RadiolaApplication
import com.example.sdr.WebSdrService
import com.example.sdr.receiver.OnlineReceiverSession
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.kiwi.KiwiServers
import com.example.sdr.sources.openwebrx.OpenWebRxSession
import com.example.sdr.sources.websdr.WebSdrReceiver
import com.example.sdr.sources.websdr.WebSdrSession

/** Process-wide online receiver owner. Activity recreation never closes the stream. */
internal class WebSdrRuntime(private val context: Context) {
    private val preferences = context.getSharedPreferences("websdr", Context.MODE_PRIVATE)
    private val webSdrSession = WebSdrSession(context.applicationContext)
    private val openWebRxSession = OpenWebRxSession(context.applicationContext)
    val kiwiServers = KiwiServers(preferences)
    private val kiwiSession by lazy { WebSdrSession(context.applicationContext, kiwiServers = kiwiServers) }
    val session: OnlineReceiverSession get() = when (source) {
        ReceiverSource.OPEN_WEB_RX -> openWebRxSession
        ReceiverSource.KIWI_SDR -> kiwiSession
        else -> webSdrSession
    }
    var source by mutableStateOf(ReceiverSource.fromStored(preferences.getString("source", "USB")))
        private set
    var receiverUrl by mutableStateOf(preferences.getString("server_url", null))
        private set
    var receiverName by mutableStateOf(preferences.getString("server_name", "") ?: "")
        private set
    var page by mutableStateOf(if (source == ReceiverSource.KIWI_SDR || source == ReceiverSource.OPEN_WEB_RX || receiverUrl == null) "MAP" else "Radio")
        private set
    var pending by mutableStateOf(false)
        private set
    var startError by mutableStateOf<String?>(null)
        private set
    var openWebRxReceiver by mutableStateOf(preferences.getString("openwebrx_url", null)?.let {
        WebSdrReceiver(it, preferences.getString("openwebrx_name", "").orEmpty(), "", 0f, 0f, null, emptyList())
    })
        private set
    internal var serviceOwner: Any? = null
    fun selectSource(value: ReceiverSource) {
        if (value != source) disconnect()
        page = "MAP"
        source = value; preferences.edit { putString("source", value.storedValue) }
        (context.applicationContext as? RadiolaApplication)?.receiver?.updateAudioWarmup()
    }
    fun selectPage(value: String) { page = value }
    fun selectOpenWebRx(receiver: WebSdrReceiver?) {
        if (source == ReceiverSource.OPEN_WEB_RX && openWebRxReceiver?.url != receiver?.url) disconnect()
        openWebRxReceiver = receiver
        preferences.edit {
            putString("openwebrx_url", receiver?.url)
            putString("openwebrx_name", receiver?.name)
        }
    }
    fun selectKiwi(url: String) {
        if (kiwiServers.selected == url) return
        disconnect()
        startError = null
        kiwiServers.select(url)
    }
    fun removeKiwi(url: String) {
        if (kiwiServers.selected == url) disconnect()
        kiwiServers.remove(url)
    }
    fun select(receiver: WebSdrReceiver) {
        if (source == ReceiverSource.KIWI_SDR) return selectKiwi(receiver.url)
        if (source == ReceiverSource.OPEN_WEB_RX) return selectOpenWebRx(receiver)
        selectServer(receiver.url, android.text.Html.fromHtml(receiver.name, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim())
    }
    fun selectServer(url: String?, name: String) {
        if (receiverUrl != url) disconnect()
        receiverUrl = url; receiverName = name
        preferences.edit { putString("server_url", receiverUrl).putString("server_name", receiverName) }
    }
    val selectedUrl get() = when (source) {
        ReceiverSource.OPEN_WEB_RX -> openWebRxReceiver?.url
        ReceiverSource.KIWI_SDR -> kiwiServers.selected
        else -> receiverUrl
    }
    val selectedName get() = when (source) {
        ReceiverSource.OPEN_WEB_RX -> openWebRxReceiver?.name.orEmpty()
        ReceiverSource.KIWI_SDR -> kiwiServers.selected.orEmpty().substringAfter("://").trimEnd('/')
        else -> receiverName
    }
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
