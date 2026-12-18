package com.example.sdr.ui.components

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.DemodulationMode
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.receiver.ReceiverModeOption
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun ModeControl(
    mode: DemodulationMode, source: ReceiverSource, decoder: DecoderSelection,
    audioModes: Set<DemodulationMode>?, ready: Boolean,
    onMode: (DemodulationMode) -> Unit, onDecoder: (DecoderSelection) -> Unit,
    serverModes: List<ReceiverModeOption>?,
    serverModeId: String?,
    serverModeLabel: String?,
    onServerMode: (String) -> Unit,
) {
    val remote = source.online
    val plain = decoder == DecoderSelection.None
    var expanded by remember(source) { mutableStateOf(false) }
    val modes = listOf("AM" to DemodulationMode.AM) +
        (if (remote) emptyList() else listOf("WFM" to DemodulationMode.WFM)) +
        listOf("FM" to DemodulationMode.NFM, "USB" to DemodulationMode.USB,
            "LSB" to DemodulationMode.LSB, "CW" to DemodulationMode.CW)
    val selected = when {
        !plain -> decoder.label
        serverModes != null -> serverModeLabel.orEmpty()
        else -> modes.firstOrNull { it.second == mode }?.first.orEmpty()
    }
    val menuAnchor = rememberCompactMenuAnchor()
    Box(menuAnchor.modifier) {
        Column(Modifier.width(72.dp).height(28.dp)
            .toolbarButtonSurface(menuOpen = expanded)
            .clickable { expanded = true }, horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text(stringResource(R.string.ui_mode_short), Modifier.height(10.dp), color = RadiolaColors.secondaryText, fontSize = 8.sp, style = ToolbarCaptionStyle)
            ToolbarValue(selected)
        }
        DropdownMenu(offset = ToolbarMenuOffset, expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.width(if (remote && serverModes != null) 324.dp else 252.dp)
                .heightIn(max = menuAnchor.maxHeight), containerColor = RadiolaColors.surface) {
            ModeHeader(stringResource(R.string.ui_modulation))
            if (remote && serverModes != null) {
                if (serverModes.isEmpty()) {
                    Text(stringResource(R.string.ui_connect_modes), color = RadiolaColors.secondaryText,
                        fontSize = 11.sp, modifier = Modifier.padding(12.dp))
                }
                ModeGrid(serverModes, columns = 4) { option ->
                    ModeEntry(option.label, active = plain && option.id == serverModeId, lines = 2) {
                        expanded = false
                        onServerMode(option.id)
                    }
                }
            } else {
                ModeGrid(modes, columns = modes.size) { (label, value) ->
                    ModeEntry(label, active = plain && mode == value) {
                        expanded = false
                        onMode(value)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), color = RadiolaColors.border)
            ModeHeader(stringResource(R.string.ui_decoders))
            ModeGrid(DecoderSelection.forSource(source), columns = 4) { item ->
                ModeEntry(item.label, active = decoder == item,
                    enabled = ready && item.transport(mode, audioModes) != null) {
                    expanded = false
                    onDecoder(item)
                }
            }
        }
    }
}

@Composable
private fun ModeHeader(title: String) {
    Text(title, Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        color = RadiolaColors.primary, fontSize = 10.sp, letterSpacing = 1.sp)
}

@Composable
private fun <T> ModeGrid(items: List<T>, columns: Int, entry: @Composable RowScope.(T) -> Unit) {
    for (start in items.indices step columns) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(columns) { column ->
                val index = start + column
                if (index < items.size) entry(items[index]) else Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RowScope.ModeEntry(
    label: String, active: Boolean, enabled: Boolean = true, lines: Int = 1, action: () -> Unit,
) {
    Box(Modifier.weight(1f).height(if (lines == 1) 30.dp else 36.dp)
        .background(if (active) RadiolaColors.activeMode else Color.Transparent, RoundedCornerShape(4.dp))
        .selectable(selected = active, enabled = enabled, role = Role.RadioButton, onClick = action),
        contentAlignment = Alignment.Center) {
        val color = if (active) RadiolaColors.onActiveMode else RadiolaColors.text
        Text(label, color = color.copy(alpha = if (enabled) 1f else .4f), fontSize = 11.sp,
            maxLines = lines, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}
