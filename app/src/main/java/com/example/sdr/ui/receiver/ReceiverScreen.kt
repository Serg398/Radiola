package com.example.sdr.ui.receiver

import androidx.compose.foundation.clickable
import androidx.compose.ui.res.stringResource
import com.example.sdr.R

import com.example.sdr.sources.OnlinePage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.example.sdr.receiver.WaterfallFormat
import com.example.sdr.RadiolaApplication
import com.example.sdr.plugins.PluginCard
import com.example.sdr.plugins.pluginCardLayout
import com.example.sdr.plugins.PluginLayout
import com.example.sdr.plugins.PluginPicker
import com.example.sdr.plugins.PluginsPage
import androidx.compose.ui.unit.dp
import com.example.sdr.DemodulationMode
import com.example.sdr.receiver.BandwidthOptions
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.sources.usb.ReceiverState
import androidx.compose.runtime.derivedStateOf
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.receiver.offsetForBandwidth
import com.example.sdr.ui.components.BandwidthControl
import com.example.sdr.ui.components.LocalBandControl
import com.example.sdr.ui.components.ModeControl
import com.example.sdr.ui.components.PlaybackAction
import com.example.sdr.ui.components.SourcePlaybackControl
import com.example.sdr.ui.components.WebSdrBandControl
import com.example.sdr.ui.map.ServerBrowser
import com.example.sdr.ui.settings.SettingsPanel
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal val ReceiverHeaderTop = 6.dp
internal val ReceiverHeaderHeight = 52.dp

private val backdrop get() = RadiolaColors.background
private val surface get() = RadiolaColors.surface

