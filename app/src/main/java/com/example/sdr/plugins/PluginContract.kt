package com.example.sdr.plugins

import com.example.sdr.receiver.ReceiverSource

internal enum class PluginPort { PCM, CHANNEL_IQ, CARD }
internal enum class PluginCardSize { COMPACT, EXPANDED, FULL }

internal val pluginSources = mapOf(
    "rtl-sdr" to ReceiverSource.USB,
    "rtl-tcp" to ReceiverSource.RTL_TCP,
    "kiwisdr" to ReceiverSource.KIWI_SDR,
    "websdr" to ReceiverSource.WEB_SDR,
    "openwebrx" to ReceiverSource.OPEN_WEB_RX,
)

internal fun supportedPluginSources(): Set<ReceiverSource> =
    ReceiverSource.entries.toSet()

internal data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val output: PluginPort,
    val initialSize: PluginCardSize,
    val webFiles: Map<String, ByteArray>,
    val sources: Set<ReceiverSource> = supportedPluginSources(),
    val input: PluginPort = PluginPort.PCM,
    val startMode: String? = null,
)

internal fun canRunAudioPlugin(plugin: PluginManifest?, source: ReceiverSource, receiving: Boolean): Boolean =
    plugin != null && source in plugin.sources && receiving
