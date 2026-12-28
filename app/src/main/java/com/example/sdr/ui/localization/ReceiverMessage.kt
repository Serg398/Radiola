package com.example.sdr.ui.localization

import android.content.Context
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.example.sdr.R

/** Localize application-owned status messages only; remote notices and decoded text are left intact. */
@Composable
internal fun receiverMessage(value: String): String = LocalResources.current.receiverMessage(value)

internal fun Context.receiverMessage(value: String): String = resources.receiverMessage(value)

private fun Resources.receiverMessage(value: String): String {
    if (value.endsWith("; reconnecting")) return getString(R.string.ui_reconnecting_detail, receiverMessage(value.removeSuffix("; reconnecting")))
    if (value.endsWith("; retrying")) return getString(R.string.ui_retrying_detail, receiverMessage(value.removeSuffix("; retrying")))
    return when (value) {
        "Enter a positive frequency in MHz" -> getString(R.string.ui_invalid_frequency)
        "Frequency is outside the supported range" -> getString(R.string.ui_frequency_outside)
        "Allowed: 0.5 - 1766 MHz" -> getString(R.string.ui_usb_frequency_range)
        "Connect the receiver first" -> getString(R.string.ui_connect_first)
        "No server saved" -> getString(R.string.ui_no_saved_server)
        "Connection failed" -> getString(R.string.ui_connection_failed)
        "Saved band is no longer available" -> getString(R.string.ui_saved_band_missing)
        "Frequency outside saved band" -> getString(R.string.ui_outside_saved_band)
        "Saved mode is unavailable" -> getString(R.string.ui_saved_mode_missing)
        "Server did not apply the saved band. Try again." -> getString(R.string.ui_server_band_not_applied)
        "Cannot open station" -> getString(R.string.ui_cannot_open_station)
        "Saved" -> getString(R.string.ui_fax_saved)
        "Audio focus unavailable" -> getString(R.string.ui_audio_focus_unavailable)
        "Audio focus lost" -> getString(R.string.ui_audio_focus_lost)
        "USB device disconnected" -> getString(R.string.ui_usb_disconnected)
        "RTL-TCP IQ stream timed out" -> getString(R.string.ui_rtl_tcp_timeout)
        "RTL-TCP server disconnected" -> getString(R.string.ui_rtl_tcp_disconnected)
        "Receiver failed: RTL-TCP server disconnected before sending the full header" ->
            getString(R.string.ui_rtl_tcp_incomplete_header)
        "RTL-TCP network read failed" -> getString(R.string.ui_rtl_tcp_read_failed)
        "Headphones disconnected" -> getString(R.string.ui_headphones_disconnected)
        "Invalid WebSDR address" -> getString(R.string.ui_invalid_websdr)
        "Invalid OpenWebRX address" -> getString(R.string.ui_invalid_openwebrx)
        "Cannot read server bands" -> getString(R.string.ui_cannot_read_bands)
        "Unsupported server band description" -> getString(R.string.ui_unsupported_band_description)
        "Audio stream stalled" -> getString(R.string.ui_audio_stalled)
        "Waterfall stream stalled" -> getString(R.string.ui_waterfall_stalled)
        "Spectrum stream stalled" -> getString(R.string.ui_spectrum_stalled)
        "Profile change timed out" -> getString(R.string.ui_profile_timeout)
        "Cannot reach OpenWebRX" -> getString(R.string.ui_cannot_reach_openwebrx)
        "Kiwi credential redirect" -> getString(R.string.kiwi_redirect)
        "Kiwi no available frequencies" -> getString(R.string.kiwi_no_frequencies)
        "Kiwi password required" -> getString(R.string.kiwi_password)
        "Kiwi connection rejected" -> getString(R.string.kiwi_rejected)
        "Kiwi server busy" -> getString(R.string.kiwi_busy)
        "Kiwi external access disabled" -> getString(R.string.kiwi_external_disabled)
        "Server is busy" -> getString(R.string.ui_server_busy)
        "Receiver unavailable" -> getString(R.string.ui_receiver_unavailable)
        "Selected profile is no longer available" -> getString(R.string.ui_profile_missing)
        "Frequency outside this server's bands" -> getString(R.string.ui_outside_server_bands)
        "Frequency outside this profile" -> getString(R.string.ui_outside_profile)
        "Ready" -> getString(R.string.ui_ready)
        "Stopped" -> getString(R.string.ui_stopped)
        "Receiving" -> getString(R.string.ui_receiving)
        "Waiting for start" -> getString(R.string.ui_waiting_start)
        "Phasing" -> getString(R.string.ui_phasing)
        "Complete" -> getString(R.string.ui_complete)
        "FAX decoding failed" -> getString(R.string.ui_fax_failed)
        "Image limit reached" -> getString(R.string.ui_image_limit)
        "Audio gap — restart Decode" -> getString(R.string.ui_audio_gap)
        "Audio rate changed — restart Decode" -> getString(R.string.ui_audio_rate_changed)
        "Decode failed" -> getString(R.string.ui_decode_failed)
        else -> {
            when {
                value.startsWith("Audio output failed: ") -> getString(R.string.ui_audio_output_failed, value.removePrefix("Audio output failed: "))
                value.startsWith("Start failed: ") -> getString(R.string.ui_start_failed, value.removePrefix("Start failed: "))
                value.startsWith("Tune failed: ") -> getString(R.string.ui_tune_failed, value.removePrefix("Tune failed: "))
                value.startsWith("Gain failed: ") -> getString(R.string.ui_gain_failed, value.removePrefix("Gain failed: "))
                value.startsWith("Stop failed: ") -> getString(R.string.ui_stop_failed, value.removePrefix("Stop failed: "))
                value.startsWith("Receiver failed: ") -> getString(R.string.ui_receiver_failed, value.removePrefix("Receiver failed: "))
                value.startsWith("Cannot start receiver service: ") -> getString(R.string.ui_service_failed, value.removePrefix("Cannot start receiver service: "))
                value.startsWith("Cannot start playback: ") -> getString(R.string.ui_playback_failed, value.removePrefix("Cannot start playback: "))
                value.startsWith("Stream stopped: ") -> getString(R.string.ui_stream_stopped, value.removePrefix("Stream stopped: "))
                value.startsWith("Server changed band: ") -> getString(R.string.ui_server_changed_band, value.removePrefix("Server changed band: "))
                value.startsWith("Server: ") -> getString(R.string.ui_server_notice, value.removePrefix("Server: "))
                value.startsWith("Profile is too narrow for ") -> getString(R.string.ui_narrow_profile, value.removePrefix("Profile is too narrow for "))
                value.startsWith("Tune to ") -> getString(R.string.ui_tune_to, value.removePrefix("Tune to "))
                value.startsWith("Noise reduction ") -> getString(R.string.ui_nr_access, value.removePrefix("Noise reduction "))
                value.startsWith("Squelch ") -> getString(R.string.ui_squelch_access, value.removePrefix("Squelch "))
                value.contains(" unavailable: ") -> getString(R.string.ui_backend_unavailable, value.substringBefore(" unavailable: "), value.substringAfter(" unavailable: "))
                else -> value
            }
        }
    }
}
