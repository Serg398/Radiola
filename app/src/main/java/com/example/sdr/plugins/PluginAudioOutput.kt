package com.example.sdr.plugins

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import org.json.JSONObject

internal data class PluginAudioPacket(val rate: Int, val channels: Int, val epoch: Long, val index: Long, val samples: ShortArray) {
    val frames get() = samples.size / channels
    companion object {
        fun parse(json: JSONObject): PluginAudioPacket {
            require(json.getString("format") == "s16le")
            val rate = json.getInt("rate"); val channels = json.getInt("channels")
            val epoch = json.getLong("epoch"); val index = json.getLong("index")
            require(rate in 8000..96000 && channels in 1..2 && epoch >= 0 && index >= 0)
            val encoded = json.getString("samples")
            require(encoded.length in 1..43700)
            val bytes = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
            require(bytes.size in 2..32768 && bytes.size % (2 * channels) == 0)
            val samples = ShortArray(bytes.size / 2) { i ->
                ((bytes[2 * i].toInt() and 255) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
            }
            require(samples.size / channels <= rate / 10 && index <= Long.MAX_VALUE - samples.size)
            return PluginAudioPacket(rate, channels, epoch, index, samples)
        }
    }
}

/** Reject replayed output; a discontinuity flushes already queued audio. */
internal class PluginAudioSequence {
    enum class Decision { ACCEPT, RESET, REJECT }
    private var epoch = -1L
    private var next = 0L
    private var rate = 0
    private var channels = 0
    fun clear() { epoch = -1; next = 0; rate = 0; channels = 0 }
    fun accept(packet: PluginAudioPacket): Decision {
        if (packet.epoch < epoch || packet.epoch == epoch && packet.index < next) return Decision.REJECT
        val reset = packet.epoch != epoch || packet.index != next || packet.rate != rate || packet.channels != channels
        epoch = packet.epoch; next = packet.index + packet.frames; rate = packet.rate; channels = packet.channels
        return if (reset) Decision.RESET else Decision.ACCEPT
    }
}

/** Never blocks the receiver or WebView; only this thread owns its AudioTrack. */
internal class PluginAudioOutput {
    private data class Entry(val packet: PluginAudioPacket, val generation: Long)
    private val lock = Object()
    private val queue = ArrayDeque<Entry>()
    private var queuedUs = 0L
    @Volatile private var generation = 0L
    @Volatile private var running = true
    @Volatile var error: String? = null; private set
    private val thread = Thread({ playback() }, "PluginAudio").apply { start() }
    fun offer(packet: PluginAudioPacket, reset: Boolean) = synchronized(lock) {
        if (!running) return@synchronized
        if (reset) { generation++; queue.clear(); queuedUs = 0 }
        val duration = packet.frames * 1_000_000L / packet.rate
        if (queuedUs + duration > 200_000 || queue.size >= 16) {
            generation++; queue.clear(); queuedUs = 0
        }
        queue.addLast(Entry(packet, generation)); queuedUs += duration; lock.notifyAll()
    }
    fun close() { running = false; synchronized(lock) { queue.clear(); queuedUs = 0; lock.notifyAll() }; thread.interrupt() }
    private fun playback() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        var track: AudioTrack? = null
        var playbackMuted = false
        var rate = 0; var channels = 0; var activeGeneration = -1L
        try {
            while (running) {
                val entry = synchronized(lock) {
                    while (running && queue.isEmpty()) lock.wait()
                    if (!running) null else queue.removeFirst().also { queuedUs -= it.packet.frames * 1_000_000L / it.packet.rate }
                } ?: break
                if (entry.generation != generation) continue
                val packet = entry.packet
                if (track == null || rate != packet.rate || channels != packet.channels) {
                    track?.pause(); track?.flush(); track?.release(); track = null
                    rate = packet.rate; channels = packet.channels
                    val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                    val minimum = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
                    check(minimum > 0) { "Unsupported plugin audio format" }
                    track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setBufferSizeInBytes(maxOf(minimum, rate * channels / 10)).build()
                    check(track.state == AudioTrack.STATE_INITIALIZED) { "Plugin audio initialization failed" }
                    activeGeneration = -1
                }
                val muted = com.example.sdr.audio.ReceiverVolume.playingRecording
                if (muted != playbackMuted || activeGeneration == -1L) {
                    track.setVolume(if (muted) 0f else 1f)
                    playbackMuted = muted
                }
                if (activeGeneration != entry.generation) {
                    track.pause(); track.flush(); track.play(); activeGeneration = entry.generation
                }
                var offset = 0
                var lastProgress = android.os.SystemClock.elapsedRealtime()
                while (running && entry.generation == generation && offset < packet.samples.size) {
                    val written = track.write(packet.samples, offset, packet.samples.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                    check(written >= 0) { "Plugin audio write failed: $written" }
                    if (written == 0) {
                        check(android.os.SystemClock.elapsedRealtime() - lastProgress < 1000) { "Plugin audio output stalled" }
                        Thread.sleep(2)
                    } else {
                        com.example.sdr.audio.RadioRecording.offer(packet.samples, offset, written, rate, channels)
                        offset += written
                        lastProgress = android.os.SystemClock.elapsedRealtime()
                    }
                }
            }
        } catch (_: InterruptedException) {
            // Stop is asynchronous; the owner releases the track below.
        } catch (failure: Exception) { if (running) error = failure.message ?: "Plugin audio failed" }
        finally { running = false; runCatching { track?.pause() }; runCatching { track?.flush() }; runCatching { track?.release() } }
    }
}
