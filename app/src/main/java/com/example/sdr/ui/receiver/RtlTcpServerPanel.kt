package com.example.sdr.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.RadiolaApplication
import com.example.sdr.sources.rtltcp.UsbServerPhase
import com.example.sdr.ui.theme.RadiolaColors as C

@Composable
internal fun RtlTcpServerPanel(modifier: Modifier = Modifier) {
    val server = (LocalContext.current.applicationContext as RadiolaApplication).tcpServer
    val state = server.state
    Column(modifier.fillMaxSize().border(1.dp, C.border, RoundedCornerShape(6.dp))
        .background(C.surface, RoundedCornerShape(6.dp)).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.ui_usb_server), color = C.text, fontSize = 22.sp)
        Text(stringResource(R.string.ui_usb_server_hint), color = C.secondaryText, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.width(88.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.ui_rtl_tcp_port), color = C.secondaryText, fontSize = 11.sp)
                BasicTextField(server.portInput, server::editPort,
                    enabled = !server.active, singleLine = true, textStyle = TextStyle(color = C.text, fontSize = 16.sp),
                    cursorBrush = SolidColor(C.primary), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                Box(Modifier.fillMaxWidth().height(.65.dp).background(C.border))
            }
        }
        if (state.client != null) {
            Text(stringResource(R.string.ui_usb_server_connected, state.client), color = C.text, fontSize = 14.sp)
            Text(stringResource(R.string.ui_tcp_sent_volume, state.sentBytes / 1_000_000.0), color = C.secondaryText, fontSize = 12.sp)
        }
        state.error?.let { Text(it, color = C.primary, fontSize = 12.sp) }
        if (state.droppedBlocks > 0) Text(stringResource(R.string.ui_tcp_dropped_blocks, state.droppedBlocks),
            color = C.primary, fontSize = 12.sp)
    }
}
