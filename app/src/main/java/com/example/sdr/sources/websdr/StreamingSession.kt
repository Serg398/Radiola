package com.example.sdr.sources.websdr

import androidx.core.content.edit
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.*
import com.example.sdr.DemodulationMode
import com.example.sdr.SpectrumFrame
import com.example.sdr.audio.WebSdrAudioOutput
import com.example.sdr.decoders.SessionDecoders
import com.example.sdr.receiver.VsyncFramePublisher
import com.example.sdr.receiver.FrequencyAxis
import com.example.sdr.receiver.LatestCommand
import com.example.sdr.receiver.OnlineReceiverSession
import com.example.sdr.receiver.ReceiverAudioMetrics
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.receiver.ReceiverSquelch
import com.example.sdr.receiver.WaterfallHistory
import java.io.IOException
import java.util.concurrent.TimeUnit
import com.example.sdr.telemetry.RenderTimings
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.example.sdr.sources.receiverBase

/** Application-owned session. All controls run on main; stateful network decoders stay on socket workers. */
internal abstract class StreamingSession(context: Context, preferencesName: String, source: ReceiverSource) : OnlineReceiverSession {
    protected abstract val metadataPath: String
    protected abstract val receiverRoot: String
    protected abstract fun parseBands(text: String): List<ReceiverBand>
    protected abstract fun tuningCommand(): String
    protected open val pairedStreams = false
    protected val captureBand get() = frequencyAxis?.fullBand ?: bands[currentBand]
    protected open fun address(url: String) = url.toHttpUrlOrNull()
    protected open fun invalidMetadata(cause: Throwable) = reconnectSession("Unsupported server band description")
    protected open fun onStreamsClosed() {}
    protected open fun onBandChanged() {
        bandwidthHz = bandwidthHz.coerceIn(100, bandwidthLimit)
        frame = null
        waterfallHistory = WaterfallHistory(1024)
        openWaterfall()
    }
    protected open fun centeredWidth(band: ReceiverBand) = bandwidthHz
    protected abstract fun createAudio(versioned: Boolean, audio: AudioSink, post: SessionPost,
        failure: (String, Int?) -> Unit): AudioStream
    protected abstract fun createWaterfall(band: ReceiverBand, target: WebSdrWaterfallWindow,
        row: WaterfallSink, post: SessionPost, failure: (String) -> Unit): WaterfallStream

