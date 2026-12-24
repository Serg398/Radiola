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
import com.example.sdr.sources.kiwi.*
import com.example.sdr.audio.WebSdrAudioOutput
import com.example.sdr.decoders.SessionDecoders
import com.example.sdr.receiver.VsyncFramePublisher
import com.example.sdr.receiver.FrequencyAxis
import com.example.sdr.receiver.LatestCommand
import com.example.sdr.receiver.OnlineReceiverSession
import com.example.sdr.receiver.ReceiverAudioMetrics
import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.receiver.ReceiverSquelch
import com.example.sdr.receiver.WaterfallFormat
import com.example.sdr.receiver.WaterfallHistory
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import com.example.sdr.telemetry.RenderTimings
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.example.sdr.sources.receiverBase

/** Application-owned session. All controls run on main; stateful network decoders stay on socket workers. */
internal class WebSdrSession(context: Context, private val kiwiServers: KiwiServers? = null) : OnlineReceiverSession {
    private val kiwi = kiwiServers != null
    // Kiwi exposes one physical FFT even when the menu lists several unmasked intervals.
    private var kiwiReceiver: ReceiverBand? = null
    private val captureBand get() = kiwiReceiver ?: bands[currentBand]
    private val plugins = (context.applicationContext as? com.example.sdr.RadiolaApplication)?.plugins
    override val bandwidthOptions get() = WebSdrBandwidth.options(mode, bandwidthLimit)
    private val preferences = context.getSharedPreferences(if (kiwi) "kiwisdr" else "websdr", Context.MODE_PRIVATE)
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
    private val handler = Handler(Looper.getMainLooper())
    private val clearFrequencyWarning = Runnable {
        if (error == "Frequency outside this server's bands") error = null
    }
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS).build()
    @Volatile private var generation = 0L
    @Volatile private var waterGeneration = 0L
    @Volatile private var audioGeneration = 0L
    @Volatile private var lastAudioAt = 0L
    @Volatile private var lastWaterAt = 0L
    private var metadata: Call? = null
    private var kiwiId = 0L
    private var redirects = 0
    private var sound: AudioStream? = null
    private var water: WaterfallStream? = null
    @Volatile private var window: WebSdrWaterfallWindow? = null
    @Volatile private var windowConfirmed = false
    private var output: WebSdrAudioOutput? = null
    private var base: HttpUrl? = null
    private var sourceUrl = ""
    private var focusHeld = false
    private var audioPlaying = false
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
    private fun clearPendingFrames() = pendingFrames.clear()
    // Coalesce calls within a UI turn without imposing a tuning delay.
    private val tuning = LatestCommand<String>(0, SystemClock::elapsedRealtime,
        { task, delay -> handler.postDelayed(task, delay); Unit }, handler::removeCallbacks) { command ->
        if (active) sound?.send(command)
    }
    private val viewport = LatestCommand<WebSdrWaterfallWindow>(100, SystemClock::elapsedRealtime,
        { task, delay -> handler.postDelayed(task, delay); Unit }, handler::removeCallbacks) { target ->
        if (active && bands.isNotEmpty() && (!kiwi || water != null)) updateWaterfall(target)
    }
    private val persist = Runnable {
        preferences.edit {
            putLong("frequency", frequencyHz).putString("mode", mode.name)
            if (sourceUrl.isNotBlank()) putInt("band_$sourceUrl", currentBand)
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
        val address = if (kiwi) kiwiAddress(url) else url.toHttpUrlOrNull()
        if (address == null || address.username.isNotEmpty() || address.password.isNotEmpty()) {
            state = ReceiverConnectionState.Error
            error = if (kiwi) "Kiwi connection rejected" else "Invalid WebSDR address"
            return
        }
        if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            state = ReceiverConnectionState.Error; error = "Audio focus unavailable"; return
        }
        focusHeld = true; sourceUrl = url; base = address
        bands = emptyList(); state = ReceiverConnectionState.Connecting
        readMetadata(); handler.postDelayed(health, 1000)
    }
    private fun readMetadata() {
        val token = generation
        val address = (if (kiwi) base else sourceUrl.toHttpUrlOrNull()) ?: return
        val request = Request.Builder().url(address.receiverBase().resolve(if (kiwi) "status" else "tmp/bandinfo.js")!!).build()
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
                            if (kiwi) Pair(listOf(KiwiProtocol.band(text)), it.request.url.resolve("./")!!)
                            else Pair(WebSdrBandParser.parse(text), it.request.url.resolve("../")!!)
                        }
                    }
                    publish(token) {
                        metadata = null
                        descriptors.fold(onSuccess = { (descriptions, resolvedBase) ->
                            // Audio and waterfall must use the final redirect destination too.
                            base = resolvedBase; bands = descriptions
                            if (kiwi) kiwiReceiver = descriptions.single()
                            val savedBand = preferences.getInt("band_$sourceUrl", -1)
                            currentBand = if (bands.getOrNull(savedBand)?.contains(frequencyHz) == true) savedBand
                                else bands.indexOfFirst { it.contains(frequencyHz) }.coerceAtLeast(0)
                            val band = bands[currentBand]
                            frequencyHz = band.centerHz
                            bandwidthHz = bandwidthHz.coerceIn(100, bandwidthLimit)
                            saveSoon(); openAudio()
                            if (!kiwi) openWaterfall()
                        }, onFailure = {
                            if (kiwi) reject("Kiwi connection rejected")
                            else reconnectSession("Unsupported server band description")
                        })
                    }
                }
            })
        }
    }
    private fun reject(reason: String) {
        disconnect()
        state = ReceiverConnectionState.Error
        error = reason
    }
    private fun publish(token: Long, action: () -> Unit) { handler.post { if (generation == token && active) action() } }
    private fun socketRequest(path: String): Request {
        val host = base!!
        return Request.Builder().url(host.resolve(path.removePrefix("/"))!!)
            .header("Origin", "${host.scheme}://${host.host}${if (host.port == 80 || host.port == 443) "" else ":${host.port}"}")
            .build()
    }
    private fun openAudio(versioned: Boolean = true) {
        val epoch = ++audioGeneration; val token = generation
        sound?.cancel(); output?.close(); tuning.clear()
        audioPlaying = false; lastAudioAt = 0; audioOpenedAt = SystemClock.elapsedRealtime()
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
                    audioPlaying = true; error = null; state = ReceiverConnectionState.Connected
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
        val audio: (Int, ShortArray, Float?) -> Unit = { rate, samples, signal ->
            if (generation == token && audioGeneration == epoch) {
                lastAudioAt = SystemClock.elapsedRealtime()
                decoders.offer(samples, samples.size, rate, 1)
                ownedOutput.offer(rate, samples, signal)
            }
        }
        if (kiwi) {
            // The two sockets share one receiver channel. Start W/F only after SND authentication.
            kiwiId = System.currentTimeMillis()
            sound = KiwiAudioStream(client, socketRequest("ws/kiwi/$kiwiId/SND"),
                onReady = { rate -> publish(token) {
                    if (epoch == audioGeneration) {
                        audioSampleRate = rate
                        sendTuning(); tuning.flush()
                        openWaterfall()
                    }
                } }, onAudio = audio, onRedirect = { url -> publish(token) {
                    if (epoch == audioGeneration) {
                        if (++redirects > 5 || base?.isHttps == true && !url.isHttps) reject("Server is busy")
                        else {
                            closeStreams()
                            base = url
                            readMetadata()
                        }
                    }
                } }, access = requireNotNull(kiwiServers).access(sourceUrl), onFailure = { reportFailure(it) })
        } else {
            sound = WebSdrAudioStream(client, socketRequest(if (versioned) "/~~stream?v=11" else "/~~stream"),
                onOpen = { publish(token) { if (epoch == audioGeneration) { sendTuning(); tuning.flush() } } },
                onAudio = audio,
                onRate = { rate -> publish(token) { if (epoch == audioGeneration) audioSampleRate = rate } },
                onFailure = ::reportFailure)
        }
    }

    private fun desiredWindow(previous: WebSdrWaterfallWindow? = window) =
        WebSdrWaterfallWindow.forViewport(captureBand, viewportCenterHz ?: frequencyHz,
            viewportSpanHz ?: bands[currentBand].spanHz, previous, singleTile = kiwi)

    private fun applyAxis(axis: FrequencyAxis?) {
        if (frequencyAxis?.segments == axis?.segments) return
        val receiver = kiwiReceiver ?: return
        frequencyAxis = axis
        bands = axis?.bands ?: listOf(receiver)
        currentBand = axis?.nearestIndex(frequencyHz) ?: 0
        restoreKiwiFilter()
        val target = frequencyHz.coerceIn(bands[currentBand].lowHz, bands[currentBand].highHz)
        if (target != frequencyHz) {
            frequencyHz = target
            saveSoon()
        }
        sendTuning()
    }

    private fun restoreKiwiFilter() {
        bandwidthHz = preferences.getInt("bandwidth_${mode.name}", WebSdrBandwidth.default(mode))
            .coerceIn(100, bandwidthLimit)
    }

    override fun accepts(hz: Long): Boolean = frequencyAxis?.contains(hz) ?: true

    private fun openWaterfall(band: ReceiverBand = bands[currentBand]) {
        val epoch = ++waterGeneration; val token = generation
        water?.close(); clearPendingFrames()
        val target = desiredWindow(null); window = target; windowConfirmed = false
        waterOpenedAt = SystemClock.elapsedRealtime(); windowRequestedAt = waterOpenedAt; lastWaterAt = 0
        val row: (FloatArray, Long, Int, Long, WebSdrWaterfallWindow) -> Unit =
            { bins, center, span, at, coordinates ->
                if (token == generation && epoch == waterGeneration) {
                    if (window == coordinates) {
                        if (!windowConfirmed) Log.d("WebSdrControl",
                            "water_confirm zoom=${coordinates.zoom} start=${coordinates.start} waitMs=${SystemClock.elapsedRealtime() - windowRequestedAt}")
                        windowConfirmed = true
                    }
                    lastWaterAt = SystemClock.elapsedRealtime()
                    pendingFrames.offer(PendingFrame(token, epoch, bins, center, span, at))
                }
            }
        val failure: (String) -> Unit = { message -> publish(token) { if (epoch == waterGeneration) recoverWater(message) } }
        water = if (kiwi) KiwiWaterfallStream(client, socketRequest("ws/kiwi/$kiwiId/W/F"), captureBand, target,
            { axis -> publish(token) { if (epoch == waterGeneration) applyAxis(axis) } }, row,
            requireNotNull(kiwiServers).access(sourceUrl), failure)
        else WebSdrWaterfallStream(client, ::socketRequest, band, target, row, failure,
            onUnsupportedWfc4 = {
                publish(token) {
                    if (epoch == waterGeneration) {
                        Log.i("WebSdrConnection", "Unsupported WFC4 on band ${band.index}, requesting format 9")
                        openWaterfall(band.copy(waterfallFormat = WaterfallFormat.PALETTE))
                    }
                }
            })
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
        if (active && sound != null) decoders.tune(mode, frequencyHz)
        if (kiwi && sound == null) return
        if (bands.isEmpty()) return
        if (kiwi) {
            tuning.offer(KiwiProtocol.tune(mode, frequencyHz - captureBand.lowHz, bandwidthHz))
            return
        }
        val width = bandwidthHz / 1000.0
        val low = when (mode) {
            DemodulationMode.USB -> .15
            DemodulationMode.LSB -> -.15 - width
            DemodulationMode.CW -> -.75 - width / 2
            else -> -width / 2
        }
        val frequency = frequencyHz / 1000.0 + if (mode == DemodulationMode.CW) .75 else 0.0
        val nativeMode = when (mode) { DemodulationMode.AM -> 1; DemodulationMode.NFM -> 4; else -> 0 }
        tuning.offer(String.format(Locale.US, "GET /~~param?f=%.3f&band=%d&lo=%.5f&hi=%.5f&mode=%d&name=Radiola", frequency, bands[currentBand].index, low, low + width, nativeMode))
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
            if (kiwi) {
                restoreKiwiFilter()
            } else {
                bandwidthHz = bandwidthHz.coerceIn(100, bandwidthLimit)
                frame = null; waterfallHistory = WaterfallHistory(1024); openWaterfall()
            }
        }
        if (centerInterval) {
            bandwidthHz = KiwiProtocol.centeredWidth(bands[index], mode, bandwidthHz)
        }
        sendTuning(); saveSoon()
    }
    override fun selectBand(index: Int) {
        if (!active || index !in bands.indices) return
        val band = bands[index]
        tuneBand(index, band.centerHz, centerInterval = frequencyAxis != null)
    }
    private fun limitFor(band: ReceiverBand?): Int {
        val maximum = if (kiwi && mode == DemodulationMode.NFM) 11000 else WebSdrBandwidth.maximum(mode, band)
        return if (frequencyAxis != null && band != null)
            minOf(maximum, KiwiProtocol.bandwidthLimit(mode, band)) else maximum
    }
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
        if (kiwi) {
            if (message == "Server is busy" || message.startsWith("Kiwi ")) reject(message)
            else reconnectSession(message)
            return
        }
        ++audioGeneration; sound?.cancel(); sound = null; output?.close(); output = null
        tuning.clear(); decoders.stop(); audioPlaying = false; signalDbm = null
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
    private fun reconnectSession(message: String) {
        closeStreams()
        if (kiwi) {
            redirects = 0
            base = sourceUrl.toHttpUrlOrNull()
        }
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
            val waitingForSetup = kiwi && lastWaterAt == 0L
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
        if (frequencyAxis != null) {
            frequencyAxis = null
            bands = listOfNotNull(kiwiReceiver)
            currentBand = 0
            restoreKiwiFilter()
        }
        tuning.clear(); viewport.clear()
        handler.removeCallbacks(reconnect); handler.removeCallbacks(retryAudio); handler.removeCallbacks(retryWater)
        metadata?.cancel(); metadata = null
        sound?.cancel(); sound = null; water?.close(); water = null; window = null
        output?.close(); output = null; audioPlaying = false
        audioOpenedAt = 0; waterOpenedAt = 0; lastAudioAt = 0; lastWaterAt = 0
        clearPendingFrames()
        decoders.stop()
    }
    override fun disconnect() {
        handler.removeCallbacks(persist); persist.run()
        closeStreams(); handler.removeCallbacks(health)
        frame = null; waterfallHistory.clear()
        viewportCenterHz = null; viewportSpanHz = null; frameGeneration = 0
        redirects = 0
        reconnectAttempt = 0; audioAttempt = 0; waterAttempt = 0
        publishedFrames = 0
        signalDbm = null; error = null; waterfallWarning = null
        if (focusHeld) { audioManager.abandonAudioFocusRequest(focus); focusHeld = false }
        state = ReceiverConnectionState.Idle
    }
}
