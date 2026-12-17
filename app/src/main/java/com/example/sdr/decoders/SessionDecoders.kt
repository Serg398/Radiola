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
import com.example.sdr.decoders.ftx.FtxMode
import com.example.sdr.decoders.sstv.SstvDecodeWorker
import com.example.sdr.decoders.sstv.SstvInformation

internal sealed interface DecoderSelection {
    data object None : DecoderSelection
    data object Fax : DecoderSelection
    data object Sstv : DecoderSelection
    data object Dmr : DecoderSelection
    data class Ftx(val mode: FtxMode) : DecoderSelection
}

internal interface FaxControls {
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
    private val onDmrEnabled: ((Boolean) -> Unit)? = null,
) : DecoderControls, AutoCloseable {
    private var dmrEnabled = false
    private fun enableDmr(value: Boolean) {
        if (dmrEnabled == value) return
        dmrEnabled = value
        onDmrEnabled?.invoke(value)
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
        if (selection == value || value == DecoderSelection.Dmr && onDmrEnabled == null) return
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
        val usb = mode == DemodulationMode.USB
        val selected = selection
        val sstv = usb || mode == DemodulationMode.LSB || mode == DemodulationMode.NFM
        input = DecoderSelection.None
        enableDmr(mode == DemodulationMode.NFM && selected == DecoderSelection.Dmr)
        cw.configure(mode == DemodulationMode.CW, frequency)
        ftx.configure(if (usb) (selected as? DecoderSelection.Ftx)?.mode else null, frequency)
        if (selected == DecoderSelection.Fax || faxWorker.isInitialized())
            faxWorker.value.configure(usb && selected == DecoderSelection.Fax, frequency)
        if (selected == DecoderSelection.Sstv || sstvWorker.isInitialized()) {
            sstvWorker.value.configure(sstv && selected == DecoderSelection.Sstv, frequency)
        }
        input = when {
            usb || sstv && selected == DecoderSelection.Sstv -> selected
            else -> DecoderSelection.None
        }
    }

    /** Timing-sensitive decoders must see PCM before any playback trimming or filtering. */
    fun offer(samples: ShortArray, count: Int, rate: Int, channels: Int) {
        when (input) {
            is DecoderSelection.Ftx -> ftx.offer(samples, count, rate, channels)
            DecoderSelection.Fax -> faxWorker.value.offer(samples, count, rate, channels)
            DecoderSelection.Sstv -> sstvWorker.value.offer(samples, count, rate, channels)
            DecoderSelection.None, DecoderSelection.Dmr -> Unit
        }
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
        enableDmr(false)
        cw.close()
        ftx.close()
        if (faxWorker.isInitialized()) faxWorker.value.close()
        if (sstvWorker.isInitialized()) sstvWorker.value.close()
    }
}
