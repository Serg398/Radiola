package com.example.sdr.ui.receiver

import com.example.sdr.receiver.LocalBand
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.favorites.FavoriteStation
import com.example.sdr.favorites.FavoritesRepository
import com.example.sdr.receiver.ReceiverConnectionState
import androidx.compose.runtime.*
import com.example.sdr.DemodulationMode
import com.example.sdr.decoders.DecoderControls
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.ftx.FtxMode
import com.example.sdr.plugins.PluginManifest
import com.example.sdr.sources.WebSdrRuntime
import com.example.sdr.sources.usb.ReceiverRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

internal val localTuningRange = 500_000L..1_766_000_000L

internal data class LocalReceiverState(val frequencyHz: Long, val mode: DemodulationMode,
    val receiving: Boolean, val bandwidthHz: Int)

internal data class ReceiverUiState(val source: ReceiverSource, val frequencyHz: Long,
    val mode: DemodulationMode, val bandwidthHz: Int, val receiving: Boolean)

/** ViewModel-owned commands and decoder presentation; sessions remain owned by the application. */
internal class ReceiverPresentation(
    val online: WebSdrRuntime, private val usb: ReceiverRuntime, private val scope: CoroutineScope,
    val favorites: FavoritesRepository,
    private val local: () -> LocalReceiverState,
    private val usbStep: (Long) -> Unit, private val usbMode: (DemodulationMode) -> Unit,
    private val usbBand: (LocalBand) -> Unit,
    private val usbBandwidth: (Int?) -> Unit,
    initialFtx: FtxMode? = null, private val onFtxChange: (FtxMode?) -> Unit = {},
) {
    val rtlTcpHost get() = usb.tcpHost
    val rtlTcpPort get() = usb.tcpPort
    val rtlTcpReconnecting get() = usb.tcpReconnecting
    fun startRtlTcp(endpoint: com.example.sdr.sources.rtltcp.RtlTcpEndpoint) = usb.requestTcpStart(endpoint)
    var favoriteError by mutableStateOf<String?>(null); private set
    var applyingFavorite by mutableStateOf<String?>(null); private set
    private var favoriteJob: kotlinx.coroutines.Job? = null

    fun favoriteSnapshot(defaultBandwidth: Boolean): FavoriteStation? {
        val current = state
        val session = online.session
        if (current.source.online && !session.tuningReady) return null
        val band = if (current.source.online) session.bands.getOrNull(session.currentBand) else null
        return FavoriteStation(
            id = "", name = "",
            frequencyHz = current.frequencyHz, mode = current.mode,
            bandwidthHz = if (if (current.source.online) session.bandwidthDefault else defaultBandwidth) null else current.bandwidthHz,
            source = current.source,
            serverUrl = if (current.source == ReceiverSource.RTL_TCP) runCatching { com.example.sdr.sources.rtltcp.RtlTcpEndpoint(usb.tcpHost, usb.tcpPort).key }.getOrNull()
                else if (!current.source.online) null else if (current.source == ReceiverSource.OPEN_WEB_RX) online.openWebRxReceiver?.url else online.receiverUrl,
            serverName = if (current.source == ReceiverSource.RTL_TCP) usb.tcpHost else if (current.source.online) online.selectedName else "",
            bandId = if (current.source.online) session.bandIds.getOrNull(session.currentBand) else null,
            bandName = band?.name.orEmpty(), serverMode = if (current.source.online && ftxMode == null) session.serverModeId else null,
            ftx = ftxMode)
    }
    fun newFavorite(snapshot: FavoriteStation) = snapshot.copy(
        id = java.util.UUID.randomUUID().toString(),
        name = "%.3f MHz".format(java.util.Locale.US, snapshot.frequencyHz / 1e6),
    )

    fun cancelFavorite() { favoriteJob?.cancel(); applyingFavorite = null }
    fun activateFavorite(value: FavoriteStation, onReady: () -> Unit) {
        cancelFavorite(); favoriteError = null
        favoriteJob = scope.launch {
            applyingFavorite = value.id
            try {
                kotlinx.coroutines.withTimeout(25_000) {
                    if (online.source != value.source) {
                        clearSelection(); usb.stop(); online.selectSource(value.source)
                    }
                    if (value.source.online) {
                        val url = requireNotNull(value.serverUrl) { "No server saved" }
                        online.select(com.example.sdr.sources.websdr.WebSdrReceiver(url, value.serverName, "", 0f, 0f, null, emptyList()))
                        online.connect()
                        val session = online.session
                        while (!session.tuningReady || session.bands.isEmpty()) {
                            check(session.state != ReceiverConnectionState.Error) { session.error ?: "Connection failed" }
                            check(online.startError == null) { online.startError.orEmpty() }
                            delay(50)
                        }
                        val index = value.bandId?.let { session.bandIds.indexOf(it) } ?: -1
                        check(index >= 0) { "Saved band is no longer available" }
                        if (index != session.currentBand) {
                            session.selectBand(index)
                            while (!session.tuningReady || session.currentBand != index) delay(50)
                        }
                        check(session.bands[index].contains(value.frequencyHz)) { "Frequency outside saved band" }
                        if (value.serverMode != null) {
                            check(session.serverModes?.any { it.id == value.serverMode } == true) { "Saved mode is unavailable" }
                            selectServerMode(value.serverMode)
                        } else changeMode(value.mode)
                        session.tune(value.frequencyHz)
                        online.selectPage("Radio")
                    } else {
                        online.disconnect()
                        if (value.source == ReceiverSource.RTL_TCP && value.serverUrl != null) {
                            val endpoint = com.example.sdr.sources.rtltcp.RtlTcpEndpoint.fromKey(value.serverUrl)
                            if (endpoint.host != usb.tcpHost || endpoint.port != usb.tcpPort) usb.stop()
                            usb.saveTcpEndpoint(endpoint)
                        }
                        usbStep(value.frequencyHz - local().frequencyHz)
                        changeMode(value.mode)
                    }
                    if (value.ftx != null) selectFtx(value.ftx)
                    changeBandwidth(value.bandwidthHz)
                    onReady()
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                favoriteError = "Server did not apply the saved band. Try again."
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { favoriteError = e.message ?: "Cannot open station"
            } finally { applyingFavorite = null }
        }
    }
    val decoders: DecoderControls get() = if (online.source.online) online.session.decoders else usb.session.decoders
    val dmr get() = usb.session.dmr
    val dmrSelected get() = !online.source.online && decoders.selection == DecoderSelection.Dmr &&
        local().mode == DemodulationMode.NFM
    val ftxMode get() = (decoders.selection as? DecoderSelection.Ftx)?.mode
    val sstvSelected get() = decoders.selection == DecoderSelection.Sstv &&
        state.mode in listOf(DemodulationMode.USB, DemodulationMode.LSB, DemodulationMode.NFM) &&
        !(online.source.online && online.session.serverDataMode)
    val faxSelected get() = decoders.selection == DecoderSelection.Fax && state.mode == DemodulationMode.USB &&
        !(online.source.online && online.session.serverDataMode)
    fun clearSelection() {
        decoders.select(DecoderSelection.None)
        onFtxChange(null)
    }

    val state: ReceiverUiState get() {
        val source = online.source
        if (source.online) {
            val session = online.session
            return ReceiverUiState(source, session.frequencyHz, session.mode,
                session.bandwidthHz, session.state == ReceiverConnectionState.Connected)
        }
        val local = local()
        val bandwidth = if (dmrSelected) DemodulationMode.NFM.bandwidthHz else local.bandwidthHz
        return ReceiverUiState(source, local.frequencyHz, local.mode, bandwidth, local.receiving)
    }
    init {
        if (initialFtx != null && decoders.selection == DecoderSelection.None)
            decoders.select(DecoderSelection.Ftx(initialFtx))
    }

    val tuningRange: LongRange?
        get() {
            if (!online.source.online) return localTuningRange
            val session = online.session
            val band = session.bands.getOrNull(session.currentBand) ?: return null
            return if (session.tuningReady && band.highHz > band.lowHz) band.lowHz..band.highHz else null
        }

    fun step(delta: Long) {
        val current = state
        val range = tuningRange ?: return
        val target = (current.frequencyHz + delta).coerceIn(range)
        if (target == current.frequencyHz) return
        if (current.source.online) online.session.tune(target)
        else usbStep(target - current.frequencyHz)
    }
    fun pluginReceiverCommand(plugin: PluginManifest, command: JSONObject): String? {
        val source = online.source
        if (source !in plugin.sources) return "Plugin does not support this receiver"
        val session = online.session
        if (source.online && !session.tuningReady) return "Connect the receiver first"
        return when (command.optString("type")) {
            "setFrequency" -> {
                val hz = (command.opt("value") as? Number)?.toDouble()
                if (hz == null || !hz.isFinite() || hz < 1 || hz > 9_007_199_254_740_991.0 ||
                    hz != kotlin.math.floor(hz)) return "Frequency must be a positive integer in Hz"
                val frequency = hz.toLong()
                val inRange = when (source) {
                    ReceiverSource.USB, ReceiverSource.RTL_TCP -> frequency in localTuningRange
                    ReceiverSource.WEB_SDR -> session.bands.any { it.contains(frequency) }
                    ReceiverSource.OPEN_WEB_RX -> session.bands.getOrNull(session.currentBand)
                        ?.contains(frequency) == true
                }
                if (!inRange) return "Frequency outside receiver range"
                cancelFavorite()
                if (source.online) session.tune(frequency) else usbStep(frequency - local().frequencyHz)
                null
            }
            "setMode" -> {
                val requested = (command.opt("value") as? String)?.trim()?.lowercase().orEmpty()
                val id = if (requested == "fm") "nfm" else requested
                if (source == ReceiverSource.OPEN_WEB_RX) {
                    val option = session.serverModes?.firstOrNull { it.id.equals(requested, true) }
                        ?: session.serverModes?.firstOrNull { it.id.equals(id, true) }
                        ?: return "Mode is not available on this server"
                    cancelFavorite()
                    selectServerMode(option.id)
                } else {
                    val mode = DemodulationMode.entries.firstOrNull { it.name.equals(id, true) }
                    if (mode == null || source.online && mode == DemodulationMode.WFM) return "Mode is not available"
                    cancelFavorite()
                    changeMode(mode)
                }
                null
            }
            else -> "Unknown receiver command"
        }
    }
    fun changeMode(value: DemodulationMode) {
        clearSelection()
        if (online.source.online) online.session.requestMode(value) else usbMode(value)
    }
    fun changeBandwidth(value: Int?) {
        if (online.source.online) online.session.setBandwidth(value) else usbBandwidth(value)
    }
    fun selectFtx(value: FtxMode) {
        changeMode(DemodulationMode.USB)
        changeBandwidth(3000)
        decoders.select(DecoderSelection.Ftx(value))
        onFtxChange(value)
    }
    fun selectDmr() {
        if (online.source.online || dmrSelected) return
        changeMode(DemodulationMode.NFM)
        decoders.select(DecoderSelection.Dmr)
    }
    fun selectFax() {
        changeMode(DemodulationMode.USB)
        changeBandwidth(3000)
        decoders.select(DecoderSelection.Fax)
    }
    fun selectSstv() {
        val transport = if (state.mode == DemodulationMode.NFM) DemodulationMode.NFM else DemodulationMode.USB
        changeMode(transport)
        changeBandwidth(if (transport == DemodulationMode.NFM) 12000 else 3000)
        decoders.select(DecoderSelection.Sstv)
        decoders.sstv.enable(true)
    }
    fun sstvTransport(value: DemodulationMode) {
        require(value in listOf(DemodulationMode.USB, DemodulationMode.LSB, DemodulationMode.NFM))
        decoders.sstv.clear()
        if (online.source.online) online.session.requestMode(value) else usbMode(value)
        changeBandwidth(if (value == DemodulationMode.NFM) 12000 else 3000)
    }
    fun selectServerMode(id: String) {
        clearSelection()
        online.session.requestServerMode(id)
    }
    fun selectLocalBand(band: LocalBand) {
        if (online.source.online) return
        cancelFavorite()
        clearSelection()
        usbBand(band)
    }

    fun selectBand(index: Int) {
        val session = online.session
        if (ftxMode == null || online.source == ReceiverSource.OPEN_WEB_RX && session.active &&
            index in session.bands.indices && index != session.currentBand) clearSelection()
        session.selectBand(index)
    }
}
