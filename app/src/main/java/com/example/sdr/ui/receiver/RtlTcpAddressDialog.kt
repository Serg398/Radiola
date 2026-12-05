package com.example.sdr.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.sdr.R
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun RtlTcpAddressDialog(initialHost: String, initialPort: Int,
    onDismiss: () -> Unit, onConnect: (RtlTcpEndpoint) -> Unit) {
    var host by remember { mutableStateOf(initialHost) }
    var port by remember { mutableStateOf(initialPort.toString()) }
    val endpoint = remember(host, port) { runCatching { RtlTcpEndpoint(host.trim().removeSurrounding("[", "]"), port.toInt()) }.getOrNull() }
    val focus = LocalFocusManager.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(288.dp).background(RadiolaColors.surface, RoundedCornerShape(12.dp))
            .border(.65.dp, RadiolaColors.border, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("RTL-TCP", color = RadiolaColors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RtlTcpField(host, { host = it }, stringResource(R.string.ui_rtl_tcp_host), Modifier.weight(1f),
                    KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }))
                RtlTcpField(port, { if (it.length <= 5 && it.all(Char::isDigit)) port = it },
                    stringResource(R.string.ui_rtl_tcp_port), Modifier.width(64.dp),
                    KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    KeyboardActions(onDone = { endpoint?.let(onConnect) }))
            }
            Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss, modifier = Modifier.height(34.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(stringResource(R.string.ui_cancel_short), color = RadiolaColors.secondaryText, fontSize = 11.sp)
                }
                TextButton(enabled = endpoint != null, onClick = { endpoint?.let(onConnect) },
                    modifier = Modifier.height(34.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(stringResource(R.string.ui_connect_full), fontSize = 11.sp,
                        color = RadiolaColors.primary.copy(alpha = if (endpoint != null) 1f else .35f))
                }
            }
        }
    }
}

@Composable
private fun RtlTcpField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier,
    keyboardOptions: KeyboardOptions, keyboardActions: KeyboardActions) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = RadiolaColors.secondaryText, fontSize = 11.sp)
        BasicTextField(value, onChange, singleLine = true,
            textStyle = TextStyle(color = RadiolaColors.text, fontSize = 14.sp),
            cursorBrush = SolidColor(RadiolaColors.primary),
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics { contentDescription = label }
                .onFocusChanged { focused = it.isFocused }
                .padding(vertical = 6.dp))
        Box(Modifier.fillMaxWidth().height(.65.dp).background(if (focused) RadiolaColors.primary else RadiolaColors.border))
    }
}
