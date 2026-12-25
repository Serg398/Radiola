package com.example.sdr.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import com.example.sdr.receiver.ReceiverAudioMetrics
import com.example.sdr.receiver.ReceiverSquelch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** One worker owns the track. Network jitter buffering is measured in milliseconds, not blocks. */
internal class WebSdrAudioOutput(private val onPlaying: () -> Unit, private val onError: (String) -> Unit,
    private val onSignal: (Float?) -> Unit = {},
    private val squelchSetting: () -> ReceiverSquelch = { ReceiverSquelch() },
    private val onSquelchOpen: (Boolean) -> Unit = {},
    private val noiseModel: () -> Int = { 0 },
    private val needsPlayedPcm: () -> Boolean = { false },
    private val onPlayedPcm: (Int, ShortArray, Int, Int) -> Unit = { _, _, _, _ -> },
    private val plugins: com.example.sdr.plugins.PluginManager? = null) {
    // Normal OpenWebRX packets can contain 3072 samples at 12 kHz (256 ms).
    // Keep a packet plus a following short packet without trimming ordinary audio.
    // This bounds backlog; it does not increase the adaptive startup reserve.
    private val queue = WebSdrPcmQueue(maximumMs = 400)
    private val buffer = NetworkAudioBuffer()
    private val signal = Semaphore(0)
    @Volatile private var running = true
    @Volatile var metrics = ReceiverAudioMetrics()
        private set
    private val worker = Thread({ playback() }, "WebSdrAudio").apply { start() }

    fun offer(rate: Int, samples: ShortArray, signalDbm: Float? = null) {
        if (!running) return
        buffer.offer(SystemClock.elapsedRealtime(), rate, samples.size)
        plugins?.observePcm(samples, samples.size, rate, 1)
        queue.offer(WebSdrPcmQueue.Block(rate, samples, signalDbm))
        if (signal.availablePermits() == 0) signal.release()
    }
    fun close() { running = false; queue.clear(); worker.interrupt() }

    private fun playback() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        var track: AudioTrack? = null
        var trackGain = 1f
        var rate = 0
        var announced = false
        var playing = false
        var buffering = true
        var scratch = ShortArray(128)
        var written = 0L
        var prebufferAt = SystemClock.elapsedRealtime()
        var lastUnderruns = 0
        var underruns = 0
        var recoveries = 0
        var rebufferings = 0
        var lastMetricsAt = 0L
        var previousHead = 0L
        var headWrap = 0L
        val recovery = AudioRecovery()
        val meter = WebSdrSignalTimeline()
        val gateTimeline = WebSdrSignalTimeline()
        var gate = WebSdrSquelch()
        val playedPcm = PlaybackPcmTimeline(1)
        val noiseReduction = HamNoiseProcessor()
        var reportedSignal: Float? = null
        fun playbackHead(): Long {
            val head = track?.playbackHeadPosition?.toLong()?.and(0xffffffffL) ?: return 0L
            if (head < previousHead) headWrap += 1L shl 32
            previousHead = head
            val played = headWrap + head
            if (needsPlayedPcm()) playedPcm.advanceSlices(played) { samples, offset, count ->
                onPlayedPcm(rate, samples, offset, count)
            } else playedPcm.clear()
            val value = meter.advance(played)
            onSquelchOpen(gateTimeline.advance(played) == 1f)
            if (value != reportedSignal) { reportedSignal = value; onSignal(value) }
            return played
        }
        fun release() {
            runCatching { track?.pause() }; runCatching { track?.flush() }; runCatching { track?.release() }
            noiseReduction.close()
            track = null; trackGain = 1f; playing = false; written = 0; previousHead = 0; headWrap = 0
            meter.clear(); gateTimeline.clear(); gate = WebSdrSquelch(); playedPcm.clear()
            if (reportedSignal != null) { reportedSignal = null; onSignal(null) }
        }
        fun create(sampleRate: Int) {
            release(); rate = sampleRate
            val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minimum > 0) { "Unsupported server audio rate: $rate" }
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minimum, rate / 10 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM).build()
            check(track!!.state == AudioTrack.STATE_INITIALIZED)
            lastUnderruns = 0
            prebufferAt = SystemClock.elapsedRealtime()
        }
        fun reopen(reason: String) {
            while (running) {
                check(recovery.recreate(SystemClock.elapsedRealtime())) { "Audio recovery exhausted: $reason" }
                release(); queue.clear(); recoveries++
                try { create(rate); buffering = true; prebufferAt = SystemClock.elapsedRealtime(); return }
                catch (_: IllegalStateException) { Thread.sleep(100) }
            }
        }
        fun queuedTrackMs() = if (rate > 0) ((written - playbackHead()).coerceAtLeast(0) * 1000 / rate).toInt() else 0
        fun updateMetrics() {
            val current = track ?: return
            val now = SystemClock.elapsedRealtime()
            if (now - lastMetricsAt < 100) return
            lastMetricsAt = now
            val count = current.underrunCount
            if (count > lastUnderruns) {
                underruns += count - lastUnderruns
                if (playing && buffer.underrun(now, queuedTrackMs() + queue.milliseconds())) {
                    current.pause()
                    rebufferings++
                    playing = false; buffering = true; prebufferAt = SystemClock.elapsedRealtime()
                }
            }
            lastUnderruns = count
            metrics = ReceiverAudioMetrics(queuedTrackMs() + queue.milliseconds(), queue.droppedUs / 1000,
                underruns, recoveries, buffer.targetMs, current.routedDevice?.type ?: 0,
                buffer.maximumGapMs, rebufferings)
        }
        try {
            while (running) {
                if (playing) playbackHead()
                updateMetrics()
                if (buffering && queue.milliseconds() + queuedTrackMs() < buffer.targetMs && SystemClock.elapsedRealtime() - prebufferAt < 250) {
                    signal.tryAcquire(20, TimeUnit.MILLISECONDS); continue
                }
                buffering = false
                val block = queue.poll()
                if (block == null) {
                    if (!playing && track != null && written > 0 && SystemClock.elapsedRealtime() - prebufferAt >= 250) {
                        track!!.play(); playing = true
                    }
                    signal.tryAcquire(10, TimeUnit.MILLISECONDS); continue
                }
                if (block.rate != rate || track == null) create(block.rate)
                if (scratch.size < block.samples.size) scratch = ShortArray(block.samples.size)
                val playbackSamples = block.samples
                for (i in playbackSamples.indices) scratch[i] = (playbackSamples[i] * .65536f).toInt().toShort()
                val gateOpen = gate.process(scratch, block.samples.size, rate, squelchSetting(), block.signalDbm)
                val audible = noiseReduction.process(scratch, block.samples.size, rate, 1, noiseModel())
                val replaced = plugins?.replacesReceiverAudio == true
                val gain = ReceiverVolume.outputGain(replaced)
                if (gain != trackGain) {
                    track!!.setVolume(gain)
                    trackGain = gain
                }
                var offset = 0
                while (running && offset < block.samples.size) {
                    val count = try { track!!.write(audible, offset, block.samples.size - offset, AudioTrack.WRITE_NON_BLOCKING) }
                        catch (_: IllegalStateException) { AudioTrack.ERROR_DEAD_OBJECT }
                    if (count < 0) {
                        check(count != AudioTrack.ERROR_BAD_VALUE) { "Invalid audio write: $count" }
                        reopen("write=$count"); break
                    }
                    if (!recovery.wrote(count, SystemClock.elapsedRealtime())) { reopen("write stalled"); break }
                    if (playing) playbackHead()
                    if (count == 0) {
                        // Some routes need play before their complete requested prefill fits.
                        if (!playing && written > 0) { track!!.play(); playing = true }
                        Thread.sleep(2); continue
                    }
                    if (offset == 0) {
                        meter.record(written, block.signalDbm)
                        gateTimeline.record(written, if (gateOpen) 1f else 0f)
                    }
                    if (needsPlayedPcm()) playedPcm.record(written, block.samples, offset, count)
                    if (!replaced) RadioRecording.offer(audible, offset, count, rate, 1)
                    offset += count; written += count
                    if (!playing && (queuedTrackMs() >= buffer.targetMs ||
                        SystemClock.elapsedRealtime() - prebufferAt >= 250)) { track!!.play(); playing = true }
                }
                if (!announced && playing && running) { announced = true; onPlaying() }
                updateMetrics()
            }
        } catch (_: InterruptedException) {
            // close() interrupts waits and write recovery.
        } catch (error: Exception) {
            if (running) onError(error.message ?: "Audio output failed")
        } finally {
            RadioRecording.endStream()
            release()
        }
    }
}
