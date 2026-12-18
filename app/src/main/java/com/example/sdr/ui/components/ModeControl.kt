package com.example.sdr.ui.components

import com.example.sdr.ui.localization.optionLabel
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
            modifier = Modifier.heightIn(max = menuAnchor.maxHeight), containerColor = RadiolaColors.surface) {
            @Composable
            fun Entry(label: String, active: Boolean, enabled: Boolean = true, action: () -> Unit) {
                Box(Modifier.width(if (label.length > 5) 72.dp else 40.dp).height(30.dp)
                    .background(if (active) RadiolaColors.activeMode else Color.Transparent, RoundedCornerShape(4.dp))
                    .selectable(selected = active, enabled = enabled, role = Role.RadioButton) { expanded = false; action() },
                    contentAlignment = Alignment.Center) {
                    val color = if (active) RadiolaColors.onActiveMode else RadiolaColors.text
                    Text(label, color = color.copy(alpha = if (enabled) 1f else .4f), fontSize = 11.sp)
                }
            }
            @Composable
            fun Header(title: String, subtitle: String) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(optionLabel(title), color = RadiolaColors.primary, fontSize = 10.sp, letterSpacing = 1.sp)
                    Text(optionLabel(subtitle), color = RadiolaColors.secondaryText, fontSize = 9.sp,
                        modifier = Modifier.padding(start = 12.dp))
                }
            }
            Header("LOCAL", if (remote) "DECODERS / SERVER AUDIO" else "MODULATION")
            if (!remote) {
                Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    modes.forEach { (label, value) -> Entry(label, active = plain && mode == value) { onMode(value) } }
                }
                Text(stringResource(R.string.ui_decoders), color = RadiolaColors.secondaryText, fontSize = 9.sp,
                    modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 3.dp))
            }
            DecoderSelection.forSource(source).chunked(5).forEach { row ->
                Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    row.forEach { item ->
                        val enabled = ready && item.transport(mode, audioModes) != null
                        Entry(item.label, active = decoder == item, enabled = enabled) { onDecoder(item) }
                    }
                }
            }
            if (remote) {
                HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = RadiolaColors.border)
                Header("SERVER", "MODULATION")
            }
            if (remote && serverModes != null) {
                if (serverModes.isEmpty()) Text(stringResource(R.string.ui_connect_modes), color = RadiolaColors.secondaryText,
                    fontSize = 11.sp, modifier = Modifier.padding(12.dp))
                serverModes.chunked(5).forEach { row ->
                    Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { option ->
                            val active = plain && option.id == serverModeId
                            Box(Modifier.width(82.dp).height(36.dp)
                                .background(if (active) RadiolaColors.activeMode else Color.Transparent, RoundedCornerShape(4.dp))
                                .selectable(selected = active, role = Role.RadioButton) { expanded = false; onServerMode(option.id) }, contentAlignment = Alignment.Center) {
                                Text(option.label, color = if (active) RadiolaColors.onActiveMode else RadiolaColors.text,
                                    fontSize = 11.sp, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else if (remote) Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                modes.forEach { (label, value) -> Entry(label, active = plain && mode == value) { onMode(value) } }
            }
        }
    }
}
