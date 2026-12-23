package com.example.sdr.sources.websdr

import android.text.Html
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun WebSdrServerList(
    receivers: List<WebSdrReceiver>,
    selected: String?,
    state: LazyListState,
    favoriteKeys: Set<String>,
    personalKeys: Set<String>,
    onEdit: (WebSdrReceiver) -> Unit,
    onRemove: (WebSdrReceiver) -> Unit,
    onToggleFavorite: (WebSdrReceiver) -> Unit,
    onSelect: (WebSdrReceiver) -> Unit,
    modifier: Modifier,
) {
    val muted = RadiolaColors.secondaryText
    val accent = RadiolaColors.primary
    LazyColumn(
        modifier = modifier.background(RadiolaColors.border.copy(alpha = .45f)),
        state = state,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        if (receivers.isEmpty()) item {
            Text(stringResource(R.string.ui_no_receivers), color = muted, modifier = Modifier.padding(16.dp))
        }
        itemsIndexed(receivers, key = { _, receiver -> receiver.key }) { index, receiver ->
            val active = receiver.key == selected
            val name = remember(receiver.name) { plainText(receiver.name) }
            val details = remember(receiver.location, receiver.url, name) {
                val location = plainText(receiver.location)
                val address = receiver.url.substringAfter("://").trimEnd('/')
                if (location.isBlank() || location.equals(name, ignoreCase = true)) address
                else "$location  ·  $address"
            }
            Row(
                Modifier.fillMaxWidth().height(40.dp)
                    .background(if (active) RadiolaColors.primaryTint else RadiolaColors.background)
                    .selectable(selected = active, onClick = { onSelect(receiver) })
                    .padding(end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(Modifier.width(3.dp).fillMaxHeight().then(if (active) Modifier.background(accent) else Modifier))
                Text(
                    (index + 1).toString(), modifier = Modifier.width(26.dp),
                    color = if (active) accent else muted, fontSize = 11.sp,
                    textAlign = TextAlign.Center, lineHeight = 14.sp, maxLines = 1,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(name, color = if (active) accent else RadiolaColors.text, fontSize = 12.sp,
                        lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(details, color = muted, fontSize = 10.sp,
                        lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(receiver.source.storedValue, color = if (active) accent else muted, fontSize = 10.sp,
                    modifier = Modifier.width(68.dp), maxLines = 1)
                Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterEnd) {
                    receiver.users?.let { count ->
                        val label = stringResource(R.string.ui_listener_count, count)
                        val color = if (active) accent else muted
                        Row(Modifier.semantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_listeners), null, Modifier.size(14.dp), tint = color)
                            Text(count.toString(), modifier = Modifier.widthIn(min = 26.dp), textAlign = TextAlign.End,
                                color = color, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                ServerHeart(receiver.key in favoriteKeys, Modifier.size(40.dp)) { onToggleFavorite(receiver) }
                if (receiver.key in personalKeys) {
                    ServerActions(name, receiver.url, { onEdit(receiver) }, { onRemove(receiver) })
                } else if (personalKeys.isNotEmpty()) Spacer(Modifier.width(32.dp))
            }
        }
    }
}

private fun plainText(value: String) = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
private fun ServerActions(name: String, url: String, onEdit: () -> Unit, onRemove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val description = stringResource(R.string.ui_actions_for, name)
    Box {
        Text("⋮", color = if (expanded) RadiolaColors.primary else RadiolaColors.secondaryText, fontSize = 18.sp,
            modifier = Modifier.size(32.dp, 40.dp).semantics { contentDescription = description }
                .clickable(role = Role.Button) { expanded = true }.wrapContentSize())
        DropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.width(124.dp), shape = RoundedCornerShape(6.dp),
            containerColor = RadiolaColors.surface, tonalElevation = 0.dp, shadowElevation = 3.dp,
            border = BorderStroke(.5.dp, RadiolaColors.border),
        ) {
            ServerMenuItem(stringResource(R.string.server_edit), RadiolaColors.text) {
                expanded = false
                onEdit()
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(.5.dp).background(RadiolaColors.border))
            ServerMenuItem(stringResource(R.string.ui_delete), RadiolaColors.warning) {
                expanded = false
                confirming = true
            }
        }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.server_delete_question)) },
        text = { Text("$name\n$url") },
        confirmButton = {
            TextButton(onClick = { confirming = false; onRemove() }) {
                Text(stringResource(R.string.ui_delete), color = RadiolaColors.warning)
            }
        },
        dismissButton = {
            TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.ui_cancel)) }
        },
    )
}

@Composable
private fun ServerMenuItem(label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(28.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, color = color, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
    }
}
