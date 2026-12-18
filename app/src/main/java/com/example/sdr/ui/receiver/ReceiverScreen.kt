package com.example.sdr.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import com.example.sdr.RadiolaApplication
import com.example.sdr.plugins.PluginCard
import com.example.sdr.plugins.pluginCardLayout
import com.example.sdr.plugins.PluginLayout
import com.example.sdr.plugins.PluginPicker
import com.example.sdr.plugins.PluginsPage
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.sdr.ui.components.SourcePlaybackControl
import com.example.sdr.ui.components.WebSdrBandControl
import com.example.sdr.ui.map.WebSdrMap
import com.example.sdr.ui.settings.SettingsPanel
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal val ReceiverHeaderTop = 6.dp
internal val ReceiverHeaderHeight = 52.dp

private val backdrop get() = RadiolaColors.background
private val surface get() = RadiolaColors.surface
private val edge get() = RadiolaColors.border
private val warm get() = RadiolaColors.primary
private val muted get() = RadiolaColors.secondaryText
private val ivory get() = RadiolaColors.text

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
    val plotFavorites = remember(presentation.favorites.stations, source) {
        presentation.favorites.stations.filter { it.source == source }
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
    val webSdrPage = online.page
    val openWebRx = source == ReceiverSource.OPEN_WEB_RX
    val webSdrReceiverUrl = if (openWebRx) online.openWebRxReceiver?.url else online.receiverUrl
    val webSdrReceiverName = if (openWebRx) online.openWebRxReceiver?.name.orEmpty() else online.receiverName
    val webSession = online.session
    val mapState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val remote = source == ReceiverSource.WEB_SDR || openWebRx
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
    var zoom by remember { mutableFloatStateOf(1f) }
    val onlineFrame = remember(webSession) { androidx.compose.runtime.derivedStateOf { webSession.frame } }
    val activeSpectrum = if (remote) onlineFrame else plots.spectrumState
    val activeHistory = if (remote) webSession.waterfallHistory else plots.waterfallHistory
    val captureSpanHz = if (remote) webSession.bands.getOrNull(webSession.currentBand)?.spanHz
        ?: plots.spectrumSpanHz else plots.spectrumSpanHz
    val maxWaterfallZoom = if (remote) maxOf(1f, captureSpanHz / 10_000f) else 16f
    val effectiveZoom = zoom.coerceIn(1f, maxWaterfallZoom)
    LaunchedEffect(maxWaterfallZoom) { zoom = zoom.coerceIn(1f, maxWaterfallZoom) }
    val visibleSpanHz = (captureSpanHz / effectiveZoom).roundToInt().coerceAtLeast(1)
    LaunchedEffect(webSession, radio.receiverSquelch) { webSession.squelchSetting = radio.receiverSquelch }
    val receiving = uiState.receiving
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
    LaunchedEffect(encoderRotating) {
        if (!encoderRotating) {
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
    // Both sources move the RF image under the same fixed tuning cursor.
    val visibleCenterHz = if (encoderRotating) displayFrequencyHz else tunedHz.toDouble()
    var automaticDisplay by rememberSaveable { mutableStateOf(false) }
    var automaticLevels by remember { mutableStateOf<DisplayLevels?>(null) }
    val autoViewport by rememberUpdatedState(visibleCenterHz to visibleSpanHz)
    LaunchedEffect(automaticDisplay, activeSpectrum, plotsCovered) {
        automaticLevels = null
        if (automaticDisplay && !plotsCovered) {
            val controller = AutomaticDisplayLevels()
            androidx.compose.runtime.snapshotFlow { activeSpectrum.value to autoViewport }.collect { (frame, viewport) ->
                if (frame != null) automaticLevels = controller.update(frame, viewport.first, viewport.second,
                    android.os.SystemClock.elapsedRealtime())
            }
        }
    }
    val remoteBand = webSession.bands.getOrNull(webSession.currentBand)
    val latestViewport by rememberUpdatedState(visibleCenterHz.toLong() to visibleSpanHz)
    LaunchedEffect(remote, webSession.active, remoteBand) {
        if (remote && webSession.active && remoteBand != null) {
            androidx.compose.runtime.snapshotFlow { latestViewport }.collect { (center, span) ->
                webSession.setWaterfallViewport(center, span)
            }
        }
    }
    val channelOffsetHz = 0L
    val passbandOffsetHz = (if (remote) webSession.passbandOffsetHz else activeMode.offsetForBandwidth(activeBandwidth)).toLong()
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
            Box(Modifier.fillMaxWidth().height(ReceiverHeaderHeight + 4.dp + 28.dp)) {
                Row(Modifier.fillMaxWidth().height(ReceiverHeaderHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!serverMode) {
                if (remote) {
                    OnlineServerInformation(source.storedValue.uppercase(Locale.ROOT),
                        webSdrReceiverName, webSession, online.startError)
                } else GainPanel(radio.receiverGain, radio.gainSteps, controls.onReceiverGainChange, Modifier.width(164.dp))
                FrequencyControl(tunedHz, activeInput, editingFrequency, changeInput, applyInput,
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
                        onSourceChange = {
                            if (it != source || serverMode) {
                                if (usbServer.active) usbServer.stop()
                                serverMode = false
                                presentation.cancelFavorite()
                                presentation.clearSelection()
                                webSession.disconnect()
                                if (streaming || starting || rtlTcpReconnecting) controls.onStopStream()
                                encoderBrakeRequest++
                                encoderRotating = false
                                online.selectSource(it)
                                selected = "Receiver"
                            }
                        },
                        connected = if (serverMode) usbServer.state.phase in listOf(com.example.sdr.sources.rtltcp.UsbServerPhase.LISTENING, com.example.sdr.sources.rtltcp.UsbServerPhase.CONNECTED)
                            else if (remote) webSession.state == ReceiverConnectionState.Connected else if (rtlTcp) streaming else device.connected && device.permitted,
                        action = if (serverMode) {
                            if (usbServer.state.phase == com.example.sdr.sources.rtltcp.UsbServerPhase.STOPPING) "STOPPING" else if (usbServer.active) "STOP" else "START"
                        } else if (remote) {
                            if (online.pending) "CANCEL" else when (webSession.state) {
                                ReceiverConnectionState.Connecting -> "CANCEL"
                                ReceiverConnectionState.Connected -> "DISCONNECT"
                                else -> "CONNECT"
                            }
                        } else if (rtlTcpReconnecting) "CANCEL" else if (streaming || starting) "STOP" else if (streamPending) "STOPPING" else if (!device.permitted && !rtlTcp) "ACCESS" else "START",
                        enabled = if (serverMode) usbServer.state.phase != com.example.sdr.sources.rtltcp.UsbServerPhase.STOPPING &&
                            (usbServer.active || usbServer.state.addresses.isNotEmpty())
                            else !usbServer.active && (if (remote) webSdrReceiverUrl != null || webSession.active || online.pending
                            else ((!streamPending && (device.connected || rtlTcp)) || starting || rtlTcpReconnecting)),
                        onAction = {
                        if (serverMode) {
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
                else BoxWithConstraints(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                        .background(surface, RoundedCornerShape(5.dp)),
                ) {
                // Leave the middle free for the server view switch in both source layouts.
                val meterWidth = (maxWidth / 2 - 136.dp).coerceAtLeast(0.dp)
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
                    if (remote) WebSdrBandControl(webSession.bands, webSession.currentBand,
                        webSession.active, presentation::selectBand)
                    else LocalBandControl(tunedHz) {
                        encoderBrakeRequest++
                        encoderRotating = false
                        editingFrequency = false
                        presentation.selectLocalBand(it)
                    }
                    if (com.example.sdr.BuildConfig.PLUGINS_ENABLED) PluginPicker(plugins, source)
                    if (!remote && activeMode == DemodulationMode.WFM) StereoToggle(
                        activeMode == DemodulationMode.WFM, radio.wfmStereoEnabled, radio.wfmStereoLocked,
                        controls.onWfmStereoChange
                    )
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if (radio.receiverSquelch.enabled) {
                            Text("SQL ${radio.receiverSquelch.thresholdDbfs.roundToInt()} dB",
                                color = muted, fontSize = 9.sp, maxLines = 1)
                        }
                    }
                    com.example.sdr.ui.components.NoiseReductionControl(
                        available = com.example.sdr.audio.HamNoiseSettings.model(activeMode) != 0,
                        cw = activeMode == DemodulationMode.CW)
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
                        page = webSdrPage, active = selected == "Receiver",
                        onSelect = { online.selectPage(it); selected = "Receiver" },
                    )
                }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (selected == "Settings") {
                    SettingsPanel(
                        tuningStep = radio.tuningStep, onStepChange = controls.onTuningStepChange,
                        feedback = display.encoderFeedback, onFeedbackChange = settings.onEncoderFeedbackChange,
                        signalMeterInertia = display.signalMeterInertia, onSignalMeterInertiaChange = settings.onSignalMeterInertiaChange,
                        spectrumSmoothing = display.spectrumSmoothing, onSpectrumSmoothingChange = settings.onSpectrumSmoothingChange,
                        analogSignalMeter = display.analogSignalMeter, onAnalogSignalMeterChange = settings.onAnalogSignalMeterChange,
                        screenAlwaysOn = display.screenAlwaysOn, onScreenAlwaysOnChange = settings.onScreenAlwaysOnChange,
                        ignoreHeadsetPause = display.ignoreHeadsetPause, onIgnoreHeadsetPauseChange = settings.onIgnoreHeadsetPauseChange,
                        interfaceScalePercent = display.interfaceScalePercent, onInterfaceScaleChange = settings.onInterfaceScaleChange,
                        waterfallTheme = display.waterfallTheme, onWaterfallThemeChange = settings.onWaterfallThemeChange,
                        appLanguage = display.appLanguage, onAppLanguageChange = settings.onAppLanguageChange,
                        onClose = { selected = "Receiver" }
                    )
                } else if (selected == "Favorites") {
                    FavoritesPanel(presentation, onEdit = { favoriteEditor = it }, onClose = { selected = "Receiver" }, usbConnected = device.connected,
                        onActivate = { if (usbServer.active) usbServer.stop(); serverMode = false })
                } else if (selected == "Plugins" && com.example.sdr.BuildConfig.PLUGINS_ENABLED) {
                    PluginsPage(plugins)
                } else if (serverMode) {
                    RtlTcpServerPanel()
                } else if (remote && webSdrPage == "MAP") {
                    mapState.SaveableStateProvider("server-map-$source") {
                    androidx.compose.runtime.key(source) {
                    WebSdrMap(
                        source = source,
                        modifier = Modifier.fillMaxSize(),
                        selectedReceiverUrl = webSdrReceiverUrl,
                        onReceiverSelected = {
                            online.select(it)
                        },
                    )
                    }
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
                                    passbandOffsetHz, remote, automaticDisplay, automaticLevels, showSpectrum, showWaterfall,
                                    if (!receiving) 0 else if (remote) webSession.visualFps else plots.actualWaterfallFps,
                                    spectrumSmoothing = display.spectrumSmoothing,
                                    waterfallPalette = display.waterfallTheme.resolved(RadiolaColors.dark,
                                        RadiolaColors.selected == RadiolaColors.Theme.MONOCHROME || RadiolaColors.selected == RadiolaColors.Theme.OLED,
                                        RadiolaColors.selected == RadiolaColors.Theme.NEON_OLED)),
                                spectrum = activeSpectrum, history = activeHistory, favorites = plotFavorites,
                                onAutomatic = { automaticDisplay = !automaticDisplay },
                                onFavorite = { station ->
                                    encoderBrakeRequest++
                                    encoderRotating = false
                                    presentation.activateFavorite(station) { selected = "Receiver" }
                                },
                                navigation = ReceiverPlotNavigation(effectiveZoom, maxWaterfallZoom,
                                    onStep = step, onZoom = { zoom = it }, onContact = {
                                        encoderBrakeRequest++
                                        encoderRotating = false
                                        frequencyMotion.snapTo(latestFrequencyHz.toDouble())
                                        displayFrequencyHz = latestFrequencyHz.toDouble()
                                    }),
                                modifier = Modifier.fillMaxWidth().weight(1f),
                            )
                            ReceiverDecoderCard(
                                presentation, activeMode, ftxMode, plugin != null, radio.rdsInformation,
                                tunedHz, receiving, radio.wfmStereoEnabled, radio.wfmStereoLocked, plots.signalDbfs, source,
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
