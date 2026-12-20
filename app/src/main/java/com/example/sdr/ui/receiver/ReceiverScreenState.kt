package com.example.sdr.ui.receiver

import androidx.compose.runtime.State
import com.example.sdr.RdsInformation
import com.example.sdr.SpectrumFrame
import com.example.sdr.platform.AppLanguage
import com.example.sdr.platform.EncoderFeedback
import com.example.sdr.platform.SignalMeterInertia
import com.example.sdr.platform.SpectrumSmoothing
import com.example.sdr.platform.WaterfallTheme
import com.example.sdr.receiver.ReceiverGain
import com.example.sdr.receiver.ReceiverSquelch
import com.example.sdr.receiver.TuningStep
import com.example.sdr.receiver.WaterfallHistory
import com.example.sdr.sources.usb.ReceiverSnapshot

internal data class ReceiverDeviceState(
    val snapshot: ReceiverSnapshot,
    val connected: Boolean,
    val permitted: Boolean,
    val batteryPercent: Int,
    val batteryCharging: Boolean,
)

internal data class ReceiverRadioState(
    val frequencyInput: String,
    val frequencyInputError: String?,
    val bandwidthDefault: Boolean,
    val receiverGain: ReceiverGain,
    val gainSteps: List<Int>,
    val tuningStep: TuningStep,
    val receiverSquelch: ReceiverSquelch,
    val squelchOpen: Boolean,
    val wfmStereoEnabled: Boolean,
    val wfmStereoLocked: Boolean,
    val rdsInformation: RdsInformation,
)

internal data class ReceiverVisualState(
    val spectrumSpanHz: Int,
    val spectrumState: State<SpectrumFrame?>,
    val waterfallHistory: WaterfallHistory,
    val actualWaterfallFps: Int,
    val signalDbfs: State<Float>,
    val setMeterOnly: (Boolean) -> Unit,
)

internal data class ReceiverDisplayOptions(
    val appLanguage: AppLanguage,
    val screenAlwaysOn: Boolean,
    val ignoreHeadsetPause: Boolean,
    val interfaceScalePercent: Int?,
    val waterfallTheme: WaterfallTheme,
    val analogSignalMeter: Boolean,
    val signalMeterInertia: SignalMeterInertia,
    val automaticDisplay: Boolean,
    val spectrumDcCorrection: Boolean,
    val spectrumSmoothing: SpectrumSmoothing,
    val encoderFeedback: EncoderFeedback,
)

internal data class ReceiverActions(
    val onRequestPermission: () -> Unit,
    val onStartStream: () -> Unit,
    val onStopStream: () -> Unit,
    val onPlaybackStart: () -> Unit,
    val onTune: () -> Boolean,
    val onFrequencyInput: (String) -> Unit,
    val onReceiverGainChange: (ReceiverGain) -> Unit,
    val onWfmStereoChange: (Boolean) -> Unit,
    val onSquelchChange: (ReceiverSquelch) -> Unit,
    val onTuningStepChange: (TuningStep) -> Unit,
    val onEncoderTick: () -> Unit,
)

internal data class ReceiverSettingsActions(
    val onAppLanguageChange: (AppLanguage) -> Unit,
    val onScreenAlwaysOnChange: (Boolean) -> Unit,
    val onIgnoreHeadsetPauseChange: (Boolean) -> Unit,
    val onInterfaceScaleChange: (Int?) -> Unit,
    val onWaterfallThemeChange: (WaterfallTheme) -> Unit,
    val onAnalogSignalMeterChange: (Boolean) -> Unit,
    val onSignalMeterInertiaChange: (SignalMeterInertia) -> Unit,
    val onAutomaticDisplayChange: (Boolean) -> Unit,
    val onSpectrumDcCorrectionChange: (Boolean) -> Unit,
    val onSpectrumSmoothingChange: (SpectrumSmoothing) -> Unit,
    val onEncoderFeedbackChange: (EncoderFeedback) -> Unit,
)