    private val plugins = (context.applicationContext as? com.example.sdr.RadiolaApplication)?.plugins
    override val bandwidthOptions get() = WebSdrBandwidth.options(mode, bandwidthLimit)
    private val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    override val decoders = SessionDecoders(context)
    override var state by mutableStateOf(ReceiverConnectionState.Idle)
        private set
    override var error by mutableStateOf<String?>(null)
        private set
    override var waterfallWarning by mutableStateOf<String?>(null)
        private set
    override var frequencyHz by mutableLongStateOf(preferences.getLong("frequency", 7_100_000L))
        private set
    override var mode by mutableStateOf(runCatching { DemodulationMode.valueOf(preferences.getString("mode", "AM")!!) }
        .getOrDefault(DemodulationMode.AM).let { if (it == DemodulationMode.WFM) DemodulationMode.AM else it })
        private set
    override var bandwidthHz by mutableIntStateOf(preferences.getInt("bandwidth_${mode.name}", WebSdrBandwidth.default(mode)))
        private set
    override var bandwidthDefault by mutableStateOf(!preferences.contains("bandwidth_${mode.name}"))
        private set
    override var bands by mutableStateOf<List<ReceiverBand>>(emptyList())
        private set
    override var currentBand by mutableIntStateOf(0)
        private set
    override var audioSampleRate by mutableIntStateOf(8000)
        private set
    @Volatile override var squelchSetting = ReceiverSquelch()
    override var squelchOpen by mutableStateOf(true)
        private set
    override var signalDbm by mutableStateOf<Float?>(null)
        private set
    override var frame by mutableStateOf<SpectrumFrame?>(null)
        private set
    override var waterfallHistory by mutableStateOf(WaterfallHistory(1024))
        private set
    override val active get() = state == ReceiverConnectionState.Connecting || state == ReceiverConnectionState.Connected
    override val audioMetrics get() = output?.metrics ?: ReceiverAudioMetrics()
    protected val handler = Handler(Looper.getMainLooper())
    private val clearFrequencyWarning = Runnable {
        if (error == "Frequency outside this server's bands") error = null
    }
    private val audioManager = context.getSystemService(AudioManager::class.java)
    protected val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS).build()
    @Volatile private var generation = 0L
    @Volatile private var waterGeneration = 0L
    @Volatile private var audioGeneration = 0L
    @Volatile private var lastAudioAt = 0L
    @Volatile private var lastWaterAt = 0L
    private var metadata: Call? = null
    private val favoriteBands = FavoriteBands(context, source)
    private var initialInterval: String? = null
    private var hasTuned = false
    private var lastInterval: String? = null
    private var sound: AudioStream? = null
    private var water: WaterfallStream? = null
    private var waterfallBand: ReceiverBand? = null
    private var tileSize = 1024
    @Volatile private var window: WebSdrWaterfallWindow? = null
    @Volatile private var windowConfirmed = false
    private var output: WebSdrAudioOutput? = null
    private var base: HttpUrl? = null
    protected var sourceUrl = ""
        private set
    private var focusHeld = false
    private var audioOpenedAt = 0L
    private var waterOpenedAt = 0L
    private var windowRequestedAt = 0L
    private var viewportSpanHz: Int? = null
    private var viewportCenterHz: Long? = null
    private var frameGeneration = 0L
    private var reconnectAttempt by mutableIntStateOf(0)
    private var audioAttempt by mutableIntStateOf(0)
    private var waterAttempt by mutableIntStateOf(0)
    override val reconnecting get() = active && (reconnectAttempt > 0 || audioAttempt > 0 || waterAttempt > 0)
    private var lastMetricsAt = 0L
    private var publishedFrames = 0
    private var lastCacheNs = 0L
    private var lastCacheCount = 0L
    override var frequencyAxis by mutableStateOf<FrequencyAxis?>(null)
        private set
    private data class PendingFrame(val session: Long, val water: Long, val bins: FloatArray,
        val center: Long, val span: Int, val at: Long)
    private val pendingFrames = VsyncFramePublisher<PendingFrame> { row ->
        if (active && row.session == generation && row.water == waterGeneration) {
            val captured = SpectrumFrame(row.bins, row.center, ++frameGeneration, row.at, row.session, row.span)
            if (waterfallHistory.binCount != row.bins.size) waterfallHistory = WaterfallHistory(row.bins.size)
            waterfallHistory.append(captured); frame = captured
            waterfallWarning = null; waterAttempt = 0; publishedFrames++
        }
    }
    protected val displayVisible get() = pendingFrames.displayVisible
    override fun setDisplayVisible(visible: Boolean) = pendingFrames.setVisible(visible)
    private fun clearPendingFrames() = pendingFrames.clear()
    // Coalesce calls within a UI turn without imposing a tuning delay.
    private val tuning = LatestCommand<String>(0, SystemClock::elapsedRealtime,
        { task, delay -> handler.postDelayed(task, delay); Unit }, handler::removeCallbacks) { command ->
        if (active) sound?.send(command)
    }
    private val viewport = LatestCommand<WebSdrWaterfallWindow>(100, SystemClock::elapsedRealtime,
        { task, delay -> handler.postDelayed(task, delay); Unit }, handler::removeCallbacks) { target ->
        if (active && bands.isNotEmpty() && water != null) updateWaterfall(target)
    }
    private val persist = Runnable {
        preferences.edit {
            putLong("frequency", frequencyHz).putString("mode", mode.name)
        }
    }
    private val reconnect = Runnable { if (active) readMetadata() }
    private val retryAudio = Runnable { if (active && bands.isNotEmpty()) openAudio() }
    private val retryWater = Runnable { if (active && bands.isNotEmpty()) openWaterfall() }
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener({ change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) disconnect()
        }, handler).build()

    override fun connect(url: String) {
        disconnect()
        val address = address(url)
        if (address == null || address.username.isNotEmpty() || address.password.isNotEmpty()) {
            state = ReceiverConnectionState.Error
            error = "Invalid WebSDR address"
            return
        }
        if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            state = ReceiverConnectionState.Error; error = "Audio focus unavailable"; return
        }
        if (url.trimEnd('/') != sourceUrl.trimEnd('/')) lastInterval = null
        focusHeld = true; sourceUrl = url; base = address
        val favorite = favoriteBands.begin(url)
        // Kiwi learns its masked intervals later. Let the exact frequency select
        // the segment instead of centering the saved favorite after setup.
        initialInterval = when {
            lastInterval == null -> favorite
            pairedStreams -> null
            else -> lastInterval
        }
        bands = emptyList(); state = ReceiverConnectionState.Connecting
        readMetadata(); handler.postDelayed(health, 1000)
    }
    private fun readMetadata() {
        val token = generation
        val address = base ?: return
        val request = Request.Builder().url(address.receiverBase().resolve(metadataPath)!!).build()
        metadata = client.newCall(request).also { call ->
            call.timeout().timeout(20, TimeUnit.SECONDS)
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = publish(token) { reconnectSession("Cannot read server bands") }
                override fun onResponse(call: Call, response: Response) {
                    val descriptors = runCatching {
                        response.use {
                            check(it.isSuccessful) { "HTTP ${it.code}" }
                            val text = it.body!!.byteStream().bufferedReader().use { reader ->
                                val text = StringBuilder(); val buffer = CharArray(8192)
                                while (true) {
                                    val count = reader.read(buffer)
                                    if (count < 0) break
                                    require(text.length + count <= 2_000_000)
                                    text.append(buffer, 0, count)
                                }
                                text.toString()
                            }
                            Pair(parseBands(text), it.request.url.resolve(receiverRoot)!!)
                        }
                    }
                    publish(token) {
                        metadata = null
                        descriptors.fold(onSuccess = { (descriptions, resolvedBase) ->
                            // Audio and waterfall must use the final redirect destination too.
                            base = resolvedBase
                            val previous = if (hasTuned) bands.getOrNull(currentBand)?.intervalId() else initialInterval
                            // Keep the visible intervals during recovery of the same physical receiver.
                            if (frequencyAxis == null || frequencyAxis?.fullBand != descriptions.singleOrNull()) {
                                frequencyAxis = null
                                bands = descriptions
                            }
                            currentBand = bands.connectionBand(previous, frequencyHz)
                            if (!pairedStreams) initialInterval = null
                            frequencyHz = bands[currentBand].connectionFrequency(frequencyHz, hasTuned || lastInterval != null)
                            hasTuned = true
                            bandwidthHz = bandwidthHz.coerceIn(100, bandwidthLimit)
                            saveSoon(); openAudio()
                            if (!pairedStreams) openWaterfall()
                        }, onFailure = {
                            invalidMetadata(it)
                        })
                    }
                }
            })
        }
    }
    protected fun reject(reason: String) {
        disconnect()
        state = ReceiverConnectionState.Error
        error = reason
    }
    private fun publish(token: Long, action: () -> Unit) { handler.post { if (generation == token && active) action() } }
    protected fun socketRequest(path: String): Request {
        val host = base!!
        return Request.Builder().url(host.resolve(path.removePrefix("/"))!!)
            .header("Origin", "${host.scheme}://${host.host}${if (host.port == 80 || host.port == 443) "" else ":${host.port}"}")
            .build()
    }
    protected fun audioReady(rate: Int? = null, available: ReceiverBand? = null) {
        if (rate != null) audioSampleRate = rate
        if (available != null && available != captureBand) applyAxis(null, available)
        sendTuning()
        tuning.flush()
        if (pairedStreams) openWaterfall()
        else favoriteBands.expect(bands[currentBand].intervalId())
    }

    protected fun updateRate(rate: Int) { audioSampleRate = rate }

    protected fun redirect(url: HttpUrl): Boolean {
        if (base?.isHttps == true && !url.isHttps) return false
        closeStreams()
        base = url
        readMetadata()
        return true
    }

    private fun openAudio(versioned: Boolean = true) {
        val epoch = ++audioGeneration; val token = generation
        sound?.cancel(); output?.close(); tuning.clear()
        lastAudioAt = 0; audioOpenedAt = SystemClock.elapsedRealtime()
        fun reportFailure(message: String, httpStatus: Int? = null) = publish(token) {
            if (epoch != audioGeneration) return@publish
            // Only a rejected handshake can trigger one immediate attempt without the version.
            if (versioned && (httpStatus == 400 || httpStatus == 422)) openAudio(versioned = false)
            else recoverAudio(message)
        }
        val ownedOutput = WebSdrAudioOutput(
            plugins = plugins,
            onPlaying = { publish(token) {
                if (epoch == audioGeneration) {
                    error = null; state = ReceiverConnectionState.Connected
                    audioAttempt = 0; reconnectAttempt = 0
                    Log.i("WebSdrConnection", "Audio playing; waterfall recovery is independent")
                }
            } }, onError = { reportFailure(it) },
            onSignal = { value -> publish(token) { if (epoch == audioGeneration) signalDbm = value } },
            squelchSetting = { squelchSetting },
            onSquelchOpen = { value -> if (value != squelchOpen) publish(token) {
                if (epoch == audioGeneration) squelchOpen = value
            } },
            noiseModel = { com.example.sdr.audio.HamNoiseSettings.model(mode) },
            needsPlayedPcm = decoders::needsPlayback,
            onPlayedPcm = { rate, samples, offset, count ->
                if (generation == token && audioGeneration == epoch) {
                    decoders.played(rate, samples, offset, count, 1)
                }
            })
        output = ownedOutput
        val audio: AudioSink = { rate, samples, signal ->
            if (generation == token && audioGeneration == epoch) {
                favoriteBands.onAudio()
                lastAudioAt = SystemClock.elapsedRealtime()
                decoders.offer(samples, samples.size, rate, 1)
                ownedOutput.offer(rate, samples, signal)
            }
        }
        sound = createAudio(versioned, audio, { action ->
            publish(token) { if (epoch == audioGeneration) action() }
        }, ::reportFailure)
    }

    private fun desiredWindow(previous: WebSdrWaterfallWindow? = window) =
        WebSdrWaterfallWindow.forViewport(waterfallBand ?: captureBand, viewportCenterHz ?: frequencyHz,
            viewportSpanHz ?: bands[currentBand].spanHz, previous, singleTile = pairedStreams, tileSize = tileSize)

    // Paired receivers announce the FFT grid after the waterfall socket opens.
    protected fun configureWaterfall(grid: ReceiverBand, available: ReceiverBand, bins: Int): WebSdrWaterfallWindow {
        viewport.clear()
        waterfallBand = grid
        tileSize = bins
        if (available != captureBand) applyAxis(null, available)
        val initial = desiredWindow(null)
        window = initial
        windowConfirmed = false
        windowRequestedAt = SystemClock.elapsedRealtime()
        return initial
    }

    protected fun applyAxis(axis: FrequencyAxis?, receiver: ReceiverBand = captureBand) {
        if (frequencyAxis?.segments == axis?.segments && receiver == captureBand) return
        val centerOnSetup = receiver != captureBand && frequencyHz == captureBand.centerHz
        frequencyAxis = axis
        bands = axis?.bands ?: listOf(receiver)
        val restored = if (axis != null) bands.indexOfInterval(initialInterval) else -1
        currentBand = if (restored >= 0) restored else axis?.nearestIndex(frequencyHz) ?: 0
        restoreFilter()
        val target = when {
            restored >= 0 -> bands[currentBand].centerHz
            centerOnSetup -> receiver.centerHz
            else -> frequencyHz.coerceIn(bands[currentBand].lowHz, bands[currentBand].highHz)
        }
        if (target != frequencyHz) {
            frequencyHz = target
            saveSoon()
        }
        sendTuning()
        if (axis != null) {
            initialInterval = null
            favoriteBands.expect(bands[currentBand].intervalId())
        }
    }

    protected fun restoreFilter() {
        bandwidthHz = preferences.getInt("bandwidth_${mode.name}", WebSdrBandwidth.default(mode))
            .coerceIn(100, bandwidthLimit)
    }

    override fun accepts(hz: Long): Boolean = frequencyAxis?.contains(hz) ?: true

    protected fun openWaterfall(band: ReceiverBand = bands[currentBand]) {
        val epoch = ++waterGeneration; val token = generation
        water?.close(); clearPendingFrames()
        val target = desiredWindow(null); window = target; windowConfirmed = false
        waterOpenedAt = SystemClock.elapsedRealtime(); windowRequestedAt = waterOpenedAt; lastWaterAt = 0
        val row: WaterfallSink =
            { bins, center, span, at, coordinates ->
                if (token == generation && epoch == waterGeneration) {
                    if (window == coordinates) {
                        if (!windowConfirmed) Log.d("WebSdrControl",
                            "water_confirm zoom=${coordinates.zoom} start=${coordinates.start} waitMs=${SystemClock.elapsedRealtime() - windowRequestedAt}")
                        windowConfirmed = true
                    }
                    lastWaterAt = SystemClock.elapsedRealtime()
                    if (bins != null) pendingFrames.offer(PendingFrame(token, epoch, bins, center, span, at))
                }
            }
        val failure: (String) -> Unit = { message -> publish(token) { if (epoch == waterGeneration) recoverWater(message) } }
        water = createWaterfall(band, target, row, { action ->
            publish(token) { if (epoch == waterGeneration) action() }
        }, failure)
        Log.d("WebSdrControl", "water_open generation=$epoch zoom=${target.zoom} start=${target.start}")
    }
    private fun updateWaterfall(target: WebSdrWaterfallWindow) {
        if (window == target && water != null) return
        // Let a requested window return data before superseding it. Otherwise a slower
        // server can stay permanently behind a continuous drag and never publish a row.
        if (water != null && !windowConfirmed) { viewport.offer(target); return }
        window = target; windowConfirmed = false
        if (water?.update(target) == true) {
            windowRequestedAt = SystemClock.elapsedRealtime()
            Log.d("WebSdrControl", "water_update zoom=${target.zoom} start=${target.start}")
        } else openWaterfall()
    }
    private fun sendTuning() {
        if (!active || sound == null || bands.isEmpty()) return
        decoders.tune(mode, frequencyHz)
        tuning.offer(tuningCommand())
    }
    override fun tune(hz: Long) {
        if (!active || bands.isEmpty()) return
        val index = if (bands.getOrNull(currentBand)?.contains(hz) == true) currentBand else bands.indexOfFirst { it.contains(hz) }
        if (index < 0) {
            error = "Frequency outside this server's bands"
            handler.removeCallbacks(clearFrequencyWarning)
            handler.postDelayed(clearFrequencyWarning, 3000)
            return
        }
        tuneBand(index, hz)
    }
    private fun tuneBand(index: Int, hz: Long, centerInterval: Boolean = false) {
        handler.removeCallbacks(clearFrequencyWarning)
        error = null; frequencyHz = hz
        val changed = currentBand != index; currentBand = index
        if (changed) {
            viewport.clear(); viewportCenterHz = null; viewportSpanHz = null
            onBandChanged()
        }
        if (centerInterval) bandwidthHz = centeredWidth(bands[index])
        sendTuning(); saveSoon()
        if (changed) {
            tuning.flush()
            favoriteBands.expect(bands[index].intervalId())
        }
    }
    override fun selectBand(index: Int) {
        if (!active || index !in bands.indices) return
        val band = bands[index]
        tuneBand(index, band.centerHz, centerInterval = frequencyAxis != null)
    }
    protected open fun limitFor(band: ReceiverBand?) = WebSdrBandwidth.maximum(mode, band)
    override val bandwidthLimit get() = limitFor(bands.getOrNull(currentBand))
    override fun requestMode(value: DemodulationMode) {
        if (value == DemodulationMode.WFM) return
        mode = value
        bandwidthDefault = !preferences.contains("bandwidth_${value.name}")
        bandwidthHz = preferences.getInt("bandwidth_${value.name}", WebSdrBandwidth.default(value)).coerceIn(100, bandwidthLimit)
        sendTuning()
        saveSoon()
    }
    override fun setBandwidth(hz: Int?) {
        bandwidthDefault = hz == null
        bandwidthHz = (hz ?: WebSdrBandwidth.default(mode)).coerceIn(100, bandwidthLimit)
        preferences.edit {
            if (hz == null) remove("bandwidth_${mode.name}") else putInt("bandwidth_${mode.name}", bandwidthHz)
        }
        sendTuning()
    }
    override fun setWaterfallViewport(centerHz: Long, spanHz: Int) {
        if (!active || bands.isEmpty()) return
        viewportCenterHz = centerHz; viewportSpanHz = spanHz
        viewport.offer(desiredWindow())
    }
    private fun saveSoon() { handler.removeCallbacks(persist); handler.postDelayed(persist, 500) }
    private fun backoff(attempt: Int) = com.example.sdr.receiver.ReceiverRetryPolicy.delayMs(attempt)
    private fun recoverAudio(message: String) {
        Log.w("WebSdrConnection", "Audio recovery: $message")
        if (pairedStreams) return reconnectSession(message)
        ++audioGeneration; sound?.cancel(); sound = null; output?.close(); output = null
        tuning.clear(); decoders.stop(); signalDbm = null
        state = ReceiverConnectionState.Connecting; error = "$message; reconnecting"
        handler.removeCallbacks(retryAudio); handler.postDelayed(retryAudio, backoff(audioAttempt++))
        audioOpenedAt = 0
    }
    private fun recoverWater(message: String) {
        Log.w("WebSdrConnection", "Waterfall recovery: $message")
        ++waterGeneration; water?.close(); water = null; clearPendingFrames(); viewport.clear()
        waterfallWarning = "$message; retrying"; waterOpenedAt = 0
        handler.removeCallbacks(retryWater); handler.postDelayed(retryWater, backoff(waterAttempt++))
    }
    protected fun reconnectSession(message: String) {
        closeStreams()
        base = address(sourceUrl)
        state = ReceiverConnectionState.Connecting; error = "$message; reconnecting"
        handler.postDelayed(reconnect, backoff(reconnectAttempt++))
    }
    private val health = object : Runnable {
        override fun run() {
            if (!active) return
            val now = SystemClock.elapsedRealtime()
            sound?.keepAlive(); water?.keepAlive()
            if (audioOpenedAt > 0 && now - maxOf(audioOpenedAt, lastAudioAt) > 10_000) recoverAudio("Audio stream stalled")
            // Network watchdogs use elapsedRealtime throughout, including device suspend time.
            // Initial Kiwi authentication and setup can take several network round trips.
            val waitingForSetup = pairedStreams && lastWaterAt == 0L
            if (waterOpenedAt > 0 && ((!waitingForSetup && !windowConfirmed && now - windowRequestedAt > 2500) ||
                now - maxOf(waterOpenedAt, lastWaterAt) > 10_000)) recoverWater("Waterfall stream stalled")
            if (now - lastMetricsAt >= 5000) {
                val cache = RenderTimings.cache
                val cacheMs = (cache.totalNs - lastCacheNs) / (cache.count - lastCacheCount).coerceAtLeast(1) / 1_000_000.0
                lastCacheNs = cache.totalNs; lastCacheCount = cache.count
                Log.i("WebSdrMetrics", "${water?.takeDiagnostics()} published=$publishedFrames " +
                    "dropped=${pendingFrames.takeDropped()} cacheMeanMs=$cacheMs audio=$audioMetrics water_retry=$waterAttempt")
                publishedFrames = 0
                lastMetricsAt = now
            }
            handler.postDelayed(this, 1000)
        }
    }
    private fun closeStreams() {
        generation++; audioGeneration++; waterGeneration++
        onStreamsClosed()
        waterfallBand = null; tileSize = 1024
        tuning.clear(); viewport.clear()
        handler.removeCallbacks(reconnect); handler.removeCallbacks(retryAudio); handler.removeCallbacks(retryWater)
        metadata?.cancel(); metadata = null
        sound?.cancel(); sound = null; water?.close(); water = null; window = null
        output?.close(); output = null
        audioOpenedAt = 0; waterOpenedAt = 0; lastAudioAt = 0; lastWaterAt = 0
        clearPendingFrames()
        decoders.stop()
    }
    override fun disconnect() {
        if (active) com.example.sdr.audio.RadioRecording.stop()
        handler.removeCallbacks(persist); persist.run()
        closeStreams(); handler.removeCallbacks(health)
        frame = null; waterfallHistory.clear()
        viewportCenterHz = null; viewportSpanHz = null; frameGeneration = 0
        favoriteBands.end(); initialInterval = null
        if (hasTuned) lastInterval = bands.getOrNull(currentBand)?.intervalId()
        hasTuned = false
        frequencyAxis?.let {
            bands = listOf(it.fullBand)
            frequencyAxis = null
            currentBand = 0
            restoreFilter()
        }
        reconnectAttempt = 0; audioAttempt = 0; waterAttempt = 0
        publishedFrames = 0
        signalDbm = null; error = null; waterfallWarning = null
        if (focusHeld) { audioManager.abandonAudioFocusRequest(focus); focusHeld = false }
        state = ReceiverConnectionState.Idle
    }
}
