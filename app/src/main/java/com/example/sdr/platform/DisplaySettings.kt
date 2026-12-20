package com.example.sdr.platform

import androidx.core.content.edit
import android.content.Context
import com.example.sdr.DemodulationMode
import com.example.sdr.receiver.LocalBand
import com.example.sdr.receiver.ReceiverGain
import com.example.sdr.receiver.ReceiverSquelch
import com.example.sdr.receiver.TuningStep

internal val interfaceScalePercentages = 75..125 step 5

class DisplaySettings(context: Context) {
    private val application = context.applicationContext
    private val preferences = application.getSharedPreferences("display", Context.MODE_PRIVATE)
    internal fun bandTuning(band: LocalBand) = band.restore(
        preferences.getLong("band_${band.name}_hz", 0),
        preferences.getString("band_${band.name}_mode", null),
    )

    internal fun saveBandTuning(band: LocalBand, hz: Long, mode: DemodulationMode) {
        preferences.edit {
            putLong("band_${band.name}_hz", hz)
            putString("band_${band.name}_mode", mode.name)
        }
    }

    fun waterfallTheme(): WaterfallTheme {
        val saved = preferences.getString("waterfall_theme", null)
        if (saved != null) return WaterfallTheme.fromStored(saved)

        // Older installs saved the interface theme on startup but left the default AUTO palette unset.
        val appearance = application.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val hasPreviousTheme = appearance.contains("theme") || appearance.contains("dark")
        return WaterfallTheme.fromStored(null, hasPreviousTheme).also(::saveWaterfallTheme)
    }

    fun saveWaterfallTheme(value: WaterfallTheme) {
        preferences.edit { putString("waterfall_theme", value.name) }
    }
    fun signalMeterInertia(): SignalMeterInertia =
        SignalMeterInertia.fromStored(preferences.getString("signal_meter_inertia", null))
    fun saveSignalMeterInertia(value: SignalMeterInertia) {
        preferences.edit { putString("signal_meter_inertia", value.name) }
    }

    internal fun automaticDisplay(): Boolean = preferences.getBoolean("automatic_display", true)

    internal fun saveAutomaticDisplay(enabled: Boolean) {
        preferences.edit { putBoolean("automatic_display", enabled) }
    }

    internal fun spectrumDcCorrection(): Boolean = preferences.getBoolean("spectrum_dc_correction", true)

    internal fun saveSpectrumDcCorrection(enabled: Boolean) {
        preferences.edit { putBoolean("spectrum_dc_correction", enabled) }
    }

    internal fun spectrumSmoothing(): SpectrumSmoothing =
        SpectrumSmoothing.fromStored(preferences.getString("spectrum_smoothing", null))

    internal fun saveSpectrumSmoothing(value: SpectrumSmoothing) {
        preferences.edit { putString("spectrum_smoothing", value.name) }
    }

    fun analogSignalMeter(): Boolean = preferences.getBoolean("analog_signal_meter", true)
    fun saveAnalogSignalMeter(enabled: Boolean) {
        preferences.edit { putBoolean("analog_signal_meter", enabled) }
    }

    fun interfaceScalePercent(): Int? = preferences.getInt("interface_scale_percent", 0)
        .takeIf { it in interfaceScalePercentages }

    fun saveInterfaceScalePercent(percent: Int?) {
        preferences.edit {
            if (percent == null) remove("interface_scale_percent")
            else putInt("interface_scale_percent", percent)
        }
    }

    fun screenAlwaysOn(): Boolean = preferences.getBoolean("screen_always_on", true)
    fun saveScreenAlwaysOn(enabled: Boolean) {
        preferences.edit { putBoolean("screen_always_on", enabled) }
    }

    internal fun ignoreHeadsetPause(): Boolean = preferences.getBoolean("ignore_headset_pause", false)
    internal fun saveIgnoreHeadsetPause(enabled: Boolean) {
        preferences.edit { putBoolean("ignore_headset_pause", enabled) }
    }

    fun bandwidth(mode: DemodulationMode): Int? = preferences.getInt("bandwidth_${mode.name}", 0)
        .takeIf { it in mode.minBandwidthHz..mode.maxBandwidthHz }
    fun saveBandwidth(mode: DemodulationMode, hz: Int?) {
        if (hz == null) preferences.edit { remove("bandwidth_${mode.name}") }
        else preferences.edit { putInt("bandwidth_${mode.name}", hz.coerceIn(mode.minBandwidthHz, mode.maxBandwidthHz)) }
    }

    fun encoderFeedback(): EncoderFeedback = EncoderFeedback.entries.firstOrNull {
        it.name == preferences.getString("encoder_feedback", EncoderFeedback.LIGHT.name)
    } ?: EncoderFeedback.LIGHT

    fun saveEncoderFeedback(feedback: EncoderFeedback) {
        preferences.edit { putString("encoder_feedback", feedback.name) }
    }

    fun wfmStereoEnabled(): Boolean = preferences.getBoolean("wfm_stereo", false)

    fun saveWfmStereo(enabled: Boolean) {
        preferences.edit { putBoolean("wfm_stereo", enabled) }
    }

    fun receiverSquelch() = ReceiverSquelch(
        preferences.getBoolean("squelch_enabled", false),
        preferences.getFloat("squelch_threshold", -65f).coerceIn(ReceiverSquelch.MIN_THRESHOLD, ReceiverSquelch.MAX_THRESHOLD)
    )

    fun saveReceiverSquelch(value: ReceiverSquelch) {
        preferences.edit { putBoolean("squelch_enabled", value.enabled)
            .putFloat("squelch_threshold", value.thresholdDbfs) }
    }

    fun tuningStep(): TuningStep = TuningStep.fromStored(preferences.getString("tuning_step", null))

    fun saveTuningStep(option: TuningStep) {
        preferences.edit { putString("tuning_step", option.name) }
    }

    fun receiverGain(): ReceiverGain = ReceiverGain(
        rfAgc = preferences.getBoolean("rf_agc", true),
        audioAgc = preferences.getBoolean("audio_agc", true),
        gainTenthsDb = preferences.getInt("rf_gain", 197)
    )

    fun saveReceiverGain(gain: ReceiverGain) {
        preferences.edit { putBoolean("rf_agc", gain.rfAgc)
            .putBoolean("audio_agc", gain.audioAgc).putInt("rf_gain", gain.gainTenthsDb) }
    }
}
