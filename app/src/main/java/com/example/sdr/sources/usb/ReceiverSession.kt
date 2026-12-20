package com.example.sdr.sources.usb

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.util.Log
import com.example.sdr.DemodulationMode
import com.example.sdr.NativeSdr
import com.example.sdr.SpectrumFrame
import com.example.sdr.audio.AudioOutput
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.SessionDecoders
import com.example.sdr.receiver.ReceiverGain
import java.util.concurrent.Executors
import com.example.sdr.sources.rtltcp.RtlTcpConnection
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint

/** USB/native/audio ownership stays on one worker; control state is independently cancellable. */
class ReceiverSession(private val usbManager: UsbManager, listener: (ReceiverSnapshot) -> Unit,
    onAudioError: (String, Long) -> Unit = { _, _ -> }, context: android.content.Context? = null) {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var connection: UsbDeviceConnection? = null
    @Volatile private var requestedDevice: UsbDevice? = null
    @Volatile private var requestedTcp: RtlTcpEndpoint? = null
    @Volatile private var tcpConnection: RtlTcpConnection? = null
    @Volatile private var tcpCancelled = false
    val isTcp get() = requestedTcp != null
    internal val dmr = com.example.sdr.decoders.dmr.DmrController()
    internal val decoders = SessionDecoders(context) { selected, profile ->
        dmr.enable(selected == DecoderSelection.Dmr)
        NativeSdr.selectLora(profile?.sf ?: -1, profile?.bandwidth ?: 0, profile?.sync ?: 0)
    }
    @Volatile private var currentMode = DemodulationMode.WFM
    private var currentFrequency = 0L
    private val plugins = (context?.applicationContext as? com.example.sdr.RadiolaApplication)?.plugins
    private val audio = AudioOutput(
        onSamples = { samples, count -> plugins?.observePcm(samples, count, 48000, 2) },
        needsDecoderPcm = decoders::needsInputPcm,
        onDecoderPcm = { samples, count -> decoders.offer(samples, count, 48000, 1) },
        muted = { plugins?.replacesReceiverAudio == true },
        noiseModel = { com.example.sdr.audio.HamNoiseSettings.model(currentMode) },
        needsPlayedPcm = decoders::needsPlayback,
        onPlayedPcm = { samples, offset, count ->
            decoders.played(48000, samples, offset, count, 1)
        }) {
        message -> onAudioError(message, controller.snapshot().sessionId)
    }
    private var audioWarmupEnabled = false
    private var lastLoggedState = ReceiverState.Idle
    private val controller: ReceiverController = ReceiverController(executor, object : ReceiverController.Backend {
        // rtl_tcp has no retune acknowledgement. Sending every touch sample
        // queues obsolete hardware operations on the remote server.
        // Blog V4 + Windows driver measured ~57 ms WFM / ~61 ms HF per
        // hardware call (p95 ~62 ms). Leave room instead of queuing at 20 Hz.
        override val minimumTuneIntervalMs get() = if (isTcp) 80L else 0L
        override fun available(device: String): Boolean {
            if (device.startsWith("rtl-tcp://")) return !tcpCancelled && requestedTcp?.key == device && tcpConnection?.closed != true
            val expected = requestedDevice ?: return false
            val current = usbManager.deviceList[device] ?: return false
            return current.deviceId == expected.deviceId && current.vendorId == expected.vendorId &&
                current.productId == expected.productId && usbManager.hasPermission(current)
        }
        override fun start(device: String, hz: Long, mode: DemodulationMode, gain: ReceiverGain): Int {
            if (!available(device)) return -101
            val resultMode = NativeSdr.setDemodulation(mode.nativeId)
            if (resultMode != 0) return resultMode
            val controls = NativeSdr.setGainControls(gain.rfAgc, gain.gainTenthsDb, gain.audioAgc, gain.biasT)
            if (controls != 0) return controls
            val endpoint = requestedTcp
            val result = if (endpoint != null) {
                val tcp = RtlTcpConnection()
                tcpConnection = tcp
                if (tcpCancelled) { tcp.close(); return -116 }
                tcp.open(endpoint, hz)
            } else {
                val target = requestedDevice ?: return -101
                val opened = usbManager.openDevice(target) ?: return -101
                connection = opened // Always owned, including exceptions and cancelled START.
                // Let Bluetooth start playing silence while the tuner initializes, before PCM arrives.
                if (!audio.start()) return ReceiverController.AUDIO_START_FAILED
                NativeSdr.startStream(opened.fileDescriptor, hz)
            }
            if (result != 0) return result
            if (!available(device)) return -101
            if (endpoint != null && !audio.start()) return ReceiverController.AUDIO_START_FAILED
            currentMode = mode; currentFrequency = hz
            decoders.tune(mode, hz)
            audio.setReceiving(true)
            return 0
        }
        override fun stop() {
            // Native cancellation can wait for a control command or the stream mutex.
            // Keep it on the hardware worker; the caller only cancels DNS/the Java socket.
            if (isTcp) NativeSdr.cancelTcpStream()
            decoders.stop()
            audio.setReceiving(false)
            try { NativeSdr.stopStream() } finally {
                val owned = connection
                connection = null
                tcpConnection?.close(); tcpConnection = null
                try { owned?.close() } finally { if (!audioWarmupEnabled) audio.stop() }
            }
        }
        override fun tune(hz: Long): Int {
            val result = NativeSdr.setFrequency(hz)
            if (result == 0) { currentFrequency = hz; decoders.tune(currentMode, hz) }
            return result
        }
        override fun mode(mode: DemodulationMode) {
            val result = NativeSdr.setDemodulation(mode.nativeId)
            check(result == 0) { "Mode tuning failed: $result" }
            audio.flushForModeChange()
            currentMode = mode
            decoders.tune(mode, currentFrequency)
        }
        override fun gain(gain: ReceiverGain) = NativeSdr.setGainControls(gain.rfAgc, gain.gainTenthsDb, gain.audioAgc, gain.biasT)
        override fun warmAudio(enabled: Boolean) {
            audioWarmupEnabled = enabled
            if (enabled) audio.start() else if (connection == null && tcpConnection == null) audio.stop()
        }
        override fun close() { try { audio.stop() } finally { decoders.close(); executor.shutdown() } }
    }, listener = { value ->
        if (value.state != lastLoggedState) {
            Log.d("ReceiverControl", "state=${value.state} session=${value.sessionId} version=${value.version}")
            lastLoggedState = value.state
        }
        listener(value)
    }, scheduleAfter = { delay, work -> executor.schedule(work, delay, java.util.concurrent.TimeUnit.MILLISECONDS) })

    fun snapshot() = controller.snapshot()
    fun deviceAvailable(): Boolean {
        if (requestedTcp != null) return tcpConnection?.closed != true
        val expected = requestedDevice ?: return false
        val current = usbManager.deviceList[expected.deviceName] ?: return false
        return current.deviceId == expected.deviceId && usbManager.hasPermission(current)
    }
    fun prepareAudio() = controller.warmAudio(true)
    fun releaseIdleAudio() = controller.warmAudio(false)
    fun start(device: UsbDevice, frequencyHz: Long, mode: DemodulationMode, gain: ReceiverGain) {
        requestedTcp = null
        requestedDevice = device
        controller.start(device.deviceName, frequencyHz, mode, gain)
    }
    fun prepareStart(device: UsbDevice, frequencyHz: Long, mode: DemodulationMode, gain: ReceiverGain) {
        requestedTcp = null
        requestedDevice = device
        controller.start(device.deviceName, frequencyHz, mode, gain, deferred = true)
    }
    fun activateStart() = controller.activateStart()
    fun prepareTcpStart(endpoint: RtlTcpEndpoint, frequencyHz: Long, mode: DemodulationMode, gain: ReceiverGain) {
        requestedDevice = null; requestedTcp = endpoint; tcpCancelled = false
        controller.start(endpoint.key, frequencyHz, mode, gain, deferred = true)
    }
    fun stop(error: String? = null, failure: ReceiverFailure = ReceiverFailure.OTHER,
        cancelRetry: Boolean = false) {
        controller.stop(error, failure, cancelRetry)
        if (requestedTcp != null) { tcpCancelled = true; tcpConnection?.close() }
    }
    fun setMode(mode: DemodulationMode) = controller.mode(mode)
    fun setGain(gain: ReceiverGain) = controller.gain(gain)
    fun tune(frequencyHz: Long) = controller.tune(frequencyHz)
    fun close() = controller.close()
    fun stats(): LongArray = NativeSdr.streamStats()
    fun audioMetrics() = audio.metrics
    fun spectrum(): SpectrumFrame = NativeSdr.spectrum()
    fun spectrumGeneration(): Long = NativeSdr.spectrumGeneration()
}
