package com.example.sdr.decoders

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.DemodulationMode
import com.example.sdr.decoders.cw.CwBackend
import com.example.sdr.decoders.cw.CwDecodeWorker
import com.example.sdr.decoders.cw.CwInformation
import com.example.sdr.decoders.fax.FaxDecodeWorker
import com.example.sdr.decoders.fax.FaxInformation
import com.example.sdr.decoders.ftx.FtxDecodeWorker
import com.example.sdr.decoders.ftx.FtxInformation
import com.example.sdr.decoders.lora.History
import com.example.sdr.decoders.lora.LoraDecodeWorker
import com.example.sdr.decoders.sstv.SstvDecodeWorker
import com.example.sdr.decoders.sstv.SstvInformation

internal data class FaxFormat(val lpm: Int = 120, val ioc: Int = 576) {
    val valid get() = this in supported

    companion object {
        val supported = listOf(576, 288).flatMap { ioc ->
            listOf(120, 60, 90, 240).map { lpm -> FaxFormat(lpm, ioc) }
        }
    }
}

internal interface FaxControls {
    val selectedFormat: FaxFormat
    val decoding: Boolean
    fun enable(value: Boolean)
    fun format(lpm: Int, ioc: Int)
    fun clear()
    fun snapshot(): FaxInformation
}

internal interface SstvControls {
    val decoding: Boolean
    val selectedMode: String
    fun enable(value: Boolean)
    fun selectMode(value: String)
    fun clear()
    fun snapshot(): SstvInformation

    companion object {
        const val AUTO = "Auto"
        val MODES = listOf(AUTO, "Robot 36 Color", "Robot 72 Color", "Martin 1", "Martin 2",
            "Scottie 1", "Scottie 2", "Scottie DX", "Wraase SC2–180", "PD 50", "PD 90", "PD 120", "PD 160", "PD 180", "PD 240", "PD 290")
    }
}

/** UI commands. Only the transport may start a stream or submit audio. */
internal interface DecoderControls {
    val loraHistory: History?
    val loraProfile: LoraProfile
    fun configureLora(profile: LoraProfile)
    val selection: DecoderSelection
    fun select(value: DecoderSelection)
    val fax: FaxControls
    val sstv: SstvControls
    fun ftxInformation(): FtxInformation
    fun clearFtx()
    fun cwInformation(): CwInformation
    val cwBackend: CwBackend
    val cwDecodingEnabled: Boolean
    fun selectCwBackend(value: CwBackend)
    fun clearCw()
    fun enableCw(value: Boolean)
}

/** The selection survives transport gaps. Each stream has its own sample clock. */
internal class SessionDecoders(
    context: Context? = null,
    private val onIqChanged: ((DecoderSelection, LoraProfile?) -> Unit)? = null,
) : DecoderControls, AutoCloseable {
    private var loraWorker by mutableStateOf<LoraDecodeWorker?>(null)
    override val loraHistory get() = loraWorker?.history
    override var loraProfile by mutableStateOf(LoraProfile())
        private set
    @Synchronized override fun configureLora(profile: LoraProfile) {
        if (loraProfile == profile) return
        loraProfile = profile
        if (iq == DecoderSelection.LoRa) {
            onIqChanged?.invoke(iq, profile)
            restartLora()
        }
    }

    private var iq = DecoderSelection.None
    private fun selectIq(value: DecoderSelection) {
        val next = if (value.input == DecoderInput.IQ) value else DecoderSelection.None
        if (iq == next) {
            if (next.lora != null && loraWorker?.hz != frequency) restartLora()
            return
        }
        iq = next
        onIqChanged?.invoke(next, if (next == DecoderSelection.LoRa) loraProfile else next.lora)
        restartLora()
    }

    private fun restartLora() {
        loraWorker?.close()
        loraWorker = if (iq.lora != null) LoraDecodeWorker(iq, frequency) else null
    }

    private val cw = CwDecodeWorker(context)
    private val ftx = FtxDecodeWorker()
    private val faxWorker = lazy { FaxDecodeWorker() }
    private val sstvWorker = lazy { SstvDecodeWorker() }
    override val fax: FaxControls get() = faxWorker.value
    override val sstv: SstvControls get() = sstvWorker.value
    override var selection by mutableStateOf<DecoderSelection>(DecoderSelection.None)
        private set
    @Volatile private var input: DecoderSelection = DecoderSelection.None
    private var mode: DemodulationMode? = null
    private var frequency = 0L

    @Synchronized override fun select(value: DecoderSelection) {
        if (selection == value || value.input == DecoderInput.IQ && onIqChanged == null) return
        selection = value
        applySelection()
    }

    @Synchronized fun tune(mode: DemodulationMode, hz: Long) {
        if (this.mode == mode && frequency == hz) return
        this.mode = mode
        frequency = hz
        applySelection()
    }

    @Synchronized fun stop() {
        if (mode == null) return
        mode = null
        applySelection()
    }

    private fun applySelection() {
        val selected = selection.takeIf { mode in it.transports } ?: DecoderSelection.None
        val previous = input
        input = DecoderSelection.None
        selectIq(selected)
        cw.configure(mode == DemodulationMode.CW, frequency)
        if (selected.ftx != null || previous.ftx != null) ftx.configure(selected.ftx, frequency)
        if (selected == DecoderSelection.Fax || previous == DecoderSelection.Fax)
            faxWorker.value.configure(selected == DecoderSelection.Fax, frequency)
        if (selected == DecoderSelection.Sstv || previous == DecoderSelection.Sstv)
            sstvWorker.value.configure(selected == DecoderSelection.Sstv, frequency)
        if (selected.input == DecoderInput.AUDIO) input = selected
    }

    /** Timing-sensitive decoders must see PCM before any playback trimming or filtering. */
    fun offer(samples: ShortArray, count: Int, rate: Int, channels: Int) {
        when (input) {
            DecoderSelection.Ft8, DecoderSelection.Ft4 -> ftx.offer(samples, count, rate, channels)
            DecoderSelection.Fax -> faxWorker.value.offer(samples, count, rate, channels)
            DecoderSelection.Sstv -> sstvWorker.value.offer(samples, count, rate, channels)
            else -> Unit
        }
    }

    fun needsInputPcm() = when (input) {
        DecoderSelection.Ft8, DecoderSelection.Ft4 -> true
        DecoderSelection.Fax -> faxWorker.value.acceptsAudio()
        DecoderSelection.Sstv -> sstvWorker.value.acceptsAudio()
        else -> false
    }
    fun needsPlayback() = cw.acceptsAudio()
    fun played(rate: Int, samples: ShortArray, offset: Int, count: Int, channels: Int) =
        cw.offer(samples, count, rate, channels, offset)

    override fun ftxInformation() = ftx.snapshot()
    override fun clearFtx() = ftx.clear()
    override fun cwInformation() = cw.snapshot()
    override val cwBackend get() = cw.backend
    override val cwDecodingEnabled get() = cw.decodingEnabled
    override fun selectCwBackend(value: CwBackend) = cw.selectBackend(value)
    override fun clearCw() = cw.clear()
    override fun enableCw(value: Boolean) = cw.requestDecoding(value)

    @Synchronized override fun close() {
        input = DecoderSelection.None
        selectIq(DecoderSelection.None)
        cw.close()
        ftx.close()
        if (faxWorker.isInitialized()) faxWorker.value.close()
        if (sstvWorker.isInitialized()) sstvWorker.value.close()
    }
}
