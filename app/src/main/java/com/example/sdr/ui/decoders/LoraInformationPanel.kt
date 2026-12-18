package com.example.sdr.ui.decoders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.sdr.NativeSdr
import com.example.sdr.R
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.DecoderControls
import com.example.sdr.decoders.lora.*
import com.example.sdr.receiver.bandwidthLabel
import com.example.sdr.ui.theme.RadiolaColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class Tab { CHAT, NODES, PACKETS }

@Composable
private fun Channel.label() = when (this) {
    Channel.PUBLIC -> "Public"
    Channel.LONG_FAST -> "LongFast"
    Channel.OPEN -> stringResource(R.string.lora_open)
    Channel.RAW -> "RAW"
    Channel.LORA -> "LoRa"
}

@Composable
private fun history(mode: DecoderSelection, hz: Long, receiving: Boolean): History {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(History(), mode, hz, receiving, lifecycle) {
        if (!receiving) return@produceState
        val log = LoraHistory(mode)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Default) {
                while (true) {
                    val before = log.cursor
                    for (i in 0 until 64) {
                        val bytes = NativeSdr.loraPacket(hz, log.cursor) ?: break
                        log.accept(LoraPacket(bytes))
                    }
                    if (before != log.cursor) value = log.snapshot()
                    delay(250)
                }
            }
        }
    }.value
}

