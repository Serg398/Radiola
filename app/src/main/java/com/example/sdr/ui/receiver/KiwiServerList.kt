package com.example.sdr.ui.receiver

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.sdr.R
import com.example.sdr.sources.kiwi.KiwiServers
import com.example.sdr.sources.kiwi.kiwiAddress
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun KiwiServerList(servers: KiwiServers, onSelect: (String) -> Unit, onRemove: (String) -> Unit) {
    var editing by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    val accent = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    Column(Modifier.fillMaxSize().background(RadiolaColors.surface, RoundedCornerShape(6.dp))
        .padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.kiwi_servers), color = RadiolaColors.text,
                fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(servers.entries.size.toString(), Modifier.padding(start = 8.dp), color = muted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = .12f))
                .clickable { editing = "" }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("+", color = accent, fontSize = 16.sp, lineHeight = 17.sp)
                Text(stringResource(R.string.kiwi_add), Modifier.padding(start = 6.dp), color = accent, fontSize = 12.sp)
            }
        }
        HorizontalDivider(color = RadiolaColors.border, thickness = .65.dp)
        if (servers.entries.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.kiwi_empty), color = muted, fontSize = 13.sp)
        }
        LazyColumn(Modifier.weight(1f).padding(top = 6.dp)) {
            items(servers.entries, key = { it }) { entry ->
                val selected = entry == servers.selected
                val tint = if (selected) accent else muted
                Row(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(6.dp))
                    .background(accent.copy(alpha = if (selected) .09f else 0f))
                    .clickable { onSelect(entry) }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(13.dp).border(1.dp, tint, CircleShape), contentAlignment = Alignment.Center) {
                        if (selected) Box(Modifier.size(7.dp).background(accent, CircleShape))
                    }
                    Text(entry.substringAfter("://").trimEnd('/'), Modifier.weight(1f).padding(horizontal = 12.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                        color = if (selected) accent else RadiolaColors.text)
                    Text(entry.substringBefore(':').uppercase(), Modifier.padding(end = 8.dp), color = muted, fontSize = 10.sp)
                    IconButton(onClick = { editing = entry }) {
                        Icon(painterResource(R.drawable.ic_kiwi_edit), stringResource(R.string.kiwi_settings),
                            Modifier.size(17.dp), tint = muted)
                    }
                    IconButton(onClick = { removing = entry }) {
                        Icon(painterResource(R.drawable.ic_kiwi_delete), stringResource(R.string.ui_delete),
                            Modifier.size(17.dp), tint = muted)
                    }
                }
            }
        }
    }
    editing?.let { value ->
        KiwiAccessDialog(servers, value, onDismiss = { editing = null }) { url ->
            if (value.isEmpty()) {
                servers.add(url)
                onSelect(url)
            }
            editing = null
        }
    }
    removing?.let { entry ->
        AlertDialog(onDismissRequest = { removing = null }, containerColor = RadiolaColors.surface,
            title = { Text(stringResource(R.string.kiwi_remove), color = RadiolaColors.text) },
            text = { Text(entry, color = muted) },
            confirmButton = { TextButton(onClick = { onRemove(entry); removing = null }) {
                Text(stringResource(R.string.ui_delete), color = accent)
            } },
            dismissButton = { TextButton(onClick = { removing = null }) {
                Text(stringResource(R.string.ui_cancel_short), color = muted)
            } })
    }
}

@Composable
internal fun KiwiAccessDialog(servers: KiwiServers, entry: String, retry: Boolean = false,
    onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val adding = entry.isEmpty()
    val initial = remember(entry) { servers.access(entry) }
    var address by remember(entry) { mutableStateOf(entry) }
    var name by remember(entry) { mutableStateOf(initial.callsign) }
    var password by remember(entry) { mutableStateOf(if (retry) "" else initial.password) }
    val url = remember(address) { kiwiAddress(address)?.toString() }
    val duplicate = adding && url in servers.entries
    val action = when {
        retry -> R.string.ui_connect_full
        adding -> R.string.kiwi_add
        else -> R.string.ui_save
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(12.dp)
        Column(Modifier.width(380.dp).background(RadiolaColors.surface, shape)
            .border(.65.dp, RadiolaColors.border, shape).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (adding) "KiwiSDR" else entry, color = RadiolaColors.text, fontSize = 15.sp,
                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (adding) {
                KiwiField(R.string.kiwi_address, address, KeyboardType.Uri, Modifier.fillMaxWidth()) { address = it }
                if (duplicate || address.isNotBlank() && url == null) {
                    Text(stringResource(if (duplicate) R.string.kiwi_duplicate else R.string.kiwi_invalid),
                        color = RadiolaColors.warning, fontSize = 11.sp)
                }
            }
            if (retry) Text(stringResource(R.string.kiwi_password), color = RadiolaColors.warning, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                KiwiField(R.string.kiwi_callsign, name, KeyboardType.Text, Modifier.weight(1f)) { name = it }
                KiwiField(R.string.kiwi_pass, password, KeyboardType.Password, Modifier.weight(1f)) { password = it }
            }
            Text(stringResource(R.string.kiwi_optional), color = RadiolaColors.secondaryText, fontSize = 11.sp, lineHeight = 14.sp)
            if (password.isNotEmpty() && url?.startsWith("http:") == true)
                Text(stringResource(R.string.kiwi_http), color = RadiolaColors.warning, fontSize = 11.sp, lineHeight = 14.sp)
            Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(stringResource(R.string.ui_cancel_short), color = RadiolaColors.secondaryText, fontSize = 12.sp)
                }
                val enabled = url != null && !duplicate
                TextButton(enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp), onClick = {
                    if (url != null) {
                        servers.setAccess(url, name, password)
                        onSave(url)
                    }
                }) {
                    Text(stringResource(action), color = RadiolaColors.primary.copy(alpha = if (enabled) 1f else .4f), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun KiwiField(labelId: Int, value: String, type: KeyboardType, modifier: Modifier, onChange: (String) -> Unit) {
    val label = stringResource(labelId)
    val secret = type == KeyboardType.Password
    var focused by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, color = RadiolaColors.secondaryText, fontSize = 11.sp)
        BasicTextField(value, onChange, singleLine = true,
            textStyle = TextStyle(color = RadiolaColors.text, fontSize = 14.sp),
            cursorBrush = SolidColor(RadiolaColors.primary),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (secret) ImeAction.Done else ImeAction.Next),
            modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics { contentDescription = label }
                .onFocusChanged { focused = it.isFocused }.padding(vertical = 6.dp))
        Box(Modifier.fillMaxWidth().height(.65.dp).background(if (focused) RadiolaColors.primary else RadiolaColors.border))
    }
}
