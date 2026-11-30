package com.example.sdr.plugins

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.*
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One Worker, bounded input copies, and a separate host-owned PCM output. */
internal class PluginManager(context: Context, private val enabled: Boolean = com.example.sdr.BuildConfig.PLUGINS_ENABLED) {
    private val store = PluginStore(context)
    private val importLock = Mutex()
    private var loaded = false
    var installed by mutableStateOf(emptyList<PluginManifest>()); private set
    var selected by mutableStateOf<PluginManifest?>(null); private set
    var playing by mutableStateOf(false); private set
    var ready by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var gain by mutableDoubleStateOf(1.5); private set
    var session by mutableLongStateOf(0); private set
    val processedBlocks = AtomicLong()
    val fallbackBlocks = AtomicLong()
    @Volatile private var activePlugin: PluginManifest? = null
    @Volatile private var audio: PluginAudioOutput? = null
    private var lastActivityMs = 0L
    private var startedMs = 0L
    private var pcmRate = 0
    private var pcmIndex = 0L
    private var pcmEpoch = 0L
    private var pcmStartMs = 0.0
    private var lastPcmMs = 0L
    private val pcmQueue = ArrayDeque<PcmBlock>()
    private var queuedFrames = 0
    private val outputSequence = PluginAudioSequence()

    data class PcmBlock(val session: Long, val rate: Int, val startMs: Double,
        val index: Long, val epoch: Long, val bytes: ByteArray)

    val replacesReceiverAudio get() = activePlugin?.output == PluginPort.PCM

    suspend fun loadInstalled() = importLock.withLock {
        if (!enabled || loaded) return@withLock
        installed = withContext(Dispatchers.IO) { store.list() }; loaded = true
    }
    suspend fun importPlugin(uri: Uri) = importLock.withLock {
        check(enabled) { "Plugins are disabled" }
        val plugin = withContext(Dispatchers.IO) { store.install(uri) }
        if (selected?.id == plugin.id) select(null)
        installed = (installed.filterNot { it.id == plugin.id } + plugin).sortedBy { it.name }
    }
    fun select(plugin: PluginManifest?) { stop(); error = null; selected = plugin.takeIf { enabled } }
    fun updateGain(value: Double) { if (value.isFinite()) gain = value.coerceIn(.25, 2.0) }
    @Synchronized fun play() {
        if (!enabled || playing) return
        val plugin = selected ?: return
        session++; error = null; ready = false
        processedBlocks.set(0); fallbackBlocks.set(0); outputSequence.clear()
        startedMs = SystemClock.elapsedRealtime(); lastActivityMs = startedMs
        if (plugin.output == PluginPort.PCM) audio = PluginAudioOutput()
        activePlugin = plugin; playing = true
    }
    @Synchronized fun stop() {
        activePlugin = null; playing = false; ready = false; session++
        audio?.close(); audio = null
        pcmQueue.clear(); queuedFrames = 0; pcmRate = 0; outputSequence.clear()
    }
    fun fail(message: String) { stop(); error = message.take(240) }
    fun workerReady(token: Long) { if (playing && session == token) { ready = true; lastActivityMs = SystemClock.elapsedRealtime() } }
    fun heartbeat(token: Long) { if (playing && session == token) lastActivityMs = SystemClock.elapsedRealtime() }
    fun checkHealth() {
        if (!playing) return
        val now = SystemClock.elapsedRealtime()
        audio?.error?.let { fail(it); return }
        if (!ready && now - startedMs > 5000) fail("Plugin worker startup timed out")
        else if (ready && now - lastActivityMs > 5000) fail("Plugin worker stopped responding")
    }
    @Synchronized fun drainPcm(): List<PcmBlock> = pcmQueue.toList().also { pcmQueue.clear(); queuedFrames = 0 }
    @Synchronized fun observePcm(samples: ShortArray, count: Int, rate: Int, channels: Int) {
        val plugin = activePlugin ?: return
        if (plugin.input != PluginPort.PCM || rate !in 6000..192000 || channels !in 1..2) return
        val frames = minOf(count, samples.size) / channels
        if (frames <= 0) return
        val now = SystemClock.elapsedRealtime()
        if (pcmRate != rate || now - lastPcmMs > 1500) {
            pcmQueue.clear(); queuedFrames = 0; pcmRate = rate; pcmIndex = 0; pcmEpoch++
            pcmStartMs = System.currentTimeMillis() - frames * 1000.0 / rate
        }
        lastPcmMs = now
        var offset = 0
        while (offset < frames) {
            val size = minOf(8192, frames - offset)
            val bytes = ByteArray(size * 2)
            repeat(size) { frame ->
                val i = (offset + frame) * channels
                val sample = if (channels == 1) samples[i].toInt() else (samples[i].toInt() + samples[i + 1].toInt()) / 2
                bytes[frame * 2] = sample.toByte(); bytes[frame * 2 + 1] = (sample shr 8).toByte()
            }
            while (pcmQueue.isNotEmpty() && (queuedFrames + size > rate / 4 || pcmQueue.size >= 32)) {
                queuedFrames -= pcmQueue.removeFirst().bytes.size / 2; fallbackBlocks.incrementAndGet()
            }
            pcmQueue.addLast(PcmBlock(session, rate, pcmStartMs, pcmIndex, pcmEpoch, bytes))
            queuedFrames += size; pcmIndex += size; offset += size
        }
    }
    @Synchronized fun acceptAudio(command: JSONObject) {
        if (!playing || !ready || command.optLong("session", -1) != session || activePlugin?.output != PluginPort.PCM) return
        val packet = runCatching { PluginAudioPacket.parse(command) }.getOrElse { fail("Invalid plugin PCM output"); return }
        val decision = outputSequence.accept(packet)
        if (decision == PluginAudioSequence.Decision.REJECT) return
        audio?.offer(packet, decision == PluginAudioSequence.Decision.RESET)
        processedBlocks.incrementAndGet()
    }
}
