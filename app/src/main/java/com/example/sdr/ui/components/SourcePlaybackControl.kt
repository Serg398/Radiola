package com.example.sdr.ui.components

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import com.example.sdr.ui.localization.optionLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun SourcePlaybackControl(
    source: ReceiverSource,
    onSourceChange: (ReceiverSource) -> Unit,
    connected: Boolean,
    action: String,
    enabled: Boolean,
    onAction: () -> Unit,
    serverSelected: Boolean = false,
    onServerSelect: () -> Unit = {},
) {
    val rtlSdrLabel = "RTL-SDR"
    val selectedLabel = if (source == ReceiverSource.USB) rtlSdrLabel else source.storedValue
    val clientLabel = stringResource(R.string.ui_rtl_tcp_client)
    val serverLabel = stringResource(R.string.ui_rtl_tcp_server_source)
    val sourceDescription = stringResource(R.string.ui_choose_source,
        if (serverSelected) serverLabel else if (source == ReceiverSource.RTL_TCP) clientLabel else selectedLabel)
    val actionLabel = optionLabel(action).uppercase(java.util.Locale.ROOT)
    val accessDescription = stringResource(R.string.ui_usb_access)
    val shape = RoundedCornerShape(4.dp)
    val warm = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.width(148.dp).height(28.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
        Row(
            Modifier.width(72.dp).fillMaxHeight().border(.65.dp, RadiolaColors.border.copy(alpha = .65f), shape)
                .clip(shape).background(RadiolaColors.surface)
                .semantics { contentDescription = sourceDescription }
                .clickable { expanded = !expanded }.padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(5.dp).background(
                if (connected) RadiolaColors.success else muted, RoundedCornerShape(3.dp),
            ))
            if (serverSelected || source == ReceiverSource.RTL_TCP) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("RTL-TCP", color = RadiolaColors.text, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(if (serverSelected) R.string.ui_tcp_server_role else R.string.ui_tcp_client_role).uppercase(java.util.Locale.ROOT),
                        color = muted, fontSize = 7.sp, lineHeight = 8.sp)
                }
            } else Text(selectedLabel, color = RadiolaColors.text, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Text(if (expanded) "▴" else "▾", color = warm, fontSize = 11.sp)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = RadiolaColors.surface,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.width(180.dp).border(1.dp, RadiolaColors.border, RoundedCornerShape(6.dp)),
        ) {
            listOf(ReceiverSource.USB, ReceiverSource.WEB_SDR, ReceiverSource.OPEN_WEB_RX, ReceiverSource.RTL_TCP).forEach { option ->
                val label = when (option) {
                    ReceiverSource.USB -> rtlSdrLabel
                    ReceiverSource.RTL_TCP -> clientLabel
                    else -> option.storedValue
                }
                val checked = !serverSelected && source == option
                Row(Modifier.fillMaxWidth().height(36.dp)
                    .clickable { onSourceChange(option); expanded = false }
                    .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = if (checked) warm else RadiolaColors.text,
                        fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (checked) Text("✓", color = warm, fontSize = 13.sp)
                }
                if (option == ReceiverSource.RTL_TCP) Row(Modifier.fillMaxWidth().height(36.dp)
                    .clickable { onServerSelect(); expanded = false }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(serverLabel, color = if (serverSelected) warm else RadiolaColors.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (serverSelected) Text("✓", color = warm, fontSize = 13.sp)
                }
            }
        }
        }
        Box(
            Modifier.width(72.dp).fillMaxHeight().border(.65.dp, RadiolaColors.border.copy(alpha = .65f), shape).clip(shape)
                .background(if (enabled) warm else RadiolaColors.surface)
                .semantics { contentDescription = if (action == "ACCESS") accessDescription else actionLabel }
                .clickable(enabled = enabled, onClick = onAction),
            contentAlignment = Alignment.Center,
        ) {
            Text(actionLabel, color = if (enabled) RadiolaColors.onPrimary else muted, fontSize = 10.sp,
                fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}