@Composable
internal fun ReceiverScreen(
    presentation: ReceiverPresentation,
    device: ReceiverDeviceState,
    radio: ReceiverRadioState,
    plots: ReceiverVisualState,
    display: ReceiverDisplayOptions,
    controls: ReceiverActions,
    settings: ReceiverSettingsActions,
) {
    val streaming = device.snapshot.state == ReceiverState.Running
    val starting = device.snapshot.state == ReceiverState.Starting
    val streamPending = starting || device.snapshot.state == ReceiverState.Stopping
    val bandwidthDefault = radio.bandwidthDefault
    var selected by rememberSaveable { mutableStateOf("Receiver") }
    var favoriteEditor by remember { mutableStateOf<com.example.sdr.favorites.FavoriteStation?>(null) }
    val favoriteSnapshot by remember(presentation, bandwidthDefault) {
        derivedStateOf { presentation.favoriteSnapshot(bandwidthDefault) }
    }
    val matchingFavorite by remember(presentation, bandwidthDefault) {
        derivedStateOf { favoriteSnapshot?.let { station -> presentation.favorites.stations.firstOrNull { it.sameSettings(station) } } }
    }
    favoriteEditor?.let { value ->
        FavoriteEditor(value, presentation.favorites.stations.any { it.id == value.id },
            onSave = presentation.favorites::save,
            onClose = { favoriteEditor = null })
    }
    val context = LocalContext.current
    val plugins = (context.applicationContext as RadiolaApplication).plugins
    val usbServer = (context.applicationContext as RadiolaApplication).tcpServer
    var serverMode by rememberSaveable { mutableStateOf(usbServer.active) }
    LaunchedEffect(usbServer.active) { if (usbServer.active) serverMode = true }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(serverMode, lifecycle) {
        if (serverMode) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                if (!usbServer.active) usbServer.refreshDetails()
                delay(3000)
            }
        }
    }
    val online = presentation.online
    val uiState = presentation.state
    val source = uiState.source
    val axis = if (source.online) online.session.frequencyAxis else null
    val selectedInterval = axis?.segments?.getOrNull(online.session.currentBand)
    val plotFavorites = remember(presentation.favorites.stations, source, selectedInterval, online.selectedUrl) {
        presentation.favorites.stations.mapNotNull { station ->
            when {
                station.source != source -> null
                source == ReceiverSource.KIWI_SDR && station.serverUrl != online.selectedUrl -> null
                selectedInterval == null || station.frequencyHz in selectedInterval -> station
                else -> null
            }
        }
    }
    val rtlTcp = source == ReceiverSource.RTL_TCP
    val rtlTcpReconnecting = rtlTcp && presentation.rtlTcpReconnecting
    var showTcpAddress by remember { mutableStateOf(false) }
    if (showTcpAddress) RtlTcpAddressDialog(presentation.rtlTcpHost, presentation.rtlTcpPort,
        onDismiss = { showTcpAddress = false }, onConnect = { endpoint ->
            showTcpAddress = false
            if (controls.onTune()) { controls.onPlaybackStart(); presentation.startRtlTcp(endpoint) }
        })
    val selectedPlugin = plugins.selected
    val plugin = selectedPlugin?.takeIf { com.example.sdr.BuildConfig.PLUGINS_ENABLED && source in it.sources }
    var pluginLayout by rememberSaveable(plugin?.id) {
        mutableStateOf(PluginLayout.forInitialSize(plugin?.initialSize))
    }
    val showSpectrum = plugin == null || pluginLayout.spectrum
    val showWaterfall = plugin == null || pluginLayout.waterfall
    val onlinePage = online.page
    val openWebRx = source == ReceiverSource.OPEN_WEB_RX
    val kiwi = source == ReceiverSource.KIWI_SDR
    val webSdrReceiverUrl = online.selectedUrl
    val webSdrReceiverName = online.selectedName
    val webSession = online.session
    var accessSettings by remember(source, webSdrReceiverUrl) { mutableStateOf(false) }
    if (accessSettings && kiwi && webSdrReceiverUrl != null) {
        KiwiAccessDialog(online.kiwiServers, webSdrReceiverUrl, onDismiss = { accessSettings = false }) {
            accessSettings = false
        }
    }
    if (kiwi && webSdrReceiverUrl != null && webSession.passwordRequired) {
        var prompt by remember(webSdrReceiverUrl) { mutableStateOf(true) }
        if (prompt) KiwiAccessDialog(online.kiwiServers, webSdrReceiverUrl, retry = true,
            onDismiss = { prompt = false }) {
            prompt = false
            controls.onPlaybackStart()
            online.connect()
        }
    }
    val mapState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val remote = source.online
    val tunedHz = uiState.frequencyHz
    var decoderExpanded by remember(tunedHz, source, selected, presentation.activeDecoder, plugin) { mutableStateOf(false) }
    val imageExpanded = decoderExpanded && (presentation.faxSelected || presentation.sstvSelected)
    val loraExpanded = decoderExpanded && presentation.activeDecoder.lora != null
    val plotsCovered = imageExpanded || loraExpanded
    val activeMode = uiState.mode
    val activeBandwidth = uiState.bandwidthHz
    var remoteInput by remember { mutableStateOf("") }
    val activeInput = if (remote) remoteInput else radio.frequencyInput
    var remoteInputError by remember(source) { mutableStateOf<String?>(null) }
    val changeInput: (String) -> Unit = {
        if (remote) { remoteInput = it; remoteInputError = null } else controls.onFrequencyInput(it)
    }
    val applyInput: () -> Boolean = {
        if (remote) {
            val bands = if (openWebRx) listOfNotNull(webSession.bands.getOrNull(webSession.currentBand)) else webSession.bands
            val result = com.example.sdr.receiver.validateFrequencyInput(remoteInput, bands.map { it.lowHz..it.highHz })
            remoteInputError = if (!webSession.tuningReady) "Connect the receiver first" else result.error?.message
            if (result.hz != null && !webSession.accepts(result.hz)) remoteInputError = "Frequency outside this server's bands"
            if (remoteInputError == null && result.hz != null) { webSession.tune(result.hz); true } else false
        } else controls.onTune()
    }
    val step: (Long) -> Unit = { presentation.cancelFavorite(); presentation.step(it) }
    val ftxMode = presentation.ftxMode
    val changeMode: (DemodulationMode) -> Unit = { presentation.cancelFavorite(); presentation.changeMode(it) }
    val changeBandwidth: (Int?) -> Unit = presentation::changeBandwidth
    var editingFrequency by remember { mutableStateOf(false) }
    LaunchedEffect(tunedHz, editingFrequency) {
        if (!editingFrequency) remoteInput = "%.6f".format(Locale.US, tunedHz / 1_000_000.0)
    }
    val remoteBand = if (remote) webSession.bands.getOrNull(webSession.currentBand) else null
    val localZoom = remember { mutableFloatStateOf(1f) }
    var zoom by if (remote) {
        remember(webSession, webSession.active, remoteBand) { mutableFloatStateOf(1f) }
    } else localZoom
    val onlineFrame = remember(webSession) { androidx.compose.runtime.derivedStateOf { webSession.frame } }
    val activeSpectrum = if (remote) onlineFrame else plots.spectrumState
    val activeHistory = if (remote) webSession.waterfallHistory else plots.waterfallHistory
    val captureSpanHz = if (remote) webSession.bands.getOrNull(webSession.currentBand)?.spanHz
        ?: plots.spectrumSpanHz else plots.spectrumSpanHz
    val maxWaterfallZoom = when {
        axis != null -> maxOf(1f, captureSpanHz / 1_000f)
        remote -> maxOf(1f, captureSpanHz / 10_000f)
        else -> 16f
    }
    var maskedZoom by remember(selectedInterval) { mutableFloatStateOf(1f) }
    val effectiveZoom = (if (axis == null) zoom else maskedZoom).coerceIn(1f, maxWaterfallZoom)
    LaunchedEffect(maxWaterfallZoom) { zoom = zoom.coerceIn(1f, maxWaterfallZoom) }
    val visibleSpanHz = (captureSpanHz / effectiveZoom).roundToInt().coerceAtLeast(1)
    LaunchedEffect(webSession, radio.receiverSquelch) { webSession.squelchSetting = radio.receiverSquelch }
    val receiving = uiState.receiving
    val recordingPlayer = if (selected == "Recordings") rememberRecordingPlayer(presentation.receiverHasFocus) else null
    val pausedForPlayback = receiving && recordingPlayer?.playing == true
    val pluginPlayable = com.example.sdr.plugins.canRunAudioPlugin(
        plugin, source, receiving,
    )
    LaunchedEffect(source, selectedPlugin, pluginPlayable) {
        if (selectedPlugin != null && plugin == null) plugins.select(null)
        else if (!pluginPlayable) plugins.stop()
    }
    var displayFrequencyHz by remember { mutableDoubleStateOf(tunedHz.toDouble()) }
    var encoderRotating by remember { mutableStateOf(false) }
    var encoderBrakeRequest by remember { mutableIntStateOf(0) }
    val frequencyMotion = remember { FrequencyMotion(tunedHz.toDouble()) }
    val latestFrequencyHz by rememberUpdatedState(tunedHz)
    val latestSpanHz by rememberUpdatedState(captureSpanHz)
    val latestTuningRange by rememberUpdatedState(presentation.tuningRange)
    // One frame loop per rotation: individual tuning steps never restart it.
    LaunchedEffect(encoderRotating, axis) {
        if (!encoderRotating || axis != null) {
            frequencyMotion.snapTo(latestFrequencyHz.toDouble())
            displayFrequencyHz = latestFrequencyHz.toDouble()
            return@LaunchedEffect
        }
        var previousFrame = System.nanoTime()
        while (encoderRotating) {
            withFrameNanos { frame ->
                val dt = ((frame - previousFrame) / 1_000_000_000.0).coerceIn(0.0, 0.05)
                previousFrame = frame
                val target = latestFrequencyHz.toDouble()
                if (abs(target - frequencyMotion.positionHz) > latestSpanHz * 2.0) frequencyMotion.snapTo(target)
                val position = frequencyMotion.advance(target, dt)
                val bounded = latestTuningRange?.let { position.coerceIn(it.first.toDouble(), it.last.toDouble()) } ?: position
                if (bounded != position) frequencyMotion.snapTo(bounded)
                displayFrequencyHz = bounded
            }
        }
    }
    // Never interpolate a Kiwi tuning jump through masked frequencies.
    val visibleCenterHz = if (encoderRotating && axis == null) displayFrequencyHz else tunedHz.toDouble()
    // The history survives navigation, but is replaced on a new WebSDR band or OpenWebRX profile.
    val needsLevels = kiwi || display.automaticDisplay || (remote && remoteBand?.waterfallFormat == WaterfallFormat.WFC4)
    val automaticLevels = remember(activeHistory, needsLevels) {
        if (needsLevels) AutomaticDisplayLevels() else null
    }
    val latestViewport by rememberUpdatedState(visibleCenterHz.toLong() to visibleSpanHz)
    LaunchedEffect(remote, webSession.active, remoteBand, axis) {
        if (remote && webSession.active && remoteBand != null) {
            androidx.compose.runtime.snapshotFlow { latestViewport }.collect { (center, span) ->
                webSession.setWaterfallViewport(center, span)
            }
        }
    }
    val channelOffsetHz = 0L
    val passbandOffsetHz = (if (remote) webSession.passbandOffsetHz else activeMode.offsetForBandwidth(activeBandwidth)).toLong()
    fun changeSource(target: ReceiverSource) {
        if (target != source || serverMode) {
            if (usbServer.active) usbServer.stop()
            serverMode = false
            presentation.cancelFavorite()
            presentation.clearSelection()
            webSession.disconnect()
            if (streaming || starting || rtlTcpReconnecting) controls.onStopStream()
            encoderBrakeRequest++
            encoderRotating = false
            online.selectSource(target)
            selected = "Receiver"
        }
    }

    Row(Modifier.fillMaxSize().background(backdrop)) {
        Sidebar(selected, onSelect = {
                encoderBrakeRequest++
                encoderRotating = false
                frequencyMotion.snapTo(tunedHz.toDouble())
                presentation.cancelFavorite()
                selected = it
            })
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp, end = 8.dp, top = ReceiverHeaderTop, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(ReceiverHeaderHeight + 4.dp + 28.dp)) {
                val headerWidth = maxWidth
                Row(Modifier.fillMaxWidth().height(ReceiverHeaderHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!serverMode) {
                if (remote) {
                    val serverInfo = Modifier.width((headerWidth * .22f).coerceIn(140.dp, 180.dp))
                    OnlineServerInformation(source.storedValue.uppercase(Locale.ROOT),
                        webSdrReceiverName, webSession, online.startError, listOnly = kiwi, paused = pausedForPlayback,
                        modifier = if (kiwi && webSdrReceiverUrl != null)
                            serverInfo.clickable(onClickLabel = stringResource(R.string.kiwi_settings)) { accessSettings = true }
                        else serverInfo)
                } else GainPanel(radio.receiverGain, radio.gainSteps, controls.onReceiverGainChange, Modifier.width(164.dp))
                FrequencyControl(tunedHz, activeInput, editingFrequency, changeInput, applyInput,
                    receiving = receiving, mode = activeMode.name,
                    inputError = if (remote) remoteInputError else radio.frequencyInputError,
                    onEditingChange = { editingFrequency = it }, step = {
                        encoderBrakeRequest++
                        encoderRotating = false
                        step(it)
                    }, tuningStep = radio.tuningStep, favorite = matchingFavorite != null, favoriteEnabled = favoriteSnapshot != null,
                    onFavorite = { favoriteEditor = matchingFavorite ?: favoriteSnapshot?.let(presentation::newFavorite) },
                    onRemoveFavorite = { matchingFavorite?.let { presentation.favorites.delete(it.id) } }, modifier = Modifier.weight(1f))
                } else RtlTcpServerAddress(usbServer, Modifier.weight(1f))
                Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SourcePlaybackControl(
                        source = source,
                        serverSelected = serverMode,
                        onServerSelect = {
                            presentation.cancelFavorite()
                            presentation.clearSelection()
                            webSession.disconnect()
                            if (streaming || starting || rtlTcpReconnecting) controls.onStopStream()
                            encoderBrakeRequest++
                            encoderRotating = false
                            online.selectSource(ReceiverSource.USB)
                            serverMode = true
                            selected = "Receiver"
                        },
                        onSourceChange = ::changeSource,
                        onInternetSelect = {
                            if (!remote || serverMode) changeSource(online.lastOnlineSource)
                            online.selectPage(OnlinePage.SERVERS)
                            selected = "Receiver"
                        },
                        connected = if (serverMode) usbServer.state.phase in listOf(com.example.sdr.sources.rtltcp.UsbServerPhase.LISTENING, com.example.sdr.sources.rtltcp.UsbServerPhase.CONNECTED)
                            else if (remote) webSession.state == ReceiverConnectionState.Connected else if (rtlTcp) streaming else device.connected && device.permitted,
                        action = when {
                            pausedForPlayback -> PlaybackAction.PAUSED
                            serverMode -> when {
                                usbServer.state.phase == com.example.sdr.sources.rtltcp.UsbServerPhase.STOPPING -> PlaybackAction.STOPPING
                                usbServer.active -> PlaybackAction.STOP
                                else -> PlaybackAction.START
                            }
                            remote && (online.pending || webSession.state == ReceiverConnectionState.Connecting) -> PlaybackAction.CANCEL
                            remote && webSession.state == ReceiverConnectionState.Connected -> PlaybackAction.DISCONNECT
                            remote -> PlaybackAction.CONNECT
                            rtlTcpReconnecting -> PlaybackAction.CANCEL
                            streaming || starting -> PlaybackAction.STOP
                            streamPending -> PlaybackAction.STOPPING
                            !device.permitted && !rtlTcp -> PlaybackAction.ACCESS
                            else -> PlaybackAction.START
                        },
                        enabled = if (serverMode) usbServer.state.phase != com.example.sdr.sources.rtltcp.UsbServerPhase.STOPPING &&
                            (usbServer.active || usbServer.state.addresses.isNotEmpty())
                            else !usbServer.active && (if (remote) webSdrReceiverUrl != null || webSession.active || online.pending
                            else ((!streamPending && (device.connected || rtlTcp)) || starting || rtlTcpReconnecting)),
                        onAction = {
                        if (pausedForPlayback) {
                            recordingPlayer.pause()
                        } else if (serverMode) {
                            if (usbServer.active) usbServer.stop()
                            else { controls.onPlaybackStart(); usbServer.start() }
                        } else if (remote) {
                            if (webSession.active || online.pending) online.disconnect()
                            else { controls.onPlaybackStart(); controls.onStopStream(); online.connect() }
                        } else {
                        when {
                            streaming || starting || rtlTcpReconnecting -> controls.onStopStream()
                            rtlTcp -> { showTcpAddress = true }
                            !device.permitted -> controls.onRequestPermission()
                            else -> controls.onStartStream()
                        }
                        }
                        },
                    )
                    BatteryClockIndicator(device.batteryPercent, device.batteryCharging)
                }
                }
                if (serverMode) RtlTcpServerStatusRow(usbServer,
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                        .background(surface, RoundedCornerShape(5.dp)))
                else Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                        .background(surface, RoundedCornerShape(5.dp)),
                ) {
                // Leave the middle free for the server view switch in both source layouts.
                val meterWidth = (headerWidth / 2 - 136.dp).coerceAtLeast(0.dp)
                Row(Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModeControl(activeMode, source, presentation.activeDecoder,
                        audioModes = presentation.audioModes,
                        ready = !remote || webSession.active,
                        serverModes = if (openWebRx) webSession.serverModes else null,
                        serverModeId = webSession.serverModeId,
                        serverModeLabel = webSession.modeLabel,
                        onServerMode = presentation::selectServerMode,
                        onMode = changeMode, onDecoder = { presentation.selectDecoder(it) })
                    BandwidthControl(activeMode, activeBandwidth,
                        if (remote) webSession.bandwidthDefault else bandwidthDefault, changeBandwidth,
                        if (remote) webSession.bandwidthOptions else BandwidthOptions.forMode(activeMode),
                        enabled = !presentation.iqSelected && (!remote || webSession.bandwidthAdjustable))
                    if (remote) WebSdrBandControl(webSession.bands, webSession.currentBand, webSession.active,
                        kiwi = kiwi, fullBand = axis?.fullBand) {
                        encoderBrakeRequest++
                        encoderRotating = false
                        editingFrequency = false
                        // Selecting the current interval again also restores its full span.
                        if (axis != null) maskedZoom = 1f
                        presentation.selectBand(it)
                    }
                    else LocalBandControl(tunedHz) {
                        encoderBrakeRequest++
                        encoderRotating = false
                        editingFrequency = false
                        presentation.selectLocalBand(it)
                    }
                    if (com.example.sdr.BuildConfig.PLUGINS_ENABLED) PluginPicker(plugins, source)
                    Spacer(Modifier.weight(1f))
                    com.example.sdr.ui.components.NoiseReductionControl(activeMode)
                    Row(Modifier.width(meterWidth).fillMaxHeight(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                    if (remote) {
                        WebSdrSignalMeter(webSession, radio.receiverSquelch, radio.squelchOpen, controls.onSquelchChange,
                            Modifier.weight(1f).fillMaxHeight(), analog = display.analogSignalMeter, inertia = display.signalMeterInertia)
                    } else {
                        UsbSignalMeter(plots.signalDbfs, radio.receiverSquelch, radio.squelchOpen, controls.onSquelchChange, Modifier.weight(1f).fillMaxHeight(), analog = display.analogSignalMeter, inertia = display.signalMeterInertia)
                    }
                    }
                }
                // Center the view toggle over the same horizontal area as the RF plot.
                if (remote) Box(Modifier.align(Alignment.Center).offset(x = (ReceiverPlotGeometry.frequencyInset - ReceiverPlotGeometry.encoderReserve) / 2)) {
                    ServerViewToggle(
                        page = onlinePage, active = selected == "Receiver",
                        onSelect = { online.selectPage(it); selected = "Receiver" },
                    )
                }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (selected == "Settings") {
                    SettingsPanel(
                        display = display, actions = settings,
                        tuningStep = radio.tuningStep, onStepChange = controls.onTuningStepChange,
                        onClose = { selected = "Receiver" }
                    )
                } else if (recordingPlayer != null) {
                    RecordingsPanel(recordingPlayer)
                } else if (selected == "Favorites") {
                    FavoritesPanel(presentation, onEdit = { favoriteEditor = it }, onClose = { selected = "Receiver" }, usbConnected = device.connected,
                        onActivate = { if (usbServer.active) usbServer.stop(); serverMode = false })
                } else if (selected == "Plugins" && com.example.sdr.BuildConfig.PLUGINS_ENABLED) {
                    PluginsPage(plugins)
                } else if (serverMode) {
                    RtlTcpServerPanel()
                } else if (remote && onlinePage == OnlinePage.SERVERS) {
                    mapState.SaveableStateProvider("internet-map") {
                        ServerBrowser(
                            source = source,
                            modifier = Modifier.fillMaxSize(),
                            selectedReceiverUrl = webSdrReceiverUrl,
                            directories = online.catalog,
                            receiving = webSession.active || online.pending,
                            onServerRemoved = online::forgetServer,
                            onReceiverSelected = { receiver ->
                                changeSource(receiver.source)
                                online.select(receiver)
                            },
                        )
                    }
                } else {
                    if (plotsCovered && !remote) {
                        androidx.compose.runtime.DisposableEffect(Unit) {
                            plots.setMeterOnly(true)
                            onDispose { plots.setMeterOnly(false) }
                        }
                    }
                    val viewer = remember { androidx.compose.animation.core.MutableTransitionState(false) }
                    viewer.targetState = imageExpanded
                    // Keep the underlying card only during the viewer transition.
                    if (!viewer.currentState || !viewer.targetState) {
                        Column(
                            Modifier.fillMaxSize().padding(end = ReceiverPlotGeometry.encoderReserve),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (!loraExpanded && (showSpectrum || showWaterfall)) ReceiverPlots(
                                state = ReceiverPlotState(visibleCenterHz, visibleSpanHz, activeBandwidth, channelOffsetHz,
                                    passbandOffsetHz, remote, showSpectrum, showWaterfall,
                                    receiving = receiving, interval = selectedInterval,
                                    spectrumSmoothing = display.spectrumSmoothing, automatic = display.automaticDisplay,
                                    waterfallPalette = display.waterfallTheme.resolved(RadiolaColors.dark,
                                        RadiolaColors.selected == RadiolaColors.Theme.MONOCHROME || RadiolaColors.selected == RadiolaColors.Theme.OLED,
                                        RadiolaColors.selected == RadiolaColors.Theme.NEON_OLED)),
                                spectrum = activeSpectrum, history = activeHistory, favorites = plotFavorites,
                                rds = radio.rdsInformation.forWaterfall(tunedHz, receiving && !remote, activeMode),
                                automaticLevels = automaticLevels,
                                onAutomatic = { settings.onAutomaticDisplayChange(!display.automaticDisplay) },
                                onFavorite = { station ->
                                    encoderBrakeRequest++
                                    encoderRotating = false
                                    presentation.activateFavorite(station) { selected = "Receiver" }
                                },
                                navigation = ReceiverPlotNavigation(
                                    onStep = step,
                                    onZoomBy = { factor -> if (axis == null) zoom = (zoom * factor).coerceIn(1f, maxWaterfallZoom) else maskedZoom = (maskedZoom * factor).coerceIn(1f, maxWaterfallZoom) },
                                    onContact = {
                                        encoderBrakeRequest++
                                        encoderRotating = false
                                        frequencyMotion.snapTo(latestFrequencyHz.toDouble())
                                        displayFrequencyHz = latestFrequencyHz.toDouble()
                                    }),
                                modifier = Modifier.fillMaxWidth().weight(1f),
                            )
                            ReceiverDecoderCard(
                                presentation, activeMode, ftxMode, plugin != null, radio.rdsInformation,
                                tunedHz, receiving, radio.wfmStereoLocked, plots.signalDbfs, source,
                                webSdrReceiverUrl, loraExpanded = loraExpanded, onExpandChange = { decoderExpanded = it },
                            )
                            if (plugin != null) {
                                PluginCard(plugins, pluginLayout, onLayout = { pluginLayout = it },
                                    playable = pluginPlayable, onReceiverCommand = presentation::pluginReceiverCommand,
                                    modifier = Modifier.pluginCardLayout(pluginLayout, this))
                            }
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visibleState = viewer,
                        modifier = Modifier.fillMaxSize().padding(end = ReceiverPlotGeometry.encoderReserve),
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)) +
                            androidx.compose.animation.scaleIn(
                                initialScale = .96f,
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f),
                                animationSpec = androidx.compose.animation.core.tween(220)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)) +
                            androidx.compose.animation.scaleOut(targetScale = .98f,
                                animationSpec = androidx.compose.animation.core.tween(160)),
                    ) {
                        if (presentation.sstvSelected) {
                            com.example.sdr.ui.decoders.SstvImageViewer(decoderSnapshot(presentation.decoders.sstv) { snapshot() },
                                onClose = { decoderExpanded = false })
                        } else if (presentation.faxSelected) {
                            com.example.sdr.ui.decoders.FaxImageViewer(decoderSnapshot(presentation.decoders.fax) { snapshot() },
                                onClose = { decoderExpanded = false })
                        }
                    }
                    VerticalEncoder(
                        brakeRequest = encoderBrakeRequest,
                        onStep = step,
                        tuningStep = radio.tuningStep,
                        onTuningStepChange = controls.onTuningStepChange,
                        onTick = controls.onEncoderTick,
                        onRotate = {
                            if (!encoderRotating) {
                                frequencyMotion.snapTo(tunedHz.toDouble())
                                displayFrequencyHz = tunedHz.toDouble()
                            }
                            encoderRotating = true
                        },
                        onBrake = {
                            encoderRotating = false
                            frequencyMotion.snapTo(tunedHz.toDouble())
                            displayFrequencyHz = tunedHz.toDouble()
                        },
                        modifier = Modifier.align(Alignment.CenterEnd).width(ReceiverPlotGeometry.encoderWidth).fillMaxHeight()
                    )
                }
                if (!remote && !serverMode && selected == "Receiver") {
                    val message = if (rtlTcpReconnecting) device.snapshot.error?.let { "$it; reconnecting" } else device.snapshot.error
                    ReceiverErrorNotice(message,
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp),
                        sourceLabel = source.storedValue)
                }
            }
        }
    }
}
