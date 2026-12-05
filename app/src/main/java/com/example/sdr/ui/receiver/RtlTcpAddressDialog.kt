package com.example.sdr.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.sdr.R
import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun RtlTcpAddressDialog(initialHost: String, initialPort: Int,
    onDismiss: () -> Unit, onConnect: (RtlTcpEndpoint) -> Unit) {
    var host by remember { mutableStateOf(initialHost) }
    var port by remember { mutableStateOf(initialPort.toString()) }
    val endpoint = remember(host, port) { runCatching { RtlTcpEndpoint(host.trim().removeSurrounding("[", "]"), port.toInt()) }.getOrNull() }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(310.dp).background(RadiolaColors.surface, RoundedCornerShape(8.dp))
            .border(.7.dp, RadiolaColors.border, RoundedCornerShape(8.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("RTL-TCP", color = RadiolaColors.text, fontSize = 17.sp)
            OutlinedTextField(value = host, onValueChange = { host = it }, singleLine = true,
                label = { Text(stringResource(R.string.ui_rtl_tcp_host)) }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(value = port, onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) port = it }, singleLine = true,
                label = { Text(stringResource(R.string.ui_rtl_tcp_port)) }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel_short)) }
                TextButton(enabled = endpoint != null, onClick = { endpoint?.let(onConnect) }) {
                    Text(stringResource(R.string.ui_connect_full))
                }
            }
        }
    }
}
