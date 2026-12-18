package com.example.sdr.ui.decoders

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.decoders.dmr.DmrAudio
import com.example.sdr.decoders.dmr.DmrBurst
import com.example.sdr.decoders.dmr.DmrController
import com.example.sdr.ui.theme.RadiolaColors as C
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class HistoryRow(val burst: DmrBurst, val time: String)

private class DmrPanelState {
    var frames by mutableLongStateOf(0)
    var cc by mutableStateOf<Int?>(null)
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    private var historyVersion = -1L
    var history by mutableStateOf(emptyList<HistoryRow>())
    var active by mutableStateOf(emptyList<DmrBurst>())

    fun refresh(control: DmrController, hz: Long, count: Boolean) {
        val info = control.snapshot(hz)
        if (count) frames = info.frames
        cc = info.active.maxByOrNull { it.timeMs }?.colorCode
        if (historyVersion != info.historyVersion) {
            val old = history
            history = info.history.map { event ->
                old.firstOrNull { it.burst === event }
                    ?: HistoryRow(event, clock.format(Instant.ofEpochMilli(event.timeMs)))
            }
            historyVersion = info.historyVersion
        }
        // Arrival times change on every burst but are not shown in the live rows.
        active = info.active.map { it.copy(timeMs = 0) }
    }
}

@Composable
internal fun DmrInformationPanel(hz: Long, receiving: Boolean, control: DmrController) {
    val state = remember(control, hz, receiving) { DmrPanelState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, lifecycle) {
        if (!receiving) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var count = true
            while (true) {
                state.refresh(control, hz, count)
                count = !count
                delay(150)
            }
        }
    }
    DecoderCardFrame(Modifier.fillMaxWidth().height(144.dp), sidebar = {
        val locked = receiving && state.active.isNotEmpty()
        val cc = state.cc
        val slotDescription = stringResource(R.string.dmr_slot)
        Column(Modifier.width(DecoderSidebarWidth).fillMaxHeight().padding(top = 3.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("DMR", color = C.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("CC " + (cc?.takeIf { it >= 0 }?.toString() ?: "—"),
                    color = if (locked) C.text else C.secondaryText, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(6.dp).background(if (locked) C.success else C.secondaryText, CircleShape))
                Text(stringResource(when {
                    !receiving -> R.string.ui_stopped
                    locked -> R.string.dmr_sync
                    else -> R.string.dmr_search
                }), color = if (locked) C.success else C.secondaryText, fontSize = 11.sp, maxLines = 1)
            }
            FrameCounter(state)
            Row(Modifier.fillMaxWidth().height(25.dp).selectableGroup()
                .semantics { contentDescription = slotDescription }
                .background(C.plot, RoundedCornerShape(4.dp))) {
                for (slot in 0..2) {
                    val selected = slot == control.selectedSlot
                    Box(Modifier.weight(if (slot == 0) 1.4f else 1f).fillMaxHeight()
                        .background(if (selected) C.activeMode else Color.Transparent, RoundedCornerShape(4.dp))
                        .selectable(selected, role = Role.RadioButton) { control.selectSlot(slot) },
                        contentAlignment = Alignment.Center) {
                        Text(if (slot == 0) stringResource(R.string.ui_auto_short) else "TS$slot",
                            color = if (selected) C.onActiveMode else C.secondaryText, fontSize = 10.sp)
                    }
                }
            }
        }
    }) {
        LiveSlots(state.active)
        Box(Modifier.fillMaxWidth().height(.5.dp).background(C.border.copy(alpha = .6f)))
        History(state.history, control)
    }
}

@Composable
private fun FrameCounter(state: DmrPanelState) {
    Text(stringResource(R.string.dmr_frames, state.frames), color = C.secondaryText, fontSize = 11.sp)
}

@Composable
private fun LiveSlots(active: List<DmrBurst>) {
    val direct = active.firstOrNull { it.slot == 0 }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (direct != null) {
            LiveSlot(0, direct, Modifier.fillMaxWidth().height(26.dp))
        } else {
            val first = active.firstOrNull { it.slot == 1 }
            val second = active.firstOrNull { it.slot == 2 }
            if (maxWidth < 480.dp) {
                Column {
                    LiveSlot(1, first, Modifier.fillMaxWidth().height(21.dp))
                    LiveSlot(2, second, Modifier.fillMaxWidth().height(21.dp))
                }
            } else {
                Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiveSlot(1, first, Modifier.weight(1f))
                    Box(Modifier.width(1.dp).height(14.dp).background(C.border))
                    LiveSlot(2, second, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LiveSlot(number: Int, burst: DmrBurst?, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(slotLabel(number), color = if (burst == null) C.secondaryText else C.primary,
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        if (burst == null) {
            Text("—", color = C.secondaryText, fontSize = 11.sp)
        } else {
            BurstLabel(burst)
            if (burst.source != 0) Addresses(burst)
        }
    }
}

@Composable
private fun History(history: List<HistoryRow>, control: DmrController) {
    val last = history.firstOrNull()
    Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.dmr_history).uppercase(), color = C.secondaryText, style = DecoderToolbarText)
        Spacer(Modifier.weight(1f))
        Text(stringResource(R.string.ui_clear), style = DecoderToolbarText,
            color = C.primary.copy(alpha = if (last != null) 1f else .4f),
            modifier = Modifier.clickable(enabled = last != null, role = Role.Button, onClick = control::clearHistory)
                .padding(horizontal = 6.dp, vertical = 3.dp))
    }
    if (last == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.dmr_no_activity), color = C.secondaryText, fontSize = 11.sp)
        }
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(history) { row ->
                val entry = row.burst
                Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(row.time, fontFamily = FontFamily.Monospace,
                        color = C.secondaryText, fontSize = 11.sp)
                    Text(slotLabel(entry.slot), color = C.primary, fontSize = 11.sp)
                    Text(if (entry.colorCode >= 0) "CC ${entry.colorCode}" else "CC —",
                        Modifier.width(32.dp), color = C.secondaryText, fontSize = 11.sp)
                    BurstLabel(entry, Modifier.width(113.dp))
                    if (entry.source != 0) Addresses(entry)
                }
            }
        }
    }
}

@Composable
private fun slotLabel(slot: Int) = if (slot == 0) stringResource(R.string.dmr_direct) else "TS$slot"

@Composable
private fun BurstLabel(burst: DmrBurst, modifier: Modifier = Modifier) {
    val (label, color) = when (burst.audio) {
        DmrAudio.PLAYING -> R.string.dmr_voice to C.success
        DmrAudio.ENCRYPTED -> R.string.dmr_privacy to C.warning
        DmrAudio.UNKNOWN -> R.string.dmr_unknown to C.adaptive(Color(0xFF806000), Color(0xFFFFD75F))
        DmrAudio.OTHER_SLOT -> R.string.dmr_other_slot to C.secondaryText
        DmrAudio.NONE -> kindLabel(burst.type) to if (burst.type == 9) C.secondaryText else C.text
    }
    Text(stringResource(label), modifier, color = color, fontSize = 11.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private fun kindLabel(type: Int) = when (type) {
    1 -> R.string.dmr_header
    2 -> R.string.dmr_end
    0, 3, 4, 5 -> R.string.dmr_control
    9 -> R.string.dmr_idle
    16 -> R.string.dmr_unknown
    else -> R.string.dmr_data
}

@Composable
private fun Addresses(burst: DmrBurst) {
    val to = if (burst.group) "TG" else "ID"
    Text("ID ${burst.source} → $to ${burst.destination}", color = C.secondaryText, fontSize = 11.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}