@Composable
internal fun LoraInformationPanel(
    mode: DecoderSelection,
    hz: Long,
    receiving: Boolean,
    controls: DecoderControls,
    expanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
) {
    BackHandler(enabled = expanded) { onExpandChange(false) }
    val raw = mode == DecoderSelection.LoRa
    val profile = if (raw) controls.loraProfile else requireNotNull(mode.lora)
    val log = key(profile) { history(mode, hz, receiving) }
    var tab by remember { mutableStateOf(if (raw) Tab.PACKETS else Tab.CHAT) }
    var filter by remember { mutableStateOf<Channel?>(null) }
    var detail by remember { mutableStateOf<Reception?>(null) }
    val nodeLabel = stringResource(if (mode == DecoderSelection.MeshCore) R.string.lora_participants else R.string.lora_nodes)
    val channels = remember(log) { (log.messages + log.packets).map { it.message.channel }.distinct().sorted() }
    val channel = filter?.takeIf { it in channels }
    val size = if (expanded) Modifier.fillMaxSize() else Modifier.height(DecoderCardHeight)
    DecoderCardFrame(size, sidebar = {
        DecoderSidebar(mode.label) {
            if (raw) {
                LoraSettings(profile, controls::configureLora)
            } else {
                Text("SF${profile.sf} · ${bandwidthLabel(profile.bandwidth)}")
                Text(stringResource(R.string.lora_packets, log.count))
                Text("$nodeLabel  ${log.stations.size}")
                if (channels.size > 1 && tab != Tab.NODES) {
                    Spacer(Modifier.weight(1f))
                    SidebarMenu(channel, listOf(null) + channels,
                        label = { it?.label() ?: stringResource(R.string.lora_all) },
                        onSelect = { filter = it })
                }
            }
        }
    }) {
        Row(Modifier.fillMaxWidth().height(if (expanded) 30.dp else 25.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (raw) {
                LoraColumns()
                Text(stringResource(R.string.lora_data), Modifier.weight(1f), maxLines = 1,
                    fontSize = 11.sp, color = C.secondaryText)
                Text(stringResource(R.string.lora_packets, log.count), Modifier.padding(end = 6.dp),
                    maxLines = 1, fontSize = 11.sp, color = C.secondaryText)
            } else {
                Row(Modifier.weight(1f).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (item in Tab.entries) {
                        val label = when (item) {
                            Tab.CHAT -> stringResource(R.string.lora_chat)
                            Tab.NODES -> nodeLabel
                            Tab.PACKETS -> stringResource(R.string.lora_traffic)
                        }
                        Text(label, Modifier.selectable(tab == item, role = Role.Tab) { tab = item }.padding(vertical = 4.dp),
                            color = if (tab == item) C.primary else C.secondaryText, fontSize = 12.sp,
                            fontWeight = if (tab == item) FontWeight.Medium else FontWeight.Normal)
                    }
                }
            }
            if (expanded) DecoderCloseButton { onExpandChange(false) }
            else DecoderExpandButton(true, stringResource(R.string.lora_expand, mode.label),
                { onExpandChange(true) }, Modifier.size(25.dp))
        }
        DecoderDivider()
        val rows = remember(log, tab, channel) {
            val all = if (tab == Tab.CHAT) log.messages else log.packets
            if (channel == null) all else all.filter { it.message.channel == channel }
        }
        val empty = when {
            !receiving -> R.string.ui_stopped
            log.count == 0 -> R.string.dmr_search
            tab == Tab.NODES && log.stations.isEmpty() -> R.string.lora_no_nodes
            tab == Tab.CHAT && rows.isEmpty() -> R.string.lora_empty
            tab == Tab.PACKETS && rows.isEmpty() -> R.string.lora_no_packets
            else -> null
        }
        if (empty != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(empty), color = C.secondaryText, fontSize = 12.sp)
            }
        } else if (tab == Tab.NODES) {
            val stations = remember(log) { log.stations.values.toList().asReversed() }
            LazyColumn(Modifier.fillMaxSize()) {
                items(stations) { station ->
                    Row(Modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                        TimeCell(station.time)
                        Text(station.name ?: station.id, color = C.text, fontSize = 12.sp)
                        if (station.name != null) Text(station.id, Modifier.padding(start = 12.dp),
                            color = C.secondaryText, fontSize = 11.sp)
                    }
                }
            }
        } else key(tab, channel) {
            // Let the first row follow new packets while keeping older rows anchored by sequence.
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { if (it === rows.first()) 0 else it.packet.count }) { row ->
                    val msg = row.message
                    val rowSize = when {
                        expanded -> Modifier.heightIn(min = if (raw) 23.dp else 28.dp)
                        raw -> Modifier.height(21.dp)
                        else -> Modifier.height(24.dp)
                    }
                    Row(Modifier.fillMaxWidth().then(rowSize).clickable { detail = row },
                        verticalAlignment = Alignment.CenterVertically) {
                        if (raw) {
                            LoraColumns(row)
                        } else {
                            TimeCell(row.time)
                            Text(msg.channel.label(), Modifier.width(76.dp), color = C.secondaryText,
                                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sender = log.stations[msg.sender]?.name ?: msg.sender
                            if (sender != null) Text(sender, Modifier.width(94.dp), color = C.primary,
                                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (tab == Tab.PACKETS) Text("${row.packet.payload.size} B", Modifier.width(50.dp),
                                color = C.secondaryText, fontSize = 11.sp)
                        }
                        val text = when {
                            row.wan != null -> "LoRaWAN? · ${row.wan.type} · ${row.wan.address}"
                            msg.text != null -> msg.text
                            msg.nodeName != null -> stringResource(R.string.lora_node_info) + " · " + msg.nodeName
                            else -> stringResource(R.string.lora_binary)
                        }
                        Text(text, Modifier.weight(1f), color = C.text, fontSize = 12.sp,
                            maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    detail?.let { PacketDetails(it) { detail = null } }
}

@Composable
private fun RowScope.LoraColumns(row: Reception? = null) {
    val p = row?.packet
    val family = if (row == null) FontFamily.Default else FontFamily.Monospace

    @Composable
    fun cell(value: String, width: Int, align: TextAlign = TextAlign.Center) {
        Text(value, Modifier.width(width.dp), color = C.secondaryText, fontFamily = family,
            fontSize = 11.sp, textAlign = align, maxLines = 1)
    }

    cell(row?.time ?: stringResource(R.string.lora_time), 61, TextAlign.Start)
    cell(p?.sf?.toString() ?: "SF", 25)
    cell(if (p == null) "BW, " + stringResource(R.string.ui_khz)
        else (p.bandwidth / 1000.0).toString().removeSuffix(".0"), 53)
    cell(if (p == null) "CR" else "4/${p.cr + 4}", 33)
    cell(if (p == null) "Sync" else syncLabel(p.sync), 42)
    cell(p?.payload?.size?.toString() ?: stringResource(R.string.lora_bytes), 36, TextAlign.End)
    Spacer(Modifier.width(14.dp))
}

@Composable
private fun TimeCell(value: String) {
    Text(value, Modifier.width(65.dp), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = C.secondaryText)
}

@Composable
private fun PacketDetails(row: Reception, close: () -> Unit) {
    val p = row.packet
    val msg = row.message
    AlertDialog(onDismissRequest = close,
        title = { Text("${msg.channel.label()} · ${row.time}", fontSize = 16.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                msg.sender?.let { Text(it) }
                (msg.text ?: msg.nodeName)?.let { Text(it) }
                msg.packetId?.let { Text("ID $it", fontSize = 12.sp) }
                msg.hops?.let { Text("Hops $it", fontSize = 12.sp) }
                row.wan?.let { wan ->
                    Text("LoRaWAN? · ${wan.type}")
                    Text(wan.address)
                    Text(wan.fields)
                    Text(stringResource(R.string.lora_mic), fontSize = 12.sp)
                }
                Text("SF${p.sf} · ${bandwidthLabel(p.bandwidth)} · SYNC ${syncLabel(p.sync)} · CR 4/${p.cr + 4} · CRC ✓ · ${p.payload.size} B", fontSize = 12.sp)
                if (msg.channel != Channel.LORA) {
                    Text(remember(p) { LoraMessages.hex(p.payload) }, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.ui_close)) } })
}
