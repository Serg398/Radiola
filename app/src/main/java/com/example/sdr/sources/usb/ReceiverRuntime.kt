package com.example.sdr.sources.usb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.example.sdr.DemodulationMode
import com.example.sdr.NativeSdr
import com.example.sdr.RadiolaApplication
import com.example.sdr.RdsInformation
import com.example.sdr.ReceiverService
import com.example.sdr.platform.DisplaySettings
import com.example.sdr.receiver.WaterfallHistory
import com.example.sdr.sources.rtltcp.RtlTcpBackoff
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import com.example.sdr.telemetry.RenderTimings

/** One process-wide hardware owner, independent of Activity and ViewModel recreation. */
class ReceiverRuntime(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val usb = context.getSystemService(UsbManager::class.java)
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val observers = mutableSetOf<(ReceiverSnapshot) -> Unit>()
    var snapshot by mutableStateOf(ReceiverSnapshot())
        private set
    var mode = DemodulationMode.WFM
    var rds by mutableStateOf(RdsInformation())
        private set
    var gain = DisplaySettings(context).receiverGain()
    var squelch = DisplaySettings(context).receiverSquelch()
    var bandwidths by mutableStateOf(DemodulationMode.entries.associateWith { DisplaySettings(context).bandwidth(it) })
        private set
    fun bandwidth(mode: DemodulationMode) = bandwidths[mode] ?: mode.bandwidthHz
    fun setBandwidth(mode: DemodulationMode, hz: Int?) {
        val value = hz?.coerceIn(mode.minBandwidthHz, mode.maxBandwidthHz)
        bandwidths = bandwidths + (mode to value)
        DisplaySettings(context).saveBandwidth(mode, value)
        NativeSdr.setBandwidth(mode.nativeId, value ?: 0)
    }
    var pendingStart: UsbDevice? = null
        private set
    var pendingTcpStart: RtlTcpEndpoint? = null
        private set
    val hasPendingStart get() = pendingStart != null || pendingTcpStart != null
    private val tcpPreferences = context.getSharedPreferences("rtl_tcp", Context.MODE_PRIVATE)
    var tcpHost by mutableStateOf(tcpPreferences.getString("host", "").orEmpty()); private set
    var tcpPort by mutableIntStateOf(tcpPreferences.getInt("port", 1234)); private set
    fun saveTcpEndpoint(value: RtlTcpEndpoint) {
        tcpHost = value.host; tcpPort = value.port
        tcpPreferences.edit { putString("host", value.host).putInt("port", value.port) }
    }
    private var tcpEndpoint: RtlTcpEndpoint? = null
    internal var tcpReconnecting by mutableStateOf(false)
        private set
    private val tcpBackoff = RtlTcpBackoff()
    private val retryTcp = Runnable {
        val endpoint = tcpEndpoint ?: return@Runnable
        if (!tcpReconnecting || serviceOwner == null) return@Runnable
        if (session.snapshot().state !in listOf(ReceiverState.Idle, ReceiverState.Error)) return@Runnable
        pendingTcpStart = endpoint
        session.prepareTcpStart(endpoint, session.snapshot().requestedHz, mode, gain)
        startFromService()
    }

    // The service can outlive the Activity. Retain the last visible rows across screen recreation.
    val waterfallHistory by lazy { WaterfallHistory() }
    private var visible = 0
    internal var focusHeld by mutableStateOf(false)
        private set
    private var lastMetricsAt = 0L
    var onIdle: (() -> Unit)? = null
    internal var serviceOwner: Any? = null
    val session: ReceiverSession = ReceiverSession(usb, { value -> handler.post { accept(value) } }, { message, id ->
        handler.post {
            if (id == session.snapshot().sessionId && session.snapshot().state in listOf(ReceiverState.Starting, ReceiverState.Running))
                stop("Audio output failed: $message")
        }
    }, context)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener({ change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                stop("Audio focus lost")
            // Android handles ducking; loss requiring a pause stops reception explicitly.
        }, handler).build()
    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            @Suppress("DEPRECATION")
            val detached = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
            if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED && !session.isTcp &&
                (detached?.deviceName == pendingStart?.deviceName || !session.deviceAvailable())) stop("USB device disconnected")
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY &&
                (tcpReconnecting || session.snapshot().state in listOf(ReceiverState.Starting, ReceiverState.Running)))
                stop("Headphones disconnected")
        }
    }
    private val monitor = object : Runnable {
        override fun run() {
            if (session.snapshot().state == ReceiverState.Running) {
                val stats = session.stats()
                rds = if (mode == DemodulationMode.WFM) NativeSdr.rds().information() else RdsInformation()
                if (SystemClock.elapsedRealtime() - lastMetricsAt > 5000) {
                    val output = session.audioMetrics()
                    Log.d("ReceiverAudio", "ring_frames=${stats[11]} trimmed_samples=${stats[10]} overflow_samples=${stats[5]} track_frames=${output.queuedFrames} underruns=${output.underruns} route=${output.route}")
                    val visual = NativeSdr.visualStats()
                    if (session.isTcp) {
                        val tcp = NativeSdr.tcpStats()
                        Log.d("ReceiverNetwork", "bytes=${tcp[0]} reads=${tcp[1]} blocks=${tcp[2]} elapsed_ms=${(tcp[4]-tcp[3])/1_000_000} max_gap_ms=${tcp[5]/1_000_000.0} gaps20=${tcp[6]} gaps50=${tcp[7]} max_queued_bytes=${tcp[8]} queued_bytes=${tcp[9]}")
                    }
                    fun average(offset: Int) = if (visual[offset+1] == 0L) 0.0 else visual[offset] / visual[offset+1] / 1_000_000.0
                    Log.d("ReceiverVisual", "demod_ms=${average(0)} fft_ms=${average(3)} fft_count=${visual[4]} submitted=${visual[9]} replaced=${visual[10]} jni_ms=${average(6)} spectrum_draw_ms=${RenderTimings.spectrum.meanMs()} waterfall_draw_ms=${RenderTimings.waterfall.meanMs()} history_ms=${RenderTimings.history.meanMs()} cache_ms=${RenderTimings.cache.meanMs()} cache_max_ms=${RenderTimings.cache.maximumNs / 1_000_000.0} frame_age_ms=${RenderTimings.frameAge.meanMs()}")
                    lastMetricsAt = SystemClock.elapsedRealtime()
                }
                if (stats[2] == 1L) {
                    if (session.isTcp) tcpBackoff.observe(SystemClock.elapsedRealtime(), stats[1])
                    handler.postDelayed(this, 500)
                } else if (session.isTcp && tcpEndpoint != null && serviceOwner != null) {
                    tcpReconnecting = true
                    session.stop(when (stats[3]) {
                        -114L -> "RTL-TCP IQ stream timed out"
                        -115L -> "RTL-TCP server disconnected"
                        else -> "RTL-TCP network read failed"
                    }, ReceiverFailure.STREAM_INTERRUPTED)
                } else stop("Stream stopped: ${stats[3]}")
            }
        }
    }
    init {
        DemodulationMode.entries.forEach { NativeSdr.setBandwidth(it.nativeId, bandwidths[it] ?: 0) }
        ContextCompat.registerReceiver(context, usbReceiver, IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        NativeSdr.setSquelch(squelch.enabled, squelch.thresholdDbfs)
    }
    fun observe(observer: (ReceiverSnapshot) -> Unit) { observers += observer; observer(snapshot) }
    fun removeObserver(observer: (ReceiverSnapshot) -> Unit) { observers -= observer }
    fun visible(enabled: Boolean) {
        visible = (visible + if (enabled) 1 else -1).coerceAtLeast(0)
        updateBackgroundReception()
        updateAudioWarmup()
    }
    private fun updateBackgroundReception() {
        NativeSdr.setBackgroundReception(visible == 0 && snapshot.state == ReceiverState.Running)
    }
    internal fun updateAudioWarmup() {
        if ((context.applicationContext as? RadiolaApplication)?.tcpServer?.active == true) {
            session.releaseIdleAudio(); return
        }
        val online = (context.applicationContext as? RadiolaApplication)?.webSdr?.source?.online == true
        if (visible > 0 && !online) session.prepareAudio() else session.releaseIdleAudio()
    }
    fun requestStart(device: UsbDevice) {
        if ((context.applicationContext as? RadiolaApplication)?.tcpServer?.active == true) return
        if (session.snapshot().state in listOf(ReceiverState.Starting, ReceiverState.Running, ReceiverState.Stopping) || hasPendingStart || tcpReconnecting) return
        pendingStart = device
        session.prepareStart(device, session.snapshot().requestedHz, mode, gain)
        try { context.startForegroundService(Intent(context, ReceiverService::class.java).setAction(ReceiverService.START)) }
        catch (error: Exception) { pendingStart = null; session.stop("Cannot start receiver service: ${error.message}") }
    }
    fun requestTcpStart(endpoint: RtlTcpEndpoint) {
        if ((context.applicationContext as? RadiolaApplication)?.tcpServer?.active == true) return
        if (session.snapshot().state in listOf(ReceiverState.Starting, ReceiverState.Running, ReceiverState.Stopping) || hasPendingStart || tcpReconnecting) return
        saveTcpEndpoint(endpoint)
        tcpEndpoint = endpoint
        pendingTcpStart = endpoint
        session.prepareTcpStart(endpoint, session.snapshot().requestedHz, mode, gain)
        try { context.startForegroundService(Intent(context, ReceiverService::class.java).setAction(ReceiverService.START)) }
        catch (error: Exception) { stop("Cannot start receiver service: ${error.message}") }
    }
    fun startFromService() {
        val device = pendingStart
        val tcp = pendingTcpStart
        if (device == null && tcp == null) return
        pendingStart = null; pendingTcpStart = null
        if (tcp == null && (device == null || usb.deviceList[device.deviceName] == null || !usb.hasPermission(device))) { stop("USB device disconnected"); return }
        if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            stop("Audio focus unavailable"); return
        }
        focusHeld = true
        session.activateStart()
    }
    fun stop(error: String? = null) {
        pendingStart = null; pendingTcpStart = null
        if (focusHeld || tcpReconnecting) com.example.sdr.audio.RadioRecording.stop()
        val cancelling = tcpReconnecting
        clearTcpRetry()
        session.stop(error, cancelRetry = cancelling)
    }
    private fun clearTcpRetry() {
        handler.removeCallbacks(retryTcp)
        tcpEndpoint = null
        tcpBackoff.reset()
        tcpReconnecting = false
    }
    private fun accept(value: ReceiverSnapshot) {
        if (value.version < session.snapshot().version || value.version <= snapshot.version) return
        val previous = snapshot
        snapshot = value
        val stateChanged = value.state != previous.state || value.sessionId != previous.sessionId
        if (stateChanged) {
            updateBackgroundReception()
            handler.removeCallbacks(monitor)
            if (value.state == ReceiverState.Running) {
                tcpReconnecting = false
                handler.postDelayed(monitor, 500)
            }
        }
        if (stateChanged && value.state in listOf(ReceiverState.Idle, ReceiverState.Error)) {
            rds = RdsInformation()
            val retry = tcpReconnecting && serviceOwner != null && value.failure?.retryable == true
            if (!retry && (focusHeld || tcpReconnecting)) com.example.sdr.audio.RadioRecording.stop()
            if (focusHeld) { audioManager.abandonAudioFocusRequest(focus); focusHeld = false }
            if (retry) {
                handler.removeCallbacks(retryTcp)
                handler.postDelayed(retryTcp, tcpBackoff.nextDelayMs())
            } else {
                clearTcpRetry()
                onIdle?.invoke()
            }
        }
        observers.toList().forEach { it(value) }
    }
}
