package com.example.sdr.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.example.sdr.NativeSdr
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The worker alone owns AudioTrack, including recreation and release. */
class AudioOutput(private val onSamples: (ShortArray, Int) -> Unit = { _, _ -> },
    private val needsDecoderPcm: () -> Boolean = { false },
    private val onDecoderPcm: (ShortArray, Int) -> Unit = { _, _ -> },
    private val muted: () -> Boolean = { false },
    private val needsPlayedPcm: () -> Boolean = { false },
    private val onPlayedPcm: (ShortArray, Int, Int) -> Unit = { _, _, _ -> },
    private val noiseModel: () -> Int = { 0 },
    private val onFatal: (String) -> Unit = {}) {
    private class Run {
        @Volatile var running = true
        @Volatile var receiving = false
        @Volatile var flush: CountDownLatch? = null
        val ready = CountDownLatch(1)
        @Volatile var initialized = false
        @Volatile var receivingSince = 0L
        lateinit var thread: Thread
    }
    private var active: Run? = null
    @Volatile var metrics = AudioMetrics()
        private set

    @Synchronized fun start(): Boolean {
        active?.takeIf { it.running && it.thread.isAlive }?.let { return true }
        val run = Run()
        active = run
        run.thread = Thread({ playback(run) }, "SdrAudio").also { it.start() }
        if (!run.ready.await(1_000, TimeUnit.MILLISECONDS) || !run.initialized) {
            run.running = false
            return false
        }
        return true
    }
    private fun createTrack(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "Unsupported audio format: $minimum" }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(maxOf(minimum, 3840)).build()
        if (track.state != AudioTrack.STATE_INITIALIZED) { track.release(); error("AudioTrack initialization failed") }
        return track
    }
    private fun playback(run: Run) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        var output: AudioTrack? = null
        var trackGain = 1f
        val recovery = AudioRecovery()
        val samples = ShortArray(1920)
        val decoderSamples = ShortArray(samples.size / 2)
        var writtenFrames = 0L
        var recovered = 0
        var lastReport = 0L
        var playing = false
        var headWrap = 0L
        var previousHead = 0L
        var lastReceivingSince = 0L
        val started = SystemClock.elapsedRealtime()
        val playedPcm = PlaybackPcmTimeline(1)
        val noiseReduction = HamNoiseProcessor()
        fun playbackHead(): Long {
            val head = output?.playbackHeadPosition?.toLong()?.and(0xffffffffL) ?: return 0L
            if (head < previousHead) headWrap += 1L shl 32
            previousHead = head
            if (needsPlayedPcm()) playedPcm.advanceSlices(headWrap + head, onPlayedPcm) else playedPcm.clear()
            return head
        }
        fun release() {
            output?.let { runCatching { it.pause() }; runCatching { it.flush() }; runCatching { it.release() } }
            output = null; trackGain = 1f; playedPcm.clear(); noiseReduction.close()
        }
        fun reopen(reason: String) {
            while (run.running) {
                check(recovery.recreate(SystemClock.elapsedRealtime())) { "Audio recovery exhausted: $reason" }
                release()
                try { output = createTrack() }
                catch (error: Exception) {
                    Log.w("SdrAudio", "route not ready: ${error.message}")
                    Thread.sleep(100)
                    continue
                }
                NativeSdr.discardAudio()
                playing = false; writtenFrames = 0; previousHead = 0; headWrap = 0
                recovered++
                Log.w("SdrAudio", "recreated: $reason recoveries=$recovered")
                return
            }
        }
        try {
            output = createTrack()
            run.initialized = true; run.ready.countDown()
            while (run.running) {
                var track = output ?: break
                val request = run.flush
                if (request != null) {
                    try {
                        track.pause(); track.flush(); NativeSdr.discardAudio(); playedPcm.clear(); noiseReduction.close()
                        playing = false; writtenFrames = 0; previousHead = 0; headWrap = 0
                    } catch (_: IllegalStateException) { reopen("flush on dead output") }
                    finally { run.flush = null; request.countDown() }
                    if (!run.running) break
                    track = output ?: break
                }
                val receiving = run.receiving
                val decode = receiving && needsDecoderPcm()
                val syncToPlayback = receiving && needsPlayedPcm()
                // Only playback-synchronised decoders need sub-second track positions.
                if (!syncToPlayback) playedPcm.clear() else if (playing) playbackHead()
                val count = if (receiving) NativeSdr.readAudio(samples,
                    if (decode || syncToPlayback) decoderSamples else null) else {
                    samples.fill(0); samples.size
                }
                if (count == 0) { Thread.sleep(4); continue }
                val replaced = muted()
                val gain = ReceiverVolume.outputGain(replaced)
                if (gain != trackGain) {
                    track.setVolume(gain)
                    trackGain = gain
                }
                if (decode) onDecoderPcm(decoderSamples, count / 2)
                if (receiving) onSamples(samples, count)
                if (run.receiving && run.receivingSince != lastReceivingSince) {
                    lastReceivingSince = run.receivingSince
                    Log.d("SdrAudio", "first_received_pcm_ms=${SystemClock.elapsedRealtime()-lastReceivingSince} route=${track.routedDevice?.type}")
                }
                val audible = noiseReduction.process(samples, count, 48000, 2, if (run.receiving) noiseModel() else 0)
                var offset = 0
                while (run.running && run.flush == null && offset < count) {
                    val written = try {
                        output!!.write(audible, offset, count - offset, AudioTrack.WRITE_NON_BLOCKING)
                    } catch (_: IllegalStateException) { AudioTrack.ERROR_DEAD_OBJECT }
                    if (written < 0) {
                        if (written == AudioTrack.ERROR_BAD_VALUE) error("Invalid audio write: $written")
                        reopen("write=$written")
                        // Resume with fresh PCM after a route reset, never replay the old queue.
                        break
                    }
                    if (!recovery.wrote(written, SystemClock.elapsedRealtime())) {
                        reopen("write stalled"); break
                    }
                    if (written == 0) {
                        if (playing && syncToPlayback) playbackHead()
                        Thread.sleep(2)
                        continue
                    }
                    if (syncToPlayback) playedPcm.record(writtenFrames, decoderSamples, offset / 2, written / 2)
                    if (receiving && !replaced) RadioRecording.offer(audible, offset, written, 48000, 2)
                    offset += written; writtenFrames += written / 2
                    if (!playing && writtenFrames >= 960) {
                        try { output!!.play(); playing = true }
                        catch (_: IllegalStateException) { reopen("play on dead output"); break }
                        Log.d("SdrAudio", "play_ms=${SystemClock.elapsedRealtime()-started} buffer_frames=${output!!.bufferSizeInFrames} route=${output!!.routedDevice?.type}")
                    }
                }
                val current = output ?: continue
                val now = SystemClock.elapsedRealtime()
                val report = now - lastReport >= 1000
                if (!syncToPlayback && !report) continue
                val head = playbackHead()
                if (report) {
                    metrics = AudioMetrics((writtenFrames - headWrap - head).coerceAtLeast(0),
                        current.bufferSizeInFrames, current.underrunCount, recovered, current.routedDevice?.type ?: 0)
                    Log.d("SdrAudio", "queued_frames=${metrics.queuedFrames} buffer_frames=${metrics.bufferFrames} underruns=${metrics.underruns} recoveries=$recovered route=${metrics.route}")
                    lastReport = now
                }
            }
        } catch (_: InterruptedException) {
            if (run.running) onFatal("Audio worker interrupted")
            Thread.currentThread().interrupt()
        } catch (error: Exception) {
            if (run.running) onFatal(error.message ?: "Audio output failed")
        } finally {
            run.running = false
            run.ready.countDown(); run.flush?.countDown(); run.flush = null
            release()
        }
    }
    @Synchronized fun flushForModeChange(): Boolean {
        val run = active?.takeIf { it.running } ?: return false
        val request = CountDownLatch(1)
        run.flush = request
        return request.await(300, TimeUnit.MILLISECONDS)
    }
    @Synchronized fun setReceiving(enabled: Boolean) {
        if (enabled) active?.receivingSince = SystemClock.elapsedRealtime()
        active?.receiving = enabled
        flushForModeChange()
    }
    @Synchronized fun stop() {
        val run = active ?: return
        run.receiving = false; run.running = false
        run.thread.interrupt(); run.thread.join(1000)
        check(!run.thread.isAlive) { "Audio worker did not stop" }
        active = null
    }
}
