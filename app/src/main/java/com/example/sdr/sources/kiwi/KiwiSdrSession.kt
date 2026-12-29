package com.example.sdr.sources.kiwi

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.DemodulationMode
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.sources.websdr.AudioSink
import com.example.sdr.sources.websdr.AudioStream
import com.example.sdr.sources.websdr.SessionPost
import com.example.sdr.sources.websdr.StreamingSession
import com.example.sdr.sources.websdr.WaterfallSink
import com.example.sdr.sources.websdr.WaterfallStream
import com.example.sdr.sources.websdr.WebSdrWaterfallWindow

internal enum class KiwiFailure(val description: String, val retryable: Boolean = false) {
    PASSWORD("Kiwi password required"),
    CREDENTIAL_REDIRECT("Kiwi credential redirect"),
    REJECTED("Kiwi connection rejected"),
    BUSY("Kiwi server busy"),
    EXTERNAL_DISABLED("Kiwi external access disabled"),
    NO_BANDS("Kiwi no available frequencies"),
    CLOSED("Connection closed", true),
    NETWORK("Connection failed", true)
}

internal class KiwiSdrSession(context: Context, private val servers: KiwiServers) :
    StreamingSession(context, "kiwisdr", ReceiverSource.KIWI_SDR) {
    override val pairedStreams = true
    override val receiverRoot = "./"
    override val metadataPath = "status"
    private var channel = 0L
    private lateinit var advertised: ReceiverBand
    private lateinit var soundSetup: KiwiSetup
    private var redirects = 0
    private var masksReady by mutableStateOf(false)
    private var problem by mutableStateOf<KiwiFailure?>(null)
    override val passwordRequired get() = problem == KiwiFailure.PASSWORD
    override val favoriteReady get() = tuningReady && masksReady
    // Some receivers do not serve a DX database. Start the deadline only after W/F setup.
    private val maskTimeout = Runnable { masksReady = true }

    override fun address(url: String) = kiwiAddress(url)
    override fun parseBands(text: String) =
        listOf(KiwiProtocol.band(text, hasPassword = servers.hasPassword(sourceUrl)))
    override fun invalidMetadata(cause: Throwable) = stopWith(
        if (cause is KiwiProtocol.ExternalAccessDisabled) KiwiFailure.EXTERNAL_DISABLED else KiwiFailure.REJECTED
    )

    private fun stopWith(reason: KiwiFailure) {
        reject(reason.description)
        problem = reason
    }

    override fun disconnect() {
        super.disconnect()
        problem = null
        redirects = 0
    }

    override fun onStreamsClosed() {
        handler.removeCallbacks(maskTimeout)
        masksReady = false
    }

    override fun createAudio(versioned: Boolean, audio: AudioSink, post: SessionPost,
        failure: (String, Int?) -> Unit): AudioStream {
        advertised = captureBand
        channel = System.currentTimeMillis()
        return KiwiAudioStream(client, socketRequest("ws/kiwi/$channel/SND"),
            onReady = { rate, setup -> post {
                soundSetup = setup
                redirects = 0
                audioReady(rate, setup.resolve(advertised)?.available)
            } },
            onAudio = audio,
            onRedirect = { url -> post {
                if (++redirects > 5 || !redirect(url)) stopWith(KiwiFailure.BUSY)
            } },
            access = servers.access(sourceUrl),
            onFailure = { reason ->
                if (reason.retryable) failure(reason.description, null)
                else post { stopWith(reason) }
            })
    }

    override fun createWaterfall(band: ReceiverBand, target: WebSdrWaterfallWindow,
        row: WaterfallSink, post: SessionPost, failure: (String) -> Unit): WaterfallStream =
        KiwiWaterfallStream(client, socketRequest("ws/kiwi/$channel/W/F"), advertised, soundSetup,
            onSetup = { stream, spectrum -> post {
                val initial = configureWaterfall(spectrum.capture, spectrum.available, spectrum.fftSize)
                stream.begin(initial, spectrum.available)
                handler.removeCallbacks(maskTimeout)
                if (!masksReady) handler.postDelayed(maskTimeout, 5_000)
            } },
            onAxis = { axis -> post {
                handler.removeCallbacks(maskTimeout)
                if (axis != null && axis.segments.isEmpty()) {
                    stopWith(KiwiFailure.NO_BANDS)
                } else {
                    applyAxis(axis)
                    masksReady = true
                }
            } },
            onRow = row, displayVisible = { displayVisible }, access = servers.access(sourceUrl),
            onFailure = { reason ->
                if (reason.retryable) failure(reason.description)
                else post { stopWith(reason) }
            })

    override fun tuningCommand() = KiwiProtocol.tune(mode, frequencyHz - captureBand.frequencyOffsetHz, bandwidthHz)
    override fun accepts(hz: Long) = bands.getOrNull(currentBand)?.let {
        frequencyAxis?.contains(hz) ?: it.contains(hz)
    } ?: true
    override fun onBandChanged() = restoreFilter()
    override fun centeredWidth(band: ReceiverBand) = KiwiProtocol.centeredWidth(band, mode, bandwidthHz)
    override fun limitFor(band: ReceiverBand?): Int {
        val maximum = if (mode == DemodulationMode.NFM) 11000 else super.limitFor(band)
        return if (frequencyAxis != null && band != null)
            minOf(maximum, KiwiProtocol.bandwidthLimit(mode, band)) else maximum
    }
}
