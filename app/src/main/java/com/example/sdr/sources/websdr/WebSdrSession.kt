package com.example.sdr.sources.websdr

import android.content.Context
import com.example.sdr.DemodulationMode
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.receiver.WaterfallFormat
import java.util.Locale

internal class WebSdrSession(context: Context) : StreamingSession(context, "websdr", ReceiverSource.WEB_SDR) {
    override val receiverRoot = "../"
    override val metadataPath = "tmp/bandinfo.js"
    override fun parseBands(text: String) = WebSdrBandParser.parse(text)

    override fun createAudio(versioned: Boolean, audio: AudioSink, post: SessionPost,
        failure: (String, Int?) -> Unit) =
        WebSdrAudioStream(client, socketRequest(if (versioned) "/~~stream?v=11" else "/~~stream"),
            onOpen = { post { audioReady() } }, onAudio = audio,
            onRate = { rate -> post { updateRate(rate) } }, onFailure = failure)

    override fun createWaterfall(band: ReceiverBand, target: WebSdrWaterfallWindow,
        row: WaterfallSink, post: SessionPost, failure: (String) -> Unit) =
        WebSdrWaterfallStream(client, ::socketRequest, band, target, row, failure,
            displayVisible = { displayVisible },
            onUnsupportedWfc4 = {
                post { openWaterfall(band.copy(waterfallFormat = WaterfallFormat.PALETTE)) }
            })

    override fun tuningCommand(): String {
        val width = bandwidthHz / 1000.0
        val low = when (mode) {
            DemodulationMode.USB -> .15
            DemodulationMode.LSB -> -.15 - width
            DemodulationMode.CW -> -.75 - width / 2
            else -> -width / 2
        }
        val frequency = frequencyHz / 1000.0 + if (mode == DemodulationMode.CW) .75 else 0.0
        val nativeMode = when (mode) { DemodulationMode.AM -> 1; DemodulationMode.NFM -> 4; else -> 0 }
        return String.format(Locale.US, "GET /~~param?f=%.3f&band=%d&lo=%.5f&hi=%.5f&mode=%d&name=Radiola", frequency, bands[currentBand].index, low, low + width, nativeMode)
    }
}
