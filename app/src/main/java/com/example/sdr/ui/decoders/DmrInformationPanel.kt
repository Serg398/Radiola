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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.decoders.dmr.DmrAudio
import com.example.sdr.decoders.dmr.DmrBurst
import com.example.sdr.decoders.dmr.DmrController
import com.example.sdr.decoders.dmr.DmrInformation
import com.example.sdr.ui.theme.RadiolaColors as C
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun DmrInformationPanel(info: DmrInformation, receiving: Boolean, control: DmrController) {
    val locked = receiving && info.active.isNotEmpty()
    val last = info.history.firstOrNull()
    val cc = info.active.maxByOrNull { it.timeMs }?.colorCode
    DecoderCardFrame(Modifier.fillMaxWidth().height(144.dp), sidebar = {
        DecoderSidebar("DMR") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(6.dp).background(if (locked) C.success else C.secondaryText, CircleShape))
                Text(stringResource(when {
                    !receiving -> R.string.ui_stopped
                    locked -> R.string.dmr_sync
                    else -> R.string.dmr_search
                }), color = if (locked) C.success else C.secondaryText, fontSize = 11.sp, maxLines = 1)
            }
            Text("CC  " + (cc?.takeIf { it >= 0 }?.toString() ?: "—"),
                color = if (locked) C.text else C.secondaryText)
            Text(stringResource(R.string.dmr_frames, info.frames), color = C.secondaryText, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.dmr_slot), color = C.secondaryText, fontSize = 10.sp)
            Row(Modifier.fillMaxWidth().height(25.dp).selectableGroup().background(C.plot, RoundedCornerShape(4.dp))) {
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
        val unnumbered = info.active.firstOrNull { it.slot == 0 }
        Row(Modifier.fillMaxWidth().height(39.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            val slots = if (unnumbered == null) 1..2 else 0..0
            for (number in slots) {
                val burst = info.active.firstOrNull { it.slot == number }
                if (number == 2) Box(Modifier.width(1.dp).height(26.dp).background(C.border))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(slotLabel(number), color = if (burst == null) C.secondaryText else C.primary,
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (burst == null) Text("—", color = C.secondaryText, fontSize = 12.sp)
                        else BurstLabel(burst)
                    }
                    if (burst != null && burst.source != 0) Addresses(burst)
                }
            }
        }
        DecoderDivider()
        Row(Modifier.fillMaxWidth().height(21.dp), verticalAlignment = Alignment.CenterVertically) {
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
            val clock = remember { DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(info.history) { entry ->
                    Row(Modifier.fillMaxWidth().height(19.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(clock.format(Instant.ofEpochMilli(entry.timeMs)), fontFamily = FontFamily.Monospace,
                            color = C.secondaryText, fontSize = 11.sp)
                        Text(slotLabel(entry.slot), color = C.primary, fontSize = 11.sp)
                        Text(if (entry.colorCode >= 0) "CC ${entry.colorCode}" else "CC —",
                            Modifier.width(37.dp), color = C.secondaryText, fontSize = 11.sp)
                        BurstLabel(entry, history = true)
                        if (entry.source != 0) Addresses(entry)
                    }
                }
            }
        }
    }
}

@Composable
private fun slotLabel(slot: Int) = if (slot == 0) stringResource(R.string.dmr_direct) else "TS$slot"

@Composable
private fun BurstLabel(burst: DmrBurst, history: Boolean = false) {
    val (label, color) = when (burst.audio) {
        DmrAudio.PLAYING -> R.string.dmr_voice to C.success
        DmrAudio.ENCRYPTED -> R.string.dmr_privacy to C.warning
        DmrAudio.UNKNOWN -> R.string.dmr_unknown to C.adaptive(Color(0xFF806000), Color(0xFFFFD75F))
        DmrAudio.OTHER_SLOT -> R.string.dmr_other_slot to C.secondaryText
        DmrAudio.NONE -> kindLabel(burst.type) to if (burst.type == 9) C.secondaryText else C.text
    }
    Text(stringResource(label), color = color, fontSize = if (history) 11.sp else 12.sp,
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
    Text("ID ${burst.source}   →   $to ${burst.destination}", color = C.secondaryText, fontSize = 11.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}
