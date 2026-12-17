package com.example.sdr.ui.receiver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.example.sdr.DemodulationMode
import com.example.sdr.RdsInformation
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.ui.decoders.ModulationInformationPanel
import com.example.sdr.ui.decoders.ServerDecodedInformationPanel


// The session keeps decoding when the screen is off. Only visible cards need UI refreshes.
@Composable
internal fun <T, R> decoderSnapshot(owner: T, interval: Long = 200, read: T.() -> R): R {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return androidx.compose.runtime.key(owner) {
        produceState(owner.read(), owner, lifecycle, interval) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = owner.read()
                    delay(interval)
                }
            }
        }.value
    }
}

@Composable
internal fun ReceiverDecoderCard(
    presentation: ReceiverPresentation,
    openWebRx: Boolean,
    activeMode: DemodulationMode,
    ftxMode: com.example.sdr.decoders.ftx.FtxMode?,
    pluginSelected: Boolean,
    rdsInformation: RdsInformation,
    tunedHz: Long,
    receiving: Boolean,
    wfmStereoEnabled: Boolean,
    wfmStereoLocked: Boolean,
    signalDbfs: State<Float>,
    source: ReceiverSource,
    webSdrReceiverUrl: String?,
    onFaxExpand: () -> Unit,
) {
    val webSession = presentation.online.session
    val decoders = presentation.decoders
    val cardKind = when {
        presentation.dmrSelected -> "dmr"
        presentation.sstvSelected -> "sstv"
        presentation.faxSelected -> "fax"
        openWebRx && webSession.serverDataMode -> "server"
        activeMode == DemodulationMode.CW || ftxMode != null -> "local"
        else -> null
    }
    // Keep the outgoing card composed until its exit animation has finished.
    var lastCard by remember { mutableStateOf(Triple(cardKind, activeMode, ftxMode)) }
    val card = if (cardKind != null) Triple(cardKind, activeMode, ftxMode) else lastCard
    androidx.compose.runtime.SideEffect { if (cardKind != null) lastCard = card }
    androidx.compose.animation.AnimatedVisibility(
        visible = cardKind != null && !pluginSelected,
        enter = androidx.compose.animation.expandVertically(
            animationSpec = androidx.compose.animation.core.tween(220), expandFrom = Alignment.Bottom) +
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
        exit = androidx.compose.animation.shrinkVertically(
            animationSpec = androidx.compose.animation.core.tween(180), shrinkTowards = Alignment.Bottom) +
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)),
    ) {
        if (card.first == "dmr") androidx.compose.runtime.key(tunedHz, receiving) {
            val dmr = presentation.dmr
            val info = decoderSnapshot(dmr, 150) { snapshot(tunedHz) }
            com.example.sdr.ui.decoders.DmrInformationPanel(info, receiving, dmr)
        } else if (card.first == "sstv") com.example.sdr.ui.decoders.SstvInformationPanel(
            decoderSnapshot(decoders.sstv) { snapshot() }, decoders.sstv, activeMode, presentation::sstvTransport)
        else if (card.first == "fax") com.example.sdr.ui.decoders.FaxInformationPanel(
            decoderSnapshot(decoders.fax) { snapshot() }, decoders.fax, onExpand = onFaxExpand)
        else if (card.first == "server") ServerDecodedInformationPanel(
            webSession.modeLabel, webSession.decodedText, webSession::clearDecodedText,
            sstv = webSession.serverModeId == "sstv", image = webSession.sstvImage,
            adsb = webSession.serverModeId == "adsb", aircraft = webSession.aircraftReports)
        else ModulationInformationPanel(
            card.second, rdsInformation, tunedHz, receiving,
            wfmStereoEnabled && wfmStereoLocked, signalDbfs.value,
            if (card.second == DemodulationMode.CW) decoderSnapshot(decoders, 100) { cwInformation() }
            else decoders.cwInformation(), decoders::clearCw,
            decoders.cwDecodingEnabled,
            decoders::enableCw,
            cwBackend = decoders.cwBackend, onCwBackendChange = decoders::selectCwBackend,
            ftxMode = card.third, ftx = if (card.third != null) decoderSnapshot(decoders) { ftxInformation() }
            else decoders.ftxInformation(), onFtxClear = decoders::clearFtx,
            source = source, serverUrl = webSdrReceiverUrl,
        ) {}
    }
}
