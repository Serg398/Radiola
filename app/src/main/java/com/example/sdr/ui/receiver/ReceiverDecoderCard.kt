package com.example.sdr.ui.receiver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.example.sdr.DemodulationMode
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.RdsInformation
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.ui.decoders.ModulationInformationPanel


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
    loraExpanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
) {
    val decoders = presentation.decoders
    val cardKind = presentation.activeDecoder.takeIf {
        it != DecoderSelection.None || activeMode == DemodulationMode.CW || ftxMode != null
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
        val selected = card.first
        if (selected?.lora != null) androidx.compose.runtime.key(selected, tunedHz, receiving) {
            com.example.sdr.ui.decoders.LoraInformationPanel(
                selected, tunedHz, receiving, decoders, loraExpanded, onExpandChange)
        } else if (selected == DecoderSelection.Dmr) androidx.compose.runtime.key(tunedHz, receiving) {
            val dmr = presentation.dmr
            com.example.sdr.ui.decoders.DmrInformationPanel(tunedHz, receiving, dmr)
        } else if (selected == DecoderSelection.Sstv) com.example.sdr.ui.decoders.SstvInformationPanel(
            decoderSnapshot(decoders.sstv) { snapshot() }, decoders.sstv, activeMode, presentation::sstvTransport, { onExpandChange(true) })
        else if (selected == DecoderSelection.Fax) com.example.sdr.ui.decoders.FaxInformationPanel(
            decoderSnapshot(decoders.fax) { snapshot() }, decoders.fax, onExpand = { onExpandChange(true) })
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
