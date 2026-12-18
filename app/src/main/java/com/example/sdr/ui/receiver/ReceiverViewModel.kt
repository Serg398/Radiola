package com.example.sdr.ui.receiver

import android.app.Application
import android.hardware.usb.UsbDevice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.sdr.DemodulationMode
import com.example.sdr.RadiolaApplication
import com.example.sdr.SpectrumFrame
import com.example.sdr.decoders.ftx.FtxMode
import com.example.sdr.platform.DisplaySettings
import com.example.sdr.platform.EncoderFeedback
import com.example.sdr.ui.receiver.LocalReceiverState
import com.example.sdr.receiver.LocalBand
import com.example.sdr.receiver.ReceiverGain
import com.example.sdr.ui.receiver.ReceiverPresentation
import com.example.sdr.receiver.ReceiverSquelch
import com.example.sdr.receiver.TuningStep
import com.example.sdr.receiver.WaterfallHistory
import com.example.sdr.sources.usb.ReceiverState

class ReceiverViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val runtime = (application as RadiolaApplication).receiver
    internal val online = (application as RadiolaApplication).webSdr
    private val settings = DisplaySettings(application)
    internal val presentation by lazy {
        ReceiverPresentation(online, runtime, viewModelScope,
            favorites = com.example.sdr.favorites.FavoritesRepository(application),
            local = { LocalReceiverState(frequencyHz, demodulationMode,
                runtime.snapshot.state == ReceiverState.Running, runtime.bandwidth(demodulationMode)) },
            usbStep = ::stepFrequency, usbMode = ::changeDemodulationMode, usbBand = ::selectBand,
            usbBandwidth = { runtime.setBandwidth(demodulationMode, it) },
            initialFtx = savedState.get<String>("ftxMode")?.let { name -> FtxMode.entries.firstOrNull { it.name == name } },
            onFtxChange = { savedState["ftxMode"] = it?.name })
    }
    var device by mutableStateOf<UsbDevice?>(null)
    var hasUsbPermission by mutableStateOf(false)
    var frequencyInput by mutableStateOf("%.6f".format(java.util.Locale.US, runtime.session.snapshot().requestedHz / 1_000_000.0))
    var frequencyHz by mutableLongStateOf(runtime.session.snapshot().requestedHz)
    val waterfallHistory = WaterfallHistory()
    val spectrumState = mutableStateOf<SpectrumFrame?>(null)
    var encoderFeedback by mutableStateOf(EncoderFeedback.LIGHT)
    var tuningStep by mutableStateOf(TuningStep.fromStored(null))
    var demodulationMode by mutableStateOf(runtime.mode)
    var receiverGain by mutableStateOf(runtime.gain)
    var gainSteps by mutableStateOf(ReceiverGain.defaultSteps)
    var actualWaterfallFps by mutableIntStateOf(0)
    var wfmStereoEnabled by mutableStateOf(false)
    var wfmStereoLocked by mutableStateOf(false)
    var receiverSquelch by mutableStateOf(ReceiverSquelch())
    var squelchOpen by mutableStateOf(true)
    val signalDbfsState = mutableFloatStateOf(-90f)
    var signalDbfs by signalDbfsState
    var batteryPercent by mutableIntStateOf(-1)
    var batteryCharging by mutableStateOf(false)
    var frequencyInputError by mutableStateOf<String?>(null)
        private set

    fun parseFrequency(): Long? {
        val result = com.example.sdr.receiver.validateFrequencyInput(frequencyInput, listOf(localTuningRange))
        frequencyInputError = result.error?.let {
            if (it == com.example.sdr.receiver.FrequencyInputError.OUT_OF_RANGE) "Allowed: 0.5 - 1766 MHz" else it.message
        }
        return result.hz
    }

    fun applyFrequency(): Boolean {
        val hz = parseFrequency() ?: return false
        requestFrequency(hz)
        return true
    }

    fun editFrequency(value: String) {
        frequencyInput = value
        frequencyInputError = null
    }

    // Flush on leaving a band or backgrounding, never on every encoder tick.
    // The initial 100 MHz placeholder must not replace a saved FM station.
    private var pendingBand: LocalBand? = null

    fun savePendingBand() {
        pendingBand?.let { settings.saveBandTuning(it, frequencyHz, demodulationMode) }
        pendingBand = null
    }

    private fun selectBand(band: LocalBand) {
        savePendingBand()
        val target = settings.bandTuning(band)
        requestFrequency(target.hz)
        changeDemodulationMode(target.mode)
    }

    fun requestFrequency(hz: Long) {
        if (hz != frequencyHz) {
            val next = LocalBand.at(hz)
            if (pendingBand != next) savePendingBand()
            pendingBand = next
        }
        frequencyInputError = null
        // Display the request immediately; only the controller tracks hardware acknowledgements.
        frequencyHz = hz
        frequencyInput = "%.6f".format(java.util.Locale.US, hz / 1_000_000.0)
        runtime.session.tune(hz)
    }

    fun changeDemodulationMode(mode: DemodulationMode) {
        if (mode == demodulationMode) return
        pendingBand = LocalBand.at(frequencyHz)
        demodulationMode = mode
        runtime.mode = mode
        runtime.session.setMode(mode)
    }

    fun changeReceiverGain(value: ReceiverGain) {
        if (value == receiverGain) return
        receiverGain = value
        runtime.gain = value
        settings.saveReceiverGain(value)
        runtime.session.setGain(value)
    }

    fun stepFrequency(deltaHz: Long) {
        requestFrequency((frequencyHz + deltaHz).coerceIn(localTuningRange))
    }

}
